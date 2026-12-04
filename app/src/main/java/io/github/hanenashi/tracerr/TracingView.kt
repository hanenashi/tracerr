package io.github.hanenashi.tracerr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

internal class TracingView(context: Context) : View(context) {
    enum class Tool { PENCIL, ERASER, EYEDROPPER }
    enum class OffsetDirection { ABOVE, BELOW, LEFT, RIGHT }

    var document: DrawingDocument? = null
        private set
    var tool = Tool.PENCIL
        set(value) {
            field = value
            clearCursor()
        }
    var diameter = 1
        set(value) {
            field = value
            clearCursor()
        }
    var color = Color.BLACK
    var referenceVisible = true
        set(value) {
            field = value
            invalidate()
        }
    var referenceOpacity = 35
        set(value) {
            field = value
            invalidate()
        }
    var rotationLocked = false
    var offset = 0
        set(value) {
            field = value
            clearCursor()
        }
    var offsetDirection = OffsetDirection.ABOVE
        set(value) {
            field = value
            clearCursor()
        }

    var onChanged: () -> Unit = {}
    var onViewportChanged: () -> Unit = {}
    var onSampled: (Int) -> Unit = {}
    var onEmptySample: () -> Unit = {}

    private val viewport = Viewport()
    val angle get() = viewport.angle
    val scale get() = viewport.scale

    private val densityScale = resources.displayMetrics.density
    private val bitmapPaint = Paint().apply { isFilterBitmap = false }
    private val checkerPaint = Paint().apply { shader = checkerShader() }
    private val cursorPaint = Paint().apply { style = Paint.Style.STROKE }
    private val canvasBounds = RectF()
    private val clip = Path()
    private val footprint = Path()
    private val documentPoint = FloatArray(2)

    private var footprintDiameter = 0
    private var footprintCenter = .5f
    private var cursorX = 0
    private var cursorY = 0
    private var cursorVisible = false
    private var drawingTouch = MotionEvent.INVALID_POINTER_ID
    private var navigating = false
    private var firstNavId = MotionEvent.INVALID_POINTER_ID
    private var secondNavId = MotionEvent.INVALID_POINTER_ID
    private var previousPair: PointerPair? = null

