package io.github.hanenashi.tracerr

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.Paint
import android.net.Uri
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.floor

internal data class ImportDefaults(
    val lockPhoto: Boolean = true,
    val showPhoto: Boolean = true,
    val photoOpacity: Int = 20,
    val addDrawingLayer: Boolean = true,
)

internal class DrawingLayer(
    var name: String,
    var raster: RasterLayer,
    var straightSource: Bitmap? = null,
    var visible: Boolean = true,
    var opacity: Int = 100,
    var locked: Boolean = false,
    var exportIncluded: Boolean = true,
    var placement: LayerPlacement = LayerPlacement(),
) {
    val bytes: Long
        get() = (raster.content?.allocationByteCount ?: 0).toLong() +
            (straightSource?.allocationByteCount ?: 0)

    fun pixel(x: Int, y: Int): Int {
        val point = floatArrayOf(x + .5f, y + .5f)
        toLocal(point)
        return localPixel(kotlin.math.floor(point[0]).toInt(), kotlin.math.floor(point[1]).toInt())
    }

    fun toLocal(point: FloatArray) {
        val transform = Matrix()
        placement.writeMatrix(transform, raster.width, raster.height)
        val inverse = Matrix()
        if (transform.invert(inverse)) inverse.mapPoints(point)
    }

    fun localPixel(x: Int, y: Int): Int {
        if (x !in 0 until raster.width || y !in 0 until raster.height) return 0
        val pixel = raster.content?.getPixel(x, y) ?: return 0
        val alpha = pixel ushr 24
        // Paint changes alpha only to 0 or 255. Partly transparent source pixels are untouched.
        return if (alpha in 1..254) straightSource?.getPixel(x, y) ?: pixel else pixel
    }
}

