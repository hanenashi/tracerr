package io.github.hanenashi.tracerr

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.IOException

internal class DrawingDocument private constructor(
    private val source: Bitmap,
    val reference: Bitmap,
) {
    val width get() = source.width
    val height get() = source.height
    val drawing = RasterLayer(width, height)

    fun sample(x: Int, y: Int): Int? {
        if (x !in 0 until width || y !in 0 until height) return null
        val pixel = source.getPixel(x, y)
        return if (pixel ushr 24 == 0) null else pixel or 0xff000000.toInt()
    }

    fun export(resolver: ContentResolver, uri: Uri) {
        val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open the export file.")
        stream.use {
            if (!drawing.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                throw IOException("Could not write the PNG.")
            }
        }
    }

    companion object {
        fun open(resolver: ContentResolver, uri: Uri): DrawingDocument {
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

            // Canvas requires premultiplied alpha. Keep straight source pixels for the picker.
            val reference = if (source.hasAlpha() && !source.isPremultiplied) {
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
            return DrawingDocument(source, reference)
        }
    }
}
