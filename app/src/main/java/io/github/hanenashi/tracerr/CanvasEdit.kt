package io.github.hanenashi.tracerr

import android.graphics.Rect
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal sealed class CanvasEdit {
    abstract fun move(dx: Float, dy: Float, x: Float, y: Float)
    abstract fun restoreDrag()
    abstract fun beginDrag(x: Float, y: Float)

    class Transform(val layer: DrawingLayer) : CanvasEdit() {
        val original = layer.placement
        var placement = original
        private var beforeDrag = original

        override fun beginDrag(x: Float, y: Float) { beforeDrag = placement }

        override fun move(dx: Float, dy: Float, x: Float, y: Float) {
            placement = beforeDrag.copy(
                x = (beforeDrag.x + dx).roundToInt().coerceIn(-16384, 16384).toFloat(),
                y = (beforeDrag.y + dy).roundToInt().coerceIn(-16384, 16384).toFloat(),
            )
        }

        override fun restoreDrag() { placement = beforeDrag }
    }

    class Crop(original: Rect) : CanvasEdit() {
        var bounds = Rect(original)
        private var beforeDrag = Rect(original)
        private var startX = 0
        private var startY = 0

        override fun beginDrag(x: Float, y: Float) {
            beforeDrag = Rect(bounds)
            startX = floor(x).toInt().coerceIn(-32768, 32767)
            startY = floor(y).toInt().coerceIn(-32768, 32767)
        }

        override fun move(dx: Float, dy: Float, x: Float, y: Float) {
            val endX = floor(x).toInt().coerceIn(-32768, 32767)
            val endY = floor(y).toInt().coerceIn(-32768, 32767)
            if (startX == endX && startY == endY) {
                bounds = Rect(beforeDrag)
                return
            }
            bounds = Rect(min(startX, endX), min(startY, endY), max(startX, endX) + 1, max(startY, endY) + 1)
        }

        override fun restoreDrag() { bounds = beforeDrag }
    }
}
