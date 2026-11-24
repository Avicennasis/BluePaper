package com.avicennasis.bluepaper.ble

/** How BluePaper reaches a printer. */
enum class DeviceTransport {
    BLUETOOTH,

    /** A Niimbot printer on a USB serial port (e.g. /dev/ttyACM0). */
    USB,

    /** A label printer on the kernel's USB printer driver (/dev/usb/lpN), written to directly. */
    USB_PRINTER,
}

data class ScannedDevice(
    val name: String,
    /** Bluetooth address, or the device path for [DeviceTransport.USB] (/dev/ttyACM0) and [DeviceTransport.USB_PRINTER] (/dev/usb/lp2). */
    val address: String,
    val rssi: Int,
    val serviceUuids: List<String>,
    /** True when the OS already has this device paired/bonded. */
    val paired: Boolean = false,
    val transport: DeviceTransport = DeviceTransport.BLUETOOTH,
)
