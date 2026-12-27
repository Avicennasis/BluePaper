"""Tests for ble_bridge.py. Run: python3 -B -m unittest discover -s shared/src/desktopTest/python -v

Bleak isn't needed: a stub stands in for it, both in-process and for the subprocess test.
"""

import asyncio
import importlib.util
import json
import os
import signal
import subprocess
import sys
import tempfile
import time
import types
import unittest
from pathlib import Path

# Don't leave a __pycache__ next to ble_bridge.py: resources/ is packaged into the app.
sys.dont_write_bytecode = True

BRIDGE = Path(__file__).resolve().parents[2] / "desktopMain" / "resources" / "ble_bridge.py"
FF02 = "0000ff02-0000-1000-8000-00805f9b34fb"

STUB_BLEAK = '''
class BleakClient:
    def __init__(self, *a, **k): pass
class BleakScanner: pass
'''
STUB_BLEAK_EXC = "class BleakError(Exception): pass\n"


def load_bridge():
    bleak = types.ModuleType("bleak")
    exec(STUB_BLEAK, bleak.__dict__)
    exc = types.ModuleType("bleak.exc")
    exec(STUB_BLEAK_EXC, exc.__dict__)
    setattr(bleak, "exc", exc)
    sys.modules["bleak"] = bleak
    sys.modules["bleak.exc"] = exc
    spec = importlib.util.spec_from_file_location("ble_bridge", BRIDGE)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


bridge = load_bridge()


class FakeClient:
    """Records writes; when `grant` is set, answers each write with one credit, like the printer."""

    def __init__(self, gate, grant=True):
        self.gate = gate
        self.grant = grant
        self.writes = []

    async def write_gatt_char(self, uuid, data, response):
        self.writes.append((uuid, bytes(data), response))
        if self.grant:
            asyncio.get_running_loop().call_soon(self.gate.on_notice, b"\x01\x01")


class CreditGateTest(unittest.TestCase):

    def test_notices(self):
        gate = bridge.CreditGate()
        self.assertEqual(gate.chunk_size(244), 20)  # no MTU notice yet: the BLE minimum
        gate.on_notice(b"\x01\x07")
        self.assertEqual(gate.credits, 7)
        gate.on_notice(b"\x02\xf4\x00")
        self.assertEqual(gate.mtu, 244)
        self.assertEqual(gate.chunk_size(512), 241)
        self.assertEqual(gate.chunk_size(182), 182)
        gate.on_notice(b"\x09")  # unknown notice: ignored
        self.assertEqual((gate.credits, gate.mtu), (7, 244))

    def test_acquire_times_out(self):
        async def run():
            await bridge.CreditGate().acquire(0.05)
        with self.assertRaises(asyncio.TimeoutError):
            asyncio.run(run())


class StreamTest(unittest.TestCase):

    def test_split_chunks(self):
        self.assertEqual(bridge.split_chunks(b"", 20), [])
        self.assertEqual([len(c) for c in bridge.split_chunks(bytes(45), 20)], [20, 20, 5])

    def test_stream_credit(self):
        data = bytes(range(256)) * 4  # 1024 bytes
        data = data[:1000]

        async def run():
            gate = bridge.CreditGate()
            gate.on_notice(b"\x01\x02")
            gate.on_notice(b"\x02\xf4\x00")
            client = FakeClient(gate)
            count = await bridge.stream_credit(client, gate, data, payload_limit=244)
            return client, count

        client, count = asyncio.run(run())
        self.assertEqual([len(w[1]) for w in client.writes], [241, 241, 241, 241, 36])
        self.assertTrue(all(w[0] == FF02 and w[2] is False for w in client.writes))
        self.assertEqual(b"".join(w[1] for w in client.writes), data)
        self.assertEqual(count, 5)

    def test_stream_stalls_without_credits(self):
        async def run():
            gate = bridge.CreditGate()
            gate.on_notice(b"\x01\x01")
            gate.on_notice(b"\x02\xf4\x00")
            client = FakeClient(gate, grant=False)
            try:
                await bridge.stream_credit(client, gate, bytes(1000), payload_limit=244, credit_timeout=0.1)
            finally:
                self.assertEqual(len(client.writes), 1)

        with self.assertRaises(asyncio.TimeoutError):
            asyncio.run(run())

    def test_slow_credits_hit_the_job_limit(self):
        """A credit per write, each inside the credit timeout, must not keep a job alive for ever."""
        class DripClient(FakeClient):
            async def write_gatt_char(self, uuid, data, response):
                self.writes.append((uuid, bytes(data), response))
                asyncio.get_running_loop().call_later(0.02, self.gate.on_notice, b"\x01\x01")

        async def run():
            gate = bridge.CreditGate()
            gate.on_notice(b"\x01\x01")
            client = DripClient(gate, grant=False)
            started = time.monotonic()
            with self.assertRaises(bridge.JobTimeout):
                await bridge.with_time_limit(
                    0.2, bridge.stream_credit(client, gate, bytes(20_000), payload_limit=20, credit_timeout=5))
            elapsed, sent = time.monotonic() - started, len(client.writes)
            await asyncio.sleep(0.1)
            return elapsed, sent, len(client.writes)

        elapsed, sent, sent_later = asyncio.run(run())
        self.assertLess(elapsed, 2)
        self.assertGreater(sent, 1)
        self.assertEqual(sent, sent_later)  # the stream really stopped

    def test_time_limit_passes_results_and_errors_through(self):
        async def ok():
            return 7

        async def stalled():
            raise asyncio.TimeoutError
        self.assertEqual(asyncio.run(bridge.with_time_limit(1, ok())), 7)
        with self.assertRaises(asyncio.TimeoutError):
            asyncio.run(bridge.with_time_limit(1, stalled()))

    def test_job_limit_grows_with_the_job(self):
        self.assertEqual(bridge.job_time_limit(0), 30)
        self.assertEqual(bridge.job_time_limit(120 * 1024), 150)


