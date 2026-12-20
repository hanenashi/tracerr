package io.github.hanenashi.tracerr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class TracingTest {
    @Test
    fun editableProjectRoundTripPreservesCurrentCanvasLayersAndHistoryBoundary() = onUi { context ->
        val doc = reference(context)
        val photo = checkNotNull(doc.importedPhoto)
        val drawing = checkNotNull(doc.selected)
        doc.setVisible(photo, false)
        doc.rename(drawing, "Ink")
        assertTrue(doc.beginStroke(30, 20, 1, Color.GREEN))
        doc.finishStroke(true)
        doc.setOpacity(drawing, 70)
        doc.setLocked(drawing, true)
        assertTrue(doc.crop(Rect(10, 10, 50, 35)))
        val state = ProjectWorkspace(2f, 37f, 20f, 10f, "ERASER", Color.MAGENTA)
        val file = File.createTempFile("project-", ".tracerr", context.cacheDir)
        fun exportedPixels(document: DrawingDocument): IntArray {
            val bitmap = Bitmap.createBitmap(document.width, document.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.translate(-document.bounds.left.toFloat(), -document.bounds.top.toFloat())
            document.render(canvas, android.graphics.Paint(), exporting = true)
            return bitmap.pixels()
        }
        try {
            val revision = doc.revision
            ProjectFile.save(context.contentResolver, Uri.fromFile(file), context.cacheDir, doc, state)
            val loaded = ProjectFile.open(context.contentResolver, Uri.fromFile(file), context.cacheDir)
            assertEquals(state, loaded.workspace)
            assertEquals(40, loaded.document.width)
            assertEquals(25, loaded.document.height)
            assertEquals("Ink", loaded.document.selected?.name)
            assertEquals(70, loaded.document.selected?.opacity)
            assertTrue(loaded.document.selected?.locked == true)
            assertFalse(checkNotNull(loaded.document.importedPhoto).visible)
            assertFalse(checkNotNull(loaded.document.importedPhoto).exportIncluded)
            assertArrayEquals(exportedPixels(doc), exportedPixels(loaded.document))
            assertFalse(loaded.document.canUndo)
            assertEquals(revision, doc.revision)
            assertTrue(doc.canUndo)
            doc.undo()
            assertTrue(doc.revision != revision)
            doc.redo()
            assertEquals(revision, doc.revision)
            ProjectFile.save(context.contentResolver, Uri.fromFile(file), context.cacheDir, doc, state.copy(color = Color.BLUE))
            assertEquals(Color.BLUE, ProjectFile.open(context.contentResolver, Uri.fromFile(file), context.cacheDir).workspace.color)
            file.writeText("invalid")
            assertTrue(runCatching { ProjectFile.read(file) }.isFailure)
        } finally {
            file.delete()
        }
    }

    @Test
    fun projectBakePreservesTransformedLayerAppearanceWithinCrop() = onUi { context ->
        val doc = reference(context)
        val drawing = checkNotNull(doc.selected)
        val photo = checkNotNull(doc.importedPhoto)
        assertTrue(doc.beginStroke(18, 14, 5, Color.RED))
        doc.finishStroke(true)
        assertTrue(doc.transform(drawing, LayerPlacement(5f, -2f, 1.4f, 37f)))
        doc.setOpacity(drawing, 55)
        doc.setVisible(photo, false)
        doc.rename(drawing, "Transformed")
        assertTrue(doc.crop(Rect(5, 4, 47, 34)))
        val view = TracingView(context).apply {
            layout(0, 0, 360, 360)
            open(doc)
            rotateTo(37f)
            color = Color.BLUE
            tool = TracingView.Tool.ERASER
        }
        pinchAtCenter(view)
        val state = view.workspace()
        val file = File.createTempFile("transformed-", ".tracerr", context.cacheDir)
        fun render(document: DrawingDocument): IntArray {
            val bitmap = Bitmap.createBitmap(document.width, document.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.translate(-document.bounds.left.toFloat(), -document.bounds.top.toFloat())
            document.render(canvas, android.graphics.Paint().apply { isFilterBitmap = false })
            return bitmap.pixels().also { bitmap.recycle() }
        }
        try {
            val before = render(doc)
            ProjectFile.write(file, doc, state)
            val opened = ProjectFile.read(file)
            assertArrayEquals(before, render(opened.document))
            val reopened = TracingView(context).apply {
                layout(0, 0, 360, 360)
                open(opened.document)
                restoreWorkspace(opened.workspace)
            }
            val originalPoint = floatArrayOf(25.5f, 20.5f).also(view::documentToScreen)
            val reopenedPoint = floatArrayOf(20.5f, 16.5f).also(reopened::documentToScreen)
            assertArrayEquals(originalPoint, reopenedPoint, .03f)
            assertEquals(Color.BLUE, reopened.color)
            assertEquals(TracingView.Tool.ERASER, reopened.tool)
            assertFalse(opened.document.canUndo)
            assertEquals("Transformed", opened.document.selected?.name)
            assertFalse(checkNotNull(opened.document.importedPhoto).visible)
            assertTrue(opened.document.layers.all {
                val bounds = Rect(opened.document.bounds)
                bounds.contains(it.placement.extent(it.raster.width, it.raster.height))
            })
        } finally {
            file.delete()
        }
    }

    @Test
    fun oversizedProjectSnapshotFailsBeforeReplacingExistingFile() = onUi { context ->
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val layers = List(512) { index ->
            DrawingLayer("Layer $index", RasterLayer(256, 256, bitmap),
                placement = LayerPlacement(896f, 896f, 8f, 0f))
        }
        val doc = DrawingDocument.restore(2048, 2048, layers, 0, -1)
        val file = File.createTempFile("keep-", ".tracerr", context.cacheDir)
        try {
            file.writeText("existing contents")
            val failure = runCatching {
                ProjectFile.save(context.contentResolver, Uri.fromFile(file), context.cacheDir, doc, ProjectWorkspace())
            }.exceptionOrNull()
            assertTrue(failure is java.io.IOException)
            assertEquals("existing contents", file.readText())
            assertEquals(512, doc.layers.size)
        } finally {
            file.delete()
            bitmap.recycle()
        }
    }

    @Test
    fun projectIdentificationHandlesDamagedNamedFilesAndGenericProviderNames() = onUi { context ->
        val named = File.createTempFile("damaged-", ".TRACERR", context.cacheDir)
        val generic = File.createTempFile("archive-", ".bin", context.cacheDir)
        val image = File.createTempFile("image-", ".png", context.cacheDir)
        try {
            named.writeText("damaged project header")
            assertTrue(ProjectFile.matches(context.contentResolver, Uri.fromFile(named)))
            assertTrue(runCatching { ProjectFile.read(named) }.isFailure)
            ProjectFile.write(generic, reference(context), ProjectWorkspace())
            assertTrue(ProjectFile.matches(context.contentResolver, Uri.fromFile(generic)))
            image.outputStream().use {
                val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                bitmap.recycle()
            }
            assertFalse(ProjectFile.matches(context.contentResolver, Uri.fromFile(image)))
        } finally {
            named.delete()
            generic.delete()
            image.delete()
        }
    }

    @Test
    fun emptyLayerFillUsesCurrentBoundsAndPreservesExportAndHistory() = onUi { context ->
        val doc = reference(context)
        val photo = checkNotNull(doc.importedPhoto)
        val tracing = checkNotNull(doc.selected)
        assertTrue(doc.beginStroke(22, 18, 1, Color.RED))
        doc.finishStroke(true)
        assertTrue(doc.crop(Rect(10, 8, 40, 28)))
        val fill = doc.add()
        val previous = LayerPlacement(2f, 3f, 1.5f, 37f)
        assertTrue(doc.transform(fill, previous))
        val ink = 0xff8563a1.toInt()
        doc.setLocked(fill, true)
        assertFalse(doc.fill(fill, ink))
        doc.setLocked(fill, false)
        assertTrue(doc.fill(fill, ink))
        assertEquals(LayerPlacement(10f, 8f), fill.placement)
        assertEquals(30, fill.raster.width)
        assertEquals(20, fill.raster.height)
        assertTrue(fill.raster.bitmap.pixels().all { it == ink })
        assertFalse(doc.fill(fill, Color.WHITE))
        doc.undo()
        assertEquals(previous, fill.placement)
        assertEquals(null, fill.raster.content)
        doc.redo()
        assertTrue(fill.raster.bitmap.pixels().all { it == ink })
        doc.reorder(fill, -1)
        assertFalse(photo.exportIncluded)
        val file = File.createTempFile("fill-", ".png", context.cacheDir)
        val project = File.createTempFile("fill-", ".tracerr", context.cacheDir)
        try {
            doc.export(context.contentResolver, Uri.fromFile(file))
            var png = BitmapFactory.decodeFile(file.path)
            assertTrue(png.pixels().all { Color.alpha(it) == 255 })
            assertEquals(Color.RED, png.getPixel(12, 10))
            assertEquals(ink, png.getPixel(0, 0))
            doc.setExportIncluded(fill, false)
            doc.export(context.contentResolver, Uri.fromFile(file))
            png = BitmapFactory.decodeFile(file.path)
            assertEquals(Color.TRANSPARENT, png.getPixel(0, 0))
            assertEquals(Color.RED, png.getPixel(12, 10))
            doc.setExportIncluded(fill, true)
            ProjectFile.write(project, doc, ProjectWorkspace())
            val loaded = ProjectFile.read(project).document
            assertEquals(ink, loaded.selected?.pixel(0, 0))
            assertEquals(Color.RED, loaded.layers.first { it.name == tracing.name }.pixel(12, 10))
        } finally {
            file.delete()
            project.delete()
        }
    }

    @Test
    fun fillRejectsRetainedPixelsAndAllowsFullyErasedLayer() = onUi { context ->
        val doc = reference(context)
        val layer = checkNotNull(doc.selected)
        assertTrue(doc.beginStroke(0, 0, 1, Color.RED))
        doc.finishStroke(true)
        assertTrue(doc.crop(Rect(10, 10, 40, 30)))
        assertFalse(doc.fill(layer, Color.BLUE))
        assertTrue(doc.crop(Rect(0, 0, 60, 40)))
        assertTrue(doc.beginStroke(0, 0, 1, 0))
        doc.finishStroke(true)
        assertTrue(doc.fill(layer, Color.BLUE))
        doc.undo()
        assertTrue(layer.raster.isEmpty())
    }

    @Test
    fun bucketClosesOnlyGapsWithinConfiguredWidth() {
        val image = Bitmap.createBitmap(17, 17, Bitmap.Config.ARGB_8888)
        for (x in 3..13) {
            image.setPixel(x, 3, Color.BLACK)
            image.setPixel(x, 13, Color.BLACK)
        }
        for (y in 3..13) {
            image.setPixel(3, y, Color.BLACK)
            image.setPixel(13, y, Color.BLACK)
        }
        for (x in 7..9) image.setPixel(x, 3, Color.TRANSPARENT)
        fun region(gap: Int) = BucketFill.region(image, 8, 8, gap) { false }
        assertEquals(BucketFill.FILLED, region(0)[0])
        assertEquals(BucketFill.FILLED, region(2)[0])
        val closed = region(3)
        assertEquals(BucketFill.FILLED, closed[8 * 17 + 8])
        assertTrue(closed[0] != BucketFill.FILLED)
        assertTrue(closed[3 * 17 + 8] != BucketFill.FILLED)
        assertTrue(closed[4 * 17 + 3] != BucketFill.FILLED)
        assertEquals(Color.TRANSPARENT, image.getPixel(8, 3))
        image.recycle()
    }

    @Test
    fun bucketScanlinesMatchFourConnectedReferenceOnIrregularRegions() {
        val random = kotlin.random.Random(321)
        val width = 41
        val height = 29
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        repeat(40) {
            val colors = IntArray(width * height) { if (random.nextInt(4) == 0) Color.BLACK else Color.TRANSPARENT }
            bitmap.setPixels(colors, 0, width, 0, 0, width, height)
            val seed = random.nextInt(colors.size)
            val target = colors[seed]
            val visited = BooleanArray(colors.size)
            val queue = ArrayDeque<Int>()
            visited[seed] = true
            queue.add(seed)
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                val x = index % width
                val y = index / width
                for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val next = ny * width + nx
                    if (!visited[next] && colors[next] == target) {
                        visited[next] = true
                        queue.add(next)
                    }
                }
            }
            val actual = BucketFill.region(bitmap, seed % width, seed / width, 0) { false }
            for (index in colors.indices) assertEquals(visited[index], actual[index] == BucketFill.FILLED)
        }
        bitmap.recycle()
    }

    @Test
    fun bucketGapDragUpdatesClampsCancelsAndKeepsTapSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("tracing", Context.MODE_PRIVATE)
        val oldGap = prefs.getInt("bucketGap", 0)
        try {
            prefs.edit().putInt("bucketGap", 3).commit()
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val decor = activity.window.decorView
                    val view = decor.descendants().filterIsInstance<TracingView>().first()
                    val doc = reference(activity)
                    view.open(doc)
                    view.onChanged()
                    decor.descendants().first { it.contentDescription?.startsWith("Bucket fill ·") == true }.performClick()
                }
                scenario.onActivity { activity ->
                    val decor = activity.window.decorView
                    val gap = decor.descendants().filterIsInstance<android.widget.Button>()
                        .first { it.contentDescription?.startsWith("Bucket settings ·") == true }
                    val density = activity.resources.displayMetrics.density
                    val start = SystemClock.uptimeMillis()
                    fun event(action: Int, dx: Float = 0f) {
                        val motion = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                            gap.width / 2f + dx * density, gap.height / 2f, 0)
                        try { assertTrue(gap.dispatchTouchEvent(motion)) }
                        finally { motion.recycle() }
                    }
                    event(MotionEvent.ACTION_DOWN)
                    event(MotionEvent.ACTION_MOVE, 25f)
                    assertEquals("Gap 8px", gap.text)
                    assertEquals(3, prefs.getInt("bucketGap", 0))
                    event(MotionEvent.ACTION_UP, 25f)
                    assertEquals(8, prefs.getInt("bucketGap", 0))
                    event(MotionEvent.ACTION_DOWN)
                    event(MotionEvent.ACTION_MOVE, 150f)
                    assertEquals("Gap 20px", gap.text)
                    event(MotionEvent.ACTION_CANCEL)
                    assertEquals("Gap 8px", gap.text)
                    assertEquals(8, prefs.getInt("bucketGap", 0))
                    event(MotionEvent.ACTION_DOWN)
                    event(MotionEvent.ACTION_MOVE, -150f)
                    event(MotionEvent.ACTION_UP, -150f)
                    assertEquals("Gap 0px", gap.text)
                    assertEquals(0, prefs.getInt("bucketGap", 0))
                    event(MotionEvent.ACTION_DOWN)
                    event(MotionEvent.ACTION_UP)
                    assertTrue(decor.descendants().any { it.contentDescription == "Gap closure" })
                    val doc = decor.descendants().filterIsInstance<TracingView>().first().document
                    assertFalse(checkNotNull(doc).canUndo)
                }
            }
        } finally {
            prefs.edit().putInt("bucketGap", oldGap).commit()
        }
    }

    @Test
    fun liveBucketPreviewCancelsAndReleaseUsesLatestSeed() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var view: TracingView
            lateinit var doc: DrawingDocument
            lateinit var left: Contact
            lateinit var right: Contact
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                view = decor.descendants().filterIsInstance<TracingView>().first()
                val image = Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888)
                for (y in 0 until 20) image.setPixel(15, y, Color.BLACK)
                doc = DrawingDocument.restore(30, 20, listOf(DrawingLayer("Ink", RasterLayer(30, 20, image))), 0, -1)
                view.open(doc)
                view.offset = 0
                view.color = Color.RED
                view.onChanged()
                decor.descendants().first { it.contentDescription?.startsWith("Bucket fill ·") == true }.performClick()
                view.rotateTo(37f)
                val a = floatArrayOf(5.5f, 10.5f).also(view::documentToScreen)
                val b = floatArrayOf(24.5f, 10.5f).also(view::documentToScreen)
                left = Contact(7, a[0], a[1])
                right = Contact(7, b[0], b[1])
                send(view, MotionEvent.ACTION_DOWN, left)
            }
            fun await(condition: () -> Boolean) {
                repeat(100) {
                    var found = false
                    scenario.onActivity { found = condition() }
                    if (found) return
                    SystemClock.sleep(30)
                }
                throw AssertionError("Timed out waiting for bucket result")
            }
            await { view.bucketPreview != null }
            scenario.onActivity {
                assertEquals(Color.RED, view.bucketPreview?.raster?.content?.getPixel(5, 10))
                assertEquals(Color.TRANSPARENT, checkNotNull(doc.selected).pixel(5, 10))
                assertFalse(doc.canUndo)
                send(view, MotionEvent.ACTION_CANCEL, left)
                assertEquals(null, view.bucketPreview)
                assertFalse(doc.canUndo)
                // Release before the coalesced worker can compute the last seed.
                send(view, MotionEvent.ACTION_DOWN, left)
                send(view, MotionEvent.ACTION_MOVE, right)
                send(view, MotionEvent.ACTION_UP, right)
            }
            await { doc.canUndo }
            scenario.onActivity {
                assertEquals(Color.TRANSPARENT, checkNotNull(doc.selected).pixel(5, 10))
                assertEquals(Color.RED, checkNotNull(doc.selected).pixel(24, 10))
                assertEquals(null, view.bucketPreview)
                doc.undo()
                assertEquals(Color.TRANSPARENT, checkNotNull(doc.selected).pixel(24, 10))
                assertFalse(doc.canUndo)
            }
        }
    }

    @Test
    fun bucketClosesGapsAcrossMegapixelRegion() {
        val side = 1024
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint().apply { color = Color.BLACK }
        val canvas = Canvas(bitmap)
        canvas.drawRect(100f, 100f, 510f, 101f, paint)
        canvas.drawRect(522f, 100f, 901f, 101f, paint)
        canvas.drawRect(100f, 900f, 901f, 901f, paint)
        canvas.drawRect(100f, 100f, 101f, 901f, paint)
        canvas.drawRect(900f, 100f, 901f, 901f, paint)
        val result = BucketFill.region(bitmap, 500, 500, 12) { false }
        assertEquals(BucketFill.FILLED, result[500 * side + 500])
        assertTrue(result[0] != BucketFill.FILLED)
        assertTrue(result[100 * side + 515] != BucketFill.FILLED)
        bitmap.recycle()
    }

    @Test
    fun bucketUsesVisibleDrawingBoundaryAndCommitsOnlyTargetLayer() = onUi { context ->
        val photoRaster = Bitmap.createBitmap(15, 15, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
            setPixel(7, 7, Color.RED)
        }
        val lines = Bitmap.createBitmap(15, 15, Bitmap.Config.ARGB_8888)
        for (x in 3..11) {
            lines.setPixel(x, 3, Color.BLACK)
            lines.setPixel(x, 11, Color.BLACK)
        }
        for (y in 3..11) {
            lines.setPixel(3, y, Color.BLACK)
            lines.setPixel(11, y, Color.BLACK)
        }
        lines.setPixel(7, 3, Color.TRANSPARENT)
        val originalLines = lines.pixels()
        val photo = DrawingLayer("Photo", RasterLayer(15, 15, photoRaster), locked = true)
        val reference = DrawingLayer("Lines", RasterLayer(15, 15, lines), locked = true, exportIncluded = false)
        val target = DrawingLayer("Colour", RasterLayer(15, 15), opacity = 80)
        val doc = DrawingDocument.restore(15, 15, listOf(photo, reference, target), 2, 0)
        val pending = checkNotNull(doc.prepareBucket(target, 7, 7, Color.GREEN, BucketFill.Source.DRAWING, 1))
        assertEquals(null, target.raster.content)
        assertFalse(doc.canUndo)
        fun render(preview: DrawingDocument.BucketEdit? = null): IntArray {
            val frame = Bitmap.createBitmap(15, 15, Bitmap.Config.ARGB_8888)
            doc.render(Canvas(frame), android.graphics.Paint(), previewBucket = preview)
            return frame.pixels().also { frame.recycle() }
        }
        val candidate = render(pending)
        assertTrue(pending.commit())
        assertArrayEquals(candidate, render())
        assertEquals(Color.GREEN, target.pixel(7, 7))
        assertEquals(Color.TRANSPARENT, target.pixel(0, 0))
        assertEquals(Color.TRANSPARENT, target.pixel(7, 3))
        assertArrayEquals(originalLines, lines.pixels())
        assertEquals(Color.RED, photo.pixel(7, 7))
        assertEquals(80, target.opacity)
        doc.undo()
        assertEquals(null, target.raster.content)
        doc.redo()
        assertEquals(Color.GREEN, target.pixel(7, 7))
        val file = File.createTempFile("bucket-", ".tracerr", context.cacheDir)
        try {
            ProjectFile.write(file, doc, ProjectWorkspace())
            assertEquals(Color.GREEN, ProjectFile.read(file).document.selected?.pixel(7, 7))
        } finally { file.delete() }
    }

    @Test
    fun bucketExactColorNoOpLocksCancellationAndStalePreparation() = onUi { context ->
        val bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        for (y in 0 until 10) bitmap.setPixel(5, y, Color.BLUE)
        val layer = DrawingLayer("Ink", RasterLayer(10, 10, bitmap))
        val doc = DrawingDocument.restore(10, 10, listOf(layer), 0, -1)
        assertEquals(null, doc.prepareBucket(layer, 2, 2, Color.RED, BucketFill.Source.LAYER, 0))
        assertFalse(doc.canUndo)
        val pending = checkNotNull(doc.prepareBucket(layer, 2, 2, Color.GREEN, BucketFill.Source.LAYER, 0))
        doc.setLocked(layer, true)
        assertFalse(pending.commit())
        assertTrue(runCatching { doc.prepareBucket(layer, 2, 2, Color.GREEN, BucketFill.Source.LAYER, 0) }.isFailure)
        doc.undo()
        val revision = doc.revision
        var calls = 0
        assertTrue(runCatching {
            doc.prepareBucket(layer, 2, 2, Color.GREEN, BucketFill.Source.LAYER, 0) { ++calls > 4 }
        }.exceptionOrNull() is java.util.concurrent.CancellationException)
        assertEquals(revision, doc.revision)
        assertEquals(Color.RED, layer.pixel(2, 2))
        assertTrue(checkNotNull(doc.prepareBucket(layer, 2, 2, Color.GREEN, BucketFill.Source.LAYER, 0)).commit())
        assertEquals(Color.GREEN, layer.pixel(0, 0))
        assertEquals(Color.BLUE, layer.pixel(5, 2))
        assertEquals(Color.RED, layer.pixel(9, 0))
        doc.undo()
        assertEquals(Color.RED, layer.pixel(2, 2))
    }

    @Test
    fun bucketRetainsOffCanvasPixelsAndRestoresTransform() = onUi { context ->
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val placement = LayerPlacement(1f, 1f, 2f, 90f)
        val layer = DrawingLayer("Ink", RasterLayer(4, 4, bitmap), placement = placement)
        val doc = DrawingDocument.restore(20, 20, listOf(layer), 0, -1)
        assertTrue(doc.crop(Rect(8, 8, 17, 17)))
        val retained = layer.pixel(2, 2)
        assertEquals(Color.RED, retained)
        assertTrue(checkNotNull(doc.prepareBucket(layer, 12, 12, Color.GREEN, BucketFill.Source.LAYER, 0)).commit())
        assertEquals(Color.GREEN, layer.pixel(12, 12))
        assertEquals(retained, layer.pixel(2, 2))
        assertEquals(Color.TRANSPARENT, layer.pixel(18, 18))
        doc.undo()
        assertEquals(placement, layer.placement)
        assertEquals(Color.TRANSPARENT, layer.pixel(12, 12))
    }

    @Test
    fun bucketGestureUsesOffsetAndNeverFillsWithTwoFingers() = onUi { context ->
        val doc = reference(context)
        val view = TracingView(context).apply {
            layout(0, 0, 360, 360)
            open(doc)
            tool = TracingView.Tool.BUCKET
            offset = 20
            rotateTo(37f)
        }
        val received = ArrayList<Pair<Int, Int>>()
        view.onBucketRequested = { x, y -> received.add(x to y) }
        val target = floatArrayOf(30.5f, 20.5f).also(view::documentToScreen)
        tap(view, target[0], target[1] + 20 * context.resources.displayMetrics.density)
        assertEquals(listOf(30 to 20), received)
        val first = Contact(1, 140f, 150f)
        val second = Contact(2, 220f, 150f)
        send(view, MotionEvent.ACTION_DOWN, first)
        send(view, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
        send(view, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
        send(view, MotionEvent.ACTION_UP, first)
        assertEquals(1, received.size)
        send(view, MotionEvent.ACTION_DOWN, first)
        send(view, MotionEvent.ACTION_CANCEL, first)
        assertEquals(1, received.size)
        assertFalse(doc.canUndo)
    }

    @Test
    fun binaryRasterUndoAndRedoAcrossTileBoundaries() {
        val layer = RasterLayer(65, 65)
        val ink = 0xff4d3822.toInt()
        layer.begin(0, 0, 1, ink)
        layer.move(64, 64)
        layer.finish(commit = true)
        val expected = IntArray(65 * 65) { if (it / 65 == it % 65) ink else 0 }
        assertArrayEquals(expected, layer.bitmap.pixels())

        layer.begin(32, 32, 1, 0)
        layer.finish(commit = true)
        assertEquals(0, layer.bitmap.getPixel(32, 32))
        layer.undo()
        assertArrayEquals(expected, layer.bitmap.pixels())
        layer.begin(32, 32, 3, ink)
        layer.finish(commit = false)
        assertArrayEquals(expected, layer.bitmap.pixels())
        assertTrue("Cancelled strokes must preserve redo", layer.canRedo)
        layer.redo()
        assertEquals(0, layer.bitmap.getPixel(32, 32))
        layer.undo()
        layer.undo()
        assertTrue(layer.bitmap.pixels().all { it == 0 })
        layer.undo()
        layer.redo()
        assertArrayEquals(expected, layer.bitmap.pixels())
    }

    @Test
    fun maximumBrushDabsAndErasesAcrossTileBoundaries() {
        val layer = RasterLayer(320, 280)
        val footprint = BrushFootprint(200)
        val color = Color.RED
        layer.begin(150, 140, 200, color)
        layer.finish(commit = true)
        val expected = IntArray(320 * 280)
        for (row in footprint.left.indices) {
            val y = 140 + footprint.top + row
            for (x in 150 + footprint.left[row] until 150 + footprint.right[row]) {
                expected[y * 320 + x] = color
            }
        }
        assertArrayEquals(expected, layer.bitmap.pixels())
        layer.begin(150, 140, 200, 0)
        layer.finish(commit = true)
        assertTrue(layer.bitmap.pixels().all { it == 0 })
        layer.undo()
        assertArrayEquals(expected, layer.bitmap.pixels())
        layer.begin(-50, 0, 200, Color.BLUE)
        layer.move(10, 5)
        layer.finish(commit = false)
        assertArrayEquals(expected, layer.bitmap.pixels())
    }

    @Test
    fun viewportMapsTheSameDocumentPointDuringPanZoomAndRotation() {
        val viewport = Viewport()
        val mapped = FloatArray(2)
        viewport.fit(1f, 200, 160, 80, 60)
        viewport.toDocument(77f, 71f, mapped)
        val original = mapped.copyOf()
        viewport.gesture(77f, 71f, 92f, 63f, 3f, 37f, 1f)
        viewport.toDocument(92f, 63f, mapped)
        assertArrayEquals(original, mapped, .0001f)
        assertEquals(37f, viewport.angle, .0001f)
        viewport.rotateTo(90f, 92f, 63f)
        viewport.toDocument(92f, 63f, mapped)
        assertArrayEquals(original, mapped, .0001f)
        assertEquals(90f, viewport.angle, .0001f)
    }

    @Test
    fun canvasPicksOriginalColourAndExportsUnrotatedDrawing() = onUi { context ->
        val doc = reference(context)
        val view = TracingView(context)
        view.layout(0, 0, 360, 360)
        view.open(doc)
        val samples = mutableListOf<Int>()
        view.onSampled = { samples.add(it) }
        view.tool = TracingView.Tool.EYEDROPPER
        for (opacity in listOf(30, 100)) {
            doc.setOpacity(checkNotNull(doc.importedPhoto), opacity)
            tap(view, 180f, 180f)
        }
        assertEquals(listOf(REFERENCE_COLOUR, REFERENCE_COLOUR), samples)

        view.tool = TracingView.Tool.PENCIL
        view.color = REFERENCE_COLOUR
        view.diameter = 2
        val offsetPx = 40 * context.resources.displayMetrics.density
        for (degrees in listOf(0f, 37f, 90f)) {
            if (degrees == 37f) {
                val previousScale = view.scale
                pinchAtCenter(view)
                assertTrue(view.scale > previousScale)
            }
            view.rotateTo(degrees)
            view.offset = if (degrees == 0f) 0 else 40
            view.offsetDirection = if (degrees == 90f) {
                TracingView.OffsetDirection.RIGHT
            } else {
                TracingView.OffsetDirection.ABOVE
            }
            // Test a document pixel center away from floating-point boundaries.
            val delta = view.scale * .5f
            val radians = Math.toRadians(degrees.toDouble())
            val x = 180f + (delta * (kotlin.math.cos(radians) - kotlin.math.sin(radians))).toFloat()
            val y = 180f + (delta * (kotlin.math.sin(radians) + kotlin.math.cos(radians))).toFloat()
            when (degrees) {
                37f -> tap(view, x, y + offsetPx)
                90f -> tap(view, x - offsetPx, y)
                else -> tap(view, x, y)
            }
            val expected = IntArray(doc.width * doc.height) { index ->
                if (index / doc.width in 20..21 && index % doc.width in 30..31) REFERENCE_COLOUR else 0
            }
            assertArrayEquals(expected, checkNotNull(doc.selected).raster.bitmap.pixels())
            if (degrees != 90f) view.undo()
        }
        val drawing = checkNotNull(doc.selected).raster.bitmap.pixels()
        pinchAtCenter(view)
        assertArrayEquals(drawing, checkNotNull(doc.selected).raster.bitmap.pixels())
        val output = File.createTempFile("tracerr-export-", ".png", context.cacheDir)
        try {
            doc.export(context.contentResolver, Uri.fromFile(output))
            val png = BitmapFactory.decodeFile(output.path)
            assertEquals(60, png.width)
            assertEquals(40, png.height)
            assertArrayEquals(checkNotNull(doc.selected).raster.bitmap.pixels(), png.pixels())
            assertEquals(0, png.getPixel(0, 0))
        } finally {
            output.delete()
        }
    }

    @Test
    fun multitouchCancelsFingerStrokeAndKeepsRemainingFingerFromMarking() = onUi { context ->
        val doc = reference(context)
        val view = TracingView(context)
        view.layout(0, 0, 360, 360)
        view.open(doc)

        val initialScale = view.scale
        val first = Contact(11, 140f, 170f)
        val second = Contact(7, 220f, 170f)
        send(view, MotionEvent.ACTION_DOWN, first)
        send(view, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
        val movedFirst = first.copy(x = 115f, y = 135f)
        val movedSecond = second.copy(x = 236f, y = 214f)
        send(view, MotionEvent.ACTION_MOVE, movedFirst, movedSecond)
        send(view, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), movedFirst, movedSecond)
        send(view, MotionEvent.ACTION_MOVE, movedFirst.copy(x = 180f, y = 180f))
        send(view, MotionEvent.ACTION_UP, movedFirst.copy(x = 180f, y = 180f))
        assertTrue(view.scale > initialScale)
        assertTrue(abs(view.angle) > 20f)
        assertFalse(doc.canUndo)
        assertTrue(checkNotNull(doc.selected).raster.bitmap.pixels().all { it == 0 })

        view.rotationLocked = true
        val angle = view.angle
        send(view, MotionEvent.ACTION_DOWN, first)
        send(view, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
        send(view, MotionEvent.ACTION_MOVE, movedFirst, movedSecond)
        send(view, MotionEvent.ACTION_CANCEL, movedFirst, movedSecond)
        assertEquals(angle, view.angle, .0001f)
        assertTrue(checkNotNull(doc.selected).raster.bitmap.pixels().all { it == 0 })
    }

    @Test
    fun layersExportIndependentlyOfLocksAndUndoInDocumentOrder() = onUi { context ->
        val doc = reference(context)
        val photo = checkNotNull(doc.importedPhoto)
        val lower = checkNotNull(doc.selected)
        assertTrue(photo.locked)
        assertEquals(20, photo.opacity)
        assertFalse(photo.exportIncluded)
        doc.select(photo)
        assertFalse(doc.beginStroke(0, 0, 1, Color.BLACK))
        assertFalse(doc.clear(photo))
        assertFalse(doc.delete(photo))
        doc.select(lower)
        assertTrue(doc.beginStroke(0, 0, 1, Color.BLUE))
        doc.finishStroke(true)
        val upper = doc.add()
        doc.rename(upper, "Outline")
        assertEquals("Outline", upper.name)
        assertTrue(doc.beginStroke(0, 0, 1, Color.RED))
        doc.finishStroke(true)
        doc.setLocked(upper, true)
        doc.setOpacity(upper, 50)
        val output = File.createTempFile("tracerr-layers-", ".png", context.cacheDir)
        fun exported(): Bitmap {
            doc.export(context.contentResolver, Uri.fromFile(output))
            return BitmapFactory.decodeFile(output.path)
        }
        try {
            val composed = exported()
            assertEquals(0, composed.getPixel(1, 0))
            val mixed = composed.getPixel(0, 0)
            assertTrue(Color.red(mixed) in 127..129 && Color.blue(mixed) in 126..128)
            doc.reorder(upper, -1)
            assertEquals(Color.BLUE, exported().getPixel(0, 0))
            doc.undo()
            assertEquals(mixed, exported().getPixel(0, 0))
            doc.setVisible(upper, false)
            assertEquals(Color.BLUE, exported().getPixel(0, 0))
            doc.setExportIncluded(photo, true)
            assertTrue(exported().getPixel(1, 0) ushr 24 > 0)
            doc.setLocked(upper, false)
            assertTrue(doc.clear(upper))
            assertEquals(0, upper.pixel(0, 0))
            doc.undo()
            assertEquals(Color.RED, upper.pixel(0, 0))
            assertTrue(doc.delete(upper))
            doc.undo()
            assertTrue(upper in doc.layers)
        } finally {
            output.delete()
        }
    }

    @Test
    fun importDefaultsAreIndependentOfDocumentLayerSettings() = onUi { context ->
        val doc = reference(context, ImportDefaults(false, false, 72, false))
        val photo = checkNotNull(doc.selected)
        assertEquals(listOf(photo), doc.layers)
        assertFalse(photo.locked)
        assertFalse(photo.visible)
        assertEquals(72, photo.opacity)
        assertEquals(REFERENCE_COLOUR, photo.pixel(30, 20))
        doc.setVisible(photo, true)
        assertTrue(doc.beginStroke(30, 20, 1, 0))
        doc.finishStroke(true)
        assertEquals(0, photo.pixel(30, 20))
        doc.undo()
        assertEquals(REFERENCE_COLOUR, photo.pixel(30, 20))
    }

    @Test
    fun transformsAndCropPreservePixelsAndUndoIndependently() = onUi { context ->
        val doc = reference(context)
        val layer = checkNotNull(doc.selected)
        val photo = checkNotNull(doc.importedPhoto)
        assertFalse(doc.transform(photo, LayerPlacement(3f, 4f)))
        assertTrue(doc.beginStroke(30, 20, 1, Color.RED))
        doc.finishStroke(true)

        val view = TracingView(context)
        view.layout(0, 0, 360, 360)
        view.open(doc)
        view.beginTransform(layer)
        val placement = LayerPlacement(2f, 3f, 2f, 90f)
        (view.edit as CanvasEdit.Transform).placement = placement
        assertEquals(LayerPlacement(), layer.placement)
        view.discardEdit()
        assertEquals(Color.RED, layer.pixel(30, 20))
        view.beginTransform(layer)
        (view.edit as CanvasEdit.Transform).placement = placement
        assertTrue(view.applyEdit())
        assertEquals(Color.RED, layer.pixel(31, 24))
        assertEquals(0, layer.pixel(15, 12))
        assertEquals(Color.RED, layer.raster.bitmap.getPixel(30, 20))

        view.beginCrop()
        (view.edit as CanvasEdit.Crop).bounds = Rect(30, 23, 34, 27)
        assertEquals(60, doc.width)
        assertTrue(view.applyEdit())
        val output = File.createTempFile("tracerr-crop-", ".png", context.cacheDir)
        try {
            doc.export(context.contentResolver, Uri.fromFile(output))
            val png = BitmapFactory.decodeFile(output.path)
            assertEquals(4, png.width)
            assertEquals(4, png.height)
            assertEquals(Color.RED, png.getPixel(1, 1))
            assertEquals(0, png.getPixel(3, 3))
        } finally {
            output.delete()
        }

        assertTrue(doc.beginStroke(33, 26, 1, Color.BLUE))
        doc.moveStroke(39, 26)
        doc.finishStroke(true)
        assertEquals(Color.BLUE, layer.pixel(33, 26))
        assertEquals(0, layer.pixel(34, 26))
        assertEquals(Color.RED, layer.pixel(31, 24))
        doc.undo()
        assertEquals(placement, layer.placement)
        assertEquals(0, layer.pixel(33, 26))
        doc.redo()
        assertEquals(Color.BLUE, layer.pixel(33, 26))
        doc.undo()
        doc.undo()
        assertEquals(60, doc.width)
        assertEquals(Color.RED, layer.pixel(31, 24))
        doc.undo()
        assertEquals(Color.RED, layer.pixel(30, 20))
    }

    @Test
    fun offsetPreviewCanBeCancelledAndQuickTapsStillPlaceDots() = onUi { context ->
        val doc = reference(context)
        val view = TracingView(context)
        view.layout(0, 0, 360, 360)
        view.open(doc)
        view.offset = 20
        val offsetPx = 20 * context.resources.displayMetrics.density
        val pixel = Contact(0, 180f + view.scale / 2, 180f + view.scale / 2 + offsetPx)
        val layer = checkNotNull(doc.selected)

        send(view, MotionEvent.ACTION_DOWN, pixel)
        assertEquals(0, layer.pixel(30, 20))
        send(view, MotionEvent.ACTION_CANCEL, pixel)
        assertFalse(doc.canUndo)
        send(view, MotionEvent.ACTION_DOWN, pixel)
        send(view, MotionEvent.ACTION_UP, pixel, elapsed = android.view.ViewConfiguration.getLongPressTimeout().toLong())
        assertFalse(doc.canUndo)
        assertEquals(0, layer.pixel(30, 20))

        tap(view, pixel.x, pixel.y)
        assertEquals(Color.BLACK, layer.pixel(30, 20))
        view.tool = TracingView.Tool.ERASER
        send(view, MotionEvent.ACTION_DOWN, pixel)
        assertEquals(Color.BLACK, layer.pixel(30, 20))
        tap(view, pixel.x, pixel.y)
        assertEquals(0, layer.pixel(30, 20))
        view.undo()
        assertEquals(Color.BLACK, layer.pixel(30, 20))

        view.tool = TracingView.Tool.PENCIL
        view.color = Color.RED
        send(view, MotionEvent.ACTION_DOWN, pixel)
        val moved = pixel.copy(x = pixel.x + 50)
        send(view, MotionEvent.ACTION_MOVE, moved)
        send(view, MotionEvent.ACTION_UP, moved)
        assertEquals(Color.BLACK, layer.pixel(30, 20))
        assertTrue(layer.raster.bitmap.pixels().any { it == Color.RED })
    }

    @Test
    fun liveLoupeAndReleaseAgreeAcrossSourceRotationZoomAndOffset() = onUi { context ->
        val doc = reference(context)
        val view = TracingView(context)
        view.layout(0, 0, 360, 360)
        view.open(doc)
        val drawing = checkNotNull(doc.selected)
        val photo = checkNotNull(doc.importedPhoto)
        assertTrue(doc.beginStroke(30, 20, 1, Color.GREEN))
        doc.finishStroke(true)
        doc.setLocked(drawing, true)
        doc.setVisible(photo, false)
        view.tool = TracingView.Tool.EYEDROPPER
        view.offset = 70
        view.pickerOffset = 20
        view.offsetDirection = TracingView.OffsetDirection.LEFT
        view.pickerOffsetDirection = TracingView.OffsetDirection.RIGHT
        pinchAtCenter(view)
        view.rotateTo(37f)
        val delta = view.scale / 2f
        val rad = Math.toRadians(37.0)
        val x = 180f + (delta * (kotlin.math.cos(rad) - kotlin.math.sin(rad))).toFloat()
        val y = 180f + (delta * (kotlin.math.sin(rad) + kotlin.math.cos(rad))).toFloat()
        val finger = Contact(0, x - (20 * context.resources.displayMetrics.density), y)
        var committed: Int? = null
        view.onSampled = { committed = it }
        val destination = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888)
        for ((source, expected) in listOf(
            EyedropperLoupe.Source.PHOTO to REFERENCE_COLOUR,
            EyedropperLoupe.Source.SELECTED to Color.GREEN,
            EyedropperLoupe.Source.COMPOSITE to Color.GREEN,
        )) {
            view.pickerSource = source
            send(view, MotionEvent.ACTION_DOWN, finger.copy(x = finger.x - 20f))
            send(view, MotionEvent.ACTION_MOVE, finger)
            assertEquals(expected, view.previewedColour)
            view.draw(Canvas(destination))
            send(view, MotionEvent.ACTION_UP, finger)
            assertEquals(expected, committed)
            assertEquals(null, view.previewedColour)
        }
        assertFalse(doc.canRedo)
        assertEquals(Color.GREEN, drawing.pixel(30, 20))
        doc.undo()
        assertTrue(photo.visible)
    }

    @Test
    fun pickerAreaUsesAlphaWeightedSourcePixelsAndClippedEdges() = onUi { context ->
        val bitmap = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888)
        bitmap.setPixel(0, 0, Color.RED)
        bitmap.setPixel(1, 0, Color.argb(128, 0, 0, 255))
        val layer = DrawingLayer("Source", RasterLayer(3, 3, bitmap), visible = false, locked = true)
        val doc = DrawingDocument.restore(3, 3, listOf(layer), 0, 0)
        val loupe = EyedropperLoupe(context.resources.displayMetrics.density)
        loupe.update(doc, EyedropperLoupe.Source.PHOTO, .5f, .5f, 1)
        assertEquals(Color.RED, loupe.colour)
        loupe.update(doc, EyedropperLoupe.Source.PHOTO, .5f, .5f, 3)
        assertEquals(Color.rgb(170, 0, 85), loupe.colour)
        loupe.update(doc, EyedropperLoupe.Source.PHOTO, .5f, .5f, 5)
        assertEquals(Color.rgb(170, 0, 85), loupe.colour)
        loupe.update(doc, EyedropperLoupe.Source.COMPOSITE, .5f, .5f, 5)
        assertEquals(null, loupe.colour)
        assertFalse(doc.canUndo)
    }

    @Test
    fun pickerRegionFollowsTransformedSourceGridAndViewport() = onUi { context ->
        val raster = Bitmap.createBitmap(5, 5, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val placement = LayerPlacement(10f, 12f, 2f, 37f)
        val layer = DrawingLayer("Photo", RasterLayer(5, 5, raster), locked = true, visible = false, placement = placement)
        val doc = DrawingDocument.restore(40, 40, listOf(layer), 0, 0)
        val transform = android.graphics.Matrix()
        placement.writeMatrix(transform, 5, 5)
        val target = floatArrayOf(2.5f, 2.5f).also(transform::mapPoints)
        val viewport = android.graphics.Matrix().apply { setScale(3f, 3f); postRotate(19f); postTranslate(50f, 60f) }
        val loupe = EyedropperLoupe(context.resources.displayMetrics.density)
        for (size in listOf(1, 3, 5)) {
            loupe.update(doc, EyedropperLoupe.Source.PHOTO, target[0], target[1], size)
            assertEquals(Color.GREEN, loupe.colour)
            val low = (2 - size / 2).toFloat()
            val high = (3 + size / 2).toFloat()
            val expected = floatArrayOf(low, low, high, low, high, high, low, high)
            transform.mapPoints(expected)
            viewport.mapPoints(expected)
            val actual = FloatArray(8)
            assertTrue(loupe.mapSampleRegion(viewport, actual))
            assertArrayEquals(expected, actual, .01f)
        }
        loupe.clear()
        assertFalse(loupe.mapSampleRegion(viewport, FloatArray(8)))
        assertFalse(doc.canUndo)
    }

    @Test
    fun photoPaletteUsesActualSourceColoursWithinTheCurrentCanvas() = onUi { context ->
        val bitmap = Bitmap.createBitmap(6, 4, Bitmap.Config.ARGB_8888)
        for (y in 0 until 4) for (x in 0 until 6) {
            bitmap.setPixel(x, y, when {
                x < 2 -> Color.RED
                x < 4 -> Color.GREEN
                y < 2 -> Color.BLUE
                else -> Color.TRANSPARENT
            })
        }
        val photo = DrawingLayer("Photo", RasterLayer(6, 4, bitmap), visible = false, opacity = 5, locked = true, exportIncluded = false)
        val doc = DrawingDocument.restore(6, 4, listOf(photo), 0, 0)
        val all = PhotoPalette.extract(doc)
        assertEquals(listOf(Color.BLACK, Color.WHITE), all.take(2))
        assertEquals(setOf(Color.RED, Color.GREEN, Color.BLUE), all.drop(2).toSet())
        assertEquals(all, PhotoPalette.extract(doc))
        assertFalse(doc.canUndo)
        assertTrue(doc.crop(Rect(2, 0, 4, 4)))
        assertEquals(listOf(Color.BLACK, Color.WHITE, Color.GREEN), PhotoPalette.extract(doc))
        assertTrue(doc.crop(Rect(4, 2, 6, 4)))
        assertEquals(PhotoPalette.fallback, PhotoPalette.extract(doc))
        val gray = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff777777.toInt()) }
        val mono = DrawingDocument.restore(3, 3, listOf(DrawingLayer("Gray", RasterLayer(3, 3, gray))), 0, 0)
        assertEquals(listOf(Color.BLACK, Color.WHITE, 0xff777777.toInt()), PhotoPalette.extract(mono))
        assertEquals(PhotoPalette.fallback, PhotoPalette.extract(DrawingDocument.restore(3, 3, emptyList(), -1, -1)))
    }

    @Test
    fun originalPhotoInspectionChangesOnlyDisplay() = onUi { context ->
        val doc = reference(context)
        val photo = checkNotNull(doc.importedPhoto)
        val view = TracingView(context).apply { layout(0, 0, 360, 360); open(doc); rotateTo(37f) }
        val drawing = checkNotNull(doc.selected)
        assertTrue(doc.beginStroke(30, 20, 1, Color.RED))
        doc.finishStroke(true)
        doc.setVisible(photo, false)
        val revision = doc.revision
        val anchor = floatArrayOf(30.5f, 20.5f).also(view::documentToScreen)
        fun render(): IntArray {
            val frame = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(frame))
            return frame.pixels().also { frame.recycle() }
        }
        val before = render()
        view.inspect(photo, true)
        val inspected = render()
        assertTrue(inspected.any { it == REFERENCE_COLOUR })
        assertFalse(inspected.any { it == Color.RED })
        tap(view, anchor[0], anchor[1])
        assertEquals(revision, doc.revision)
        assertFalse(photo.visible)
        assertEquals(20, photo.opacity)
        assertEquals(drawing, doc.selected)
        view.endInspection()
        assertArrayEquals(before, render())
        assertArrayEquals(anchor, floatArrayOf(30.5f, 20.5f).also(view::documentToScreen), .001f)
    }

    @Test
    fun duplicateIsIndependentAndKeepsMetadataAndReferenceIdentity() = onUi { context ->
        val doc = reference(context)
        val photo = checkNotNull(doc.importedPhoto)
        doc.select(photo)
        assertTrue(doc.duplicate(photo))
        val copy = checkNotNull(doc.selected)
        assertTrue(copy !== photo)
        assertEquals(photo, doc.importedPhoto)
        assertEquals(photo.locked, copy.locked)
        assertEquals(photo.opacity, copy.opacity)
        assertEquals(photo.exportIncluded, copy.exportIncluded)
        assertEquals(photo.placement, copy.placement)
        assertArrayEquals(photo.raster.bitmap.pixels(), copy.raster.bitmap.pixels())
        doc.undo()
        assertEquals(photo, doc.selected)
        assertFalse(copy in doc.layers)
        doc.redo()
        assertEquals(copy, doc.selected)
        doc.setLocked(copy, false)
        assertTrue(doc.beginStroke(30, 20, 1, Color.MAGENTA))
        doc.finishStroke(true)
        assertEquals(Color.MAGENTA, copy.pixel(30, 20))
        assertEquals(REFERENCE_COLOUR, photo.pixel(30, 20))
        val file = File.createTempFile("duplicate-", ".tracerr", context.cacheDir)
        try {
            ProjectFile.write(file, doc, ProjectWorkspace())
            val loaded = ProjectFile.read(file).document
            assertEquals("Photo", loaded.importedPhoto?.name)
            assertEquals("Photo copy", loaded.selected?.name)
            assertFalse(checkNotNull(loaded.selected).exportIncluded)
        } finally { file.delete() }
    }

    @Test
    fun soloLayerInspectionRestoresVisibilityAndDoesNotChangeHistory() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                val view = decor.descendants().filterIsInstance<TracingView>().first()
                val doc = reference(activity)
                val drawing = checkNotNull(doc.selected)
                val photo = checkNotNull(doc.importedPhoto)
                doc.setVisible(photo, false)
                view.open(doc)
                view.onChanged()
                val revision = doc.revision
                decor.descendants().first { it.contentDescription == "Show layers" }.performClick()
                decor.descendants().first { it.contentDescription == "Show Photo" }.performLongClick()
                assertEquals(photo, view.inspectionLayer)
                assertFalse(photo.visible)
                assertTrue(drawing.visible)
                assertEquals(revision, doc.revision)
                decor.descendants().first { it.contentDescription == "Exit layer solo" }.performClick()
                assertEquals(null, view.inspectionLayer)
                decor.descendants().first { it.contentDescription == "Hide Layer 1" }.performLongClick()
                assertEquals(drawing, view.inspectionLayer)
                decor.descendants().filterIsInstance<android.widget.Button>().first { it.text == "Close" }.performClick()
                assertEquals(null, view.inspectionLayer)
                assertEquals(revision, doc.revision)
            }
        }
    }

    @Test
    fun highZoomGridTracksDocumentEdgesWithoutChangingPixels() = onUi { context ->
        val bitmap = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val layer = DrawingLayer("Ink", RasterLayer(60, 40, bitmap))
        val doc = DrawingDocument.restore(60, 40, listOf(layer), 0, -1)
        val view = TracingView(context).apply { layout(0, 0, 360, 360); open(doc) }
        fun render(): IntArray {
            val frame = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(frame))
            return frame.pixels().also { frame.recycle() }
        }
        val atFit = render()
        view.pixelGrid = true
        assertArrayEquals(atFit, render())
        view.restoreWorkspace(ProjectWorkspace(zoom = 3f, angle = 37f, centerX = 30f, centerY = 20f))
        view.pixelGrid = false
        val moderateZoom = render()
        view.pixelGrid = true
        assertArrayEquals(moderateZoom, render())
        view.restoreWorkspace(ProjectWorkspace(zoom = 6f, angle = 37f, centerX = 30f, centerY = 20f))
        view.pixelGrid = false
        val before = render()
        val anchor = floatArrayOf(30f, 20.5f).also(view::documentToScreen)
        view.pixelGrid = true
        val after = render()
        assertFalse(before.contentEquals(after))
        // At a mapped pixel edge some neighboring screen pixels must contain the grid.
        val x = anchor[0].toInt()
        val y = anchor[1].toInt()
        assertTrue((-1..1).any { dy -> (-1..1).any { dx ->
            before[(y + dy) * 360 + x + dx] != after[(y + dy) * 360 + x + dx]
        } })
        val center = floatArrayOf(30.5f, 20.5f).also(view::documentToScreen)
        assertEquals(Color.WHITE, after[center[1].toInt() * 360 + center[0].toInt()])
        assertArrayEquals(anchor, floatArrayOf(30f, 20.5f).also(view::documentToScreen), .001f)
        // Navigation hides the grid, restoring it on release or cancellation.
        view.historyTaps = false
        view.immersiveTap = false
        val first = Contact(0, 120f, 180f)
        val second = Contact(1, 240f, 180f)
        repeat(2) { attempt ->
            send(view, MotionEvent.ACTION_DOWN, first)
            send(view, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
            assertArrayEquals(before, render())
            if (attempt == 0) {
                send(view, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
                send(view, MotionEvent.ACTION_UP, first)
            } else {
                send(view, MotionEvent.ACTION_CANCEL, first, second)
            }
            assertArrayEquals(after, render())
        }
        assertTrue(bitmap.pixels().all { it == Color.WHITE })
        assertFalse(doc.canUndo)
    }

    @Test
    fun recentColoursStayDistinctBoundedAndPersistPreviousSwap() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("recent-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        try {
            val recent = RecentColours(prefs)
            for (i in 0..10) recent.record(Color.rgb(i, 20, 30))
            assertEquals(8, recent.values.size)
            val current = Color.rgb(10, 20, 30)
            val previous = Color.rgb(9, 20, 30)
            assertEquals(previous, recent.previous(current))
            recent.applied(current, previous)
            assertEquals(current, recent.previous(previous))
            assertEquals(8, recent.values.distinct().size)
            assertEquals(recent.values, RecentColours(prefs).values)
        } finally { prefs.edit().clear().commit() }
    }

    @Test
    fun colourPanelAppliesHexAndPersistsOnlyExplicitPresetOverrides() = onUi { context ->
        val prefs = context.getSharedPreferences("test-colours", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val selections = mutableListOf<Int>()
        try {
            val panel = ColourPanel(context, prefs, Color.BLACK, { selections.add(it) })
            panel.descendants().filterIsInstance<android.widget.Button>().first { it.text == "Custom colour…" }.performClick()
            val hex = panel.descendants().filterIsInstance<android.widget.EditText>().first()
            val apply = panel.descendants().filterIsInstance<android.widget.Button>().first { it.text == "Apply colour" }
            hex.setText("#12AB34")
            assertTrue(selections.isEmpty())
            assertTrue(prefs.all.isEmpty())
            apply.performClick()
            assertEquals(listOf(Color.rgb(18, 171, 52)), selections)
            panel.descendants().filterIsInstance<android.widget.Button>().first { it.text == "Presets" }.performClick()
            val first = panel.descendants().first { it.contentDescription?.startsWith("Preset 1 ") == true }
            assertTrue(first.performLongClick())
            val reopened = ColourPanel(context, prefs, Color.WHITE, { selections.add(it) })
            reopened.descendants().first { it.contentDescription?.startsWith("Preset 1 ") == true }.performClick()
            assertEquals(listOf(Color.rgb(18, 171, 52), Color.rgb(18, 171, 52)), selections)
            for (invalid in listOf("bad", "+12345", "-00000", "#ABCDEF0")) {
                // The length filter truncates the final example, so test it without the filter.
                hex.filters = emptyArray()
                hex.setText(invalid)
                apply.performClick()
                assertTrue(first.performLongClick())
                assertEquals(2, selections.size)
                assertEquals(Color.rgb(18, 171, 52), prefs.getInt("colourPreset0", 0))
            }
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test
    fun drawingAndPickerOffsetsPersistIndependentlyAcrossActivityRestart() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("tracing", Context.MODE_PRIVATE)
        val oldDrawing = prefs.getInt("drawingOffset", 0)
        val oldPicker = prefs.getInt("pickerOffset", 0)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val decor = activity.window.decorView
                    decor.descendants().first { it.contentDescription == "Tracing settings" }.performClick()
                    decor.descendants().filterIsInstance<android.widget.SeekBar>()
                        .first { it.contentDescription == "Finger offset" }.apply { assertEquals(200, max); progress = 200 }
                    decor.descendants().filterIsInstance<android.widget.SeekBar>()
                        .first { it.contentDescription == "Eyedropper offset" }.apply { assertEquals(200, max); progress = 199 }
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val view = activity.window.decorView.descendants().filterIsInstance<TracingView>().first()
                    assertEquals(200, view.offset)
                    assertEquals(199, view.pickerOffset)
                    assertEquals(200, prefs.getInt("drawingOffset", 0))
                    assertEquals(199, prefs.getInt("pickerOffset", 0))
                }
            }
        } finally {
            prefs.edit().putInt("drawingOffset", oldDrawing).putInt("pickerOffset", oldPicker).commit()
        }
    }

    @Test
    fun cropHandlesFollowDocumentAxesAtArbitraryRotation() = onUi { context ->
        val doc = reference(context)
        val view = TracingView(context).apply { layout(0, 0, 640, 640); open(doc) }
        pinchAtCenter(view)
        view.rotateTo(37f)
        val initial = Rect(12, 8, 48, 32)
        for (handle in CanvasEdit.Crop.Handle.entries) {
            view.beginCrop()
            val crop = view.edit as CanvasEdit.Crop
            crop.bounds = Rect(initial)
            val start = floatArrayOf(handle.x(initial), handle.y(initial)).also(view::documentToScreen)
            val finish = floatArrayOf(handle.x(initial) + 2, handle.y(initial) + 3).also(view::documentToScreen)
            val id = Contact(0, start[0], start[1])
            send(view, MotionEvent.ACTION_DOWN, id)
            send(view, MotionEvent.ACTION_MOVE, id.copy(x = finish[0], y = finish[1]))
            send(view, MotionEvent.ACTION_UP, id.copy(x = finish[0], y = finish[1]))
            val expected = Rect(initial)
            if (handle == CanvasEdit.Crop.Handle.MOVE) expected.offset(2, 3)
            else {
                if (handle.horizontal < 0) expected.left += 2
                if (handle.horizontal > 0) expected.right += 2
                if (handle.vertical < 0) expected.top += 3
                if (handle.vertical > 0) expected.bottom += 3
            }
            assertEquals(handle.name, expected, crop.bounds)
            view.discardEdit()
            assertEquals(Rect(0, 0, 60, 40), doc.bounds)
        }
        view.beginCrop()
        val crop = view.edit as CanvasEdit.Crop
        crop.bounds = Rect(initial)
        val outside = Contact(0, 10f, 10f)
        val before = floatArrayOf(30f, 20f).also(view::documentToScreen)
        send(view, MotionEvent.ACTION_DOWN, outside)
        send(view, MotionEvent.ACTION_MOVE, outside.copy(x = 53f, y = 45f))
        send(view, MotionEvent.ACTION_UP, outside.copy(x = 53f, y = 45f))
        assertEquals(initial, crop.bounds)
        val after = floatArrayOf(30f, 20f).also(view::documentToScreen)
        assertEquals(before[0] + 43f, after[0], .005f)
        assertEquals(before[1] + 35f, after[1], .005f)
        assertTrue(view.applyEdit())
        assertArrayEquals(after, floatArrayOf(30f, 20f).also(view::documentToScreen), .005f)
        view.undo()
        assertEquals(Rect(0, 0, 60, 40), doc.bounds)
    }

    @Test
    fun resizeUsesCroppedRatioAndKeepsLockedAndRetainedLayersAligned() = onUi { context ->
        val doc = reference(context)
        val photo = checkNotNull(doc.importedPhoto)
        val layer = checkNotNull(doc.selected)
        assertTrue(doc.beginStroke(30, 20, 1, Color.RED))
        doc.finishStroke(true)
        assertTrue(doc.beginStroke(4, 4, 1, Color.GREEN))
        doc.finishStroke(true)
        assertTrue(doc.crop(Rect(10, 8, 50, 32)))
        assertEquals(ResizeDimensions(27, 16), ResizeDimensions.fromInputs(40, 24, ResizeMode.WIDTH, 27, 24))
        assertEquals(ResizeDimensions(52, 31), ResizeDimensions.fromInputs(40, 24, ResizeMode.HEIGHT, 40, 31))
        assertEquals(ResizeDimensions(3, 2), ResizeDimensions.fromInputs(40, 24, ResizeMode.FREE, 3, 2))
        assertFalse(doc.resize(ResizeDimensions(8192, 8192)))
        assertFalse(doc.resize(ResizeDimensions(0, 5)))
        assertTrue(doc.resize(ResizeDimensions(80, 48)))
        assertTrue(photo.locked)
        assertEquals(REFERENCE_COLOUR, photo.pixel(50, 32))
        assertEquals(Color.RED, layer.pixel(50, 32))
        assertEquals(Color.GREEN, layer.pixel(-2, 0))
        val file = File.createTempFile("tracerr-resize-", ".png", context.cacheDir)
        try {
            doc.export(context.contentResolver, Uri.fromFile(file))
            val png = BitmapFactory.decodeFile(file.path)
            assertEquals(80, png.width)
            assertEquals(48, png.height)
            assertEquals(Color.RED, png.getPixel(40, 24))
            assertEquals(0, png.getPixel(0, 0))
        } finally {
            file.delete()
        }
        doc.undo()
        assertEquals(Rect(10, 8, 50, 32), doc.bounds)
        assertEquals(Color.GREEN, layer.pixel(4, 4))
        doc.redo()
        assertEquals(Rect(10, 8, 90, 56), doc.bounds)
    }

    @Test
    fun mergeDownFlattensNormalAppearanceAndRestoresBothLayersOnUndo() = onUi { context ->
        val doc = reference(context)
        val bottom = checkNotNull(doc.selected)
        assertTrue(doc.beginStroke(30, 20, 1, Color.BLUE))
        doc.finishStroke(true)
        doc.setOpacity(bottom, 60)
        val top = doc.add()
        assertTrue(doc.beginStroke(30, 20, 1, Color.RED))
        doc.finishStroke(true)
        assertTrue(doc.beginStroke(9, 9, 1, Color.GREEN))
        doc.finishStroke(true)
        doc.setOpacity(top, 42)
        assertTrue(doc.transform(top, LayerPlacement(1f, 1f, 2f, 90f)))
        doc.setLocked(bottom, true)
        assertFalse(doc.mergeDown(top))
        doc.setLocked(bottom, false)
        doc.setVisible(top, false)
        assertFalse(doc.mergeDown(top))
        doc.setVisible(top, true)
        doc.setExportIncluded(top, false)
        assertFalse(doc.mergeDown(top))
        doc.setExportIncluded(top, true)
        assertTrue(doc.crop(Rect(29, 19, 33, 23)))
        fun pixels(): IntArray {
            val result = Bitmap.createBitmap(doc.width, doc.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            canvas.translate(-doc.bounds.left.toFloat(), -doc.bounds.top.toFloat())
            doc.render(canvas, android.graphics.Paint().apply { isFilterBitmap = false }, exporting = true)
            return result.pixels()
        }
        val before = pixels()
        assertTrue(doc.mergeDown(top))
        val merged = checkNotNull(doc.selected)
        assertTrue(merged !== top && merged !== bottom && merged.exportIncluded)
        assertEquals(100, merged.opacity)
        assertArrayEquals(before, pixels())
        assertTrue(merged.raster.width > doc.width)
        doc.undo()
        assertTrue(doc.selected === top)
        assertEquals(LayerPlacement(1f, 1f, 2f, 90f), top.placement)
        assertEquals(60, bottom.opacity)
        assertArrayEquals(before, pixels())
        doc.redo()
        assertArrayEquals(before, pixels())
    }

    @Test
    fun tapChordsResolveOnceAndActiveStrokeCancellationPreservesHistory() = onUi { context ->
        val doc = reference(context)
        val view = TracingView(context).apply { layout(0, 0, 360, 360); open(doc) }
        val layer = checkNotNull(doc.selected)
        assertTrue(doc.beginStroke(30, 20, 1, Color.RED))
        doc.finishStroke(true)
        var toggled = 0
        view.onToggleImmersive = { toggled++ }
        val fingers = arrayOf(Contact(5, 140f, 170f), Contact(7, 220f, 170f),
            Contact(2, 140f, 215f), Contact(9, 220f, 215f))

        fun chord(count: Int) {
            send(view, MotionEvent.ACTION_DOWN, fingers[0])
            for (size in 2..count) send(view,
                MotionEvent.ACTION_POINTER_DOWN or ((size - 1) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                *fingers.copyOfRange(0, size))
            for (size in count downTo 2) send(view,
                MotionEvent.ACTION_POINTER_UP or ((size - 1) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                *fingers.copyOfRange(0, size))
            send(view, MotionEvent.ACTION_UP, fingers[0])
        }
        chord(2)
        assertEquals(0, layer.pixel(30, 20))
        chord(3)
        assertEquals(Color.RED, layer.pixel(30, 20))
        chord(4)
        assertEquals(1, toggled)
        assertEquals(Color.RED, layer.pixel(30, 20))
        assertEquals(1, layer.raster.bitmap.pixels().count { it != 0 })

        send(view, MotionEvent.ACTION_DOWN, fingers[0])
        val moved = fingers[0].copy(y = fingers[0].y + 45f)
        send(view, MotionEvent.ACTION_MOVE, moved)
        assertTrue(layer.raster.bitmap.pixels().count { it != 0 } > 1)
        send(view, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), moved, fingers[1])
        send(view, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), moved, fingers[1])
        send(view, MotionEvent.ACTION_UP, moved)
        assertEquals(1, layer.raster.bitmap.pixels().count { it != 0 })
        assertEquals(Color.RED, layer.pixel(30, 20))
        view.tool = TracingView.Tool.EYEDROPPER
        chord(2)
        assertEquals(Color.RED, layer.pixel(30, 20))
        view.beginCrop()
        chord(4)
        assertEquals(1, toggled)
        assertEquals(Rect(0, 0, 60, 40), doc.bounds)
    }

    @Test
    fun overlaysAndImmersiveKeepArtworkAtTheSameScreenPoint() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var initial: FloatArray
            fun point(activity: MainActivity): FloatArray {
                val view = activity.window.decorView.descendants().filterIsInstance<TracingView>().first()
                val screen = floatArrayOf(30.5f, 20.5f).also(view::documentToScreen)
                val position = IntArray(2)
                view.getLocationOnScreen(position)
                return floatArrayOf(screen[0] + position[0], screen[1] + position[1])
            }
            fun click(activity: MainActivity, description: String) {
                val target = activity.window.decorView.descendants().first {
                    it.isShown && (it.contentDescription == description || (it as? android.widget.Button)?.text == description)
                }
                assertTrue(target.isEnabled)
                assertTrue("Visible control: $description", target.getGlobalVisibleRect(Rect()))
                assertTrue(target.performClick())
            }
            scenario.onActivity { activity ->
                val view = activity.window.decorView.descendants().filterIsInstance<TracingView>().first()
                view.open(reference(activity))
                view.onChanged()
                view.rotateTo(37f)
                initial = point(activity)
                click(activity, "Show layers")
            }
            scenario.onActivity { activity ->
                assertArrayEquals(initial, point(activity), .02f)
                click(activity, "Close")
                click(activity, "Tracing settings")
            }
            scenario.onActivity { activity ->
                assertArrayEquals(initial, point(activity), .02f)
                click(activity, "Close")
                click(activity, "Enter immersive mode")
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertArrayEquals(initial, point(activity), .02f)
                click(activity, "Restore controls")
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertArrayEquals(initial, point(activity), .02f)
            }
        }
    }

    @Test
    fun longLayerListKeepsEssentialActionsInReach() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                val view = decor.descendants().filterIsInstance<TracingView>().first()
                val doc = reference(activity)
                repeat(25) { doc.add() }
                view.open(doc)
                view.onChanged()
                decor.descendants().first { it.contentDescription == "Show layers" }.performClick()
            }
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                for (label in listOf("Add drawing layer", "Set layer opacity", "Fill layer")) {
                    val control = decor.descendants().first { it.contentDescription == label }
                    val rect = Rect()
                    assertTrue(label, control.getGlobalVisibleRect(rect))
                    assertEquals(label, control.height, rect.height())
                }
                val include = decor.descendants().filterIsInstance<android.widget.Switch>().first { it.text == "Include in PNG" }
                val visible = Rect()
                assertTrue(include.getGlobalVisibleRect(visible))
                assertEquals(include.height, visible.height())
            }
        }
    }

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (index in 0 until childCount) yieldAll(getChildAt(index).descendants())
        }
    }

    @Test
    fun liveSizePreviewUsesTheSamePixelsAsPencilAndEraser() = onUi { context ->
        val ink = 0xfff741ce.toInt()
        for ((diameter, angle) in listOf(1 to 0f, 5 to 37f, 8 to 90f, 199 to 0f, 200 to 37f)) {
            val doc = if (diameter > 64) {
                DrawingDocument.restore(320, 240, listOf(DrawingLayer("Ink", RasterLayer(320, 240))), 0, -1)
            } else reference(context)
            doc.importedPhoto?.let { doc.setVisible(it, false) }
            val layer = checkNotNull(doc.selected)
            val view = TracingView(context).apply { layout(0, 0, 480, 480); open(doc) }
            if (angle != 0f) pinchAtCenter(view)
            view.rotateTo(angle)
            val target = floatArrayOf(doc.width / 2f + .5f, doc.height / 2f + .5f).also(view::documentToScreen)
            view.tool = TracingView.Tool.EYEDROPPER
            tap(view, target[0], target[1])
            view.tool = TracingView.Tool.PENCIL
            view.diameter = diameter
            view.color = ink
            fun render(): IntArray {
                val frame = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(frame))
                return frame.pixels().also { frame.recycle() }
            }
            view.beginSizePreview()
            val preview = render()
            assertTrue(preview.any { it == ink })
            assertEquals(null, layer.raster.content)
            tap(view, target[0], target[1])
            assertEquals(null, layer.raster.content)
            view.endSizePreview()
            tap(view, target[0], target[1])
            assertArrayEquals("Diameter $diameter at $angle degrees", preview, render())

            view.tool = TracingView.Tool.ERASER
            assertEquals(1, view.diameter)
            view.diameter = diameter
            view.beginSizePreview()
            val erasePreview = render()
            view.endSizePreview()
            tap(view, target[0], target[1])
            val erased = render()
            assertTrue(layer.raster.bitmap.pixels().all { it == 0 })
            for (index in erased.indices) {
                assertEquals(preview[index] != erased[index], erasePreview[index] == 0xff42dce8.toInt())
            }
            view.undo()
            assertArrayEquals("Diameter $diameter at $angle degrees", preview, render())
            view.tool = TracingView.Tool.PENCIL
            assertEquals(diameter, view.diameter)
        }
    }

    private fun onUi(test: (Context) -> Unit) {
        val instrument = InstrumentationRegistry.getInstrumentation()
        var failure: Throwable? = null
        instrument.runOnMainSync {
            try {
                test(instrument.targetContext)
            } catch (error: Throwable) {
                failure = error
            }
        }
        failure?.let { throw it }
    }

    private fun reference(context: Context, defaults: ImportDefaults = ImportDefaults()): DrawingDocument {
        val file = File.createTempFile("tracerr-reference-", ".png", context.cacheDir)
        try {
            val photo = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888)
            photo.eraseColor(Color.WHITE)
            for (y in 19..21) for (x in 29..31) photo.setPixel(x, y, REFERENCE_COLOUR)
            file.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return DrawingDocument.open(context.contentResolver, Uri.fromFile(file), defaults)
        } finally {
            file.delete()
        }
    }

    private fun pinchAtCenter(view: TracingView) {
        val first = Contact(0, 140f, 180f)
        val second = Contact(1, 220f, 180f)
        send(view, MotionEvent.ACTION_DOWN, first)
        send(view, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
        send(view, MotionEvent.ACTION_MOVE, first.copy(x = 120f), second.copy(x = 240f))
        send(view, MotionEvent.ACTION_CANCEL, first, second)
    }

    private fun tap(view: TracingView, x: Float, y: Float) {
        val contact = Contact(0, x, y)
        send(view, MotionEvent.ACTION_DOWN, contact)
        send(view, MotionEvent.ACTION_UP, contact)
    }

    private fun send(view: TracingView, action: Int, vararg contacts: Contact, elapsed: Long = 0) {
        val time = SystemClock.uptimeMillis()
        val properties = contacts.map { contact ->
            MotionEvent.PointerProperties().apply {
                id = contact.id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }.toTypedArray()
        val coordinates = contacts.map { contact ->
            MotionEvent.PointerCoords().apply {
                x = contact.x
                y = contact.y
                pressure = 1f
                size = 1f
            }
        }.toTypedArray()
        val event = MotionEvent.obtain(time - elapsed, time, action, contacts.size, properties, coordinates,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try {
            assertTrue(view.onTouchEvent(event))
        } finally {
            event.recycle()
        }
    }

    private fun Bitmap.pixels() = IntArray(width * height).also {
        getPixels(it, 0, width, 0, 0, width, height)
    }

    private data class Contact(val id: Int, val x: Float, val y: Float)

    private companion object {
        const val REFERENCE_COLOUR = 0xff4d3822.toInt()
    }
}
