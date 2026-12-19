package io.github.hanenashi.tracerr

import android.graphics.Matrix
import kotlin.math.max

/** Document coordinates run from the top-left pixel edge to the bottom-right edge. */
internal class Viewport {
    val matrix = Matrix()
    private val inverse = Matrix()
    private val linear = Matrix()
    private val point = FloatArray(2)

    var scale = 1f
        private set
    var angle = 0f
        private set
    private var x = 0f
    private var y = 0f

    fun fit(
        fitScale: Float, viewWidth: Int, viewHeight: Int,
        docWidth: Int, docHeight: Int, originX: Int = 0, originY: Int = 0,
    ) {
        scale = fitScale
        angle = 0f
        x = (viewWidth - docWidth * scale) / 2f - originX * scale
        y = (viewHeight - docHeight * scale) / 2f - originY * scale
        update()
    }

    fun restore(scale: Float, angle: Float, docX: Float, docY: Float, screenX: Float, screenY: Float) {
        this.scale = scale
        this.angle = angle
        linear.setScale(scale, scale)
        linear.postRotate(angle)
        point[0] = docX
        point[1] = docY
        linear.mapPoints(point)
        x = screenX - point[0]
        y = screenY - point[1]
        update()
    }

    fun pan(dx: Float, dy: Float) {
        x += dx
        y += dy
        update()
    }

    fun resize(previousWidth: Int, previousHeight: Int, width: Int, height: Int) {
        x += (width - previousWidth) / 2f
        y += (height - previousHeight) / 2f
        update()
    }

    fun toDocument(screenX: Float, screenY: Float, output: FloatArray) {
        output[0] = screenX
        output[1] = screenY
        inverse.mapPoints(output)
    }

    fun rotateTo(degrees: Float, pivotX: Float, pivotY: Float) {
        transform(pivotX, pivotY, pivotX, pivotY, scale, degrees)
    }

    fun gesture(
        fromX: Float, fromY: Float, toX: Float, toY: Float,
        zoom: Float, rotation: Float, fitScale: Float,
    ) {
        val nextScale = (scale * zoom).coerceIn(fitScale / 4f, max(40f, fitScale * 8f))
        transform(fromX, fromY, toX, toY, nextScale, angle + rotation)
    }

    private fun transform(
        fromX: Float, fromY: Float, toX: Float, toY: Float,
        nextScale: Float, nextAngle: Float,
    ) {
        toDocument(fromX, fromY, point)
        scale = nextScale
        angle = ((nextAngle + 180f) % 360f + 360f) % 360f - 180f
        linear.setScale(scale, scale)
        linear.postRotate(angle)
        linear.mapPoints(point)
        x = toX - point[0]
        y = toY - point[1]
        update()
    }

    private fun update() {
        matrix.setScale(scale, scale)
        matrix.postRotate(angle)
        matrix.postTranslate(x, y)
        matrix.invert(inverse)
    }
}
