package io.github.hanenashi.tracerr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

internal class TracingView(
    context: Context,
    initialPencilDiameter: Int = 1,
    initialEraserDiameter: Int = 1,
) : View(context) {
    enum class Tool { PENCIL, ERASER, EYEDROPPER, BUCKET }
    enum class OffsetDirection { ABOVE, BELOW, LEFT, RIGHT }

    companion object {
        const val MAX_DIAMETER = 200
        const val MAX_OFFSET_DP = 200
        private const val GRID_MIN_SCALE = 24f
    }

    var document: DrawingDocument? = null
        private set
    var inspectionLayer: DrawingLayer? = null
        private set
    var fullPhotoInspection = false
        private set
    var tool = Tool.PENCIL
        set(value) {
            if (field == Tool.BUCKET && value != field) onBucketPreviewCancelled()
            field = value
            clearCursor()
        }
    private var pencilDiameter = initialPencilDiameter.coerceIn(1, MAX_DIAMETER)
    private var eraserDiameter = initialEraserDiameter.coerceIn(1, MAX_DIAMETER)
    var diameter: Int
        get() = if (tool == Tool.ERASER) eraserDiameter else pencilDiameter
        set(value) {
            val pixels = value.coerceIn(1, MAX_DIAMETER)
            if (tool == Tool.ERASER) eraserDiameter = pixels else pencilDiameter = pixels
            clearCursor()
        }
    var color = Color.BLACK
    var rotationLocked = false
    var pixelGrid = false
        set(value) { field = value; invalidate() }
    var previewOffset = true
    var historyTaps = true
    var immersiveTap = true
    var onToggleImmersive: () -> Unit = {}
    var pickerSource = EyedropperLoupe.Source.PHOTO
        set(value) {
            field = value
            clearCursor()
        }
    var pickerOffset = 0
        set(value) {
            field = value.coerceIn(0, MAX_OFFSET_DP)
            clearCursor()
        }
    var pickerOffsetDirection = OffsetDirection.ABOVE
    var pickerSize = 1
    var offset = 0
        set(value) {
            field = value.coerceIn(0, MAX_OFFSET_DP)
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
    var onColourUsed: (Int) -> Unit = {}
    var onEmptySample: () -> Unit = {}
    var onBucketRequested: (Int, Int) -> Unit = { _, _ -> }
    var onBucketPreviewRequested: (Int, Int) -> Unit = { _, _ -> }
    var onBucketPreviewCancelled: () -> Unit = {}
    var editsBlocked = false
    var bucketPreview: DrawingDocument.BucketEdit? = null
        private set
    private var bucketPreviewLabel: String? = null
    private val previewLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previewLabelRect = RectF()

    fun showBucketPreview(prepared: DrawingDocument.BucketEdit?, label: String? = null) {
        bucketPreview = prepared
        prepared?.markDisplayed()
        bucketPreviewLabel = label
        invalidate()
    }

    private fun requestBucketPreview() {
        if (tool == Tool.BUCKET && drawingTouch != MotionEvent.INVALID_POINTER_ID) {
            if (document?.bounds?.contains(cursorX, cursorY) == true) onBucketPreviewRequested(cursorX, cursorY)
            else onBucketPreviewCancelled()
        }
    }
    var onCannotDraw: () -> Unit = {}
    var onEditChanged: () -> Unit = {}
    var onEditPreviewChanged: () -> Unit = {}
    private var cropPanning = false
    private var lastPanX = 0f
    private var lastPanY = 0f
    private val handlePoint = FloatArray(2)
    private val handlePaint = Paint().apply { color = 0xfff3b366.toInt() }
    private val cropHandles = CanvasEdit.Crop.Handle.entries.filter { it != CanvasEdit.Crop.Handle.MOVE }
    var edit: CanvasEdit? = null
        private set
    private var editDragging = false
    private var editStartX = 0f
    private var editStartY = 0f
    private val cropShade = Paint().apply { color = 0x99000000.toInt() }
    private val cropOutline = Paint().apply { color = 0xfff3b366.toInt(); style = Paint.Style.STROKE }

    private val viewport = Viewport()
    private val fitMargins = Rect()

    fun setFitMargins(left: Int, top: Int, right: Int, bottom: Int) {
        fitMargins.set(left, top, right, bottom)
    }
    val angle get() = viewport.angle
    val scale get() = viewport.scale

    private val densityScale = resources.displayMetrics.density
    private val loupe = EyedropperLoupe(densityScale)
    val previewedColour get() = loupe.colour
    private var fingerX = 0f
    private var fingerY = 0f
    private val cursorOnScreen = FloatArray(2)
    private val bitmapPaint = Paint().apply { isFilterBitmap = false }
    private val checkerPaint = Paint().apply { shader = checkerShader() }
    private val brushPreviewPaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }
    private val previewPixels = IntArray(MAX_DIAMETER * MAX_DIAMETER)
    private val previewBitmap = Bitmap.createBitmap(MAX_DIAMETER + 2, MAX_DIAMETER + 2, Bitmap.Config.ARGB_8888).apply {
        density = Bitmap.DENSITY_NONE
    }
    private var previewDiameter = 0
    private var previewColour = 0
    private val lastBrushPoint = Point()
    private var hasLastBrushPoint = false
    private var brushPreview: Point? = null
    private var cachedBrush = BrushFootprint(1)
    private var cachedDiameter = 1
    private val cursorPaint = Paint().apply { style = Paint.Style.STROKE }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val gridBounds = Rect()
    private val gridPath = Path()
    private val canvasBounds = RectF()
    private val clip = Path()
    private val transformOutline = android.graphics.Matrix()
    private val footprint = Path()
    private val documentPoint = FloatArray(2)

    private var footprintDiameter = 0
    private var footprintCenter = .5f
    private var cursorX = 0
    private var cursorY = 0
    private var cursorVisible = false
    private var drawingTouch = MotionEvent.INVALID_POINTER_ID
    private var strokeStarted = false
    private var waitingForDrag = false
    private var waitingForDirect = false
    private var startX = 0f
    private var startY = 0f
    private val dragThreshold = ViewConfiguration.get(context).scaledTouchSlop
    private val shortcut = FingerShortcut(dragThreshold)
    private var navigating = false
    private var firstNavId = MotionEvent.INVALID_POINTER_ID
    private var secondNavId = MotionEvent.INVALID_POINTER_ID
    private var previousPair: PointerPair? = null

    init {
        contentDescription = "Tracing canvas"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    internal fun documentToScreen(point: FloatArray) = viewport.matrix.mapPoints(point)

    fun beginSizePreview() {
        val doc = document ?: return
        cancelInteraction()
        brushPreview = if (hasLastBrushPoint && doc.bounds.contains(lastBrushPoint.x, lastBrushPoint.y)) {
            Point(lastBrushPoint)
        } else {
            viewport.toDocument(width / 2f, height / 2f, documentPoint)
            Point(floor(documentPoint[0]).toInt().coerceIn(doc.bounds.left, doc.bounds.right - 1),
                floor(documentPoint[1]).toInt().coerceIn(doc.bounds.top, doc.bounds.bottom - 1))
        }
        invalidate()
    }

    fun endSizePreview() {
        brushPreview = null
        invalidate()
    }

    fun workspace(): ProjectWorkspace {
        val doc = checkNotNull(document)
        viewport.toDocument(width / 2f, height / 2f, documentPoint)
        return ProjectWorkspace(
            (scale / fitScale(doc)).coerceIn(.01f, 10000f), angle,
            documentPoint[0] - doc.bounds.left, documentPoint[1] - doc.bounds.top, tool.name, color,
        )
    }

    fun restoreWorkspace(state: ProjectWorkspace) {
        val doc = document ?: return
        color = state.color or 0xff000000.toInt()
        tool = Tool.entries.firstOrNull { it.name == state.tool } ?: Tool.PENCIL
        if (width > 0 && height > 0 && state.zoom.isFinite() && state.zoom > 0 &&
            state.angle.isFinite() && state.centerX in -doc.width.toFloat()..2f * doc.width &&
            state.centerY in -doc.height.toFloat()..2f * doc.height
        ) {
            val restoredScale = (fitScale(doc) * state.zoom).coerceIn(fitScale(doc) / 4f, maxOf(40f, fitScale(doc) * 8f))
            viewport.restore(restoredScale, state.angle, state.centerX + doc.bounds.left,
                state.centerY + doc.bounds.top, width / 2f, height / 2f)
            onViewportChanged()
        }
        invalidate()
    }

    fun inspect(layer: DrawingLayer, fullOpacity: Boolean = false) {
        if (layer !in (document?.layers ?: return)) return
        cancelInteraction()
        inspectionLayer = layer
        fullPhotoInspection = fullOpacity
        invalidate()
    }

    fun endInspection() {
        inspectionLayer = null
        fullPhotoInspection = false
        invalidate()
    }

    fun open(doc: DrawingDocument) {
        cancelInteraction()
        endInspection()
        document = doc
        hasLastBrushPoint = false
        brushPreview = null
        edit = null
        canvasBounds.set(doc.bounds)
        fitAndReset()
    }

    fun fitAndReset() {
        val doc = document ?: return
        if (width == 0 || height == 0) return
        viewport.fit(fitScale(doc), width - fitMargins.left - fitMargins.right,
            height - fitMargins.top - fitMargins.bottom, doc.width, doc.height, doc.bounds.left, doc.bounds.top)
        viewport.pan(fitMargins.left.toFloat(), fitMargins.top.toFloat())
        onViewportChanged()
        clearCursor()
    }

    fun rotateTo(angle: Float) {
        viewport.rotateTo(angle, width / 2f, height / 2f)
        onViewportChanged()
        clearCursor()
    }

    fun beginTransform(layer: DrawingLayer) {
        if (layer.locked) return
        cancelInteraction()
        edit = CanvasEdit.Transform(layer)
        onEditChanged()
        invalidate()
    }

    fun beginCrop() {
        val doc = document ?: return
        cancelInteraction()
        edit = CanvasEdit.Crop(doc.bounds)
        onEditChanged()
        invalidate()
    }

    fun applyEdit(): Boolean {
        val doc = document ?: return false
        cancelInteraction()
        val accepted = when (val draft = edit) {
            is CanvasEdit.Transform -> doc.transform(draft.layer, draft.placement)
            is CanvasEdit.Crop -> doc.crop(draft.bounds)
            null -> false
        }
        if (accepted) {
            syncBounds()
            discardEdit()
        }
        return accepted
    }

    fun discardEdit() {
        cancelInteraction()
        edit = null
        onEditChanged()
        invalidate()
    }

    fun syncBounds() {
        val doc = document ?: return
        if (canvasBounds.left != doc.bounds.left.toFloat() || canvasBounds.top != doc.bounds.top.toFloat() ||
            canvasBounds.width() != doc.width.toFloat() || canvasBounds.height() != doc.height.toFloat()
        ) {
            canvasBounds.set(doc.bounds)
            invalidate()
        }
    }

    fun cancelInteraction() {
        onBucketPreviewCancelled()
        document?.finishStroke(commit = false)
        cancelEditDrag()
        endGesture()
    }

    private fun cancelEditDrag() {
        if (editDragging) {
            edit?.restoreDrag()
            onEditPreviewChanged()
        }
        editDragging = false
        cropPanning = false
    }

    fun undo() {
        if (editsBlocked) return
        cancelInteraction()
        document?.undo()
        syncBounds()
        onChanged()
        invalidate()
    }

    fun redo() {
        if (editsBlocked) return
        cancelInteraction()
        document?.redo()
        syncBounds()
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
        val inspected = inspectionLayer?.takeIf { it in doc.layers }
        val showPhoto = if (inspected != null) inspected === doc.importedPhoto else
            doc.importedPhoto?.let { it.visible && it.opacity > 0 } == true
        if (showPhoto) canvas.drawColor(Color.WHITE) else canvas.drawPaint(checkerPaint)
        canvas.concat(viewport.matrix)
        val transform = edit as? CanvasEdit.Transform
        if (inspected != null) {
            bitmapPaint.alpha = if (fullPhotoInspection) 255 else (inspected.opacity * 255 + 50) / 100
            doc.renderLayer(canvas, inspected.raster, inspected.placement, bitmapPaint)
            bitmapPaint.alpha = 255
        } else doc.render(canvas, bitmapPaint, previewLayer = transform?.layer, previewPlacement = transform?.placement,
            previewBucket = bucketPreview)
        if (pixelGrid && !navigating && inspected == null && edit == null && scale >= GRID_MIN_SCALE) {
            drawPixelGrid(canvas, doc)
        }
        val crop = edit as? CanvasEdit.Crop
        if (crop != null) {
            val shade = canvas.save()
            canvas.clipOutRect(crop.bounds)
            canvas.drawRect(canvasBounds, cropShade)
            canvas.restoreToCount(shade)
        }
        if (cursorVisible) drawCursor(canvas)
        brushPreview?.let { drawSizePreview(canvas, it) }
        canvas.restoreToCount(saved)
        if (crop != null) {
            val border = canvas.save()
            canvas.concat(viewport.matrix)
            cropOutline.strokeWidth = 2f * densityScale / scale
            canvas.drawRect(crop.bounds, cropOutline)
            canvas.restoreToCount(border)
            for (handle in cropHandles) {
                mapHandle(crop, handle)
                canvas.drawCircle(handlePoint[0], handlePoint[1], 5f * densityScale, handlePaint)
            }
        }
        if (transform != null) {
            val border = canvas.save()
            canvas.concat(viewport.matrix)
            val raster = transform.layer.raster
            transform.placement.writeMatrix(transformOutline, raster.width, raster.height)
            canvas.concat(transformOutline)
            cropOutline.strokeWidth = 2f * densityScale / (scale * transform.placement.scale)
            canvas.drawRect(0f, 0f, raster.width.toFloat(), raster.height.toFloat(), cropOutline)
            canvas.restoreToCount(border)
        }
        if (bucketPreviewLabel != null) {
            val label = checkNotNull(bucketPreviewLabel)
            previewLabelPaint.textSize = 13f * densityScale
            previewLabelPaint.textAlign = Paint.Align.CENTER
            val centerX = width / 2f
            val top = fitMargins.top + 6f * densityScale
            val half = previewLabelPaint.measureText(label) / 2 + 12f * densityScale
            previewLabelRect.set(centerX - half, top, centerX + half, top + 26f * densityScale)
            previewLabelPaint.color = 0xea212529.toInt()
            canvas.drawRoundRect(previewLabelRect, 13f * densityScale, 13f * densityScale, previewLabelPaint)
            previewLabelPaint.color = 0xfff3b366.toInt()
            canvas.drawText(label, centerX, top + 18f * densityScale, previewLabelPaint)
        }
        if (cursorVisible && tool == Tool.EYEDROPPER) {
            cursorOnScreen[0] = cursorX + .5f
            cursorOnScreen[1] = cursorY + .5f
            viewport.matrix.mapPoints(cursorOnScreen)
            loupe.drawIndicator(canvas, viewport.matrix, width, height, cursorOnScreen)
            loupe.draw(canvas, width, height, fingerX, fingerY, cursorOnScreen[0], cursorOnScreen[1])
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val doc = document ?: return false
        if (inspectionLayer != null) return true
        if (!isEnabled) return false
        if (brushPreview != null) return true
        if (event.actionMasked != MotionEvent.ACTION_DOWN) shortcut.observe(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelInteraction()
                drawingTouch = event.getPointerId(0)
                val draft = edit
                shortcut.begin(event, draft == null && tool != Tool.EYEDROPPER && (historyTaps || immersiveTap))
                if (draft != null) {
                    viewport.toDocument(event.x, event.y, documentPoint)
                    editStartX = documentPoint[0]
                    editStartY = documentPoint[1]
                    if (draft is CanvasEdit.Crop) {
                        val handle = cropHandleAt(draft, event.x, event.y)
                        if (handle == null) {
                            cropPanning = true
                            lastPanX = event.x
                            lastPanY = event.y
                        } else {
                            draft.handle = handle
                        }
                    }
                    if (!cropPanning) {
                        draft.beginDrag(editStartX, editStartY)
                        editDragging = true
                    }
                } else {
                    updateCursor(event.x, event.y, event.getToolType(0))
                    requestBucketPreview()
                }
                if (draft == null && (tool == Tool.PENCIL || tool == Tool.ERASER)) {
                    waitingForDrag = previewOffset && offset > 0 && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER
                    startX = event.x
                    startY = event.y
                    waitingForDirect = !waitingForDrag && shortcut.possible
                    if (!waitingForDrag && !waitingForDirect) startStroke(doc)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!navigating) {
                    onBucketPreviewCancelled()
                    if (strokeStarted) shortcut.block()
                    doc.finishStroke(commit = false)
                    cancelEditDrag()
                    strokeStarted = false
                    waitingForDrag = false
                    waitingForDirect = false
                    drawingTouch = MotionEvent.INVALID_POINTER_ID
                    navigating = true
                    clearCursor()
                }
                if (previousPair == null) selectPair(event)
            }
            MotionEvent.ACTION_MOVE -> {
                if (navigating) {
                    if (!shortcut.possible) moveViewport(doc, event)
                } else if (edit != null) moveEdit(event)
                else {
                    continueTouch(doc, event, releasing = false)
                    requestBucketPreview()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (navigating) {
                    val lifted = event.getPointerId(event.actionIndex)
                    if (lifted == firstNavId || lifted == secondNavId) selectPair(event, event.actionIndex)
                }
            }
            MotionEvent.ACTION_UP -> {
                val fingers = if (navigating) shortcut.releasedCount() else 0
                if (!navigating && edit != null) {
                    moveEdit(event)
                    editDragging = false
                    cropPanning = false
                } else if (!navigating && drawingTouch != MotionEvent.INVALID_POINTER_ID) {
                    continueTouch(doc, event, releasing = true)
                    if (tool == Tool.EYEDROPPER) {
                        loupe.colour?.let(onSampled) ?: onEmptySample()
                    } else if (tool == Tool.BUCKET) {
                        if (doc.bounds.contains(cursorX, cursorY)) onBucketRequested(cursorX, cursorY)
                        else onBucketPreviewCancelled()
                    } else {
                        val before = doc.revision
                        doc.finishStroke(commit = true)
                        if (tool == Tool.PENCIL && doc.revision != before) onColourUsed(color)
                    }
                    onChanged()
                    performClick()
                }
                endGesture()
                when (fingers) {
                    2 -> if (historyTaps) undo()
                    3 -> if (historyTaps) redo()
                    4 -> if (immersiveTap) onToggleImmersive()
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelInteraction()
        }
        invalidate()
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (document != null && isEnabled && inspectionLayer == null && edit == null &&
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

    private fun mapHandle(crop: CanvasEdit.Crop, handle: CanvasEdit.Crop.Handle) {
        handlePoint[0] = handle.x(crop.bounds)
        handlePoint[1] = handle.y(crop.bounds)
        viewport.matrix.mapPoints(handlePoint)
    }

    private fun cropHandleAt(crop: CanvasEdit.Crop, x: Float, y: Float): CanvasEdit.Crop.Handle? {
        var nearest: CanvasEdit.Crop.Handle? = null
        var distance = 24f * densityScale
        for (handle in cropHandles) {
            mapHandle(crop, handle)
            val candidate = hypot(x - handlePoint[0], y - handlePoint[1])
            if (candidate <= distance) {
                nearest = handle
                distance = candidate
            }
        }
        return nearest ?: CanvasEdit.Crop.Handle.MOVE.takeIf {
            crop.bounds.contains(floor(documentPoint[0]).toInt(), floor(documentPoint[1]).toInt())
        }
    }

    private fun moveEdit(event: MotionEvent) {
        val index = event.findPointerIndex(drawingTouch)
        if (index < 0) return
        val screenX = event.getX(index)
        val screenY = event.getY(index)
        if (cropPanning) {
            viewport.pan(screenX - lastPanX, screenY - lastPanY)
            lastPanX = screenX
            lastPanY = screenY
            return
        }
        if (!editDragging) return
        viewport.toDocument(screenX, screenY, documentPoint)
        val x = documentPoint[0]
        val y = documentPoint[1]
        edit?.move(x - editStartX, y - editStartY, x, y)
        onEditPreviewChanged()
    }

    private fun startStroke(doc: DrawingDocument) {
        waitingForDrag = false
        waitingForDirect = false
        if (editsBlocked) return
        strokeStarted = doc.beginStroke(cursorX, cursorY, diameter, if (tool == Tool.ERASER) 0 else color)
        if (!strokeStarted) onCannotDraw()
    }

    private fun continueTouch(doc: DrawingDocument, event: MotionEvent, releasing: Boolean) {
        val index = event.findPointerIndex(drawingTouch)
        if (index < 0) return
        val type = event.getToolType(index)
        if (waitingForDirect && (!shortcut.possible || releasing)) {
            updateCursor(startX, startY, type)
            startStroke(doc)
        }
        if (strokeStarted) {
            for (sample in 0 until event.historySize) {
                updateCursor(event.getHistoricalX(index, sample), event.getHistoricalY(index, sample), type)
                doc.moveStroke(cursorX, cursorY)
            }
        }
        val x = event.getX(index)
        val y = event.getY(index)
        updateCursor(x, y, type)
        if (strokeStarted) {
            doc.moveStroke(cursorX, cursorY)
        } else if (waitingForDrag) {
            val dragged = hypot(x - startX, y - startY) >= dragThreshold
            val quickTap = releasing && event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
            if (dragged || quickTap) startStroke(doc)
        }
    }

    private fun updateCursor(x: Float, y: Float, pointerType: Int) {
        val doc = document ?: return
        fingerX = x
        fingerY = y
        var screenX = x
        var screenY = y
        if (pointerType == MotionEvent.TOOL_TYPE_FINGER) {
            val delta = (if (tool == Tool.EYEDROPPER) pickerOffset else offset) * densityScale
            when (if (tool == Tool.EYEDROPPER) pickerOffsetDirection else offsetDirection) {
                OffsetDirection.ABOVE -> screenY -= delta
                OffsetDirection.BELOW -> screenY += delta
                OffsetDirection.LEFT -> screenX -= delta
                OffsetDirection.RIGHT -> screenX += delta
            }
        }
        viewport.toDocument(screenX, screenY, documentPoint)
        // A brush can overlap the image from outside. Bound the off-canvas line work.
        cursorX = floor(documentPoint[0]).toInt().coerceIn(doc.bounds.left - diameter, doc.bounds.right - 1 + diameter)
        cursorY = floor(documentPoint[1]).toInt().coerceIn(doc.bounds.top - diameter, doc.bounds.bottom - 1 + diameter)
        cursorVisible = true
        if (doc.bounds.contains(cursorX, cursorY)) {
            lastBrushPoint.set(cursorX, cursorY)
            hasLastBrushPoint = true
        }
        if (tool == Tool.EYEDROPPER) loupe.update(doc, pickerSource, documentPoint[0], documentPoint[1], pickerSize)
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
        strokeStarted = false
        waitingForDrag = false
        waitingForDirect = false
        shortcut.clear()
        drawingTouch = MotionEvent.INVALID_POINTER_ID
        navigating = false
        firstNavId = MotionEvent.INVALID_POINTER_ID
        secondNavId = MotionEvent.INVALID_POINTER_ID
        previousPair = null
        clearCursor()
    }

    private fun clearCursor() {
        cursorVisible = false
        loupe.clear()
        invalidate()
    }

    private fun fitScale(doc: DrawingDocument): Float {
        val inset = 20f * densityScale
        return min(
            (width - fitMargins.left - fitMargins.right - inset).coerceAtLeast(1f) / doc.width,
            (height - fitMargins.top - fitMargins.bottom - inset).coerceAtLeast(1f) / doc.height,
        )
    }

    /** Only document-pixel edges overlapping the viewport, with screen-sized strokes. */
    private fun drawPixelGrid(canvas: Canvas, doc: DrawingDocument) {
        if (!canvas.getClipBounds(gridBounds) || !gridBounds.intersect(doc.bounds)) return
        gridPath.rewind()
        for (x in gridBounds.left..gridBounds.right) {
            gridPath.moveTo(x.toFloat(), gridBounds.top.toFloat())
            gridPath.lineTo(x.toFloat(), gridBounds.bottom.toFloat())
        }
        for (y in gridBounds.top..gridBounds.bottom) {
            gridPath.moveTo(gridBounds.left.toFloat(), y.toFloat())
            gridPath.lineTo(gridBounds.right.toFloat(), y.toFloat())
        }
        gridPaint.color = 0x50000000
        gridPaint.strokeWidth = 1.5f / scale
        canvas.drawPath(gridPath, gridPaint)
        gridPaint.color = 0x55ffffff
        gridPaint.strokeWidth = .6f / scale
        canvas.drawPath(gridPath, gridPaint)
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
        if (tool == Tool.EYEDROPPER) {
            loupe.drawFootprint(canvas, densityScale / scale)
            return
        }
        val size = if (tool == Tool.BUCKET) 1 else diameter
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

    private fun brushGeometry(size: Int): BrushFootprint {
        if (cachedDiameter != size) {
            cachedBrush = BrushFootprint(size)
            cachedDiameter = size
        }
        return cachedBrush
    }

    private fun drawSizePreview(canvas: Canvas, point: Point) {
        val size = diameter
        val brush = brushGeometry(size)
        val ink = if (tool == Tool.ERASER) 0xff42dce8.toInt() else color
        if (previewDiameter != size || previewColour != ink) {
            previewDiameter = size
            previewColour = ink
            previewPixels.fill(Color.TRANSPARENT, 0, size * size)
            for (row in brush.left.indices) {
                previewPixels.fill(ink, row * size + brush.left[row] - brush.top,
                    row * size + brush.right[row] - brush.top)
            }
            // One transparent pixel around the stamp gives the same sampling at its edge as a layer.
            previewBitmap.eraseColor(Color.TRANSPARENT)
            previewBitmap.setPixels(previewPixels, 0, size, 1, 1, size, size)
        }
        canvas.drawBitmap(previewBitmap, (point.x + brush.top - 1).toFloat(),
            (point.y + brush.top - 1).toFloat(), brushPreviewPaint)
    }

    private fun updateFootprint(size: Int) {
        footprintDiameter = size
        footprint.rewind()
        val brush = brushGeometry(size)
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
