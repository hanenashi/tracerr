package io.github.hanenashi.tracerr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min

internal class EyedropperLoupe(private val density: Float) {
    enum class Source(val label: String) {
        PHOTO("Photo"),
        SELECTED("Selected layer"),
        COMPOSITE("Visible composite"),
    }

    private val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).apply {
        density = Bitmap.DENSITY_NONE
    }
    private val sampleCanvas = Canvas(bitmap)
    private val bitmapPaint = Paint().apply { isFilterBitmap = false }
    private val paint = Paint()
    private val point = FloatArray(2)
    private val frame = RectF()
    private var lastX = Int.MIN_VALUE
    private var lastY = Int.MIN_VALUE
    private var lastSource: Source? = null
    private var label = ""
    private var colourLabel = ""
    var colour: Int? = null
        private set

    fun update(doc: DrawingDocument, source: Source, x: Int, y: Int) {
        if (x == lastX && y == lastY && source == lastSource) return
        lastX = x
        lastY = y
        lastSource = source
        bitmap.eraseColor(Color.TRANSPARENT)
        var center = 0
        if (source == Source.COMPOSITE) {
            label = "Visible composite"
            val save = sampleCanvas.save()
            sampleCanvas.translate((MID - x).toFloat(), (MID - y).toFloat())
            sampleCanvas.clipRect(doc.bounds)
            doc.render(sampleCanvas, bitmapPaint)
            sampleCanvas.restoreToCount(save)
            center = bitmap.getPixel(MID, MID)
        } else {
            val layer = if (source == Source.PHOTO) doc.importedPhoto ?: doc.selected else doc.selected
            label = if (source == Source.PHOTO && doc.importedPhoto != null) "Photo" else "Selected layer"
            if (layer != null) {
                point[0] = x + .5f
                point[1] = y + .5f
                layer.toLocal(point)
                val left = floor(point[0]).toInt() - MID
                val top = floor(point[1]).toInt() - MID
                for (row in 0 until SIDE) for (column in 0 until SIDE) {
                    val pixel = layer.localPixel(left + column, top + row)
                    bitmap.setPixel(column, row, pixel)
                    if (column == MID && row == MID) center = pixel
                }
            }
        }
        colour = if (doc.bounds.contains(x, y) && center ushr 24 != 0) center or 0xff000000.toInt() else null
        colourLabel = colour?.let { "#%06X".format(Locale.ROOT, it and 0xffffff) } ?: "Transparent"
    }

    fun clear() {
        lastSource = null
        colour = null
    }

    fun draw(canvas: Canvas, width: Int, height: Int, fingerX: Float, fingerY: Float, targetX: Float, targetY: Float) {
        if (lastSource == null) return
        val margin = 6f * density
        val footer = 38f * density
        val grid = minOf(117f * density, width - 2 * margin, height - footer - 2 * margin)
        if (grid < 54f * density) return
        val totalHeight = grid + footer
        val gap = 30f * density
        val above = min(fingerY, targetY) - gap - totalHeight
        val below = maxOf(fingerY, targetY) + gap
        val right = maxOf(fingerX, targetX) + gap
        val left = min(fingerX, targetX) - gap - grid
        val centeredX = targetX - grid / 2
        val centeredY = targetY - totalHeight / 2
        val origin = when {
            above >= margin -> centeredX to above
            below + totalHeight <= height - margin -> centeredX to below
            right + grid <= width - margin -> right to centeredY
            left >= margin -> left to centeredY
            else -> centeredX to if (fingerY > height / 2f) margin else height - margin - totalHeight
        }
        val x = origin.first.coerceIn(margin, width - margin - grid)
        val y = origin.second.coerceIn(margin, height - margin - totalHeight)
        val cell = grid / SIDE
        paint.style = Paint.Style.FILL
        paint.color = 0xff22262a.toInt()
        canvas.drawRect(x, y, x + grid, y + totalHeight, paint)
        for (row in 0 until SIDE) for (column in 0 until SIDE) {
            paint.color = if ((row + column) % 2 == 0) 0xffe2e6e9.toInt() else 0xffb9bfc4.toInt()
            canvas.drawRect(x + column * cell, y + row * cell, x + (column + 1) * cell, y + (row + 1) * cell, paint)
        }
        frame.set(x, y, x + grid, y + grid)
        canvas.drawBitmap(bitmap, null, frame, bitmapPaint)
        paint.style = Paint.Style.STROKE
        paint.color = Color.BLACK
        paint.strokeWidth = 3f * density
        canvas.drawRect(x + MID * cell, y + MID * cell, x + (MID + 1) * cell, y + (MID + 1) * cell, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = density
        canvas.drawRect(x + MID * cell, y + MID * cell, x + (MID + 1) * cell, y + (MID + 1) * cell, paint)
        paint.style = Paint.Style.FILL
        val swatchSize = 19f * density
        val inset = 6f * density
        val swatchTop = y + grid + (footer - swatchSize) / 2
        paint.color = colour ?: 0xff666a6e.toInt()
        canvas.drawRect(x + inset, swatchTop, x + inset + swatchSize, swatchTop + swatchSize, paint)
        paint.color = Color.WHITE
        val textX = x + swatchSize + inset * 2
        val textWidth = grid - swatchSize - inset * 3
        paint.textSize = 12f * density
        paint.textSize *= (textWidth / paint.measureText(colourLabel)).coerceIn(.5f, 1f)
        canvas.drawText(colourLabel, textX, y + grid + 16f * density, paint)
        paint.color = 0xffcbd0d5.toInt()
        paint.textSize = 10f * density
        paint.textSize *= (textWidth / paint.measureText(label)).coerceIn(.5f, 1f)
        canvas.drawText(label, textX, y + grid + 30f * density, paint)
    }

    private companion object {
        const val SIDE = 9
        const val MID = SIDE / 2
    }
}
