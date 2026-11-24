# YXWL Y813BT support (TSPL over Bluetooth LE and direct USB)

Date: 2026-11-23. Branch `feat/y813bt-tspl`, stacked on PR #96 (`fix/d110m-paired-printing`).
Approved by the owner 2026-11-24 ("let's do it!").

## Intent

The owner has a Y813BT, a 4x6 in direct-thermal shipping-label printer, attached to this PC by
USB and reachable over Bluetooth. BluePaper should find it and print designs to it the same way it
drives the Niimbot D110_M: pick it from the printer list, design a label, press Print. Today it
only prints through the system print queue (CUPS), outside BluePaper.

## What we know about the printer (observed 2026-11-23 on this unit)

| Property | Value | Source |
|---|---|---|
| Maker / names | YXWL, "Xiamen Print Future"; sold as KNAON, NULLTONEX and others | USB strings, manuals |
| Language | **TSPL** (text commands + `BITMAP`) | vendor CUPS filter `Yxwl4inchPrinters/Filter/rastertolabel` emits `SIZE %u mm,%u mm`, `GAP`, `DENSITY`, `SPEED`, `CLS`, `BITMAP 0,0,%u,%u,1,`, `PRINT 1,1` |
| Resolution | 203 dpi | PPD, manuals |
| Head width | unknown; labels 40–110 mm wide; 4 in = 812 dots | manuals |
| USB | `5958:0130` "Yxwl-Printer-Driver". Interface 0 = mass storage, interface 1 = printer class, bidirectional, bound to `usblp` → `/dev/usb/lp2` (`root:lp 0660`) | `lsusb -v`, sysfs |
| USB IEEE-1284 ID | `MFG:YXWL ;CMD: ;MODEL:Y813BT;DES:LabelPrinter;` (world-readable in sysfs) | `/sys/class/usbmisc/lp2/device/ieee1284_id` |
| Bluetooth LE | `Y813BT-3456_LE` at `E8:D4:1E:12:34:56`; connects without pairing | bleak |
| Bluetooth classic | `Y813BT-3456` at `28:D4:1E:12:34:56` (shows up in BlueZ discovery too; not used) | bleak |
| GATT | `18f0` (write `2af1`, notify `2af0`); `ff00` (write `ff02`, notify `ff01`, `ff03`); `49535343-…` (Microchip transparent UART); `ff80` (`ff82` → replies `\r\nERROR\r\n`, an AT-command port); `fff0`, `ff10`, `fee7` (WeChat) | bleak |
| `ff03` notices | `01 07` and `02 f4 00` on subscribe, then `01 01` after each `ff02` write. Reads as credit-based flow control (`01 n` = n write credits, `02 lo hi` = MTU 244). **Inferred, not confirmed.** | bleak probe |
| Status queries | No reply to `ESC !?`, `~!T`, `~!I`, `~!F`, `DLE EOT 1`, `ESC !S` over USB, or on `2af1`, `ff02`, `fff2`. `49535343` echoes `000000f701` to anything. **The printer can't report paper-out or lid-open.** | probes |
| Good settings | Darkness 10, speed 4 (owner compared against the driver's default darkness 8, speed 5: "way better"). Now the CUPS queue default. | test prints |
| Media | gap labels, 3 mm gap (PPD default). The owner's only rolls are "4x6"; they may be 100x150 mm ("so close it's hard to tell"). | PPD, owner |
| CUPS page size | the PPD's "4.00x6.00" is `[283 425]` pt = 99.8x149.9 mm, so the prints that came out fine on 2026-11-23 were 100x150 mm jobs | PPD |

## Goals

1. The printer list shows the Y813BT once over Bluetooth (the LE device) and once over USB
   ("Y813BT (USB)") when it's plugged in.
2. Picking it selects a new `y813bt` model: 4x6 label by default, darkness 10.
3. Printing a design works over either connection, with the editor's density and quantity controls.
4. Clear errors for the failures we can see: USB device not writable (not in the `lp` group),
   Bluetooth write failure, disconnects.
5. Adding another TSPL printer later should be a registry entry plus, at most, a Bluetooth profile.

## Non-goals

- Android and iOS support for this printer. The shared code (model, job builder) lands in
  `commonMain`, but only the desktop transports get the raw write path. Android keeps listing only
  Niimbot printers.
- Printer readiness checks. The printer doesn't answer status queries, so nothing is checked
  before printing.
- Importing PDFs (the shipping label and slip printed on 2026-11-23 went through CUPS). A separate
  feature if wanted.
- Continuous or black-mark media, print-speed control in the UI, other TSPL commands (text,
  barcodes in printer fonts). Everything is sent as one bitmap.
- Printing through CUPS from BluePaper.

## Anti-goals (failure even if it "works")

- Writing to any USB device that isn't a recognised label printer. Discovery reads sysfs only and
  opens nothing.
- Any change in Niimbot behaviour. All existing tests keep passing; the D110_M paths are untouched.
- Garbled or partial prints from overrunning the printer over Bluetooth.
- Depending on CUPS or the vendor driver being installed.

## Approaches

**USB route** (decided by the owner, 2026-11-23): write TSPL straight to `/dev/usb/lpN`, not
through the system print queue. When chosen, the expected upside included status checks over the
bidirectional link; the probes showed the printer doesn't answer, so that upside is gone. What
remains: one code path for USB and Bluetooth, and no dependence on a configured CUPS queue. The
cost is a one-time `sudo usermod -aG lp <user>` and a fresh login.

**Code structure** (my call):
- **Chosen: a printer-language layer.** Models declare `NIIMBOT` or `TSPL`. The print button
  hands the rendered rows to a printer object for that language. Transports gain one "send these
  bytes" method. Niimbot code stays as is.
- Rejected: teaching `PrinterClient` about TSPL. It is built on Niimbot request/reply packets
  throughout; mixing a send-only text language into it would make both harder to follow.
- Rejected: a separate "system printer" path through Java printing/CUPS. No Bluetooth, and it's
  the CUPS dependency the owner chose against.

## Design

### Model and settings (`config/`)

- `DeviceConfig` gains `protocol: PrinterProtocol = NIIMBOT` (`enum { NIIMBOT, TSPL }`) and
  `defaultDensity: Int`. Existing models keep their current default of 3. TSPL settings live with
  the model: `gapMm = 3`, `speed = 4`.
- New model `y813bt`: dpi 203, rotation 0 (the label's width runs across the head), `maxDensity`
  15, `defaultDensity` 10, `maxWidthPx` 832 (104 mm guess; nothing is wider than a 4 in = 812-dot
  label anyway).
- Label sizes (owner's answer, 2026-11-24: "i only have the 4x6, and they might be 100x150mm"):
  only the two 4x6 variants, because no other size can be tested on paper.
  1. **"4x6 (100x150 mm)"**, the default. It's what the vendor driver sent on 2026-11-23, and
     it's the safe guess either way: on a true 4x6 in roll it leaves a 0.8 mm margin, while a
     4x6 in job on a 100x150 mm roll would run 2.4 mm past the label into the gap.
  2. **"4x6 in"** (101.6x152.4 mm).
  `LabelSize` gains an optional display name for these (my call).
- Name matching: prefix `Y813BT`. The existing longest-prefix rules already handle this.
- Selecting a model resets density to that model's default. Today it only clamps, so switching from
  a D110 (density 3) would print a Y813BT far too light.

### TSPL job builder (`protocol/tspl/`, pure, `commonMain`)

Input: the rows the editor already produces (`MonochromeEncoder`: 1 bit per pixel, 1 = black,
MSB first), width and height in dots, label size, density, quantity, gap, speed. Output: one byte
array:

```
SIZE <w> mm,<h> mm
GAP 3 mm,0 mm
REFERENCE 0,0
DENSITY 10
SPEED 4
CLS
BITMAP 0,0,<bytes per row>,<rows>,1,<row bytes, bits inverted>
PRINT 1,<quantity>
```

Lines end in `\r\n`. TSPL bitmaps print 0 bits as black (per the open-source TSPL clients), so the
builder inverts the editor's rows. Bitmap mode 1, as the vendor driver sends (my call: copy what
printed). Follow the vendor driver's integer-mm `SIZE` form, which is proven on this printer, unless
the test print shows decimals work. "4x6 in" rounds to `SIZE 102 mm,152 mm`. No `DIRECTION`:
the vendor driver never sends one (checked 2026-11-24 with `strings` on its filter), so the
printer's stored default, which printed correctly through CUPS, applies.

### Printing (`printer/`)

- `LabelPrinter` interface: `print(config, rows, width, height, density, quantity, onProgress)`.
  `NiimbotLabelPrinter` delegates to today's `PrinterClient.printJob` unchanged.
  `TsplLabelPrinter` builds the job and sends it with the transport's new byte method.
- `EditorState.print` picks the printer by `config.protocol`.
- Progress: TSPL has no page feedback. Report 0/qty while sending and qty/qty once the bytes are
  out; the UI must not claim more than "sent". `PrintProgress` gains a flag so the print dialog
  says "Sent N labels to the printer." instead of "All N labels printed successfully."

### Transport (`ble/`)

- `BleTransport` gains `writeStream(data: ByteArray)`. By default it throws a clear "this
  connection can't send raw print data" error. Niimbot calls on a TSPL connection throw the same
  kind of error.
- `DesktopTransport` routes `writeStream` to the active transport, and routes a new
  `DeviceTransport.USB_PRINTER` kind to the new USB printer transport (shown as "USB" in the list).

### Bluetooth (desktop, `ble_bridge.py` + `BleakBleTransport`)

- `connect` gains a `profile` field: `niimbot` (today's behaviour, default) or `tspl`, chosen from
  the model's protocol.
- `tspl` profile: subscribe to `ff03` (and `ff01`), track MTU and credits from the `ff03` notices,
  and write to `ff02` in chunks of MTU − 3 bytes, one credit per chunk, waiting for grants. If the
  `ff00` service is missing, fall back to `18f0`/`2af1` in 20-byte chunks with pacing.
- A new `write_stream` command carries the whole job (about 124 KB for a 4x6 label, 248 KB as hex)
  and answers once every chunk is written. It must keep the bridge's rule: JSON on stdout only.
- The bridge reads stdin with asyncio's default 64 KB line limit, which a `write_stream` line
  exceeds. Raise the limit (my call: 8 MB). `BleakBleTransport` logs every command it sends; log
  the length for `write_stream`, not the payload.
- The profile is picked from the device name (`DeviceRegistry.modelForName` -> protocol), so
  `BleTransport.connect(device)` keeps its signature.
- Listing: the Y813BT appears twice in BlueZ discovery (LE and classic). Only the LE device may be
  listed, because the classic one won't connect over GATT.
- Android and iOS must not list the Y813BT (non-goal). `BleScanner` gains
  `supportedProtocols` (default: Niimbot only; the desktop scanner says both), and the scanner
  screen's name filter honours it (my call).

### USB (desktop)

- `UsbLabelPrinterFinder`: read `/sys/class/usbmisc/lp*/device/ieee1284_id`, parse `MODEL:`, and
  keep entries whose model the registry knows. Result: `ScannedDevice(name = "Y813BT (USB)",
  address = "/dev/usb/lpN", transport = USB_PRINTER)`. It opens no device.
- `UsbLpTransport`: open the device file for writing on connect. If permission is denied, fail
  with: "Can't open /dev/usb/lp2. Add yourself to the lp group (`sudo usermod -aG lp $USER`) and log
  in again." Write the job, then flush. Treat a vanished device as a disconnect. CUPS's USB backend
  can unbind `usblp` while it prints.
- `DesktopScanner.pairedDevices` adds these to the Bluetooth and USB-serial results. The existing
  rule stands: a Bluetooth error is only shown if no USB printer was found.

### Setup on this PC

Add the owner to `lp` (`sudo usermod -aG lp avicennasis`). They chose the direct route, which needs
this. It takes effect at their next login; until then, test runs can use `sg lp`.

## Verification

- Unit tests (TDD): the builder's exact bytes (header lines, inversion, byte count, quantity); the
  registry entry (name matching, sizes, inch display, default density); density reset on model
  switch; printer choice by protocol; sysfs parsing against a fake directory tree; `UsbLpTransport`
  against a temp file and an unwritable one; `DesktopTransport` routing for `USB_PRINTER`; the
  bridge's chunking and credit logic as a pure function, with tests.
- Live, one label each: a test design (text, a barcode, an arrow marking the top, a frame at the
  label edge, and vertical marks at dot 799 (100 mm) and dot 811 (4 in) so one label shows the
  paper width and the head width; my call). Print it over USB, then over Bluetooth. Labels are cheap and there's no RFID lock;
  the owner has OK'd printing to compare.
- All existing tests pass. The desktop and Android builds succeed.

## Settled by the first test print (implementation, not design)

These can only be read off paper. Each has a stated default and a fallback:

- Bitmap polarity (default: invert). If the label prints as a negative, drop the inversion.
- Orientation (default: no `DIRECTION`, as the vendor driver). If the top comes out last or mirrored,
  send `DIRECTION 1`.
- Head width. If 812-dot rows clip at the edges, find the real width.
- Bluetooth credit semantics and chunk size. If prints garble or stall, use `2af1` with 20-byte
  paced chunks.

## Left to the builder

File and class names beyond those above; how the bridge reports
progress (optional); how the LE/classic duplicate is filtered (name suffix `_LE`, advertised
service UUIDs, or BlueZ properties).

## Docs

`docs/hardware/yxwl-y813bt.md` (the table above plus probe details), README supported-printer row
and USB permission note, CHANGELOG entries.

## Outcome on paper (2026-11-24)

Four calibration prints overturned two defaults; details in `docs/hardware/yxwl-y813bt.md`.

- The roll is true 4x6 in, so "4x6 in" is the only size; "4x6 (100x150 mm)" was dropped (untestable).
- Polarity (invert) and orientation (no `DIRECTION`) were right first time.
- New: the bitmap sits at (14, 12) with a 788 x 1202 canvas, 1.5 mm inside the label, because the
  label wanders sideways a few dots between labels and printing starts ~5 rows early.
- Bluetooth credits work as inferred, but at 20-byte chunks (~28 s per label).
