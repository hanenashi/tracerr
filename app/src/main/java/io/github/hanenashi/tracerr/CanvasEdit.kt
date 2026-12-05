package io.github.hanenashi.tracerr

import android.graphics.Rect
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
        enum class Handle(val horizontal: Int, val vertical: Int) {
            NW(-1, -1), N(0, -1), NE(1, -1), E(1, 0),
            SE(1, 1), S(0, 1), SW(-1, 1), W(-1, 0), MOVE(0, 0);

            fun x(bounds: Rect) = when (horizontal) {
                -1 -> bounds.left.toFloat()
                1 -> bounds.right.toFloat()
                else -> bounds.exactCenterX()
            }

            fun y(bounds: Rect) = when (vertical) {
                -1 -> bounds.top.toFloat()
                1 -> bounds.bottom.toFloat()
                else -> bounds.exactCenterY()
            }
        }

        var bounds = Rect(original)
        var handle = Handle.MOVE
        private var beforeDrag = Rect(original)

        override fun beginDrag(x: Float, y: Float) {
            beforeDrag = Rect(bounds)
        }

        override fun move(dx: Float, dy: Float, x: Float, y: Float) {
            val deltaX = dx.roundToInt()
            val deltaY = dy.roundToInt()
            val source = beforeDrag
            bounds = Rect(source).apply {
                if (handle == Handle.MOVE) {
                    offset(
                        deltaX.coerceIn(-32768 - source.left, 32768 - source.right),
                        deltaY.coerceIn(-32768 - source.top, 32768 - source.bottom),
                    )
                } else {
                    when (handle.horizontal) {
                        -1 -> left = (source.left + deltaX).coerceIn(maxOf(-32768, source.right - 8192), source.right - 1)
                        1 -> right = (source.right + deltaX).coerceIn(source.left + 1, minOf(32768, source.left + 8192))
                    }
                    when (handle.vertical) {
                        -1 -> top = (source.top + deltaY).coerceIn(maxOf(-32768, source.bottom - 8192), source.bottom - 1)
                        1 -> bottom = (source.bottom + deltaY).coerceIn(source.top + 1, minOf(32768, source.top + 8192))
                    }
                }
            }
        }

        override fun restoreDrag() { bounds = beforeDrag }
    }
}
