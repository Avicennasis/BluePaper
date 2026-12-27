# Changelog

All notable changes to `BluePaper` will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- Initial project scaffolding.
- Printers already paired with the computer are listed when the scanner opens, tagged "Paired".
- D110_M printing over protocol v4 (NiimBlue's D110M_V4 sequence), chosen automatically when the printer reports v4.
- Imported images are shrunk to fit the label and centred.
- Printer error reports (lid open, out of labels, RFID tag full, …) are shown as readable messages.
- Pre-print check on protocol-v4 printers: lid open, no labels, or an unreadable roll RFID tag stops the
  job with a clear message instead of feeding a blank label.
- The editor selects the connected printer's model automatically.
- USB printing: printers on a USB serial port (D110_M: `3513:0001`) are listed as "<MODEL> (USB)" and
  use the same protocol code as Bluetooth (jSerialComm).
- `docs/hardware/niimbot-d110m.md`: D110_M protocol, connection and RFID findings.
- YXWL Y813BT 4x6 in shipping-label printer (desktop): designs print as one TSPL bitmap job over
  Bluetooth LE (credit-paced writes through the Bleak bridge) or straight to `/dev/usb/lpN`
  (needs the `lp` group). Found from the USB printer's IEEE-1284 id in sysfs; only its LE
  Bluetooth device is listed. Defaults to darkness 10; the print area is calibrated to sit 1.5 mm
  inside the label. `docs/hardware/yxwl-y813bt.md` has the findings.
- Selecting a printer model resets density to that model's default.

### Fixed
- A design file could ask for any number of labels. Opening one now applies the editor's limit of 100,
  and TSPL jobs refuse more.
- A Bluetooth TSPL job had no overall time limit, so a printer that kept answering slowly could hold it
  open for hours. It now gets 30 s plus 1 s per KB. Disconnect no longer waits for a running job.
- Build failed when the default `java` is a JRE: `:shared` and `:androidApp` now pin the JDK 17 toolchain.
- Connecting to a printer already connected to the PC failed with "device not found".
- Replies were mismatched once the printer sent 0xD3 check-line notices, breaking print-status polling.
- Scanning used one prefix per concurrent session, so only one model's printers were found.
- Load/Save crashed with "Cannot call invokeAndWait from the event dispatcher thread".
- D110_M configuration: 203 dpi with a 96-dot printhead (was 300 dpi); label canvases are capped at the
  printhead width, since wider rows printed blank.
