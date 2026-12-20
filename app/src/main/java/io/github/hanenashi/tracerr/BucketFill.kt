package io.github.hanenashi.tracerr

import android.graphics.Bitmap
import java.io.IOException
import java.util.concurrent.CancellationException

/** Exact four-connected fill with optional closing of the temporary barrier mask. */
internal object BucketFill {
    const val MAX_GAP = 20
    const val FILLED: Byte = 2
    enum class Source(val label: String) {
        LAYER("Selected layer"), DRAWING("Visible drawing layers"),
    }

    fun checkCancelled(cancelled: () -> Boolean) {
        if (cancelled()) throw CancellationException()
    }

    fun region(reference: Bitmap, x: Int, y: Int, gap: Int, queueLimit: Int = reference.width * reference.height,
               cancelled: () -> Boolean): ByteArray {
        val width = reference.width
        val height = reference.height
        require(x in 0 until width && y in 0 until height)
        require(gap in 0..MAX_GAP)
        val mask = ByteArray(width * height)
        val row = IntArray(width)
        val target = reference.getPixel(x, y)
        for (line in 0 until height) {
            checkCancelled(cancelled)
            reference.getPixels(row, 0, width, 0, line, width, 1)
            for (column in 0 until width) {
                if (row[column] == target || (target ushr 24 == 0 && row[column] ushr 24 == 0)) {
                    mask[line * width + column] = 1
                }
            }
        }
        if (gap > 0) {
            closeBarriers(mask, width, height, gap, cancelled)
            // Keep the original nonmatching pixels protected even at clipped mask edges.
            for (line in 0 until height) {
                checkCancelled(cancelled)
                reference.getPixels(row, 0, width, 0, line, width, 1)
                for (column in 0 until width) {
                    if (row[column] != target && !(target ushr 24 == 0 && row[column] ushr 24 == 0)) {
                        mask[line * width + column] = 0
                    }
                }
            }
        }
        val seed = y * width + x
        if (mask[seed] == 1.toByte()) flood(mask, width, height, seed, queueLimit.coerceIn(1, mask.size), cancelled)
        return mask
    }

    /**
     * Opening the eligible region is equivalent to closing its complement.
     * A gap of g uses a (g+1)-pixel square, reflected for the dilation pass.
     * The clipped neighborhood treats the document boundary as the limit.
     */
    private fun closeBarriers(mask: ByteArray, w: Int, h: Int, gap: Int, cancelled: () -> Boolean) {
        val scratch = ByteArray(mask.size)
        val before = gap / 2
        val after = gap - before
        filter(mask, scratch, w, h, true, before, after, true, cancelled)
        filter(scratch, mask, w, h, false, before, after, true, cancelled)
        filter(mask, scratch, w, h, true, after, before, false, cancelled)
        filter(scratch, mask, w, h, false, after, before, false, cancelled)
    }

    /** Running sum over each row/column; O(canvas area) regardless of gap size. */
    private fun filter(
        source: ByteArray, output: ByteArray, w: Int, h: Int,
        horizontal: Boolean, before: Int, after: Int, erode: Boolean,
        cancelled: () -> Boolean,
    ) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val stride = if (horizontal) 1 else w
        for (line in 0 until lines) {
            checkCancelled(cancelled)
            val origin = if (horizontal) line * w else line
            var left = 0
            var right = minOf(length - 1, after)
            var sum = 0
            for (i in left..right) sum += source[origin + i * stride].toInt()
            for (i in 0 until length) {
                val lo = maxOf(0, i - before)
                val hi = minOf(length - 1, i + after)
                while (left < lo) sum -= source[origin + left++ * stride].toInt()
                while (right < hi) sum += source[origin + ++right * stride].toInt()
                val valid = if (erode) sum == right - left + 1 else sum > 0
                output[origin + i * stride] = if (valid) 1 else 0
            }
        }
    }

    /** Queue only a seed per neighboring scanline run, marking it when queued. */
    private fun flood(mask: ByteArray, w: Int, h: Int, seed: Int, queueLimit: Int, cancelled: () -> Boolean) {
        var pending = IntArray(minOf(256, queueLimit))
        var count = 0
        fun push(index: Int) {
            if (count == pending.size) {
                if (count == queueLimit) throw IOException("The region exceeds the available fill memory.")
                pending = pending.copyOf(minOf(queueLimit, count * 2))
            }
            mask[index] = 3
            pending[count++] = index
        }
        fun eligible(index: Int) = mask[index] == 1.toByte() || mask[index] == 3.toByte()
        push(seed)
        while (count > 0) {
            checkCancelled(cancelled)
            val index = pending[--count]
            if (!eligible(index)) continue
            val y = index / w
            val origin = y * w
            var left = index % w
            var right = left
            while (left > 0 && eligible(origin + left - 1)) left--
            while (right < w - 1 && eligible(origin + right + 1)) right++
            mask.fill(FILLED, origin + left, origin + right + 1)
            for (neighbor in y - 1..y + 1) {
                if (neighbor == y || neighbor !in 0 until h) continue
                var inRun = false
                for (x in left..right) {
                    val next = neighbor * w + x
                    if (eligible(next)) {
                        if (!inRun && mask[next] == 1.toByte()) push(next)
                        inRun = true
                    } else inRun = false
                }
            }
        }
    }
}
