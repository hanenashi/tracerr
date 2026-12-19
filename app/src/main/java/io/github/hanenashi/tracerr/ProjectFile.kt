package io.github.hanenashi.tracerr

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal data class ProjectWorkspace(
    val zoom: Float = 1f,
    val angle: Float = 0f,
    val centerX: Float = 0f,
    val centerY: Float = 0f,
    val tool: String = "PENCIL",
    val color: Int = android.graphics.Color.BLACK,
)

internal data class OpenProject(val document: DrawingDocument, val workspace: ProjectWorkspace)

/** A current-canvas snapshot of individually editable layers. */
internal object ProjectFile {
    private const val SCHEMA = 1
    private const val MAX_LAYERS = 512
    private const val MAX_JSON = 1024 * 1024
    private const val MAX_ARCHIVE = 512L * 1024 * 1024
    const val MIME = "application/x-tracerr"

    fun matches(resolver: ContentResolver, uri: Uri): Boolean {
        if (resolver.getType(uri) == MIME) return true
        val name = if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            try {
                resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    val column = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
                }
            } catch (_: UnsupportedOperationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        } else uri.lastPathSegment
        if (name?.endsWith(".tracerr", ignoreCase = true) == true) return true
        // Providers may assign an unrelated MIME type or append a filename suffix.
        return resolver.openInputStream(uri)?.use {
            it.read() == 0x50 && it.read() == 0x4b && it.read() == 3 && it.read() == 4
        } == true
    }

    fun save(resolver: ContentResolver, uri: Uri, cache: File, doc: DrawingDocument, state: ProjectWorkspace) {
        val temporary = File.createTempFile("tracerr-save-", ".zip", cache)
        try {
            write(temporary, doc, state)
            if (temporary.length() > MAX_ARCHIVE) throw IOException("The project is too large.")
            val destination = resolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open project for writing.")
            destination.use { output -> temporary.inputStream().use { it.copyTo(output) } }
        } finally {
            temporary.delete()
        }
    }

    fun open(resolver: ContentResolver, uri: Uri, cache: File): OpenProject {
        val temporary = File.createTempFile("tracerr-open-", ".zip", cache)
        try {
            resolver.openInputStream(uri)?.use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(32768)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_ARCHIVE) throw IOException("The project is too large.")
                        output.write(buffer, 0, count)
                    }
                }
            } ?: throw IOException("Could not read the project.")
            return read(temporary)
        } finally {
            temporary.delete()
        }
    }

    fun write(file: File, doc: DrawingDocument, state: ProjectWorkspace) {
        if (doc.layers.size > MAX_LAYERS) throw IOException("Too many layers to save.")
        checkDimensions(doc.width, doc.height)
        // Validate the baked layer sizes before allocating or touching the destination.
        var bytes = 4L * doc.width * doc.height
        val extents = doc.layers.map { layer ->
            val extent = layer.placement.extent(layer.raster.width, layer.raster.height)
            if (layer.raster.content == null || !extent.intersect(doc.bounds)) return@map null
            bytes += 4L * extent.width() * extent.height()
            checkMemory(bytes)
            extent
        }
        val metadata = JSONArray()
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            for ((index, layer) in doc.layers.withIndex()) {
                val record = JSONObject().put("name", layer.name).put("opacity", layer.opacity)
                    .put("visible", layer.visible).put("locked", layer.locked)
                    .put("includeInPng", layer.exportIncluded)
                val extent = extents[index]
                if (extent != null) {
                    // Render only this layer at full source opacity, preserving its editable metadata.
                    val bitmap = Bitmap.createBitmap(extent.width(), extent.height(), Bitmap.Config.ARGB_8888)
                    bitmap.density = Bitmap.DENSITY_NONE
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.translate(-extent.left.toFloat(), -extent.top.toFloat())
                        doc.renderLayer(canvas, layer.raster, layer.placement, Paint().apply { isFilterBitmap = false })
                        val path = "layers/${index + 1}.png"
                        zip.putNextEntry(ZipEntry(path))
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip)) throw IOException("Could not encode layer.")
                        zip.closeEntry()
                        record.put("path", path).put("x", extent.left - doc.bounds.left)
                            .put("y", extent.top - doc.bounds.top)
                            .put("width", extent.width()).put("height", extent.height())
                    } finally {
                        bitmap.recycle()
                    }
                }
                metadata.put(record)
            }
            val workspace = JSONObject().put("zoom", state.zoom.toDouble()).put("angle", state.angle.toDouble())
                .put("centerX", state.centerX.toDouble()).put("centerY", state.centerY.toDouble())
                .put("tool", state.tool).put("color", state.color)
            val root = JSONObject().put("schema", SCHEMA).put("width", doc.width).put("height", doc.height)
                .put("selected", doc.layers.indexOf(doc.selected)).put("photo", doc.layers.indexOf(doc.importedPhoto))
                .put("layers", metadata).put("workspace", workspace)
            val json = root.toString().toByteArray(Charsets.UTF_8)
            if (json.size > MAX_JSON) throw IOException("Project metadata is too large.")
            zip.putNextEntry(ZipEntry("project.json"))
            zip.write(json)
            zip.closeEntry()
        }
    }

    fun read(file: File): OpenProject {
        val decoded = ArrayList<Bitmap>()
        try {
            return ZipFile(file).use { zip ->
                if (zip.size() > MAX_LAYERS + 1) invalid()
                val entries = zip.entries().toList()
                if (entries.size > MAX_LAYERS + 1 || entries.map { it.name }.toSet().size != entries.size) invalid()
                val json = zip.getEntry("project.json") ?: invalid()
                if (json.size !in 1..MAX_JSON) invalid()
                val root = JSONObject(zip.getInputStream(json).use { it.readLimited(MAX_JSON) }.toString(Charsets.UTF_8))
                if (root.getInt("schema") != SCHEMA) throw IOException("Unsupported TRACERR project version.")
                val width = root.getInt("width")
                val height = root.getInt("height")
                checkDimensions(width, height)
                val records = root.getJSONArray("layers")
                if (records.length() > MAX_LAYERS) invalid()
                val selected = root.getInt("selected")
                val photo = root.getInt("photo")
                if (selected !in -1 until records.length() || photo !in -1 until records.length()) invalid()
                val allowed = mutableSetOf("project.json")
                var bytes = width.toLong() * height * 4
                val layers = ArrayList<DrawingLayer>()
                for (index in 0 until records.length()) {
                    val item = records.getJSONObject(index)
                    val name = item.getString("name")
                    val opacity = item.getInt("opacity")
                    if (name.length !in 1..80 || opacity !in 0..100) invalid()
                    var placement = LayerPlacement()
                    val raster = if (item.has("path")) {
                        val path = item.getString("path")
                        if (path != "layers/${index + 1}.png" || !allowed.add(path)) invalid()
                        val x = item.getInt("x")
                        val y = item.getInt("y")
                        val w = item.getInt("width")
                        val h = item.getInt("height")
                        if (x !in 0 until width || y !in 0 until height || w !in 1..(width - x) || h !in 1..(height - y)) invalid()
                        bytes += 4L * w * h
                        checkMemory(bytes)
                        val entry = zip.getEntry(path) ?: invalid()
                        if (entry.size !in 1..(4L * w * h + 1024 * 1024)) invalid()
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
                        if (options.outWidth != w || options.outHeight != h || options.outMimeType != "image/png") invalid()
                        val bitmap = zip.getInputStream(entry).use {
                            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                                inPreferredConfig = Bitmap.Config.ARGB_8888
                                inMutable = true
                            })
                        } ?: invalid()
                        decoded.add(bitmap)
                        bitmap.density = Bitmap.DENSITY_NONE
                        placement = LayerPlacement(x.toFloat(), y.toFloat())
                        RasterLayer(w, h, bitmap)
                    } else RasterLayer(width, height)
                    layers.add(DrawingLayer(name, raster, visible = item.getBoolean("visible"),
                        opacity = opacity, locked = item.getBoolean("locked"),
                        exportIncluded = item.getBoolean("includeInPng"), placement = placement))
                }
                if (entries.any { it.name !in allowed }) invalid()
                val w = root.getJSONObject("workspace")
                val state = ProjectWorkspace(w.getDouble("zoom").toFloat(), w.getDouble("angle").toFloat(),
                    w.getDouble("centerX").toFloat(), w.getDouble("centerY").toFloat(), w.getString("tool"), w.getInt("color"))
                OpenProject(DrawingDocument.restore(width, height, layers, selected, photo), state).also { decoded.clear() }
            }
        } catch (error: org.json.JSONException) {
            throw IOException("Invalid TRACERR project.", error)
        } finally {
            // A malformed later layer must not retain allocations from earlier layers.
            decoded.forEach { it.recycle() }
        }
    }

    private fun InputStream.readLimited(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (output.size() + count > limit) invalid()
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun checkDimensions(width: Int, height: Int) {
        if (width !in 1..8192 || height !in 1..8192 ||
            width.toLong() * height > Runtime.getRuntime().maxMemory() / 8
        ) invalid()
    }

    private fun checkMemory(bytes: Long) {
        if (bytes > Runtime.getRuntime().maxMemory() * 4 / 5) {
            throw IOException("The editable layer snapshot exceeds the project memory limit.")
        }
    }

    private fun invalid(): Nothing = throw IOException("Invalid or oversized TRACERR project.")
}
