package com.avicennasis.bluepaper.protocol.tspl

import com.avicennasis.bluepaper.config.LabelSize
import com.avicennasis.bluepaper.config.MAX_LABEL_QUANTITY
import com.avicennasis.bluepaper.config.TsplSettings
import kotlin.math.roundToInt

/**
 * Builds a TSPL print job that sends the whole label as one `BITMAP`.
 *
 * The command set copies the vendor CUPS filter for the YXWL Y813BT
 * (`Yxwl4inchPrinters/Filter/rastertolabel`, whose strings are `SIZE %u mm,%u mm`, `GAP %d mm,%d mm`,
 * `REFERENCE %d,%d`, `DENSITY %d`, `SPEED %d`, `CLS`, `BITMAP 0,0,%u,%u,1,` and `PRINT 1,1`): integer mm,
 * bitmap mode 1 and no `DIRECTION`. That output printed correctly on this printer.
 *
 * Bit polarity: editor rows use 1 = black, and TSPL bitmaps print 0 bits (per the open-source TSPL
 * clients), so every byte is inverted. If a test print comes out as a negative, drop the inversion.
 */
object TsplJob {

    private const val MAX_DENSITY = 15

    /**
     * @param rows [com.avicennasis.bluepaper.image.MonochromeEncoder] rows: 1 bit per dot, 1 = black,
     *   MSB first, all the same length.
     */
    fun build(rows: List<ByteArray>, label: LabelSize, density: Int, quantity: Int, settings: TsplSettings): ByteArray {
        require(rows.isNotEmpty()) { "No rows to print" }
        val bytesPerRow = rows[0].size
        require(rows.all { it.size == bytesPerRow }) { "Rows must all be $bytesPerRow bytes" }
        require(quantity in 1..MAX_LABEL_QUANTITY) { "Quantity must be 1-$MAX_LABEL_QUANTITY, was $quantity" }

        val header = buildString {
            line("SIZE ${label.widthMm.roundToInt()} mm,${label.heightMm.roundToInt()} mm")
            line("GAP ${settings.gapMm} mm,0 mm")
            line("REFERENCE 0,0")
            line("DENSITY ${density.coerceIn(0, MAX_DENSITY)}")
            line("SPEED ${settings.speed}")
            line("CLS")
            append("BITMAP ${settings.xOffsetDots},${settings.yOffsetDots},$bytesPerRow,${rows.size},1,")
        }.encodeToByteArray()
        val trailer = "\r\nPRINT 1,$quantity\r\n".encodeToByteArray()

        val job = ByteArray(header.size + bytesPerRow * rows.size + trailer.size)
        header.copyInto(job)
        var offset = header.size
        for (row in rows) {
            for (b in row) job[offset++] = (b.toInt() xor 0xFF).toByte()
        }
        trailer.copyInto(job, offset)
        return job
    }

    private fun StringBuilder.line(command: String) {
        append(command).append("\r\n")
    }
}
