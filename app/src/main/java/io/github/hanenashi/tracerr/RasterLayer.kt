package io.github.hanenashi.tracerr

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.abs

/** Receives pixel coordinates on the UI thread. Colour zero means erase. */
internal class RasterLayer(val width: Int, val height: Int, initial: Bitmap? = null) {
    var content: Bitmap? = initial
        private set
    val bitmap: Bitmap
        get() = content?.takeIf { it.isMutable } ?: (
            content?.let { checkNotNull(it.copy(Bitmap.Config.ARGB_8888, true)) }
                ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            ).also {
                it.density = Bitmap.DENSITY_NONE
                content = it
            }

    private val columns = (width + TILE_SIZE - 1) / TILE_SIZE
    private val history = EditHistory()
    private var active: Stroke? = null

    val hasMutablePixels get() = content?.isMutable == true
    val canUndo get() = history.canUndo
    val canRedo get() = history.canRedo

    /** Includes retained pixels outside the current canvas. */
    fun isEmpty(): Boolean {
        val image = content ?: return true
        if (!image.hasAlpha()) return false
        val row = IntArray(width)
        for (y in 0 until height) {
            image.getPixels(row, 0, width, 0, y, width, 1)
            if (row.any { it ushr 24 != 0 }) return false
        }
        return true
    }

    fun begin(x: Int, y: Int, diameter: Int, color: Int, clip: Rect = Rect(0, 0, width, height)) {
        check(active == null)
        val ink = if (color == 0) 0 else color or 0xff000000.toInt()
        val stroke = Stroke(BrushFootprint(diameter), ink, x, y, clip)
        active = stroke
        dab(stroke, x, y)
    }

    fun move(x: Int, y: Int) {
        val stroke = active ?: return
        var nextX = stroke.x
        var nextY = stroke.y
        val dx = abs(x - nextX)
        val dy = -abs(y - nextY)
        val stepX = if (nextX < x) 1 else -1
        val stepY = if (nextY < y) 1 else -1
        var error = dx + dy
        while (nextX != x || nextY != y) {
            val doubled = 2 * error
            if (doubled >= dy) {
                error += dy
                nextX += stepX
            }
            if (doubled <= dx) {
                error += dx
                nextY += stepY
            }
            dab(stroke, nextX, nextY)
        }
        stroke.x = x
        stroke.y = y
    }

    fun finish(commit: Boolean) {
        finishEdit(commit)?.let(history::record)
    }

    fun finishEdit(commit: Boolean): EditHistory.Edit? {
        val stroke = active ?: return null
        active = null
        if (stroke.tiles.isEmpty()) return null
        val image = bitmap
        if (!commit) {
            for (tile in stroke.tiles.values) tile.restore(image)
            return null
        }
        val swap = {
            val buffer = IntArray(TILE_SIZE * TILE_SIZE)
            for (tile in stroke.tiles.values) tile.swap(image, buffer)
        }
        return EditHistory.Edit(stroke.bytes.toLong(), swap, swap)
    }

    fun undo() {
        if (active == null) history.undo()
    }

    fun redo() {
        if (active == null) history.redo()
    }

    private fun dab(stroke: Stroke, centerX: Int, centerY: Int) {
        val brush = stroke.brush
        val top = brush.top
        val end = top + brush.left.size
        if (centerX + end <= stroke.clip.left || centerX + top >= stroke.clip.right ||
            centerY + end <= stroke.clip.top || centerY + top >= stroke.clip.bottom
        ) return
        val bitmap = bitmap
        for (row in brush.left.indices) {
            val y = centerY + brush.top + row
            if (y < stroke.clip.top || y >= stroke.clip.bottom) continue
            val left = (centerX + brush.left[row]).coerceAtLeast(stroke.clip.left)
            val right = (centerX + brush.right[row]).coerceAtMost(stroke.clip.right)
            if (left >= right) continue
            val count = right - left
            bitmap.getPixels(stroke.previousRow, 0, count, left, y, count, 1)
            var changed = false
            for (index in 0 until count) {
                if (stroke.previousRow[index] != stroke.color) {
                    changed = true
                    break
                }
            }
            if (!changed) continue
            val tileY = y / TILE_SIZE
            for (tileX in left / TILE_SIZE..(right - 1) / TILE_SIZE) {
                val key = tileY * columns + tileX
                if (key in stroke.tiles) continue
                val tile = Tile.capture(bitmap, tileX * TILE_SIZE, tileY * TILE_SIZE)
                stroke.tiles[key] = tile
                stroke.bytes += tile.pixels.size * Int.SIZE_BYTES
            }
            bitmap.setPixels(stroke.paintRow, 0, count, left, y, count, 1)
        }
    }

    private class Stroke(val brush: BrushFootprint, val color: Int, var x: Int, var y: Int, val clip: Rect) {
        val previousRow = IntArray(brush.left.size)
        val paintRow = IntArray(brush.left.size) { color }
        val tiles = HashMap<Int, Tile>()
        var bytes = 0
    }

    private class Tile(val x: Int, val y: Int, val width: Int, val height: Int, val pixels: IntArray) {
        fun restore(bitmap: Bitmap) = bitmap.setPixels(pixels, 0, width, x, y, width, height)

        fun swap(bitmap: Bitmap, buffer: IntArray) {
            bitmap.getPixels(buffer, 0, width, x, y, width, height)
            restore(bitmap)
            buffer.copyInto(pixels, endIndex = pixels.size)
        }

        companion object {
            fun capture(bitmap: Bitmap, x: Int, y: Int): Tile {
                val width = minOf(TILE_SIZE, bitmap.width - x)
                val height = minOf(TILE_SIZE, bitmap.height - y)
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, x, y, width, height)
                return Tile(x, y, width, height, pixels)
            }
        }
    }

    private companion object {
        const val TILE_SIZE = 32
    }
}

/** Round binary rows shared by raster writes and the cursor outline. */
internal class BrushFootprint(diameter: Int) {
    val top = -(diameter - 1) / 2
    val left = IntArray(diameter)
    val right = IntArray(diameter)
    val center = if (diameter % 2 == 0) 1f else .5f

    init {
        val bias = if (diameter % 2 == 0) 1 else 0
        for (row in left.indices) {
            var x = top
            val dy = 2 * (top + row) - bias
            while ((2 * x - bias) * (2 * x - bias) + dy * dy > diameter * diameter) x++
            left[row] = x
            right[row] = bias - x + 1
        }
    }
}
