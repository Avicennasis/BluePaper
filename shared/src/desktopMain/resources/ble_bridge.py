#!/usr/bin/env python3
"""
BLE Bridge for BluePaper - uses Bleak for reliable BLE communication.
Runs as persistent process, reads commands from stdin, writes responses to stdout.

Commands (one per line, JSON):
  {"cmd": "connect", "address": "XX:XX:XX:XX:XX:XX", "profile": "niimbot" | "tspl"}
  {"cmd": "write", "data": "hex_string", "expect": [reply types], "wait": true}
  {"cmd": "write_stream", "data": "hex_string"}   (tspl profile: a whole print job)
  {"cmd": "disconnect"}
  {"cmd": "quit"}

SIGTERM abandons the command in progress, disconnects the printer and exits without a reply.
"""

import asyncio
import signal
import sys
import json
from typing import Optional

try:
    from bleak import BleakClient, BleakScanner
    from bleak.exc import BleakError
except ImportError:
    print(json.dumps({"error": "bleak not installed. Run: pip install bleak"}), flush=True)
    sys.exit(1)

# Niimbot characteristic UUID
CHAR_UUID = "bef8d6c9-9c21-4c9e-b632-bd58c1009f9f"

# TSPL printers (YXWL Y813BT). Service ff00: the job goes to ff02 and ff03 meters it with
# notices, seen on 2026-11-23: "01 07" and "02 f4 00" right after subscribing, then "01 01"
# after every ff02 write. Read as credit-based flow control: "01 n" grants n writes and
# "02 lo hi" is the printer's MTU (244). Inferred from those notices, not documented.
TSPL_WRITE_CHAR = "0000ff02-0000-1000-8000-00805f9b34fb"
TSPL_CREDIT_CHAR = "0000ff03-0000-1000-8000-00805f9b34fb"
TSPL_NOTIFY_CHAR = "0000ff01-0000-1000-8000-00805f9b34fb"
# Fallback when ff00 is missing: service 18f0's write characteristic, paced small writes.
TSPL_FALLBACK_CHAR = "00002af1-0000-1000-8000-00805f9b34fb"
TSPL_FALLBACK_CHUNK = 20
TSPL_FALLBACK_PACE = 0.005
CREDIT_TIMEOUT = 5.0
# Limit for a whole job. CREDIT_TIMEOUT starts again with every credit, so on its own a printer
# granting each one just in time could hold a 120 KB job (~6,000 writes) for hours.
JOB_TIMEOUT_BASE = 30.0
JOB_MIN_RATE = 1024  # bytes per second; the Y813BT manages about 4 KB/s
# How long to wait for the link to close when told to stop; the app force-kills after 3 s.
CLOSE_TIMEOUT = 2.0

# A 4x6 job is ~120 KB, ~240 KB as hex on one line; asyncio's default line limit is 64 KB.
STDIN_LIMIT = 8 * 1024 * 1024

# Packet types (the byte after the 0x55 0x55 header) the printer sends on its own,
# not in reply to a command. 0xD3 "PrinterCheckLine" reports rows printed so far
# during a page. Taking one as a reply shifts every later reply by one: a D110_M
# sends two per page, so getPrintStatus received endPagePrint's 0xE4 ack and failed.
UNSOLICITED_TYPES = {0xD3}
# The printer's error report; it can arrive in place of any reply.
PRINT_ERROR_TYPE = 0xDB

client: Optional[BleakClient] = None
notifications: "asyncio.Queue[bytes]" = asyncio.Queue()
profile = "niimbot"
tspl_mode: Optional[str] = None  # "credit" or "paced"
tspl_payload_limit = 20
gate: Optional["CreditGate"] = None


class CreditGate:
    """Write credits and MTU from a TSPL printer's ff03 notices."""

    def __init__(self):
        self.credits = 0
        self.mtu = 23  # BLE default until the printer says otherwise
        self._changed = asyncio.Event()

    def on_notice(self, data: bytes):
        if len(data) >= 2 and data[0] == 0x01:
            self.credits += data[1]
            self._changed.set()
        elif len(data) >= 3 and data[0] == 0x02:
            self.mtu = data[1] | (data[2] << 8)

    def chunk_size(self, payload_limit: int) -> int:
        """Bytes per write: the printer's MTU less the 3-byte ATT header, within the link's limit."""
        return max(20, min(self.mtu - 3, payload_limit))

    async def acquire(self, timeout: float):
        """Take one credit, waiting up to `timeout` for the printer to grant one."""
        loop = asyncio.get_running_loop()
        deadline = loop.time() + timeout
        while self.credits <= 0:
            remaining = deadline - loop.time()
            if remaining <= 0:
                raise asyncio.TimeoutError
            self._changed.clear()
            await asyncio.wait_for(self._changed.wait(), remaining)
        self.credits -= 1


class JobTimeout(Exception):
    """A print job ran past its overall limit."""


def job_time_limit(size: int) -> float:
    """Seconds a job of `size` bytes may take."""
    return JOB_TIMEOUT_BASE + size / JOB_MIN_RATE


