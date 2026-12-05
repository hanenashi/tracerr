package io.github.hanenashi.tracerr

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.text.InputType
import android.text.TextWatcher
import android.text.Editable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var canvas: TracingView
    private lateinit var empty: TextView
    private lateinit var open: Button
    private lateinit var export: Button
    private lateinit var undo: Button
    private lateinit var redo: Button
    private lateinit var photo: Button
    private lateinit var layers: Button
    private lateinit var settings: Button
    private lateinit var pencil: Button
    private lateinit var eraser: Button
    private lateinit var picker: Button
    private lateinit var swatch: View
    private lateinit var size: Button
    private lateinit var angle: Button
    private lateinit var fit: Button
    private lateinit var toolBar: LinearLayout
    private lateinit var editBar: LinearLayout
    private var editReadout: TextView? = null

    private val swatchColor = GradientDrawable()
    private var busy = false
    private var unregisterEditBack: (() -> Unit)? = null
    private val preferences by lazy { getSharedPreferences("tracing", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        canvas = TracingView(this).apply {
            setBackgroundColor(0xff121416.toInt())
            previewOffset = preferences.getBoolean("previewOffset", true)
            historyTaps = preferences.getBoolean("historyTaps", true)
            immersiveTap = preferences.getBoolean("immersiveTap", true)
        }
        empty = TextView(this).apply {
            text = "Open a photo to start tracing"
            setTextColor(0xffe1e5e9.toInt())
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { choosePhoto() }
        }
        val stage = FrameLayout(this).apply {
            addView(canvas, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val top = toolbar()
        open = top.button("Open", "Open reference photo", ::choosePhoto)
        export = top.button("PNG", "Export transparent PNG", ::chooseExport)
        undo = top.button("Undo", "Undo edit", canvas::undo)
        redo = top.button("Redo", "Redo edit", canvas::redo)
        photo = top.button("Photo", "Toggle reference photo") {
            canvas.document?.let { doc ->
                doc.importedPhoto?.let { doc.setVisible(it, !it.visible) }
                updateDocument()
            }
        }
        layers = top.button("Layers", "Show layers", ::showLayers)
        settings = top.button("Settings", "Tracing settings", ::showSettings)

        val bottom = toolbar().also { toolBar = it }
        pencil = bottom.button("Pencil", "Pencil") { selectTool(TracingView.Tool.PENCIL) }
        eraser = bottom.button("Eraser", "Eraser") { selectTool(TracingView.Tool.ERASER) }
        picker = bottom.button("Pick", "Pick colour") { selectTool(TracingView.Tool.EYEDROPPER) }
        picker.setOnLongClickListener { showPickerSource(); true }
        swatch = FrameLayout(this).apply {
            val size = dp(22)
            addView(View(this@MainActivity).apply { background = swatchColor },
                FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            bottom.addView(this, LinearLayout.LayoutParams(dp(29), dp(48)))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        size = bottom.button("1 px", "Brush diameter in document pixels") { showSize() }
        angle = bottom.button("0°", "Reset rotation to zero") { canvas.rotateTo(0f) }
        angle.setOnLongClickListener { showAngles(); true }
        fit = bottom.button("Fit", "Fit canvas and reset rotation", canvas::fitAndReset)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isMotionEventSplittingEnabled = false
            setBackgroundColor(0xff1b1e21.toInt())
            addView(top, LinearLayout.LayoutParams(-1, dp(48)))
            addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bottom, LinearLayout.LayoutParams(-1, dp(48)))
            editBar = toolbar().apply { visibility = View.GONE }
            addView(editBar, LinearLayout.LayoutParams(-1, dp(48)))
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            }
            insets
        }
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        setContentView(root)
        canvas.onChanged = ::refresh
        canvas.onViewportChanged = ::refreshAngle
        canvas.onEditChanged = ::refreshEditBar
        canvas.onEditPreviewChanged = ::refreshEditReadout
        canvas.onSampled = {
            canvas.color = it
            selectTool(TracingView.Tool.PENCIL)
        }
        canvas.onCannotDraw = {
            notify(when {
                canvas.document?.selected == null -> "Add or select a drawing layer."
                canvas.document?.selected?.locked == true -> "Unlock the selected layer to edit it."
                canvas.document?.selected?.visible == false -> "Show the selected layer to draw on it."
                else -> "This layer needs more drawing memory."
            })
        }
        canvas.onEmptySample = { notify("Point at a nontransparent pixel in the chosen source.") }
        refresh()
    }

    private fun choosePhoto() {
        if (busy) return
        if (canvas.document != null) {
            AlertDialog.Builder(this)
                .setMessage("Replace the current photo and drawing?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open photo") { _, _ -> launchPhotoPicker() }
                .show()
        } else {
            launchPhotoPicker()
        }
    }

    private fun launchPhotoPicker() {
        launchPicker(OPEN_PHOTO, Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        })
    }

    private fun chooseExport() {
        launchPicker(EXPORT_PNG, Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/png"
            putExtra(Intent.EXTRA_TITLE, "tracerr.png")
        })
    }

    @Suppress("DEPRECATION")
    private fun launchPicker(request: Int, intent: Intent) {
        try {
            canvas.cancelInteraction()
            startActivityForResult(intent, request)
        } catch (_: android.content.ActivityNotFoundException) {
            notify("Android’s file picker is unavailable.")
        }
    }

    @Deprecated("Result handling for the platform document picker.")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (result != RESULT_OK || busy) return
        val uri = data?.data ?: return
        when (request) {
            OPEN_PHOTO -> openDocument(uri)
            EXPORT_PNG -> saveDocument(uri)
        }
    }

    private fun openDocument(uri: Uri) {
        val defaults = ImportDefaults(
            lockPhoto = preferences.getBoolean("lockPhoto", true),
            showPhoto = preferences.getBoolean("showPhoto", true),
            photoOpacity = preferences.getInt("photoOpacity", 20),
            addDrawingLayer = preferences.getBoolean("addDrawingLayer", true),
        )
        runFileOperation(
            operation = { DrawingDocument.open(contentResolver, uri, defaults) },
            onSuccess = {
                canvas.open(it)
                selectTool(TracingView.Tool.PENCIL)
            },
            failure = "Could not open the image.",
        )
    }

    private fun saveDocument(uri: Uri) {
        val doc = canvas.document ?: return
        runFileOperation(
            operation = { doc.export(contentResolver, uri) },
            onSuccess = { notify("PNG saved · ${doc.width} × ${doc.height}") },
            failure = "Could not save the PNG.",
        )
    }

    private fun <T> runFileOperation(operation: () -> T, onSuccess: (T) -> Unit, failure: String) {
        busy = true
        canvas.cancelInteraction()
        refresh()
        io.execute {
            val result = try {
                Result.success(operation())
            } catch (error: Exception) {
                Result.failure(error)
            } catch (_: OutOfMemoryError) {
                Result.failure(java.io.IOException("There isn’t enough memory for this image."))
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                busy = false
                result.fold(onSuccess) { error ->
                    notify((error as? java.io.IOException)?.message ?: failure)
                }
                refresh()
            }
        }
    }

    private fun showSize() {
        val content = dialogContent()
        content.slider("Diameter", "px", 1, 64, canvas.diameter) { value ->
            canvas.diameter = value
            refresh()
        }
        AlertDialog.Builder(this).setTitle("Brush size").setView(content)
            .setPositiveButton("Done", null).show()
    }

    private fun showPickerSource() {
        val sources = EyedropperLoupe.Source.entries
        AlertDialog.Builder(this).setTitle("Eyedropper source")
            .setSingleChoiceItems(sources.map { it.label }.toTypedArray(), canvas.pickerSource.ordinal) { dialog, selected ->
                canvas.pickerSource = sources[selected]
                selectTool(TracingView.Tool.EYEDROPPER)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showSettings() {
        val content = dialogContent()
        content.slider("Finger offset", "dp", 0, 96, canvas.offset) {
            canvas.offset = it
        }
        content.toggle("Preview offset strokes", canvas.previewOffset) {
            canvas.previewOffset = it
            preferences.edit().putBoolean("previewOffset", it).apply()
        }
        content.toggle("Two-finger undo and three-finger redo", canvas.historyTaps) {
            canvas.historyTaps = it
            preferences.edit().putBoolean("historyTaps", it).apply()
        }
        content.toggle("Four-finger interface toggle", canvas.immersiveTap) {
            canvas.immersiveTap = it
            preferences.edit().putBoolean("immersiveTap", it).apply()
        }
        val offsetDirection = Button(this).apply {
            isAllCaps = false
            fun update() { text = "Offset direction · ${canvas.offsetDirection.label()}" }
            update()
            setOnClickListener {
                val directions = TracingView.OffsetDirection.entries
                AlertDialog.Builder(this@MainActivity).setTitle("Offset direction")
                    .setSingleChoiceItems(directions.map { it.label() }.toTypedArray(), canvas.offsetDirection.ordinal) { dialog, which ->
                        canvas.offsetDirection = directions[which]
                        update()
                        dialog.dismiss()
                    }.show()
            }
        }
        content.addView(offsetDirection)
        content.addView(Switch(this).apply {
            text = "Rotation lock"
            isChecked = canvas.rotationLocked
            minHeight = dp(48)
            setOnCheckedChangeListener { _, checked ->
                canvas.rotationLocked = checked
                refresh()
            }
        })
        content.addView(TextView(this).apply {
            text = "New photo defaults"
            textSize = 16f
            setPadding(0, dp(12), 0, 0)
        })
        content.toggle("Lock photo", preferences.getBoolean("lockPhoto", true)) {
            preferences.edit().putBoolean("lockPhoto", it).apply()
        }
        content.toggle("Show photo", preferences.getBoolean("showPhoto", true)) {
            preferences.edit().putBoolean("showPhoto", it).apply()
        }
        content.slider("Photo opacity", "%", 0, 100, preferences.getInt("photoOpacity", 20)) {
            preferences.edit().putInt("photoOpacity", it).apply()
        }
        content.toggle("Add drawing layer", preferences.getBoolean("addDrawingLayer", true)) {
            preferences.edit().putBoolean("addDrawingLayer", it).apply()
        }
        val scroll = ScrollView(this).apply { addView(content) }
        AlertDialog.Builder(this).setTitle("Tracing settings").setView(scroll)
            .setPositiveButton("Done", null).show()
    }

    private fun updateDocument() {
        canvas.invalidate()
        refresh()
    }

    private fun showLayers() {
        val doc = canvas.document ?: return
        canvas.cancelInteraction()
        val content = dialogContent()
        val scroll = ScrollView(this).apply { addView(content) }
        lateinit var dialog: AlertDialog
        fun rebuild() {
            content.removeAllViews()
            val selected = doc.selected
            for (layer in doc.layers.asReversed()) {
                val row = toolbar()
                val image = android.widget.ImageView(this).apply {
                    setImageBitmap(layer.raster.content)
                    setBackgroundColor(0xff4b5055.toInt())
                    contentDescription = "Layer preview"
                }
                row.addView(image, LinearLayout.LayoutParams(dp(34), dp(34)))
                row.button(layer.name, "Select layer ${layer.name}") {
                    doc.select(layer)
                    updateDocument()
                    rebuild()
                }.mark(layer === selected)
                row.button(if (layer.visible) "◉" else "○", if (layer.visible) "Hide ${layer.name}" else "Show ${layer.name}") {
                    doc.setVisible(layer, !layer.visible)
                    updateDocument()
                    rebuild()
                }
                row.button(if (layer.locked) "🔒" else "🔓", if (layer.locked) "Unlock ${layer.name}" else "Lock ${layer.name}") {
                    doc.setLocked(layer, !layer.locked)
                    updateDocument()
                    rebuild()
                }
                content.addView(row)
            }
            if (selected != null) {
                val ordering = toolbar()
                val index = doc.layers.indexOf(selected)
                ordering.button("Up", "Move layer up") {
                    doc.reorder(selected, 1); updateDocument(); rebuild()
                }.isEnabled = index < doc.layers.lastIndex
                ordering.button("Down", "Move layer down") {
                    doc.reorder(selected, -1); updateDocument(); rebuild()
                }.isEnabled = index > 0
                ordering.button("Rename", "Rename selected layer") {
                    val name = EditText(this).apply { setSingleLine(); setText(selected.name) }
                    AlertDialog.Builder(this).setTitle("Layer name").setView(name)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Save") { _, _ ->
                            doc.rename(selected, name.text.toString()); updateDocument(); rebuild()
                        }.show()
                }
                content.addView(ordering)
                val editing = toolbar()
                editing.button("Opacity · ${selected.opacity}%", "Set layer opacity") {
                    var opacity = selected.opacity
                    val controls = dialogContent()
                    controls.slider("Opacity", "%", 0, 100, opacity) { opacity = it }
                    AlertDialog.Builder(this).setTitle(selected.name).setView(controls)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Apply") { _, _ ->
                            doc.setOpacity(selected, opacity); updateDocument(); rebuild()
                        }.show()
                }
                editing.button("Clear", "Clear selected layer") {
                    doc.clear(selected); updateDocument(); rebuild()
                }.isEnabled = !selected.locked && selected.raster.content != null
                editing.button("Delete", "Delete selected layer") {
                    doc.delete(selected); updateDocument(); rebuild()
                }.isEnabled = !selected.locked
                content.addView(editing)
                content.addView(Button(this).apply {
                    text = "Transform selected layer"
                    isEnabled = !selected.locked
                    setOnClickListener {
                        dialog.dismiss()
                        canvas.beginTransform(selected)
                    }
                })
                val mergeProblem = doc.mergeDownProblem(selected)
                content.addView(Button(this).apply {
                    text = "Merge down"
                    isEnabled = mergeProblem == null
                    setOnClickListener {
                        if (!doc.mergeDown(selected)) notify(doc.mergeDownProblem(selected) ?: "Could not allocate the merged layer.")
                        updateDocument()
                        rebuild()
                    }
                })
                if (mergeProblem != null && index > 0) {
                    content.addView(TextView(this).apply { text = mergeProblem; textSize = 12f })
                }
                content.toggle("Include in PNG", selected.exportIncluded) {
                    doc.setExportIncluded(selected, it)
                    updateDocument()
                    rebuild()
                }
            }
            val actions = toolbar()
            actions.button("Add layer", "Add drawing layer") { doc.add(); updateDocument(); rebuild() }
            actions.button("Crop canvas", "Crop canvas") {
                dialog.dismiss()
                canvas.beginCrop()
            }
            content.addView(actions)
            content.addView(Button(this).apply {
                text = "Resize image"
                setOnClickListener {
                    dialog.dismiss()
                    showImageResize(doc)
                }
            })
        }
        rebuild()
        dialog = AlertDialog.Builder(this).setTitle("Layers").setView(scroll)
            .setPositiveButton("Done", null).show()
    }

    private fun LinearLayout.toggle(label: String, initial: Boolean, update: (Boolean) -> Unit) {
        addView(Switch(this@MainActivity).apply {
            text = label
            isChecked = initial
            minHeight = dp(48)
            setOnCheckedChangeListener { _, value -> update(value) }
        })
    }

    private fun refreshEditBar() {
        val edit = canvas.edit
        if (edit == null) {
            unregisterEditBack?.invoke()
            unregisterEditBack = null
        } else if (Build.VERSION.SDK_INT >= 33 && unregisterEditBack == null) {
            val dispatcher = onBackInvokedDispatcher
            val callback = OnBackInvokedCallback { canvas.discardEdit() }
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            unregisterEditBack = { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
        editBar.removeAllViews()
        editReadout = null
        if (edit != null) {
            editReadout = TextView(this).apply {
                gravity = Gravity.CENTER
                textSize = 11f
                maxLines = 2
                editBar.addView(this, LinearLayout.LayoutParams(0, dp(48), 1.45f))
            }
            refreshEditReadout()
        }
        toolBar.visibility = if (edit == null) View.VISIBLE else View.GONE
        editBar.visibility = if (edit == null) View.GONE else View.VISIBLE
        when (edit) {
            is CanvasEdit.Transform -> {
                editBar.button("Scale", "Scale layer") { transformSlider(edit, scale = true) }
                editBar.button("Angle", "Rotate layer") { transformSlider(edit, scale = false) }
            }
            is CanvasEdit.Crop -> editBar.button("Bounds", "Set crop bounds in pixels") { showCropBounds(edit) }
            null -> Unit
        }
        if (edit != null) {
            editBar.button("Fit", "Fit canvas and reset viewport", canvas::fitAndReset)
            editBar.button("Apply", "Apply canvas edit") {
                if (!canvas.applyEdit()) notify("Choose valid bounds or an unlocked layer.")
            }
            editBar.button("Cancel", "Discard canvas edit", canvas::discardEdit)
        }
        refresh()
    }

    private fun refreshEditReadout() {
        editReadout?.text = when (val edit = canvas.edit) {
            is CanvasEdit.Crop -> "${edit.bounds.width()} × ${edit.bounds.height()} px"
            is CanvasEdit.Transform -> "X ${edit.placement.x.roundToInt()}  Y ${edit.placement.y.roundToInt()}"
            null -> ""
        }
    }

    private fun showImageResize(doc: DrawingDocument) {
        val content = dialogContent()
        val labels = arrayOf("Free", "Width drives height", "Height drives width")
        var mode = ResizeMode.FREE
        var updatingFields = false
        val modeButton = Button(this).apply { text = labels.first() }
        content.addView(modeButton)
        fun field(label: String, size: Int) = EditText(this).apply {
            contentDescription = label
            hint = label
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(size.toString())
            content.addView(TextView(this@MainActivity).apply { text = label })
            content.addView(this)
        }
        val width = field("Width (px)", doc.width)
        val height = field("Height (px)", doc.height)
        val readout = TextView(this)
        content.addView(readout)
        content.addView(TextView(this).apply {
            text = "Resamples every layer, including locked layers, using nearest-neighbour pixels."
            setPadding(0, dp(8), 0, 0)
        })
        val dialog = AlertDialog.Builder(this).setTitle("Resize image")
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton("Cancel", null).setPositiveButton("Resize", null).show()
        val accept = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fun dimensions() = ResizeDimensions.fromInputs(
            doc.width, doc.height, mode, width.text.toString().toIntOrNull(), height.text.toString().toIntOrNull(),
        )
        fun update() {
            if (updatingFields) return
            updatingFields = true
            val next = dimensions()
            if (mode == ResizeMode.WIDTH) height.setText(next?.height?.toString().orEmpty())
            if (mode == ResizeMode.HEIGHT) width.setText(next?.width?.toString().orEmpty())
            val problem = if (next != null) doc.resizeProblem(next) else "Enter positive pixel dimensions."
            readout.text = if (problem != null) problem else "${next?.width} × ${next?.height} px"
            accept.isEnabled = problem == null
            updatingFields = false
        }
        val listener = object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = update()
            override fun afterTextChanged(text: Editable?) = Unit
        }
        width.addTextChangedListener(listener)
        height.addTextChangedListener(listener)
        modeButton.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Resize proportions")
                .setSingleChoiceItems(labels, mode.ordinal) { chooser, index ->
                    mode = ResizeMode.entries[index]
                    modeButton.text = labels[index]
                    width.isEnabled = mode != ResizeMode.HEIGHT
                    height.isEnabled = mode != ResizeMode.WIDTH
                    chooser.dismiss()
                    update()
                }.show()
        }
        accept.setOnClickListener {
            val next = dimensions() ?: return@setOnClickListener
            if (doc.resize(next)) {
                canvas.syncBounds()
                updateDocument()
                dialog.dismiss()
            } else notify(doc.resizeProblem(next) ?: "There isn’t enough memory to resize this image.")
        }
        update()
    }

    private fun transformSlider(edit: CanvasEdit.Transform, scale: Boolean) {
        val before = edit.placement
        val content = dialogContent()
        if (scale) {
            content.slider("Uniform scale", "%", 5, 800, (before.scale * 100).roundToInt()) {
                edit.placement = edit.placement.copy(scale = it / 100f)
                canvas.invalidate()
            }
        } else {
            content.slider("Layer angle", "°", -180, 180, before.angle.roundToInt()) {
                edit.placement = edit.placement.copy(angle = it.toFloat())
                canvas.invalidate()
            }
        }
        val restore = {
            edit.placement = before
            canvas.invalidate()
        }
        AlertDialog.Builder(this).setTitle(edit.layer.name).setView(content)
            .setNegativeButton("Cancel") { _, _ -> restore() }
            .setOnCancelListener { restore() }
            .setPositiveButton("Done", null).show()
    }

    private fun showCropBounds(edit: CanvasEdit.Crop) {
        val content = dialogContent()
        val bounds = edit.bounds
        fun addField(label: String, initial: Int) = EditText(this).apply {
            hint = label
            contentDescription = label
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            setSingleLine()
            setText(initial.toString())
            content.addView(TextView(this@MainActivity).apply { text = label })
            content.addView(this)
        }
        val left = addField("Left (px)", bounds.left)
        val top = addField("Top (px)", bounds.top)
        val width = addField("Width (px)", bounds.width())
        val height = addField("Height (px)", bounds.height())
        val scroll = ScrollView(this).apply { addView(content) }
        val dialog = AlertDialog.Builder(this).setTitle("Canvas bounds").setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Preview", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val x = left.text.toString().toIntOrNull()
            val y = top.text.toString().toIntOrNull()
            val w = width.text.toString().toIntOrNull()
            val h = height.text.toString().toIntOrNull()
            if (x == null || x !in -32768..32767 || y == null || y !in -32768..32767 ||
                w == null || w !in 1..8192 || h == null || h !in 1..8192
            ) {
                notify("Enter a valid position and dimensions from 1 to 8192 px.")
            } else {
                if (x + w > 32768 || y + h > 32768) {
                    notify("The bounds extend beyond the supported document coordinates.")
                    return@setOnClickListener
                }
                edit.bounds = Rect(x, y, x + w, y + h)
                refreshEditReadout()
                canvas.invalidate()
                dialog.dismiss()
            }
        }
    }

    private fun showAngles() {
        PopupMenu(this, angle).apply {
            for (degrees in listOf(0, 90, 180, 270)) menu.add(0, degrees, degrees, "$degrees°")
            setOnMenuItemClickListener {
                canvas.rotateTo(it.itemId.toFloat())
                true
            }
            show()
        }
    }

    private fun selectTool(tool: TracingView.Tool) {
        canvas.tool = tool
        refresh()
    }

    private fun refresh() {
        val doc = canvas.document
        val active = doc != null && !busy
        canvas.isEnabled = active
        empty.isEnabled = !busy
        empty.text = if (busy) "Opening photo…" else "Open a photo to start tracing"
        empty.visibility = if (doc == null) View.VISIBLE else View.GONE
        val idle = !busy && canvas.edit == null
        open.isEnabled = idle
        export.isEnabled = active && idle
        undo.isEnabled = active && idle && doc?.canUndo == true
        redo.isEnabled = active && idle && doc?.canRedo == true
        for (control in listOf(layers, pencil, eraser, picker, size, angle, fit)) control.isEnabled = active && idle
        settings.isEnabled = idle
        photo.isEnabled = active && idle && doc?.importedPhoto != null
        photo.mark(doc?.importedPhoto?.visible == true)
        pencil.mark(canvas.tool == TracingView.Tool.PENCIL)
        eraser.mark(canvas.tool == TracingView.Tool.ERASER)
        picker.mark(canvas.tool == TracingView.Tool.EYEDROPPER)
        picker.contentDescription = "Pick colour · ${canvas.pickerSource.label}. Touch and hold to choose source."
        refreshAngle()
        angle.mark(canvas.rotationLocked)
        size.setLabel("${canvas.diameter} px")
        swatchColor.setColor(canvas.color)
        swatchColor.setStroke(dp(1), 0xffb9bfc4.toInt())
        swatch.contentDescription = "Selected colour #%06X".format(Locale.ROOT, canvas.color and 0xffffff)
    }

    private fun refreshAngle() {
        val degrees = Math.floorMod(canvas.angle.roundToInt(), 360)
        val label = "$degrees°"
        if (angle.text == label && angle.contentDescription.startsWith("$degrees degrees")) return
        angle.text = label
        angle.contentDescription = "$degrees degrees. Tap to reset. Touch and hold for angle choices."
    }

    private fun toolbar() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(2), 0, dp(2), 0)
    }

    private fun LinearLayout.button(label: String, description: String, action: () -> Unit): Button {
        return Button(this@MainActivity, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            contentDescription = description
            isAllCaps = false
            textSize = 12f
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(1), 0, dp(1), 0)
            setOnClickListener { action() }
            addView(this, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
    }

    private fun dialogContent() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(12), dp(24), dp(4))
    }

    private fun LinearLayout.slider(label: String, units: String, min: Int, max: Int, initial: Int, update: (Int) -> Unit) {
        val title = TextView(this@MainActivity).apply { text = "$label · $initial $units" }
        addView(title)
        addView(SeekBar(this@MainActivity).apply {
            this.max = max - min
            progress = initial - min
            contentDescription = label
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = progress + min
                    title.text = "$label · $value $units"
                    update(value)
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }, LinearLayout.LayoutParams(-1, dp(48)))
    }

    private fun Button.mark(selected: Boolean) {
        isSelected = selected
        if (isEnabled) setTextColor(if (selected) 0xfff3b366.toInt() else Color.WHITE)
        else setTextColor(0xff8a9095.toInt())
    }

    private fun Button.setLabel(label: String) {
        if (text != label) text = label
    }

    private fun TracingView.OffsetDirection.label() = name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercaseChar() }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun notify(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    @SuppressLint("GestureBackNavigation") // Android 13+ uses the callback registered during an edit.
    @Deprecated("Back handling on Android 12 and earlier.")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT < 33 && canvas.edit != null) canvas.discardEdit()
        else super.onBackPressed()
    }

    override fun onPause() {
        canvas.cancelInteraction()
        super.onPause()
    }

    override fun onDestroy() {
        unregisterEditBack?.invoke()
        io.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val OPEN_PHOTO = 1
        private const val EXPORT_PNG = 2
    }
}
