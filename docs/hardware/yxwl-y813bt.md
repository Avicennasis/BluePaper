# YXWL Y813BT: hardware notes (TSPL, USB, Bluetooth LE)

Findings from adding a real Y813BT to BluePaper on Linux (2026-11-23/24, branch
`feat/y813bt-tspl`). Observed on one printer and one roll of 4x6 in labels unless marked
otherwise. Design: [../superpowers/specs/2026-11-23-y813bt-tspl-design.md](../superpowers/specs/2026-11-23-y813bt-tspl-design.md).

## Summary

- A 4 in direct-thermal shipping-label printer from YXWL ("Xiamen Print Future"), sold under
  several brand names. It speaks **TSPL**; BluePaper sends each label as one `BITMAP`.
- **It never answers.** No reply to any status query over USB or Bluetooth, so nothing can
  check paper, lid or completion. The app says "sent", never "printed".
- **USB:** printer-class interface on the kernel's `usblp` driver → `/dev/usb/lpN` (`root:lp 0660`).
  BluePaper writes the job to it directly.
- **Bluetooth LE:** `Y813BT-XXXX_LE`, connects without pairing. Jobs go to characteristic `ff02`
  under credit-based flow control from `ff03`.
- **Print area:** 788 x 1202 dots placed at (14, 12), 1.5 mm inside the label (see Calibration).

## Identification

| What | Value |
|---|---|
| USB id | `5958:0130` "Yxwl-Printer-Driver"; interface 0 mass storage, interface 1 printer class (bidirectional) |
| IEEE-1284 id | `MFG:YXWL ;CMD: ;MODEL:Y813BT;DES:LabelPrinter;`, world-readable at `/sys/class/usbmisc/lpN/device/ieee1284_id` |
| Bluetooth LE | `Y813BT-3456_LE` at `E8:D4:1E:12:34:56` (random address), advertises services `18f0`, `ff00`, `ff10`, `ff80`, `fff0`, `fee7`, `49535343-…` |
| Bluetooth classic | `Y813BT-3456` at `28:D4:1E:12:34:56` (class `0x040680`, printer). Also shows up in BlueZ discovery; it has no GATT, so BluePaper hides it |

Discovery reads only sysfs (`UsbLabelPrinterFinder`); it never opens a device. Bluetooth listing
keeps a TSPL printer only if its name ends `_LE` or it advertises `18f0`/`ff00` (`PrinterListing`).

## Command set

The vendor CUPS filter (`/usr/lib/cups/filter/Yxwl4inchPrinters/Filter/rastertolabel`) contains
these format strings, each ending `\r\n`: `SIZE %u mm,%u mm`, `REFERENCE %d,%d`,
`GAP %d mm,%d mm`, `DENSITY %d`, `SPEED %d`, `CLS`, `BITMAP 0,0,%u,%u,1,`, `PRINT 1,1`.
It never sends `DIRECTION`. (Running the filter by hand to capture its bytes segfaulted, so its
bit polarity had to be read off paper.)

BluePaper's job (`TsplJob`), for a full label:

```
SIZE 102 mm,152 mm
GAP 3 mm,0 mm
REFERENCE 0,0
DENSITY 10
SPEED 4
CLS
BITMAP 14,12,99,1202,1,<1202 rows x 99 bytes, every byte inverted>
PRINT 1,<copies>
```

- **Polarity:** TSPL bitmap 0 bits print black. Editor rows use 1 = black, so every byte is
  inverted; the calibration labels came out black on white.
- **Orientation:** row 0 (the top of the design) leaves the printer first; not mirrored.
- **Darkness 10 / speed 4:** owner's comparison against the driver's default 8 / 5 ("way
  better"). Also set as the CUPS queue default on this PC.

## Calibration (4x6 in roll, 2026-11-24)

The roll is true 4 in: a bar at head dots 808–811 printed right at the paper's edge.

| Print | Placement | What came out |
|---|---|---|
| 1 | 812 x 1198 at (0, 0) | left 4 dots off the label; top line missing/spotty; ~1/8 in (≈25 rows) below the bottom line, against 20 expected |
| 2 | 808 x 1208 at (4, 5) | frame mostly good; top line spotty at the label's edge |
| 3 | 808 x 1202 at (4, 12) | top mostly there; left line mostly gone |
| 4 | 788 x 1202 at (12, 12) | complete frame; a little more white on the right |
| now | 788 x 1202 at (14, 12) | centred between the measured edges |

Prints 2 and 3 used the same horizontal setting, yet the left line printed on one and vanished on
the next. The label wanders sideways a few dots, so edge-to-edge printing can't hold. Printing
starts about 5 rows before the label, and the first rows also print lighter (likely the head
warming up). Hence the 1.5 mm margin all round.

`SIZE 152 mm` gives 1214 rows, so the bitmap has to end by row 1213; that bounds the canvas height.

## USB

- Needs the `lp` group: `sudo usermod -aG lp $USER`, then a fresh login. Running processes keep
  their old groups (test with `sg lp -c '…'` until then). Otherwise the app says:
  ``Can't open /dev/usb/lp2. Add yourself to the lp group (`sudo usermod -aG lp $USER`) and log in again.``
- A 120 KB job takes ~0.3 s.
- A write that doesn't finish in 60 s (printer off, lid open, out of labels) is abandoned
  with an error. Writes use an interruptible `FileChannel`, so the timeout really unblocks.
- CUPS's USB backend can unbind `usblp` while it prints, so don't print from CUPS and BluePaper at once.

## Bluetooth LE

GATT services seen:

| Service | Characteristics | Notes |
|---|---|---|
| `ff00` | write `ff02`, notify `ff01`, notify `ff03` | used for printing |
| `18f0` | write `2af1`, notify `2af0` | fallback write path (20-byte paced writes) |
| `49535343-…` | Microchip transparent UART | echoes `000000f701` to anything |
| `ff80` | `ff82` | AT-command port: replies `\r\nERROR\r\n` |
| `fff0`, `ff10`, `fee7` | | not used (`fee7` is WeChat) |

**Flow control (inferred, works):** on subscribing to `ff03` the printer sends `01 07` and
`02 f4 00`, then `01 01` after every `ff02` write. The bridge reads `01 n` as n write credits and
`02 lo hi` as the printer's MTU (244), and sends one chunk per credit. It errors out if no credit
arrives for 5 s, or if the whole job takes longer than 30 s plus 1 s per KB (150 s for a 120 KB label).
Disconnecting during a job stops it at once: the app sends the bridge SIGTERM, and the bridge drops the
job, closes the link and exits.

**Speed:** bleak's `max_write_without_response_size` for `ff02` came back as 20 on this link, so
chunks are 20 bytes (6116 writes, ~28 s per label). `client.mtu_size` is no use: on BlueZ it
returns 23 and prints a warning to stderr, which would corrupt the bridge's JSON channel.
Negotiating a bigger MTU would shorten this; not tried.

## Not done

- Android and iOS: the shared model and job builder are in `commonMain`, but only the desktop
  transports can send raw jobs, so those platforms don't list the printer.
- Label sizes other than 4x6 in, continuous or black-mark media, printer fonts and barcodes.