async def with_time_limit(limit: float, job):
    """Awaits `job`, cancelling it and raising JobTimeout after `limit` seconds. Unlike
    asyncio.wait_for, that can't be mistaken for a TimeoutError raised by the job itself."""
    task = asyncio.ensure_future(job)
    try:
        done, _ = await asyncio.wait({task}, timeout=limit)
        if not done:
            raise JobTimeout
        return task.result()
    finally:
        if not task.done():
            task.cancel()
            await asyncio.wait({task}, timeout=CLOSE_TIMEOUT)


def split_chunks(data: bytes, size: int) -> list:
    return [data[i:i + size] for i in range(0, len(data), size)]


async def stream_credit(client, gate: CreditGate, data: bytes, payload_limit: int,
                        credit_timeout: float = CREDIT_TIMEOUT) -> int:
    """Writes `data` to ff02, one credit per chunk. Raises asyncio.TimeoutError if credits stop."""
    chunks = split_chunks(data, gate.chunk_size(payload_limit))
    for chunk in chunks:
        await gate.acquire(credit_timeout)
        await client.write_gatt_char(TSPL_WRITE_CHAR, chunk, response=False)
    return len(chunks)


async def stream_paced(client, data: bytes, pace: float = TSPL_FALLBACK_PACE) -> int:
    chunks = split_chunks(data, TSPL_FALLBACK_CHUNK)
    for chunk in chunks:
        await client.write_gatt_char(TSPL_FALLBACK_CHAR, chunk, response=False)
        await asyncio.sleep(pace)
    return len(chunks)


def notification_handler(sender, data: bytearray):
    notifications.put_nowait(bytes(data))


def is_reply(packet: bytes, expect=None) -> bool:
    """With `expect` (reply types sent by the caller), only those types (or an error
    report) count; without it, anything except unsolicited notices does."""
    if len(packet) < 3:
        return False
    packet_type = packet[2]
    if packet_type == PRINT_ERROR_TYPE:
        return True
    if expect:
        return packet_type in expect
    return packet_type not in UNSOLICITED_TYPES


def drop_pending_notifications():
    while not notifications.empty():
        notifications.get_nowait()


async def next_reply(timeout: float, expect=None) -> bytes:
    """Next notification that is a reply to a command; raises asyncio.TimeoutError."""
    loop = asyncio.get_running_loop()
    deadline = loop.time() + timeout
    while True:
        remaining = deadline - loop.time()
        if remaining <= 0:
            raise asyncio.TimeoutError
        packet = await asyncio.wait_for(notifications.get(), remaining)
        if is_reply(packet, expect):
            return packet


def respond(obj: dict):
    print(json.dumps(obj), flush=True)


async def find_known_device(address: str):
    """Look the device up in BlueZ's object tree (paired/known devices).

    BleakClient(address) first scans for an advertisement, but a printer that is
    already connected to the PC stops advertising, so that scan reports "not found".
    Handing bleak the existing BlueZ object skips the scan, and bleak then also skips
    Connect() if the device is already connected.

    Returns (BLEDevice or None, lookup error or None). Never prints: stdout (with
    stderr merged into it by the Kotlin side) is the JSON protocol channel.
    """
    try:
        from bleak.backends.device import BLEDevice
        from dbus_fast import BusType, Message, MessageType
        from dbus_fast.aio import MessageBus

        bus = await MessageBus(bus_type=BusType.SYSTEM).connect()
        try:
            reply = await bus.call(Message(
                destination="org.bluez",
                path="/",
                interface="org.freedesktop.DBus.ObjectManager",
                member="GetManagedObjects",
            ))
        finally:
            bus.disconnect()
        if reply.message_type == MessageType.ERROR:
            return None, f"GetManagedObjects failed: {reply.error_name}"

        for path, interfaces in reply.body[0].items():
            props = interfaces.get("org.bluez.Device1")
            if props and str(props["Address"].value).upper() == address.upper():
                plain = {key: variant.value for key, variant in props.items()}
                return BLEDevice(address, plain.get("Alias"), {"path": path, "props": plain}), None
        return None, None
    except Exception as e:
        return None, f"BlueZ lookup failed: {e}"


async def start_tspl(client) -> str:
    """Sets up the TSPL write path; returns the mode, or raises if the printer has none."""
    global gate, tspl_mode, tspl_payload_limit
    write_char = client.services.get_characteristic(TSPL_WRITE_CHAR)
    if write_char is not None and client.services.get_characteristic(TSPL_CREDIT_CHAR) is not None:
        # The gate must exist before subscribing: the first credits arrive right away.
        gate = CreditGate()
        await client.start_notify(TSPL_CREDIT_CHAR, lambda _s, d: gate.on_notice(bytes(d)))
        if client.services.get_characteristic(TSPL_NOTIFY_CHAR) is not None:
            await client.start_notify(TSPL_NOTIFY_CHAR, lambda _s, _d: None)
        # Not client.mtu_size: on BlueZ it says 23 and warns on stderr, which is our stdout.
        tspl_payload_limit = write_char.max_write_without_response_size
        tspl_mode = "credit"
    elif client.services.get_characteristic(TSPL_FALLBACK_CHAR) is not None:
        tspl_mode = "paced"
    else:
        raise RuntimeError("printer has no TSPL write characteristic")
    return tspl_mode


