package io.github.hanenashi.tracerr

import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/** Bounded, deterministic source-colour sampling for the tracing palette. */
internal object PhotoPalette {
    val fallback = listOf(Color.BLACK, Color.WHITE)

    private class Bucket {
        var weight = 0L
        var red = 0L
        var green = 0L
        var blue = 0L
        var representative = 0
        var distance = Int.MAX_VALUE

        fun add(color: Int) {
            val alpha = Color.alpha(color)
            weight += alpha
            red += Color.red(color) * alpha
            green += Color.green(color) * alpha
            blue += Color.blue(color) * alpha
        }

        fun consider(color: Int) {
            val mean = Color.rgb((red / weight).toInt(), (green / weight).toInt(), (blue / weight).toInt())
            val distance = distanceSquared(mean, color)
            if (distance < this.distance) {
                this.distance = distance
                representative = color or Color.BLACK
            }
        }
    }

    fun extract(doc: DrawingDocument): List<Int> {
        val photo = doc.importedPhoto ?: return fallback
        if (photo.raster.content == null) return fallback
        val transform = Matrix()
        photo.placement.writeMatrix(transform, photo.raster.width, photo.raster.height)
        val inverse = Matrix()
        if (!transform.invert(inverse)) return fallback
        val region = RectF(doc.bounds)
        inverse.mapRect(region)
        if (!region.intersect(0f, 0f, photo.raster.width.toFloat(), photo.raster.height.toFloat())) return fallback
        val left = floor(region.left).toInt()
        val top = floor(region.top).toInt()
        val right = ceil(region.right).toInt()
        val bottom = ceil(region.bottom).toInt()
        // Bound each axis independently so thin or very wide images remain sampled.
        val stepX = maxOf(1, ceil((right - left) / 128.0).toInt())
        val stepY = maxOf(1, ceil((bottom - top) / 128.0).toInt())
        val pixels = IntArray(128 * 128)
        var count = 0
        val point = FloatArray(2)
        val buckets = arrayOfNulls<Bucket>(4096)
        for (row in top until bottom step stepY) for (column in left until right step stepX) {
            val x = minOf(right - 1, column + stepX / 2)
            val y = minOf(bottom - 1, row + stepY / 2)
            point[0] = x + .5f
            point[1] = y + .5f
            transform.mapPoints(point)
            if (!doc.bounds.contains(floor(point[0]).toInt(), floor(point[1]).toInt())) continue
            val color = photo.localPixel(x, y)
            if (Color.alpha(color) == 0) continue
            pixels[count++] = color
            val index = bucketIndex(color)
            val bucket = buckets[index] ?: Bucket().also { buckets[index] = it }
            bucket.add(color)
        }
        for (index in 0 until count) {
            val pixel = pixels[index]
            checkNotNull(buckets[bucketIndex(pixel)]).consider(pixel)
        }
        val candidates = buckets.filterNotNull()
        val selected = fallback.toMutableList()
        repeat(8) {
            var best: Bucket? = null
            var bestScore = 0.0
            for (candidate in candidates) {
                val separation = selected.minOf { distanceSquared(it, candidate.representative) }
                if (separation < 28 * 28) continue
                val score = separation * sqrt(sqrt(candidate.weight.toDouble()))
                if (score > bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
            selected.add(best?.representative ?: return selected)
        }
        return selected
    }

    private fun bucketIndex(color: Int) =
        ((Color.red(color) shr 4) shl 8) or ((Color.green(color) shr 4) shl 4) or (Color.blue(color) shr 4)

    private fun distanceSquared(first: Int, second: Int): Int {
        val r = Color.red(first) - Color.red(second)
        val g = Color.green(first) - Color.green(second)
        val b = Color.blue(first) - Color.blue(second)
        return r * r + g * g + b * b
    }
}
