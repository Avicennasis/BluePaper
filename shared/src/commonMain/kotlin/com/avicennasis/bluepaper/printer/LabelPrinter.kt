package com.avicennasis.bluepaper.printer

import com.avicennasis.bluepaper.ble.BleTransport
import com.avicennasis.bluepaper.config.DeviceConfig
import com.avicennasis.bluepaper.config.LabelSize
import com.avicennasis.bluepaper.protocol.tspl.TsplJob

/** One print request: the rendered label plus the settings the editor chose. */
data class LabelJob(
    val config: DeviceConfig,
    val labelSize: LabelSize,
    /** Rendered rows (1 bit per dot, 1 = black, MSB first). */
    val rows: List<ByteArray>,
    val width: Int,
    val height: Int,
    val density: Int,
    val quantity: Int,
)

/** Prints a [LabelJob] in one printer language. */
interface LabelPrinter {
    suspend fun print(job: LabelJob, onProgress: (completed: Int, total: Int) -> Unit)
}

/** Niimbot printers: the packet sequence in [PrinterClient.printJob], unchanged. */
class NiimbotLabelPrinter(private val client: PrinterClient) : LabelPrinter {
    override suspend fun print(job: LabelJob, onProgress: (completed: Int, total: Int) -> Unit) {
        client.printJob(job.config, job.rows, job.width, job.height, job.density, job.quantity, onProgress)
    }
}

/**
 * TSPL printers: one job, sent as raw bytes. The printer reports nothing back, so progress
 * can only say the job was sent, not that labels came out.
 */
class TsplLabelPrinter(private val transport: BleTransport) : LabelPrinter {
    override suspend fun print(job: LabelJob, onProgress: (completed: Int, total: Int) -> Unit) {
        onProgress(0, job.quantity)
        transport.writeStream(TsplJob.build(job.rows, job.labelSize, job.density, job.quantity, job.config.tspl))
        onProgress(job.quantity, job.quantity)
    }
}
