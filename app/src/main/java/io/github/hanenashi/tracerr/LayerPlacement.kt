package io.github.hanenashi.tracerr

import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.floor

/** Translation is in document pixels. Scaling and rotation pivot at the raster centre. */
internal data class LayerPlacement(
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    val angle: Float = 0f,
) {
    val pixelAligned get() = scale == 1f && angle == 0f && x % 1f == 0f && y % 1f == 0f

    fun writeMatrix(matrix: Matrix, width: Int, height: Int) {
        val cx = width / 2f
        val cy = height / 2f
        matrix.setScale(scale, scale, cx, cy)
        matrix.postRotate(angle, cx, cy)
        matrix.postTranslate(x, y)
    }

    fun extent(width: Int, height: Int): Rect {
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val matrix = Matrix()
        writeMatrix(matrix, width, height)
        matrix.mapRect(rect)
        return Rect(floor(rect.left).toInt(), floor(rect.top).toInt(), ceil(rect.right).toInt(), ceil(rect.bottom).toInt())
    }
}