# A connected TSPL printer that takes one write and never answers. Logs to $BRIDGE_TEST_LOG.
STUB_BLEAK_STUCK = '''
import asyncio, os
def log(event):
    with open(os.environ["BRIDGE_TEST_LOG"], "a") as f: f.write(event + "\\n")
class Char: max_write_without_response_size = 244
class Services:
    def get_characteristic(self, uuid): return Char()
class BleakClient:
    is_connected = True
    services = Services()
    def __init__(self, *a, **k): pass
    async def connect(self, timeout): pass
    async def start_notify(self, uuid, callback): callback(None, b"\\x01\\x07")
    async def write_gatt_char(self, uuid, data, response):
        log("write")
        await asyncio.Event().wait()
    async def disconnect(self): log("disconnect")
class BleakScanner: pass
'''


class TerminateTest(unittest.TestCase):

    def test_sigterm_during_a_job_closes_the_link(self):
        """SIGTERM stops the job, disconnects the printer and exits, without a reply: the app
        would read one as the answer to the job it just abandoned."""
        with tempfile.TemporaryDirectory() as stub_dir:
            pkg = Path(stub_dir) / "bleak"
            pkg.mkdir()
            (pkg / "__init__.py").write_text(STUB_BLEAK_STUCK)
            (pkg / "exc.py").write_text(STUB_BLEAK_EXC)
            log = Path(stub_dir) / "log"
            log.touch()
            env = dict(os.environ, PYTHONPATH=stub_dir, BRIDGE_TEST_LOG=str(log))
            process = subprocess.Popen(
                [sys.executable, str(BRIDGE)], env=env, text=True,
                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            assert process.stdin is not None and process.stdout is not None
            try:
                self.assertEqual(json.loads(process.stdout.readline()), {"ready": True})
                process.stdin.write(json.dumps({"cmd": "connect", "address": "X", "profile": "tspl"}) + "\n")
                process.stdin.flush()
                self.assertTrue(json.loads(process.stdout.readline())["connected"])
                process.stdin.write(json.dumps({"cmd": "write_stream", "data": "00" * 1000}) + "\n")
                process.stdin.flush()
                deadline = time.monotonic() + 10
                while "write" not in log.read_text() and time.monotonic() < deadline:
                    time.sleep(0.02)
                process.send_signal(signal.SIGTERM)
                self.assertEqual(process.wait(timeout=10), 0)
                self.assertEqual(process.stdout.read(), "")
                self.assertEqual(log.read_text().split(), ["write", "disconnect"])
            finally:
                process.kill()
                process.wait()
                process.stdin.close()
                process.stdout.close()


class EndToEndTest(unittest.TestCase):

    def test_big_line_end_to_end(self):
        """A ~300 KB command line (a 4x6 job as hex) is read whole; every reply is JSON."""
        with tempfile.TemporaryDirectory() as stub_dir:
            pkg = Path(stub_dir) / "bleak"
            pkg.mkdir()
            (pkg / "__init__.py").write_text(STUB_BLEAK)
            (pkg / "exc.py").write_text(STUB_BLEAK_EXC)
            env = dict(os.environ, PYTHONPATH=stub_dir)
            commands = [{"cmd": "write_stream", "data": "00" * 150_000}, {"cmd": "ping"}, {"cmd": "quit"}]
            stdin = "".join(json.dumps(c) + "\n" for c in commands)
            result = subprocess.run(
                [sys.executable, str(BRIDGE)], input=stdin, env=env,
                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=30,
            )
        replies = [json.loads(line) for line in result.stdout.splitlines()]
        self.assertEqual(replies[:3], [{"ready": True}, {"error": "not connected"}, {"pong": True}])


if __name__ == "__main__":
    unittest.main()
