package com.avicennasis.bluepaper.ble

import com.avicennasis.bluepaper.config.PrinterProtocol
import kotlinx.coroutines.flow.Flow

interface BleScanner {
    /** Printer languages this platform can print in; the printer list hides the rest. */
    val supportedProtocols: Set<PrinterProtocol> get() = setOf(PrinterProtocol.NIIMBOT)

    /** Discovers nearby devices whose name starts with [namePrefix] ("" = every named device). */
    fun scan(namePrefix: String): Flow<ScannedDevice>

    /** Devices the OS already has paired. Platforms that can't enumerate them return none. */
    suspend fun pairedDevices(): List<ScannedDevice> = emptyList()
}
