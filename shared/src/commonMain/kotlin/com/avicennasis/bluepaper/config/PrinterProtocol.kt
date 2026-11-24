package com.avicennasis.bluepaper.config

/** The language a printer speaks. Picks how a rendered label is turned into bytes. */
enum class PrinterProtocol {
    /** Niimbot request/reply packets (D- and B-series). */
    NIIMBOT,

    /** TSC's TSPL text commands with the label sent as one `BITMAP` (YXWL Y813BT). */
    TSPL,
}

/** Media settings a TSPL job sends ahead of the bitmap. */
data class TsplSettings(
    /** Gap between labels on the roll, in mm. */
    val gapMm: Int = 3,
    /** Print speed (TSPL `SPEED`), in inches per second. */
    val speed: Int = 4,
    /** Where the bitmap starts, in dots from the printer's origin: lines it up with the label. */
    val xOffsetDots: Int = 0,
    val yOffsetDots: Int = 0,
)
