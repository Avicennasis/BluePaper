package com.avicennasis.bluepaper.config

data class LabelSize(
    val widthMm: Double,
    val heightMm: Double,
    val dpi: Int,
    /** Cap for [heightPx] — the printhead width when the label is wider than the head. */
    val maxHeightPx: Int = Int.MAX_VALUE,
    /** Name shown instead of "<w>x<h>mm", e.g. "4x6 in". */
    val label: String? = null,
    /** Cap for [widthPx] — the part of the label a printer can reach. */
    val maxWidthPx: Int = Int.MAX_VALUE,
) {
    val widthPx: Int get() = minOf(((widthMm / 25.4) * dpi).toInt(), maxWidthPx)

    /** Printable size across the printhead (D-series print rotated, so height runs across the head). */
    val heightPx: Int get() = minOf(((heightMm / 25.4) * dpi).toInt(), maxHeightPx)

    val displayName: String
        get() {
            if (label != null) return label
            val w = if (widthMm == widthMm.toLong().toDouble()) widthMm.toLong().toString() else widthMm.toString()
            val h = if (heightMm == heightMm.toLong().toDouble()) heightMm.toLong().toString() else heightMm.toString()
            return "${w}x${h}mm"
        }
}