internal class DrawingDocument private constructor(
    width: Int,
    height: Int,
    photo: DrawingLayer,
    defaults: ImportDefaults,
) {
    var bounds = Rect(0, 0, width, height)
        private set
    val width get() = bounds.width()
    val height get() = bounds.height()

    private data class PixelState(val raster: RasterLayer, val source: Bitmap?, val placement: LayerPlacement)
    private data class ActiveStroke(val layer: DrawingLayer, val before: PixelState?)
    private val history = EditHistory()
    private val stack = mutableListOf(photo)
    val layers: List<DrawingLayer> get() = stack
    val importedPhoto get() = stack.firstOrNull { it === importedIdentity.get() }
    private var importedIdentity = java.lang.ref.WeakReference(photo)
    private var layerNumber = 0
    var selected: DrawingLayer? = photo
        private set
    private var stroke: ActiveStroke? = null

    val revision get() = history.revision
    val canUndo get() = history.canUndo
    val canRedo get() = history.canRedo

    init {
        if (defaults.addDrawingLayer) selected = emptyLayer().also(stack::add)
    }

    fun select(layer: DrawingLayer) {
        if (layer in stack) selected = layer
    }

    fun add(): DrawingLayer {
        val layer = emptyLayer()
        val previous = selected
        val index = stack.indexOf(previous) + 1
        val place = { stack.add(index, layer); selected = layer }
        place()
        history.record(EditHistory.Edit(
            undo = { stack.remove(layer); selected = previous },
            redo = place,
        ))
        return layer
    }

    fun duplicate(layer: DrawingLayer): Boolean {
        val index = stack.indexOf(layer)
        if (index < 0 || stroke != null || !hasMemoryFor(layer.bytes + 4L * width * height)) return false
        val copy = try {
            layer.raster.content?.let {
                val bitmap = it.copy(Bitmap.Config.ARGB_8888, true) ?: return false
                bitmap.apply { density = Bitmap.DENSITY_NONE }
            }
        } catch (_: OutOfMemoryError) {
            return false
        }
        val duplicate = DrawingLayer(
            layer.name.take(75) + " copy",
            RasterLayer(layer.raster.width, layer.raster.height, copy),
            // The original straight-alpha source is immutable; each editable raster is independent.
            straightSource = layer.straightSource,
            visible = layer.visible, opacity = layer.opacity, locked = layer.locked,
            exportIncluded = layer.exportIncluded, placement = layer.placement,
        )
        val previous = selected
        val addCopy = { stack.add(index + 1, duplicate); selected = duplicate }
        addCopy()
        history.record(EditHistory.Edit(
            duplicate.bytes,
            undo = { stack.remove(duplicate); selected = previous },
            redo = addCopy,
        ))
        return true
    }

    fun delete(layer: DrawingLayer): Boolean {
        val index = stack.indexOf(layer)
        if (index < 0 || layer.locked) return false
        val previous = selected
        val remove = {
            stack.removeAt(index)
            if (selected === layer) selected = stack.getOrNull(index) ?: stack.lastOrNull()
        }
        remove()
        history.record(EditHistory.Edit(
            layer.bytes,
            undo = { stack.add(index, layer); selected = previous },
            redo = remove,
        ))
        return true
    }

    fun clear(layer: DrawingLayer): Boolean {
        if (layer !in stack || layer.locked || layer.raster.content == null) return false
        val previous = layer.raster
        val source = layer.straightSource
        val bytes = layer.bytes
        val empty = RasterLayer(previous.width, previous.height)
        val erase = { layer.raster = empty; layer.straightSource = null }
        erase()
        history.record(EditHistory.Edit(
            bytes,
            undo = { layer.raster = previous; layer.straightSource = source },
            redo = erase,
        ))
        return true
    }

    fun fillProblem(layer: DrawingLayer): String? {
        if (layer !in stack || layer !== selected) return "Select an empty layer first."
        if (layer.locked) return "Unlock the selected layer to fill it."
        if (stroke != null) return "Finish the current stroke first."
        if (!layer.raster.isEmpty()) return "Fill is available only on empty layers."
        if (!canAllocate(width, height)) return "There isn’t enough memory to fill this canvas."
        return null
    }

    fun fill(layer: DrawingLayer, color: Int): Boolean {
        if (fillProblem(layer) != null) return false
        val before = layer.pixelState()
        val raster = RasterLayer(width, height)
        try {
            raster.bitmap.eraseColor(color or android.graphics.Color.BLACK)
        } catch (_: OutOfMemoryError) {
            raster.content?.recycle()
            return false
        }
        val after = PixelState(raster, null, LayerPlacement(bounds.left.toFloat(), bounds.top.toFloat()))
        layer.restore(after)
        history.record(EditHistory.Edit(
            maxOf(before.bytes(), after.bytes()),
            undo = { layer.restore(before) },
            redo = { layer.restore(after) },
        ))
        return true
    }

    /** Prepared on the I/O thread; installed only on the UI thread. */
    class BucketEdit internal constructor(
        val layer: DrawingLayer, val raster: RasterLayer, val placement: LayerPlacement,
        private val applyEdit: () -> Boolean, private val image: Bitmap,
    ) {
        private var finished = false
        private var displayed = false

        fun markDisplayed() { displayed = true }

        fun commit(): Boolean {
            check(!finished)
            finished = true
            val applied = applyEdit()
            if (!applied && !displayed) image.recycle()
            return applied
        }

        fun discard() {
            if (!finished) {
                finished = true
                if (!displayed) image.recycle()
            }
        }
    }

    fun bucketProblem(layer: DrawingLayer?): String? = when {
        layer == null || layer !in stack || layer !== selected -> "Select a drawing layer first."
        layer.locked -> "Unlock the selected layer to fill it."
        !layer.visible -> "Show the selected layer to fill it."
        stroke != null -> "Finish the current stroke first."
        else -> null
    }

    fun prepareBucket(
        layer: DrawingLayer, x: Int, y: Int, color: Int, source: BucketFill.Source,
        gap: Int, cancelled: () -> Boolean = { false },
    ): BucketEdit? {
        bucketProblem(layer)?.let { throw IOException(it) }
        val currentBounds = Rect(bounds)
        if (!currentBounds.contains(x, y)) return null
        val checkpoint = revision
        val before = layer.pixelState()
        val extent = Rect(currentBounds)
        if (before.raster.content != null) {
            extent.union(before.placement.extent(before.raster.width, before.raster.height))
        }
        val area = width.toLong() * height
        // The reference bitmap is recycled before the target is allocated. Reserve
        // the masks, larger working bitmap, output buffer, and worst-case queue growth.
        val working = area * 6 + 4L * extent.width() * extent.height()
        val available = Runtime.getRuntime().maxMemory() * 4 / 5 - stack.sumOf { it.bytes } - history.bytes
        val queueLimit = minOf(area, (available - working) / 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (extent.width() !in 1..8192 || extent.height() !in 1..8192 || queueLimit < 1) {
            throw IOException("This fill would exceed the image or memory limit.")
        }
        BucketFill.checkCancelled(cancelled)
        val reference = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            density = Bitmap.DENSITY_NONE
        }
        val mask = try {
            val target = Canvas(reference)
            target.translate(-currentBounds.left.toFloat(), -currentBounds.top.toFloat())
            val paint = Paint().apply { isFilterBitmap = false }
            if (source == BucketFill.Source.LAYER) {
                renderLayer(target, before.raster, before.placement, paint)
            } else {
                for (item in stack) {
                    BucketFill.checkCancelled(cancelled)
                    if (!item.visible || item === importedPhoto || item.opacity == 0) continue
                    paint.alpha = opacityByte(item)
                    renderLayer(target, item.raster, item.placement, paint)
                }
            }
            BucketFill.region(reference, x - currentBounds.left, y - currentBounds.top, gap, queueLimit, cancelled)
        } finally {
            reference.recycle()
        }
        BucketFill.checkCancelled(cancelled)
        if (mask[(y - currentBounds.top) * width + x - currentBounds.left] != BucketFill.FILLED) {
            throw IOException("The gap setting closes this area. Try a smaller gap.")
        }

        val original = before.raster.content
        val copyAligned = original != null && before.placement.pixelAligned &&
            before.placement.extent(before.raster.width, before.raster.height) == extent
        val image = if (copyAligned) checkNotNull(original!!.copy(Bitmap.Config.ARGB_8888, true))
            else Bitmap.createBitmap(extent.width(), extent.height(), Bitmap.Config.ARGB_8888)
        image.density = Bitmap.DENSITY_NONE
        var keep = false
        try {
            if (!copyAligned) {
                val target = Canvas(image)
                target.translate(-extent.left.toFloat(), -extent.top.toFloat())
                renderLayer(target, before.raster, before.placement, Paint().apply { isFilterBitmap = false })
            }
            val paintColor = color or android.graphics.Color.BLACK
            val row = IntArray(width)
            val paintRow = IntArray(width) { paintColor }
            val offsetX = currentBounds.left - extent.left
            val offsetY = currentBounds.top - extent.top
            var changed = false
            for (line in 0 until height) {
                BucketFill.checkCancelled(cancelled)
                image.getPixels(row, 0, width, offsetX, offsetY + line, width, 1)
                val maskOffset = line * width
                var column = 0
                while (column < width) {
                    if (mask[maskOffset + column] != BucketFill.FILLED || row[column] == paintColor) {
                        column++
                        continue
                    }
                    val start = column++
                    while (column < width && mask[maskOffset + column] == BucketFill.FILLED && row[column] != paintColor) column++
                    image.setPixels(paintRow, 0, width, offsetX + start, offsetY + line, column - start, 1)
                    changed = true
                }
            }
            BucketFill.checkCancelled(cancelled)
            if (!changed) return null
            val after = PixelState(RasterLayer(extent.width(), extent.height(), image),
                if (copyAligned) before.source else null, LayerPlacement(extent.left.toFloat(), extent.top.toFloat()))
            val edit = BucketEdit(layer, after.raster, after.placement, {
                if (revision != checkpoint || bounds != currentBounds || bucketProblem(layer) != null ||
                    layer.raster !== before.raster) false
                else {
                    layer.restore(after)
                    history.record(EditHistory.Edit(
                        maxOf(before.bytes(), after.bytes()),
                        undo = { layer.restore(before) },
                        redo = { layer.restore(after) },
                    ))
                    true
                }
            }, image)
            keep = true
            return edit
        } finally {
            if (!keep) image.recycle()
        }
    }

    fun mergeDownProblem(top: DrawingLayer): String? {
        val index = stack.indexOf(top)
        if (index <= 0) return "There is no layer underneath."
        val bottom = stack[index - 1]
        if (top.locked || bottom.locked) return "Unlock both layers to merge."
        if (!top.visible || !bottom.visible) return "Show both layers to merge."
        if (top.exportIncluded != bottom.exportIncluded) return "Both layers must have the same Include in PNG setting."
        val extent = mergedExtent(bottom, top)
        if (!extent.isEmpty && !canAllocate(extent.width(), extent.height())) {
            return "Merging with retained pixels would exceed the image or memory limit."
        }
        return null
    }

    fun mergeDown(top: DrawingLayer): Boolean {
        if (stroke != null || mergeDownProblem(top) != null) return false
        val index = stack.indexOf(top) - 1
        val bottom = stack[index]
        val content = mergedExtent(bottom, top)
        val extent = if (content.isEmpty) bounds else content
        val raster = RasterLayer(extent.width(), extent.height())
        if (!content.isEmpty) {
            try {
                val target = Canvas(raster.bitmap)
                target.translate(-extent.left.toFloat(), -extent.top.toFloat())
                val paint = Paint().apply { isFilterBitmap = false }
                for (layer in listOf(bottom, top)) {
                    paint.alpha = opacityByte(layer)
                    renderLayer(target, layer.raster, layer.placement, paint)
                }
            } catch (_: OutOfMemoryError) {
                raster.content?.recycle()
                return false
            }
        }
        val merged = DrawingLayer(
            bottom.name, raster, exportIncluded = top.exportIncluded,
            placement = LayerPlacement(extent.left.toFloat(), extent.top.toFloat()),
        )
        val previousPhoto = importedIdentity
        val mergedPhoto = if (importedPhoto === bottom || importedPhoto === top) {
            java.lang.ref.WeakReference(merged)
        } else previousPhoto
        val previousSelection = selected
        val apply = {
            stack.removeAt(index + 1)
            stack[index] = merged
            selected = merged
            importedIdentity = mergedPhoto
        }
        apply()
        history.record(EditHistory.Edit(
            maxOf(top.bytes + bottom.bytes, merged.bytes),
            undo = {
                stack[index] = bottom
                stack.add(index + 1, top)
                selected = previousSelection
                importedIdentity = previousPhoto
            },
            redo = apply,
        ))
        return true
    }

    private fun mergedExtent(bottom: DrawingLayer, top: DrawingLayer) = Rect().apply {
        for (layer in listOf(bottom, top)) {
            if (layer.raster.content != null) union(layer.placement.extent(layer.raster.width, layer.raster.height))
        }
    }

    fun reorder(layer: DrawingLayer, delta: Int) {
        val from = stack.indexOf(layer)
        val to = from + delta
        if (from < 0 || to !in stack.indices || from == to) return
        val other = stack[to]
        val swap = {
            val a = stack.indexOf(layer)
            val b = stack.indexOf(other)
            stack[a] = other
            stack[b] = layer
        }
        swap()
        history.record(EditHistory.Edit(undo = swap, redo = swap))
    }

    fun rename(layer: DrawingLayer, name: String) =
        change(layer, layer.name, name.trim().take(80).ifBlank { layer.name }) { layer.name = it }

    fun setVisible(layer: DrawingLayer, value: Boolean) =
        change(layer, layer.visible, value) { layer.visible = it }

    fun setOpacity(layer: DrawingLayer, value: Int) =
        change(layer, layer.opacity, value.coerceIn(0, 100)) { layer.opacity = it }

    fun setLocked(layer: DrawingLayer, value: Boolean) =
        change(layer, layer.locked, value) { layer.locked = it }

    fun setExportIncluded(layer: DrawingLayer, value: Boolean) =
        change(layer, layer.exportIncluded, value) { layer.exportIncluded = it }

    private fun <T> change(layer: DrawingLayer, previous: T, next: T, apply: (T) -> Unit) {
        if (layer !in stack || previous == next) return
        apply(next)
        history.record(EditHistory.Edit(undo = { apply(previous) }, redo = { apply(next) }))
    }

    fun transform(layer: DrawingLayer, placement: LayerPlacement): Boolean {
        if (layer !in stack || layer.locked || !validPlacement(placement)) return false
        change(layer, layer.placement, placement) { layer.placement = it }
        return true
    }

    fun crop(next: Rect): Boolean {
        if (next.width() !in 1..8192 || next.height() !in 1..8192 ||
            next.width().toLong() * next.height() > minOf(16_000_000L, Runtime.getRuntime().maxMemory() / 16) ||
            listOf(next.left, next.top, next.right, next.bottom).any { it !in -32768..32768 }
        ) return false
        if (next == bounds) return true
        val previous = bounds
        val applied = Rect(next)
        bounds = applied
        history.record(EditHistory.Edit(undo = { bounds = previous }, redo = { bounds = applied }))
        return true
    }

    private data class ResizePlan(val next: Rect, val extents: List<Rect?>, val bytes: Long)

    fun resizeProblem(dimensions: ResizeDimensions): String? {
        if (dimensions.width !in 1..8192 || dimensions.height !in 1..8192 ||
            dimensions.width.toLong() * dimensions.height > minOf(16_000_000L, Runtime.getRuntime().maxMemory() / 16)
        ) return "Enter valid dimensions within the canvas size limit."
        if (dimensions.width == width && dimensions.height == height) return null
        return if (planResize(dimensions) == null) {
            "Resizing with retained layer pixels would exceed the image or memory limit."
        } else null
    }

    private fun planResize(dimensions: ResizeDimensions): ResizePlan? {
        val next = Rect(bounds.left, bounds.top, bounds.left + dimensions.width, bounds.top + dimensions.height)
        if (next.right > 32768 || next.bottom > 32768) return null
        val sx = dimensions.width.toDouble() / width
        val sy = dimensions.height.toDouble() / height
        var bytes = 0L
        val extents = stack.map { layer ->
            if (layer.raster.content == null) return@map null
            val source = layer.placement.extent(layer.raster.width, layer.raster.height)
            val mapped = Rect(
                floor(bounds.left + (source.left - bounds.left) * sx).toInt(),
                floor(bounds.top + (source.top - bounds.top) * sy).toInt(),
                ceil(bounds.left + (source.right - bounds.left) * sx).toInt(),
                ceil(bounds.top + (source.bottom - bounds.top) * sy).toInt(),
            )
            if (mapped.width() !in 1..8192 || mapped.height() !in 1..8192 ||
                mapped.left < -32768 || mapped.top < -32768 || mapped.right > 32768 || mapped.bottom > 32768
            ) return null
            bytes += 4L * mapped.width() * mapped.height()
            mapped
        }
        val outputBytes = 4L * next.width() * next.height()
        if (!hasMemoryFor(bytes + outputBytes)) return null
        return ResizePlan(next, extents, bytes)
    }

    fun resize(dimensions: ResizeDimensions): Boolean {
        if (stroke != null || resizeProblem(dimensions) != null) return false
        if (dimensions.width == width && dimensions.height == height) return true
        val plan = planResize(dimensions) ?: return false
        val previousBounds = bounds
        val layers = stack.toList()
        val previous = layers.map { it.pixelState() }
        val transform = Matrix().apply {
            setScale(dimensions.width.toFloat() / width, dimensions.height.toFloat() / height,
                bounds.left.toFloat(), bounds.top.toFloat())
        }
        val paint = Paint().apply { isFilterBitmap = false }
        val resized = ArrayList<PixelState>(layers.size)
        val allocations = ArrayList<Bitmap>(layers.size)
        try {
            for ((index, layer) in layers.withIndex()) {
                val extent = plan.extents[index] ?: plan.next
                val raster = RasterLayer(extent.width(), extent.height())
                if (plan.extents[index] != null) {
                    val image = raster.bitmap
                    allocations.add(image)
                    val canvas = Canvas(image)
                    canvas.translate(-extent.left.toFloat(), -extent.top.toFloat())
                    canvas.concat(transform)
                    renderLayer(canvas, layer.raster, layer.placement, paint)
                }
                resized.add(PixelState(raster, null, LayerPlacement(extent.left.toFloat(), extent.top.toFloat())))
            }
        } catch (_: OutOfMemoryError) {
            allocations.forEach(Bitmap::recycle)
            return false
        }
        fun restoreAll(rect: Rect, pixels: List<PixelState>) {
            bounds = rect
            for (index in layers.indices) layers[index].restore(pixels[index])
        }
        restoreAll(plan.next, resized)
        history.record(EditHistory.Edit(
            maxOf(previous.sumOf { it.bytes() }, plan.bytes),
            undo = { restoreAll(previousBounds, previous) },
            redo = { restoreAll(plan.next, resized) },
        ))
        return true
    }

    fun beginStroke(x: Int, y: Int, diameter: Int, color: Int): Boolean {
        val layer = selected?.takeIf { !it.locked && it.visible } ?: return false
        if (color == 0 && layer.raster.content == null) return true
        val raster = layer.raster
        val extent = layer.placement.extent(raster.width, raster.height)
        var before: PixelState? = null
        if (!layer.placement.pixelAligned || !extent.contains(bounds)) {
            val next = Rect(bounds)
            if (raster.content != null) next.union(extent)
            if (!canAllocate(next.width(), next.height())) return false
            val pixels = RasterLayer(next.width(), next.height())
            val target = Canvas(pixels.bitmap)
            target.translate(-next.left.toFloat(), -next.top.toFloat())
            renderLayer(target, raster, layer.placement, Paint().apply { isFilterBitmap = false })
            before = layer.pixelState()
            layer.restore(PixelState(pixels, null, LayerPlacement(next.left.toFloat(), next.top.toFloat())))
        } else if (!raster.hasMutablePixels && !canAllocate(raster.width, raster.height)) {
            return false
        }
        val left = layer.placement.x.toInt()
        val top = layer.placement.y.toInt()
        val localClip = Rect(bounds).apply { offset(-left, -top) }
        layer.raster.begin(x - left, y - top, diameter, color, localClip)
        stroke = ActiveStroke(layer, before)
        return true
    }

    fun moveStroke(x: Int, y: Int) {
        val layer = stroke?.layer ?: return
        layer.raster.move(x - layer.placement.x.toInt(), y - layer.placement.y.toInt())
    }

    fun finishStroke(commit: Boolean) {
        val active = stroke ?: return
        stroke = null
        val layer = active.layer
        val before = active.before
        val edit = layer.raster.finishEdit(commit)
        if (before == null) {
            edit?.let(history::record)
        } else if (edit == null) {
            layer.restore(before)
        } else {
            val after = layer.pixelState()
            history.record(EditHistory.Edit(
                maxOf(before.bytes(), after.bytes()) + edit.bytes,
                undo = { edit.undo(); layer.restore(before) },
                redo = { layer.restore(after); edit.redo() },
            ))
        }
    }

    private fun DrawingLayer.pixelState() = PixelState(raster, straightSource, placement)

    private fun DrawingLayer.restore(state: PixelState) {
        raster = state.raster
        straightSource = state.source
        placement = state.placement
    }

    private fun PixelState.bytes() =
        (raster.content?.allocationByteCount ?: 0).toLong() + (source?.allocationByteCount ?: 0)

    fun undo() = history.undo()
    fun redo() = history.redo()

    fun render(
        canvas: Canvas, paint: Paint, exporting: Boolean = false,
        previewLayer: DrawingLayer? = null, previewPlacement: LayerPlacement? = null,
        previewBucket: BucketEdit? = null,
    ) {
        for (layer in stack) {
            if (!layer.visible || layer.opacity == 0 || (exporting && !layer.exportIncluded)) continue
            paint.alpha = opacityByte(layer)
            val placement = if (layer === previewLayer) previewPlacement ?: layer.placement else layer.placement
            if (previewBucket != null && layer === previewBucket.layer) renderLayer(canvas, previewBucket.raster, previewBucket.placement, paint)
            else renderLayer(canvas, layer.raster, placement, paint)
        }
        paint.alpha = 255
    }

    private fun opacityByte(layer: DrawingLayer) = (layer.opacity * 255 + 50) / 100

    internal fun renderLayer(canvas: Canvas, raster: RasterLayer, placement: LayerPlacement, paint: Paint) {
        val bitmap = raster.content ?: return
        if (placement.pixelAligned) {
            canvas.drawBitmap(bitmap, placement.x, placement.y, paint)
        } else {
            val matrix = Matrix()
            placement.writeMatrix(matrix, raster.width, raster.height)
            canvas.drawBitmap(bitmap, matrix, paint)
        }
    }

    private fun validPlacement(placement: LayerPlacement): Boolean =
        placement.x in -16384f..16384f && placement.y in -16384f..16384f &&
            placement.scale in .05f..8f && placement.angle in -180f..180f

    fun export(resolver: ContentResolver, uri: Uri) {
        val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open the export file.")
        stream.use {
            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(image)
                canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                render(canvas, Paint().apply { isFilterBitmap = false }, exporting = true)
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("Could not write the PNG.")
            } finally {
                image.recycle()
            }
        }
    }

    private fun emptyLayer() = DrawingLayer(
        "Layer ${++layerNumber}", RasterLayer(width, height),
        placement = LayerPlacement(bounds.left.toFloat(), bounds.top.toFloat()),
    )

    private fun canAllocate(width: Int, height: Int): Boolean {
        if (width !in 1..8192 || height !in 1..8192) return false
        // Reserve a canvas-sized PNG buffer and room for stroke snapshots and the viewport.
        val bytes = (this.width.toLong() * this.height + width.toLong() * height) * 4
        return hasMemoryFor(bytes)
    }

    private fun hasMemoryFor(bytes: Long): Boolean =
        stack.sumOf { it.bytes } + history.bytes + bytes <= Runtime.getRuntime().maxMemory() * 4 / 5

    companion object {
        fun restore(width: Int, height: Int, layers: List<DrawingLayer>, selectedIndex: Int, photoIndex: Int): DrawingDocument {
            val doc = DrawingDocument(width, height, DrawingLayer("Empty", RasterLayer(width, height)), ImportDefaults(addDrawingLayer = false))
            doc.stack.clear()
            doc.stack.addAll(layers)
            doc.selected = layers.getOrNull(selectedIndex)
            doc.importedIdentity = java.lang.ref.WeakReference(layers.getOrNull(photoIndex))
            doc.layerNumber = maxOf(layers.size, layers.maxOfOrNull {
                it.name.removePrefix("Layer ").toIntOrNull() ?: 0
            } ?: 0)
            return doc
        }

        fun open(resolver: ContentResolver, uri: Uri, defaults: ImportDefaults = ImportDefaults()): DrawingDocument {
            val budget = minOf(16_000_000L, Runtime.getRuntime().maxMemory() / 16)
            val source = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val size = info.size
                if (size.width.toLong() * size.height > budget || maxOf(size.width, size.height) > 8192) {
                    throw IOException("This photo is too large for the prototype. Choose a smaller image.")
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                decoder.isUnpremultipliedRequired = true
            }
            source.density = Bitmap.DENSITY_NONE
            val needsPremultiplication = source.hasAlpha() && !source.isPremultiplied
            val display = if (needsPremultiplication) {
                Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).apply {
                    density = Bitmap.DENSITY_NONE
                    val row = IntArray(width)
                    for (y in 0 until height) {
                        source.getPixels(row, 0, width, 0, y, width, 1)
                        setPixels(row, 0, width, 0, y, width, 1)
                    }
                }
            } else {
                source
            }
            val photo = DrawingLayer(
                "Photo", RasterLayer(source.width, source.height, display),
                straightSource = source.takeIf { needsPremultiplication },
                visible = defaults.showPhoto,
                opacity = defaults.photoOpacity,
                locked = defaults.lockPhoto,
                exportIncluded = false,
            )
            return DrawingDocument(source.width, source.height, photo, defaults)
        }
    }
}
