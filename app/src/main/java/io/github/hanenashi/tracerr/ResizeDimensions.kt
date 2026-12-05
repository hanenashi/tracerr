package io.github.hanenashi.tracerr

import kotlin.math.roundToLong

internal enum class ResizeMode { FREE, WIDTH, HEIGHT }

internal data class ResizeDimensions(val width: Int, val height: Int) {
    companion object {
        fun fromInputs(
            originalWidth: Int, originalHeight: Int, mode: ResizeMode, width: Int?, height: Int?,
        ): ResizeDimensions? {
            val x = width?.takeIf { it in 1..8192 }
            val y = height?.takeIf { it in 1..8192 }
            return when (mode) {
                ResizeMode.FREE -> if (x != null && y != null) ResizeDimensions(x, y) else null
                ResizeMode.WIDTH -> x?.let {
                    ResizeDimensions(it, proportional(it, originalHeight, originalWidth))
                }
                ResizeMode.HEIGHT -> y?.let {
                    ResizeDimensions(proportional(it, originalWidth, originalHeight), it)
                }
            }
        }

        private fun proportional(value: Int, numerator: Int, denominator: Int) =
            (value.toDouble() * numerator / denominator).roundToLong().coerceAtLeast(1).toInt()
    }
}