    init {
        contentDescription = "Tracing canvas"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun open(doc: DrawingDocument) {
        cancelInteraction()
        document = doc
        canvasBounds.set(0f, 0f, doc.width.toFloat(), doc.height.toFloat())
        fitAndReset()
    }

    fun fitAndReset() {
        val doc = document ?: return
        if (width == 0 || height == 0) return
        viewport.fit(fitScale(doc), width, height, doc.width, doc.height)
        onViewportChanged()
        clearCursor()
    }

    fun rotateTo(angle: Float) {
        viewport.rotateTo(angle, width / 2f, height / 2f)
        onViewportChanged()
        clearCursor()
    }

    fun cancelInteraction() {
        document?.drawing?.finish(commit = false)
        endGesture()
    }

    fun undo() {
        cancelInteraction()
        document?.drawing?.undo()
        onChanged()
        invalidate()
    }

    fun redo() {
        cancelInteraction()
        document?.drawing?.redo()
        onChanged()
        invalidate()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        if (oldWidth == 0 || oldHeight == 0) fitAndReset()
        else {
            cancelInteraction()
            viewport.resize(oldWidth, oldHeight, width, height)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val doc = document ?: return
        clip.rewind()
        clip.addRect(canvasBounds, Path.Direction.CW)
        clip.transform(viewport.matrix)
        val saved = canvas.save()
        canvas.clipPath(clip)
        val showReference = referenceVisible && referenceOpacity > 0
        if (showReference) canvas.drawColor(Color.WHITE) else canvas.drawPaint(checkerPaint)
        canvas.concat(viewport.matrix)
        if (showReference) {
            bitmapPaint.alpha = (referenceOpacity * 255 + 50) / 100
            canvas.drawBitmap(doc.reference, 0f, 0f, bitmapPaint)
        }
        bitmapPaint.alpha = 255
        canvas.drawBitmap(doc.drawing.bitmap, 0f, 0f, bitmapPaint)
        if (cursorVisible) drawCursor(canvas)
        canvas.restoreToCount(saved)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val doc = document ?: return false
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelInteraction()
                drawingTouch = event.getPointerId(0)
                updateCursor(event.x, event.y, event.getToolType(0))
                if (tool != Tool.EYEDROPPER) {
                    doc.drawing.begin(cursorX, cursorY, diameter, if (tool == Tool.ERASER) 0 else color)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!navigating) {
                    doc.drawing.finish(commit = false)
                    drawingTouch = MotionEvent.INVALID_POINTER_ID
                    navigating = true
                    clearCursor()
                }
                if (previousPair == null) selectPair(event)
            }
            MotionEvent.ACTION_MOVE -> {
                if (navigating) moveViewport(doc, event)
                else extendStroke(doc, event)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (navigating) {
                    val lifted = event.getPointerId(event.actionIndex)
                    if (lifted == firstNavId || lifted == secondNavId) selectPair(event, event.actionIndex)
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!navigating && drawingTouch != MotionEvent.INVALID_POINTER_ID) {
                    extendStroke(doc, event)
                    if (tool == Tool.EYEDROPPER) {
                        doc.sample(cursorX, cursorY)?.let(onSampled) ?: onEmptySample()
                    } else {
                        doc.drawing.finish(commit = true)
                    }
                    onChanged()
                    performClick()
                }
                endGesture()
            }
            MotionEvent.ACTION_CANCEL -> cancelInteraction()
        }
        invalidate()
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (document != null && isEnabled &&
            (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER)
        ) {
            if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) clearCursor()
            else updateCursor(event.x, event.y, event.getToolType(0))
            invalidate()
            return true
        }
        return super.onHoverEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun extendStroke(doc: DrawingDocument, event: MotionEvent) {
        val index = event.findPointerIndex(drawingTouch)
        if (index < 0) return
        val type = event.getToolType(index)
        if (tool != Tool.EYEDROPPER) {
            for (sample in 0 until event.historySize) {
                updateCursor(event.getHistoricalX(index, sample), event.getHistoricalY(index, sample), type)
                doc.drawing.move(cursorX, cursorY)
            }
        }
        updateCursor(event.getX(index), event.getY(index), type)
        if (tool != Tool.EYEDROPPER) doc.drawing.move(cursorX, cursorY)
    }

    private fun updateCursor(x: Float, y: Float, pointerType: Int) {
        val doc = document ?: return
        var screenX = x
        var screenY = y
        if (pointerType == MotionEvent.TOOL_TYPE_FINGER) {
            val delta = offset * densityScale
            when (offsetDirection) {
                OffsetDirection.ABOVE -> screenY -= delta
                OffsetDirection.BELOW -> screenY += delta
                OffsetDirection.LEFT -> screenX -= delta
                OffsetDirection.RIGHT -> screenX += delta
            }
        }
        viewport.toDocument(screenX, screenY, documentPoint)
        // A brush can overlap the image from outside. Bound the off-canvas line work.
        cursorX = floor(documentPoint[0]).toInt().coerceIn(-diameter, doc.width - 1 + diameter)
        cursorY = floor(documentPoint[1]).toInt().coerceIn(-diameter, doc.height - 1 + diameter)
        cursorVisible = true
    }

    private fun moveViewport(doc: DrawingDocument, event: MotionEvent) {
        val first = event.findPointerIndex(firstNavId)
        val second = event.findPointerIndex(secondNavId)
        if (first < 0 || second < 0) return
        val pair = PointerPair.from(event, first, second)
        val previous = previousPair
        if (previous != null) {
            val stable = min(previous.distance, pair.distance) >= 8f * densityScale
            viewport.gesture(
                previous.x, previous.y, pair.x, pair.y,
                if (stable) pair.distance / previous.distance else 1f,
                if (stable && !rotationLocked) pair.angle - previous.angle else 0f,
                fitScale(doc),
            )
            onViewportChanged()
        }
        previousPair = pair
    }