async def do_connect(address: str, requested_profile: str = "niimbot"):
    global client, profile, tspl_mode, gate
    lookup_error = None
    profile, tspl_mode, gate = requested_profile, None, None
    try:
        if client:
            try:
                await client.disconnect()
            except:
                pass
        known, lookup_error = await find_known_device(address)
        client = BleakClient(known or address)
        await client.connect(timeout=10.0)
        reply = {"connected": True, "address": address, "via": "bluez-object" if known else "scan"}
        if profile == "tspl":
            reply.update(profile="tspl", mode=await start_tspl(client))
        else:
            await client.start_notify(CHAR_UUID, notification_handler)
        respond(reply)
    except Exception as e:
        message = str(e) or type(e).__name__
        if lookup_error:
            message += f" ({lookup_error})"
        respond({"error": message})
        client = None


async def do_write(hex_data: str, wait_response: bool = True, expect=None):
    if not client or not client.is_connected:
        respond({"error": "not connected"})
        return

    try:
        data = bytes.fromhex(hex_data.replace(" ", ""))

        if wait_response:
            # Anything queued now (late replies, check-line notices) predates this command.
            drop_pending_notifications()

        await client.write_gatt_char(CHAR_UUID, data, response=False)

        if not wait_response:
            respond({"ok": True})
            return

        try:
            respond({"response": (await next_reply(timeout=5.0, expect=expect)).hex()})
        except asyncio.TimeoutError:
            respond({"error": "timeout"})
    except BleakError as e:
        respond({"error": str(e)})
    except Exception as e:
        respond({"error": str(e)})


async def do_write_stream(hex_data: str):
    if not client or not client.is_connected:
        respond({"error": "not connected"})
        return
    if profile != "tspl":
        respond({"error": "not a TSPL connection"})
        return
    try:
        data = bytes.fromhex(hex_data)
        limit = job_time_limit(len(data))
        if tspl_mode == "credit":
            job = stream_credit(client, gate, data, tspl_payload_limit)
        else:
            job = stream_paced(client, data)
        try:
            count = await with_time_limit(limit, job)
        except JobTimeout:
            respond({"error": f"The printer took too long to accept the label (over {limit:.0f} s)."})
            return
        respond({"ok": True, "bytes": len(data), "chunks": count})
    except asyncio.TimeoutError:
        respond({"error": f"The printer stopped accepting data (no flow-control credit in {CREDIT_TIMEOUT:g} s)."})
    except Exception as e:
        respond({"error": str(e) or type(e).__name__})


async def close_client(timeout: Optional[float] = None):
    global client
    if client:
        try:
            await asyncio.wait_for(client.disconnect(), timeout)
        except Exception:
            pass
        client = None


async def do_disconnect():
    await close_client()
    respond({"disconnected": True})


async def process_command(line: str):
    try:
        cmd = json.loads(line)
    except json.JSONDecodeError:
        respond({"error": "invalid JSON"})
        return True

    action = cmd.get("cmd", "")

    if action == "connect":
        address = cmd.get("address")
        if not address:
            respond({"error": "address required"})
        else:
            await do_connect(address, cmd.get("profile", "niimbot"))
    elif action == "write":
        data = cmd.get("data")
        if not data:
            respond({"error": "data required"})
        else:
            wait = cmd.get("wait", True)
            expect = set(cmd["expect"]) if cmd.get("expect") else None
            await do_write(data, wait_response=wait, expect=expect)
    elif action == "write_stream":
        data = cmd.get("data")
        if not data:
            respond({"error": "data required"})
        else:
            await do_write_stream(data)
    elif action == "disconnect":
        await do_disconnect()
    elif action == "quit":
        await do_disconnect()
        return False
    elif action == "ping":
        respond({"pong": True})
    else:
        respond({"error": f"unknown command: {action}"})

    return True


async def main():
    loop = asyncio.get_running_loop()
    main_task = asyncio.current_task()
    assert main_task is not None
    try:
        loop.add_signal_handler(signal.SIGTERM, main_task.cancel)
    except NotImplementedError:
        pass  # Windows
    respond({"ready": True})

    reader = asyncio.StreamReader(limit=STDIN_LIMIT)
    protocol = asyncio.StreamReaderProtocol(reader)
    await loop.connect_read_pipe(lambda: protocol, sys.stdin)

    while True:
        try:
            line = await reader.readline()
            if not line:
                break
            line = line.decode().strip()
            if not line:
                continue
            if not await process_command(line):
                break
        except asyncio.CancelledError:
            # SIGTERM. No reply: the app would take it as the answer to the command it abandoned.
            await close_client(CLOSE_TIMEOUT)
            return
        except Exception as e:
            respond({"error": str(e)})
            break

    await do_disconnect()


if __name__ == "__main__":
    asyncio.run(main())
