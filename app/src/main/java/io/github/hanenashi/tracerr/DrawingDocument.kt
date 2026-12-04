package io.github.hanenashi.tracerr

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import java.io.IOException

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
) {
    val bytes: Long
        get() = (raster.content?.allocationByteCount ?: 0).toLong() +
            (straightSource?.allocationByteCount ?: 0)

    fun pixel(x: Int, y: Int): Int {
        if (x !in 0 until raster.width || y !in 0 until raster.height) return 0
        val pixel = raster.content?.getPixel(x, y) ?: return 0
        val alpha = pixel ushr 24
        // Paint changes alpha only to 0 or 255. Partly transparent source pixels are untouched.
        return if (alpha in 1..254) straightSource?.getPixel(x, y) ?: pixel else pixel
    }
}

internal class DrawingDocument private constructor(
    val width: Int,
    val height: Int,
    photo: DrawingLayer,
    defaults: ImportDefaults,
) {
    private val history = EditHistory()
    private val stack = mutableListOf(photo)
    val layers: List<DrawingLayer> get() = stack
    val importedPhoto get() = stack.firstOrNull { it === importedIdentity.get() }
    private val importedIdentity = java.lang.ref.WeakReference(photo)
    private var layerNumber = 0
    var selected: DrawingLayer? = photo
        private set
    private var strokeLayer: DrawingLayer? = null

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

    fun beginStroke(x: Int, y: Int, diameter: Int, color: Int): Boolean {
        val layer = selected?.takeIf { !it.locked && it.visible } ?: return false
        if (!layer.raster.hasMutablePixels && !canAllocate(layer.raster.width, layer.raster.height)) return false
        layer.raster.begin(x, y, diameter, color)
        strokeLayer = layer
        return true
    }

    fun moveStroke(x: Int, y: Int) {
        strokeLayer?.raster?.move(x, y)
    }

    fun finishStroke(commit: Boolean) {
        val layer = strokeLayer ?: return
        strokeLayer = null
        layer.raster.finishEdit(commit)?.let(history::record)
    }

    fun undo() = history.undo()
    fun redo() = history.redo()

    fun render(canvas: Canvas, paint: Paint, exporting: Boolean = false) {
        for (layer in stack) {
            if (!layer.visible || layer.opacity == 0 || (exporting && !layer.exportIncluded)) continue
            val bitmap = layer.raster.content ?: continue
            paint.alpha = (layer.opacity * 255 + 50) / 100
            canvas.drawBitmap(bitmap, 0f, 0f, paint)
        }
        paint.alpha = 255
    }

    fun export(resolver: ContentResolver, uri: Uri) {
        val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open the export file.")
        stream.use {
            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                render(Canvas(image), Paint().apply { isFilterBitmap = false }, exporting = true)
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("Could not write the PNG.")
            } finally {
                image.recycle()
            }
        }
    }

    private fun emptyLayer() = DrawingLayer("Layer ${++layerNumber}", RasterLayer(width, height))

    private fun canAllocate(width: Int, height: Int): Boolean {
        // Reserve a canvas-sized PNG buffer and room for stroke snapshots and the viewport.
        val bytes = (this.width.toLong() * this.height + width.toLong() * height) * 4
        return stack.sumOf { it.bytes } + history.bytes + bytes <= Runtime.getRuntime().maxMemory() * 4 / 5
    }

    companion object {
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