    private fun selectPair(event: MotionEvent, skipIndex: Int = -1) {
        var first = -1
        var second = -1
        for (index in 0 until event.pointerCount) {
            if (index == skipIndex) continue
            if (first == -1) first = index
            else {
                second = index
                break
            }
        }
        firstNavId = if (second >= 0) event.getPointerId(first) else MotionEvent.INVALID_POINTER_ID
        secondNavId = if (second >= 0) event.getPointerId(second) else MotionEvent.INVALID_POINTER_ID
        previousPair = if (second >= 0) PointerPair.from(event, first, second) else null
    }

    private fun endGesture() {
        drawingTouch = MotionEvent.INVALID_POINTER_ID
        navigating = false
        firstNavId = MotionEvent.INVALID_POINTER_ID
        secondNavId = MotionEvent.INVALID_POINTER_ID
        previousPair = null
        clearCursor()
    }

    private fun clearCursor() {
        cursorVisible = false
        invalidate()
    }

    private fun fitScale(doc: DrawingDocument): Float {
        val inset = 20f * densityScale
        return min(
            (width - inset).coerceAtLeast(1f) / doc.width,
            (height - inset).coerceAtLeast(1f) / doc.height,
        )
    }

    private fun checkerShader(): BitmapShader {
        val side = (9f * densityScale).roundToInt().coerceAtLeast(1)
        val tile = Bitmap.createBitmap(side * 2, side * 2, Bitmap.Config.ARGB_8888).apply {
            density = Bitmap.DENSITY_NONE
        }
        val gray = Paint().apply { color = 0xffb9bfc4.toInt() }
        val canvas = Canvas(tile)
        canvas.drawColor(0xffe2e6e9.toInt())
        canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), gray)
        canvas.drawRect(side.toFloat(), side.toFloat(), side * 2f, side * 2f, gray)
        return BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun drawCursor(canvas: Canvas) {
        val size = if (tool == Tool.EYEDROPPER) 1 else diameter
        if (size != footprintDiameter) updateFootprint(size)
        val save = canvas.save()
        canvas.translate(cursorX.toFloat(), cursorY.toFloat())
        cursorPaint.color = Color.BLACK
        cursorPaint.strokeWidth = 3f * densityScale / scale
        canvas.drawPath(footprint, cursorPaint)
        cursorPaint.color = Color.WHITE
        cursorPaint.strokeWidth = densityScale / scale
        canvas.drawPath(footprint, cursorPaint)
        val center = footprintCenter
        val arm = size / 2f + 7f * densityScale / scale
        canvas.drawLine(center - arm, center, center + arm, center, cursorPaint)
        canvas.drawLine(center, center - arm, center, center + arm, cursorPaint)
        canvas.restoreToCount(save)
    }

    private fun updateFootprint(size: Int) {
        footprintDiameter = size
        footprint.rewind()
        val brush = BrushFootprint(size)
        val start = brush.top
        val left = brush.left
        val right = brush.right
        footprintCenter = brush.center
        footprint.moveTo(left.first().toFloat(), start.toFloat())
        for (row in left.indices) {
            val y = (start + row).toFloat()
            footprint.lineTo(left[row].toFloat(), y)
            footprint.lineTo(left[row].toFloat(), y + 1)
        }
        for (row in right.indices.reversed()) {
            val y = (start + row).toFloat()
            footprint.lineTo(right[row].toFloat(), y + 1)
            footprint.lineTo(right[row].toFloat(), y)
        }
        footprint.close()
    }

    private data class PointerPair(val x: Float, val y: Float, val distance: Float, val angle: Float) {
        companion object {
            fun from(event: MotionEvent, first: Int, second: Int): PointerPair {
                val x = event.getX(first)
                val y = event.getY(first)
                val dx = event.getX(second) - x
                val dy = event.getY(second) - y
                return PointerPair(x + dx / 2f, y + dy / 2f, hypot(dx, dy), Math.toDegrees(atan2(dy, dx).toDouble()).toFloat())
            }
        }
    }
}
