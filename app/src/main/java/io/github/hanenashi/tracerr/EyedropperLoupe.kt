package io.github.hanenashi.tracerr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Matrix
import android.graphics.Path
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
    private var lastX = Float.NaN
    private var lastY = Float.NaN
    private var sampleSize = 1
    private val footprint = Path()
    private val placement = Matrix()
    private val samples = IntArray(SIDE * SIDE)
    private var lastSource: Source? = null
    private var label = ""
    private var colourLabel = ""
    var colour: Int? = null
        private set

    fun update(doc: DrawingDocument, source: Source, x: Float, y: Float, size: Int) {
        if (x == lastX && y == lastY && source == lastSource && size == sampleSize) return
        lastX = x
        lastY = y
        lastSource = source
        sampleSize = size
        bitmap.eraseColor(Color.TRANSPARENT)
        samples.fill(0)
        val docX = floor(x).toInt()
        val docY = floor(y).toInt()
        val radius = size / 2
        footprint.rewind()
        if (source == Source.COMPOSITE) {
            label = "Visible composite"
            val save = sampleCanvas.save()
            sampleCanvas.translate((MID - docX).toFloat(), (MID - docY).toFloat())
            sampleCanvas.clipRect(doc.bounds)
            doc.render(sampleCanvas, bitmapPaint)
            sampleCanvas.restoreToCount(save)
            bitmap.getPixels(samples, 0, SIDE, 0, 0, SIDE, SIDE)
            footprint.addRect((docX - radius).toFloat(), (docY - radius).toFloat(),
                (docX + radius + 1).toFloat(), (docY + radius + 1).toFloat(), Path.Direction.CW)
        } else {
            val layer = if (source == Source.PHOTO) doc.importedPhoto ?: doc.selected else doc.selected
            label = if (source == Source.PHOTO && doc.importedPhoto != null) "Photo" else "Selected layer"
            if (layer != null) {
                point[0] = x
                point[1] = y
                layer.toLocal(point)
                val localX = floor(point[0]).toInt()
                val localY = floor(point[1]).toInt()
                layer.placement.writeMatrix(placement, layer.raster.width, layer.raster.height)
                footprint.addRect((localX - radius).toFloat(), (localY - radius).toFloat(),
                    (localX + radius + 1).toFloat(), (localY + radius + 1).toFloat(), Path.Direction.CW)
                footprint.transform(placement)
                for (row in 0 until SIDE) for (column in 0 until SIDE) {
                    val lx = localX + column - MID
                    val ly = localY + row - MID
                    point[0] = lx + .5f
                    point[1] = ly + .5f
                    placement.mapPoints(point)
                    if (!doc.bounds.contains(floor(point[0]).toInt(), floor(point[1]).toInt())) continue
                    val pixel = layer.localPixel(lx, ly)
                    bitmap.setPixel(column, row, pixel)
                    samples[row * SIDE + column] = pixel
                }
            }
        }
        var alpha = 0
        var red = 0
        var green = 0
        var blue = 0
        for (row in MID - radius..MID + radius) for (column in MID - radius..MID + radius) {
            val pixel = samples[row * SIDE + column]
            val weight = Color.alpha(pixel)
            alpha += weight
            red += Color.red(pixel) * weight
            green += Color.green(pixel) * weight
            blue += Color.blue(pixel) * weight
        }
        colour = if (doc.bounds.contains(docX, docY) && alpha > 0) {
            Color.rgb((red + alpha / 2) / alpha, (green + alpha / 2) / alpha, (blue + alpha / 2) / alpha)
        } else null
        colourLabel = colour?.let { "#%06X".format(Locale.ROOT, it and 0xffffff) } ?: "Transparent"
    }

    fun drawFootprint(canvas: Canvas, stroke: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = Color.BLACK
        paint.strokeWidth = 3f * stroke
        canvas.drawPath(footprint, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = stroke
        canvas.drawPath(footprint, paint)
        paint.style = Paint.Style.FILL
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
        canvas.drawRect(x + (MID - sampleSize / 2) * cell, y + (MID - sampleSize / 2) * cell, x + (MID + sampleSize / 2 + 1) * cell, y + (MID + sampleSize / 2 + 1) * cell, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = density
        canvas.drawRect(x + (MID - sampleSize / 2) * cell, y + (MID - sampleSize / 2) * cell, x + (MID + sampleSize / 2 + 1) * cell, y + (MID + sampleSize / 2 + 1) * cell, paint)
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
