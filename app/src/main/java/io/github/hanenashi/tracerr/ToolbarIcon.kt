package io.github.hanenashi.tracerr

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable

internal class ToolbarIcon(
    private val glyph: Glyph,
    private val tint: Int,
    private val sizePx: Int,
) : Drawable() {
    enum class Glyph {
        OPEN, EXPORT, UNDO, REDO, PHOTO, LAYERS, SETTINGS, PENCIL, ERASER,
        PICK, FIT, IMMERSIVE, RESTORE, CANVAS, LOCK, UNLOCK, EYE, EYE_OFF, UP, DOWN, TRANSFORM, MERGE, FILL,
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private var drawableAlpha = 255

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        paint.color = tint
        paint.alpha = drawableAlpha
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        drawGlyph(canvas)
        canvas.restore()
    }

    private fun drawGlyph(canvas: Canvas) {
        val p = Path()
        when (glyph) {
            Glyph.OPEN -> {
                p.moveTo(3f, 6f)
                p.lineTo(10f, 6f)
                p.lineTo(12f, 8f)
                p.lineTo(21f, 8f)
                p.lineTo(19f, 19f)
                p.lineTo(3f, 19f)
                p.close()
                canvas.drawPath(p, paint)
                canvas.drawLine(3f, 6f, 3f, 19f, paint)
                canvas.drawLine(3f, 11f, 20f, 11f, paint)
            }
            Glyph.EXPORT -> {
                p.moveTo(12f, 3f)
                p.lineTo(12f, 15f)
                p.moveTo(8f, 7f)
                p.lineTo(12f, 3f)
                p.lineTo(16f, 7f)
                p.moveTo(5f, 13f)
                p.lineTo(5f, 20f)
                p.lineTo(19f, 20f)
                p.lineTo(19f, 13f)
                canvas.drawPath(p, paint)
            }
            Glyph.UNDO, Glyph.REDO -> {
                val reverse = glyph == Glyph.REDO
                canvas.save()
                if (reverse) canvas.scale(-1f, 1f, 12f, 12f)
                p.moveTo(9f, 7f)
                p.lineTo(4f, 11f)
                p.lineTo(9f, 15f)
                p.moveTo(5f, 11f)
                p.cubicTo(15f, 8f, 20f, 12f, 19f, 19f)
                canvas.drawPath(p, paint)
                canvas.restore()
            }
            Glyph.PHOTO -> {
                p.addRoundRect(RectF(3f, 5f, 21f, 19f), 2f, 2f, Path.Direction.CW)
                canvas.drawPath(p, paint)
                canvas.drawCircle(12f, 12f, 3.5f, paint)
                canvas.drawCircle(17f, 8.5f, 1f, paint)
            }
            Glyph.LAYERS -> {
                p.moveTo(12f, 3f)
                p.lineTo(21f, 8f)
                p.lineTo(12f, 13f)
                p.lineTo(3f, 8f)
                p.close()
                p.moveTo(3f, 12f)
                p.lineTo(12f, 17f)
                p.lineTo(21f, 12f)
                p.moveTo(3f, 16f)
                p.lineTo(12f, 21f)
                p.lineTo(21f, 16f)
                canvas.drawPath(p, paint)
            }
            Glyph.SETTINGS -> {
                for (i in 0 until 32) {
                    val angle = Math.PI * i / 16
                    val radius = if (i % 4 in 1..2) 10.0 else 7.2
                    val x = (12 + radius * kotlin.math.cos(angle)).toFloat()
                    val y = (12 + radius * kotlin.math.sin(angle)).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                canvas.drawPath(p, paint)
                canvas.drawCircle(12f, 12f, 3.2f, paint)
            }
            Glyph.CANVAS -> {
                p.moveTo(7f, 3f)
                p.lineTo(7f, 17f)
                p.lineTo(21f, 17f)
                p.moveTo(3f, 7f)
                p.lineTo(17f, 7f)
                p.lineTo(17f, 21f)
                canvas.drawPath(p, paint)
            }
            Glyph.LOCK, Glyph.UNLOCK -> {
                if (glyph == Glyph.LOCK) {
                    p.moveTo(7f, 10f)
                    p.lineTo(7f, 7f)
                    p.cubicTo(7f, 0f, 17f, 0f, 17f, 7f)
                    p.lineTo(17f, 10f)
                    canvas.drawPath(p, paint)
                    paint.style = Paint.Style.FILL
                    canvas.drawRoundRect(4f, 10f, 20f, 21f, 2f, 2f, paint)
                    paint.style = Paint.Style.STROKE
                } else {
                    p.moveTo(7f, 10f)
                    p.lineTo(7f, 7f)
                    p.cubicTo(7f, 1f, 16f, 0f, 18f, 5f)
                    p.lineTo(20f, 7f)
                    canvas.drawPath(p, paint)
                    canvas.drawRoundRect(4f, 10f, 20f, 21f, 2f, 2f, paint)
                }
            }
            Glyph.EYE, Glyph.EYE_OFF -> {
                p.moveTo(2f, 12f)
                p.quadTo(12f, 1f, 22f, 12f)
                p.quadTo(12f, 23f, 2f, 12f)
                p.close()
                canvas.drawPath(p, paint)
                canvas.drawCircle(12f, 12f, 3f, paint)
                if (glyph == Glyph.EYE_OFF) canvas.drawLine(3f, 3f, 21f, 21f, paint)
            }
            Glyph.UP, Glyph.DOWN -> {
                canvas.save()
                if (glyph == Glyph.DOWN) canvas.rotate(180f, 12f, 12f)
                p.moveTo(5f, 11f); p.lineTo(12f, 4f); p.lineTo(19f, 11f)
                p.moveTo(12f, 4f); p.lineTo(12f, 20f)
                canvas.drawPath(p, paint)
                canvas.restore()
            }
            Glyph.TRANSFORM -> {
                canvas.drawRect(4f, 4f, 20f, 20f, paint)
                canvas.drawLine(8f, 16f, 16f, 8f, paint)
                canvas.drawLine(12f, 8f, 16f, 8f, paint)
                canvas.drawLine(16f, 8f, 16f, 12f, paint)
            }
            Glyph.MERGE -> {
                p.moveTo(6f, 4f); p.lineTo(12f, 10f); p.lineTo(18f, 4f)
                p.moveTo(12f, 10f); p.lineTo(12f, 19f)
                p.moveTo(7f, 14f); p.lineTo(12f, 19f); p.lineTo(17f, 14f)
                canvas.drawPath(p, paint)
            }
            Glyph.FILL -> {
                p.moveTo(4f, 12f); p.lineTo(12f, 4f); p.lineTo(20f, 12f)
                p.lineTo(12f, 20f); p.close()
                canvas.drawPath(p, paint)
                canvas.drawLine(9f, 3f, 14f, 8f, paint)
                canvas.drawLine(4f, 12f, 20f, 12f, paint)
                canvas.drawCircle(21f, 18f, 1.5f, paint)
            }
            Glyph.PENCIL -> {
                p.moveTo(4f, 19f)
                p.lineTo(5.5f, 14.5f)
                p.lineTo(16.5f, 3.5f)
                p.lineTo(20.5f, 7.5f)
                p.lineTo(9.5f, 18.5f)
                p.close()
                p.moveTo(15f, 5f)
                p.lineTo(19f, 9f)
                canvas.drawPath(p, paint)
            }
            Glyph.ERASER -> {
                p.moveTo(5f, 16f)
                p.lineTo(13f, 5f)
                p.lineTo(20f, 10f)
                p.lineTo(12f, 19f)
                p.lineTo(5f, 19f)
                p.close()
                p.moveTo(10f, 13f)
                p.lineTo(15f, 17f)
                canvas.drawPath(p, paint)
            }
            Glyph.PICK -> {
                p.moveTo(4f, 20f)
                p.lineTo(5f, 15.5f)
                p.lineTo(13.5f, 7f)
                p.lineTo(12f, 5.5f)
                p.lineTo(14f, 3.5f)
                p.lineTo(20.5f, 10f)
                p.lineTo(18.5f, 12f)
                p.lineTo(17f, 10.5f)
                p.lineTo(8.5f, 19f)
                p.close()
                p.moveTo(13.5f, 7f)
                p.lineTo(17f, 10.5f)
                canvas.drawPath(p, paint)
            }
            Glyph.FIT -> {
                p.moveTo(9f, 3f)
                p.lineTo(3f, 3f)
                p.lineTo(3f, 9f)
                p.moveTo(15f, 3f)
                p.lineTo(21f, 3f)
                p.lineTo(21f, 9f)
                p.moveTo(3f, 15f)
                p.lineTo(3f, 21f)
                p.lineTo(9f, 21f)
                p.moveTo(21f, 15f)
                p.lineTo(21f, 21f)
                p.lineTo(15f, 21f)
                canvas.drawPath(p, paint)
            }
            Glyph.IMMERSIVE -> {
                p.moveTo(4f, 8f)
                p.lineTo(4f, 4f)
                p.lineTo(8f, 4f)
                p.moveTo(16f, 4f)
                p.lineTo(20f, 4f)
                p.lineTo(20f, 8f)
                p.moveTo(20f, 16f)
                p.lineTo(20f, 20f)
                p.lineTo(16f, 20f)
                p.moveTo(8f, 20f)
                p.lineTo(4f, 20f)
                p.lineTo(4f, 16f)
                canvas.drawPath(p, paint)
            }
            Glyph.RESTORE -> {
                p.moveTo(5f, 9f)
                p.lineTo(5f, 4f)
                p.lineTo(10f, 4f)
                p.moveTo(5f, 4f)
                p.cubicTo(8f, 12f, 17f, 8f, 19f, 14f)
                p.cubicTo(21f, 20f, 12f, 22f, 7f, 18f)
                canvas.drawPath(p, paint)
            }
        }
    }

    override fun getAlpha(): Int = drawableAlpha
    override fun setAlpha(alpha: Int) {
        if (drawableAlpha == alpha) return
        drawableAlpha = alpha
        invalidateSelf()
    }
    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx
}
