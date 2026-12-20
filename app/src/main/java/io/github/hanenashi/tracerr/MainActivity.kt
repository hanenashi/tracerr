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
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var canvas: TracingView
    private lateinit var empty: FrameLayout
    private lateinit var emptyHint: TextView
    private lateinit var open: Button
    private lateinit var canvasTools: Button
    private lateinit var undo: Button
    private lateinit var redo: Button
    private lateinit var photo: Button
    private lateinit var layers: Button
    private lateinit var settings: Button
    private lateinit var pencil: Button
    private lateinit var eraser: Button
    private lateinit var picker: Button
    private lateinit var bucket: Button
    private lateinit var swatch: View
    private lateinit var size: Button
    private lateinit var angle: Button
    private lateinit var fit: Button
    private lateinit var root: FrameLayout
    private lateinit var topScroll: HorizontalScrollView
    private lateinit var topBar: LinearLayout
    private lateinit var bottomScroll: HorizontalScrollView
    private lateinit var sampleSource: Button
    private lateinit var immersiveButton: Button
    private lateinit var restoreButton: Button
    private lateinit var panelHost: FrameLayout
    private var panel: LinearLayout? = null
    private var panelHeightDp = 500
    private val chromeInsets = Rect()
    private var keyboardInset = 0
    private var immersive = false
    private lateinit var editBar: LinearLayout
    private var editReadout: TextView? = null

    private val swatchColor = GradientDrawable()
    private var photoPalette = PhotoPalette.fallback
    private var busy = false
    private data class BucketRequest(
        val doc: DrawingDocument, val layer: DrawingLayer, val revision: Long,
        val x: Int, val y: Int, val color: Int, val source: BucketFill.Source, val gap: Int,
    )

    private var bucketCancellation: AtomicBoolean? = null
    private var desiredBucket: BucketRequest? = null
    private var runningBucket: BucketRequest? = null
    private var readyBucket: BucketRequest? = null
    private var preparedBucket: DrawingDocument.BucketEdit? = null
    private var commitBucket = false
    private var bucketProgress: AlertDialog? = null
    private val launchBucket = Runnable { launchBucketWork() }
    private val showBucketProgress = Runnable {
        if (commitBucket && desiredBucket != null && !isDestroyed && !isFinishing) bucketProgress?.show()
    }
    private var bucketGap = 0
    private var bucketSource = BucketFill.Source.LAYER
    private var pickerOpen = false
    private var projectUri: Uri? = null
    private var savedRevision = 0L
    private var afterSave: (() -> Unit)? = null
    private var unregisterBack: (() -> Unit)? = null
    private val preferences by lazy { getSharedPreferences("tracing", MODE_PRIVATE) }
    private val recentColours by lazy { RecentColours(preferences) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bucketGap = preferences.getInt("bucketGap", 0).coerceIn(0, BucketFill.MAX_GAP)
        bucketSource = BucketFill.Source.entries.getOrElse(preferences.getInt("bucketSource", 0)) { BucketFill.Source.LAYER }
        canvas = TracingView(
            this, preferences.getInt("pencilDiameter", 1), preferences.getInt("eraserDiameter", 1),
        ).apply {
            setBackgroundColor(0xff121416.toInt())
            previewOffset = preferences.getBoolean("previewOffset", true)
            pixelGrid = preferences.getBoolean("pixelGrid", false)
            offset = preferences.getInt("drawingOffset", 0).coerceIn(0, TracingView.MAX_OFFSET_DP)
            offsetDirection = TracingView.OffsetDirection.entries.getOrElse(preferences.getInt("drawingDirection", 0)) { TracingView.OffsetDirection.ABOVE }
            pickerOffset = preferences.getInt("pickerOffset", 0).coerceIn(0, TracingView.MAX_OFFSET_DP)
            pickerOffsetDirection = TracingView.OffsetDirection.entries.getOrElse(preferences.getInt("pickerDirection", 0)) { TracingView.OffsetDirection.ABOVE }
            pickerSize = preferences.getInt("pickerSize", 1).takeIf { it in listOf(1, 3, 5) } ?: 1
            historyTaps = preferences.getBoolean("historyTaps", true)
            immersiveTap = preferences.getBoolean("immersiveTap", true)
        }
        emptyHint = TextView(this).apply {
            text = "Tap to open a photo or project"

            setTextColor(0xffe1e5e9.toInt())
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setCompoundDrawablesWithIntrinsicBounds(null, ToolbarIcon(ToolbarIcon.Glyph.OPEN, 0xffb9bfc4.toInt(), dp(28)), null, null)
            compoundDrawablePadding = dp(12)
        }
        empty = FrameLayout(this).apply {
            addView(emptyHint, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            contentDescription = "Tap to open a photo or project"
            setOnClickListener { choosePhoto() }
        }
        val stage = FrameLayout(this).apply {
            addView(canvas, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        }
        val top = toolbar().also { topBar = it }
        open = top.iconButton(ToolbarIcon.Glyph.OPEN, "File actions", ::showFileMenu)
        canvasTools = top.iconButton(ToolbarIcon.Glyph.CANVAS, "Canvas tools", ::showCanvasTools)
        undo = top.iconButton(ToolbarIcon.Glyph.UNDO, "Undo edit", canvas::undo)
        redo = top.iconButton(ToolbarIcon.Glyph.REDO, "Redo edit", canvas::redo)
        photo = top.iconButton(ToolbarIcon.Glyph.PHOTO, "Toggle reference photo") {
            if (canvas.fullPhotoInspection) {
                endPhotoComparison()
            } else canvas.document?.let { doc ->
                doc.importedPhoto?.let { doc.setVisible(it, !it.visible) }
                updateDocument()
            }
        }
        enablePhotoComparison()
        layers = top.iconButton(ToolbarIcon.Glyph.LAYERS, "Show layers", ::showLayers)
        settings = top.iconButton(ToolbarIcon.Glyph.SETTINGS, "Tracing settings", ::showSettings)
        immersiveButton = top.iconButton(ToolbarIcon.Glyph.IMMERSIVE, "Enter immersive mode", ::toggleImmersive)

        val bottom = toolbar().apply { background = null }
        pencil = bottom.iconButton(ToolbarIcon.Glyph.PENCIL, "Pencil") { selectTool(TracingView.Tool.PENCIL) }
        eraser = bottom.iconButton(ToolbarIcon.Glyph.ERASER, "Eraser") { selectTool(TracingView.Tool.ERASER) }
        picker = bottom.iconButton(ToolbarIcon.Glyph.PICK, "Pick colour") { selectTool(TracingView.Tool.EYEDROPPER) }
        picker.setOnLongClickListener { showPickerSource(); true }
        bucket = bottom.iconButton(ToolbarIcon.Glyph.FILL, "Bucket fill") { selectTool(TracingView.Tool.BUCKET) }
        bucket.setOnLongClickListener { selectTool(TracingView.Tool.BUCKET); showBucketOptions(); true }
        swatch = FrameLayout(this).apply {
            val size = dp(22)
            addView(View(this@MainActivity).apply { background = swatchColor },
                FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            bottom.addView(this, LinearLayout.LayoutParams(dp(48), dp(48)))
            setOnClickListener {
                if (!busy && canvas.document != null && canvas.edit == null) showColour()
            }
            setOnLongClickListener {
                if (!busy && canvas.edit == null) {
                    recentColours.previous(canvas.color)?.let(::applyDrawingColour)
                }
                true
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        size = bottom.button("1 px", "Brush diameter in document pixels", ::showSize)
        enableValueDrag(size, { true }, { canvas.diameter }, { canvas.diameter = it },
            ::rememberDiameter, canvas::beginSizePreview, canvas::endSizePreview)
        sampleSource = bottom.button("Photo", "Eyedropper source") {
            if (canvas.tool == TracingView.Tool.BUCKET) showBucketOptions() else showPickerSource()
        }
        enableValueDrag(sampleSource, { canvas.tool == TracingView.Tool.BUCKET }, { bucketGap },
            { bucketGap = it.coerceIn(0, BucketFill.MAX_GAP) },
            { preferences.edit().putInt("bucketGap", bucketGap).apply() })
        angle = bottom.button("0°", "Reset rotation to zero") { canvas.rotateTo(0f) }
        angle.setOnLongClickListener { showAngles(); true }
        fit = bottom.iconButton(ToolbarIcon.Glyph.FIT, "Fit canvas and reset rotation", canvas::fitAndReset)

        topScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            background = capsule()
            topBar.background = null
            clipToOutline = true
            isClickable = true
            addView(topBar, FrameLayout.LayoutParams(dp(8 * 48 + 4), dp(48)))
        }
        for (index in 0 until bottom.childCount) {
            val control = bottom.getChildAt(index)
            val params = control.layoutParams as LinearLayout.LayoutParams
            params.width = if (control === sampleSource) dp(96) else dp(48)
            control.layoutParams = params
        }
        bottomScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            background = capsule()
            clipToOutline = true
            addView(bottom, FrameLayout.LayoutParams(-2, dp(48)))
        }
        editBar = toolbar().apply { background = capsule() }
        restoreButton = ToolIconButton(ToolbarIcon.Glyph.RESTORE, "Restore controls", ::toggleImmersive).apply {
            background = capsule()
        }
        panelHost = FrameLayout(this).apply {
            isMotionEventSplittingEnabled = false
            visibility = View.GONE
        }
        root = FrameLayout(this).apply {
            isMotionEventSplittingEnabled = false
            setBackgroundColor(0xff121416.toInt())
            addView(stage, FrameLayout.LayoutParams(-1, -1))
            addView(topScroll, FrameLayout.LayoutParams(-1, dp(48), Gravity.TOP))
            addView(bottomScroll, FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM))
            addView(editBar, FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM))
            addView(restoreButton, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.RIGHT))
            addView(panelHost, FrameLayout.LayoutParams(-1, -1))
        }
        root.addOnLayoutChangeListener { _, left, topEdge, right, bottomEdge, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottomEdge - topEdge != oldBottom - oldTop) positionChrome()
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            updateChromeInsets(insets)
            insets
        }
        configureEdgeToEdge()
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) {
            val dispatcher = onBackInvokedDispatcher
            val callback = OnBackInvokedCallback(::handleBack)
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            unregisterBack = { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
        canvas.onToggleImmersive = ::toggleImmersive
        canvas.onChanged = ::refresh
        canvas.onViewportChanged = ::refreshAngle
        canvas.onEditChanged = ::refreshEditBar
        canvas.onEditPreviewChanged = ::refreshEditReadout
        canvas.onSampled = {
            applyDrawingColour(it)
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
        canvas.onBucketRequested = ::startBucket
        canvas.onBucketPreviewRequested = ::previewBucket
        canvas.onBucketPreviewCancelled = ::cancelBucketPreview
        canvas.onColourUsed = recentColours::record
        refresh()
    }

    @Suppress("DEPRECATION")
    private fun configureEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = EDGE_FLAGS
        }
    }

    @Suppress("DEPRECATION")
    private fun updateChromeInsets(insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val safe = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            chromeInsets.set(safe.left, safe.top, safe.right, safe.bottom)
            keyboardInset = insets.getInsets(WindowInsets.Type.ime()).bottom
        } else {
            val cutout = insets.displayCutout
            keyboardInset = if (insets.systemWindowInsetBottom > insets.stableInsetBottom) insets.systemWindowInsetBottom else 0
            chromeInsets.set(
                maxOf(insets.stableInsetLeft, cutout?.safeInsetLeft ?: 0),
                maxOf(insets.stableInsetTop, cutout?.safeInsetTop ?: 0),
                maxOf(insets.stableInsetRight, cutout?.safeInsetRight ?: 0),
                maxOf(insets.stableInsetBottom, cutout?.safeInsetBottom ?: 0),
            )
        }
        canvas.setFitMargins(chromeInsets.left, chromeInsets.top + dp(54),
            chromeInsets.right, chromeInsets.bottom + dp(54))
        positionChrome()
    }

    private fun positionChrome() {
        val margin = dp(6)
        val topAvailable = root.width - chromeInsets.left - chromeInsets.right - margin * 2 - topBar.paddingLeft - topBar.paddingRight
        val buttonWidth = maxOf(dp(48), topAvailable / topBar.childCount)
        for (index in 0 until topBar.childCount) {
            val button = topBar.getChildAt(index)
            val params = button.layoutParams as LinearLayout.LayoutParams
            if (params.width != buttonWidth || params.weight != 0f) {
                params.width = buttonWidth
                params.weight = 0f
                button.layoutParams = params
            }
        }
        for (view in listOf(topScroll, bottomScroll, editBar, restoreButton)) {
            val params = view.layoutParams as FrameLayout.LayoutParams
            params.setMargins(chromeInsets.left + margin, chromeInsets.top + margin, chromeInsets.right + margin, chromeInsets.bottom + margin)
            view.layoutParams = params
        }
        panel?.let { card ->
            val safeLeft = chromeInsets.left + margin
            val safeTop = chromeInsets.top + margin
            val safeRight = root.width - chromeInsets.right - margin
            val safeBottom = root.height - maxOf(chromeInsets.bottom, keyboardInset) - margin
            val panelWidth = minOf(dp(460), (safeRight - safeLeft).coerceAtLeast(1))
            val panelHeight = minOf(dp(panelHeightDp), (safeBottom - safeTop).coerceAtLeast(1))
            val params = FrameLayout.LayoutParams(panelWidth, panelHeight, Gravity.TOP or Gravity.LEFT)
            params.leftMargin = safeLeft + (safeRight - safeLeft - panelWidth).coerceAtLeast(0) / 2
            params.topMargin = (safeBottom - panelHeight).coerceAtLeast(safeTop)
            card.layoutParams = params
        }
    }

    @Suppress("DEPRECATION")
    private fun toggleImmersive() {
        if (busy || panel != null || canvas.edit != null || canvas.document == null) return
        canvas.cancelInteraction()
        immersive = !immersive
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (immersive) hide(WindowInsets.Type.systemBars()) else show(WindowInsets.Type.systemBars())
            }
        } else {
            window.decorView.systemUiVisibility = EDGE_FLAGS or if (immersive) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            } else 0
        }
        refreshChrome()
    }

    private fun refreshChrome() {
        val editing = canvas.edit != null
        topScroll.visibility = if (!immersive && !editing) View.VISIBLE else View.GONE
        bottomScroll.visibility = if (!immersive && !editing) View.VISIBLE else View.GONE
        editBar.visibility = if (editing) View.VISIBLE else View.GONE
        restoreButton.visibility = if (immersive) View.VISIBLE else View.GONE
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun enablePhotoComparison() {
        var consumed = false
        photo.setOnLongClickListener {
            canvas.document?.importedPhoto?.let {
                consumed = true
                canvas.inspect(it, fullOpacity = true)
                refresh()
            }
            true
        }
        photo.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    consumed = false
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    consumed = true
                    view.cancelLongPress()
                    view.isPressed = false
                    endPhotoComparison()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (consumed || canvas.fullPhotoInspection) {
                        view.cancelLongPress()
                        view.isPressed = false
                        endPhotoComparison()
                        consumed = false
                        true
                    } else false
                }
                else -> consumed
            }
        }
    }

    private fun endPhotoComparison() {
        if (canvas.fullPhotoInspection) {
            canvas.endInspection()
            refresh()
        }
    }

    private fun showPanel(title: String, content: View, scrolling: Boolean = true, heightDp: Int = 500) {
        panelHeightDp = heightDp
        closePanel()
        canvas.cancelInteraction()
        val scrim = View(this).apply {
            setBackgroundColor(0x38000000)
            contentDescription = "Dismiss $title"
            setOnClickListener { closePanel() }
        }
        panelHost.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedSurface()
            clipToOutline = true
            isClickable = true
        }
        val heading = toolbar()
        heading.addView(TextView(this).apply {
            text = title
            textSize = 18f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        heading.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "Close"
            setOnClickListener { closePanel() }
        }, LinearLayout.LayoutParams(dp(80), dp(48)))
        card.addView(heading)
        val body = if (scrolling) ScrollView(this).apply { addView(content) } else content
        card.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        panel = card
        panelHost.addView(card)
        panelHost.visibility = View.VISIBLE
        positionChrome()
    }

    private fun closePanel() {
        if (panel == null) return
        if (canvas.inspectionLayer != null && !canvas.fullPhotoInspection) canvas.endInspection()
        val focused = panel?.findFocus()
        if (focused is EditText) {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .hideSoftInputFromWindow(focused.windowToken, 0)
            focused.clearFocus()
        }
        panel = null
        panelHost.removeAllViews()
        panelHost.visibility = View.GONE
    }

    private fun showMenu(anchor: View, entries: List<Pair<String, () -> Unit>>) {
        canvas.cancelInteraction()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedSurface()
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val popupContent = ScrollView(this).apply { addView(content); background = roundedSurface() }
        val height = minOf(dp(entries.size * 48 + 12), (root.height - chromeInsets.top - maxOf(chromeInsets.bottom, keyboardInset) - dp(12)).coerceAtLeast(dp(48)))
        val popup = PopupWindow(popupContent, minOf(dp(250), root.width - chromeInsets.left - chromeInsets.right - dp(12)).coerceAtLeast(dp(96)), height, true).apply {
            setBackgroundDrawable(roundedSurface())
            isOutsideTouchable = true
            elevation = dp(8).toFloat()
        }
        for ((label, action) in entries) {
            content.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = label
                isAllCaps = false
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener { popup.dismiss(); action() }
            }, LinearLayout.LayoutParams(-1, dp(48)))
        }
        popup.showAsDropDown(anchor, 0, dp(4))
    }

    private fun showCanvasTools() {
        val doc = canvas.document ?: return
        showMenu(canvasTools, listOf(
            "Crop canvas" to { canvas.beginCrop() },
            "Resize image" to { showImageResize(doc) },
            "Canvas bounds" to {
                canvas.beginCrop()
                (canvas.edit as? CanvasEdit.Crop)?.let(::showCropBounds)
                Unit
            },
        ))
    }

    private fun showFileMenu() {
        if (canvas.document == null) {
            choosePhoto()
            return
        }
        showMenu(open, listOf(
            "Open photo or project" to ::choosePhoto,
            "Save project" to { chooseSave() },
            "Save project as…" to { chooseSave(true) },
            "Export PNG" to ::chooseExport,
        ))
    }

    private fun confirmReplacement(action: () -> Unit) {
        if (busy || pickerOpen) return
        if (canvas.document?.revision == null || canvas.document?.revision == savedRevision) {
            action()
            return
        }
        AlertDialog.Builder(this).setMessage("Save changes to this project?")
            .setPositiveButton("Save") { _, _ -> chooseSave(continuation = action) }
            .setNegativeButton("Don't save") { _, _ -> action() }
            .setNeutralButton("Cancel", null).show()
    }

    private fun choosePhoto() = confirmReplacement(::launchPhotoPicker)

    private fun launchPhotoPicker() {
        launchPicker(OPEN_PHOTO, Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", ProjectFile.MIME, "application/zip", "application/octet-stream"))
        })
    }

    private fun chooseSave(saveAs: Boolean = false, continuation: (() -> Unit)? = null) {
        if (busy || pickerOpen || canvas.document == null) return
        afterSave = continuation
        val current = projectUri
        if (!saveAs && current != null) saveProject(current)
        else launchPicker(SAVE_PROJECT, Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = ProjectFile.MIME
            putExtra(Intent.EXTRA_TITLE, "drawing.tracerr")
        })
    }

    private fun saveProject(uri: Uri) {
        val doc = canvas.document ?: return
        val state = canvas.workspace()
        runFileOperation(
            operation = { ProjectFile.save(contentResolver, uri, cacheDir, doc, state) },
            onSuccess = {
                projectUri = uri
                savedRevision = doc.revision
                notify("Project saved")
                val continuation = afterSave
                afterSave = null
                continuation?.invoke()
            },
            failure = "Could not save the project.",
            onFailure = { afterSave = null },
        )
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
        if (busy || pickerOpen) return
        try {
            canvas.cancelInteraction()
            pickerOpen = true
            startActivityForResult(intent, request)
        } catch (_: android.content.ActivityNotFoundException) {
            pickerOpen = false
            afterSave = null
            notify("Android’s file picker is unavailable.")
        }
    }

    @SuppressLint("WrongConstant") // The result flags are masked to the two URI grant flags.
    @Deprecated("Result handling for the platform document picker.")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        pickerOpen = false
        if (result != RESULT_OK || busy || data?.data == null) {
            afterSave = null
            return
        }
        val uri = data.data ?: return
        if (request != EXPORT_PNG) {
            try {
                contentResolver.takePersistableUriPermission(uri, data.flags and
                    (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
            } catch (_: SecurityException) { /* Temporary grant is still usable. */ }
        }
        when (request) {
            OPEN_PHOTO -> openDocument(uri)
            EXPORT_PNG -> saveDocument(uri)
            SAVE_PROJECT -> saveProject(uri)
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
            operation = {
                val isProject = ProjectFile.matches(contentResolver, uri)
                val opened = if (isProject) ProjectFile.open(contentResolver, uri, cacheDir)
                else OpenProject(DrawingDocument.open(contentResolver, uri, defaults), ProjectWorkspace())
                Triple(opened, isProject, PhotoPalette.extract(opened.document))
            },
            onSuccess = { (opened, isProject, palette) ->
                photoPalette = palette
                canvas.open(opened.document)
                if (isProject) {
                    canvas.restoreWorkspace(opened.workspace)
                    recentColours.record(canvas.color)
                }
                else selectTool(TracingView.Tool.PENCIL)
                projectUri = if (isProject) uri else null
                savedRevision = opened.document.revision
            },
            failure = "Could not open the photo or project.",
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

    private fun <T> runFileOperation(operation: () -> T, onSuccess: (T) -> Unit, failure: String, onFailure: () -> Unit = {}) {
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
                    onFailure()
                    notify((error as? java.io.IOException)?.message ?: failure)
                }
                refresh()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility") // Taps use the existing accessible click action.
    private fun enableValueDrag(
        control: Button, enabledForTool: () -> Boolean, value: () -> Int,
        update: (Int) -> Unit, persist: () -> Unit,
        beginPreview: () -> Unit = {}, endPreview: () -> Unit = {},
    ) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var origin = 0f
        var original = 0
        var dragging = false
        var tracking = false
        var cancelled = false
        fun finish(cancel: Boolean) {
            if (cancel) update(original)
            endPreview()
            control.isPressed = false
            refresh()
        }
        control.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                if (!view.isEnabled || !enabledForTool()) return@setOnTouchListener false
                view.parent.requestDisallowInterceptTouchEvent(true)
                origin = event.rawX
                original = value()
                dragging = false
                cancelled = false
                tracking = true
                control.isPressed = true
                beginPreview()
                return@setOnTouchListener true
            }
            if (!tracking) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (!cancelled) {
                    val dx = event.rawX - origin
                    dragging = dragging || kotlin.math.abs(dx) >= slop
                    if (dragging) {
                        update(original + (dx / dp(5)).roundToInt())
                        refresh()
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                    if (!cancelled) finish(cancel = true)
                    cancelled = true
                    if (event.actionMasked == MotionEvent.ACTION_CANCEL) tracking = false
                }
                MotionEvent.ACTION_UP -> {
                    tracking = false
                    if (!cancelled) {
                        finish(cancel = false)
                        if (dragging) persist() else control.performClick()
                    }
                }
            }
            true
        }
    }

    private fun showSize() {
        val original = canvas.diameter
        canvas.beginSizePreview()
        val content = dialogContent()
        val entry = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            contentDescription = "Brush diameter in pixels"
            setSingleLine()
            setText(original.toString())
            selectAll()
        }
        content.addView(entry)
        val dialog = AlertDialog.Builder(this).setTitle("Diameter · px").setView(content)
            .setNegativeButton("Cancel", null).setPositiveButton("Apply", null).create()
        var applied = false
        dialog.setOnDismissListener {
            if (!applied) canvas.diameter = original
            canvas.endSizePreview()
            refresh()
        }
        dialog.show()
        dialog.window?.apply {
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout(dp(278).coerceAtMost(root.width - chromeInsets.left - chromeInsets.right), -2)
            setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            attributes = attributes.apply { y = chromeInsets.top + dp(8) }
        }
        entry.requestFocus()
        val accept = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        entry.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(text: Editable?) = Unit
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
                val value = text?.toString()?.toIntOrNull()
                accept.isEnabled = value != null && value in 1..TracingView.MAX_DIAMETER
                if (accept.isEnabled && value != null) {
                    canvas.diameter = value
                    refresh()
                }
            }
        })
        accept.setOnClickListener {
            applied = true
            rememberDiameter()
            dialog.dismiss()
        }
    }

    private fun rememberDiameter() {
        val key = if (canvas.tool == TracingView.Tool.ERASER) "eraserDiameter" else "pencilDiameter"
        preferences.edit().putInt(key, canvas.diameter).apply()
    }

    private fun applyDrawingColour(value: Int) {
        recentColours.applied(canvas.color, value)
        canvas.color = value or Color.BLACK
        refresh()
    }

    private fun showColour() {
        val doc = canvas.document ?: return
        val hasPhoto = doc.importedPhoto != null
        val palette = if (hasPhoto) photoPalette else PhotoPalette.fallback
        val paletteHeight = (if (hasPhoto) 340 + (palette.size + 4) / 5 * 54 else 320) +
            if (recentColours.values.isEmpty()) 0 else 76
        val panel = ColourPanel(this, preferences, canvas.color, { value ->
            applyDrawingColour(value)
            closePanel()
        }, palette, if (hasPhoto) {
            {
                closePanel()
                runFileOperation(
                    operation = { PhotoPalette.extract(doc) },
                    onSuccess = { photoPalette = it; showColour() },
                    failure = "Could not generate photo colours.",
                )
            }
        } else null, onCustomChanged = { custom ->
            panelHeightDp = if (custom) 325 else paletteHeight
            positionChrome()
        }, recentColours = recentColours.values)
        showPanel("Colour", panel, heightDp = paletteHeight)
    }

    private fun showBucketOptions() {
        val content = dialogContent()
        content.addView(TextView(this).apply { text = "Boundary source" })
        val row = toolbar()
        val buttons = ArrayList<Button>()
        for (source in BucketFill.Source.entries) {
            buttons.add(row.button(source.label, "Bucket source · ${source.label}") {
                bucketSource = source
                preferences.edit().putInt("bucketSource", source.ordinal).apply()
                buttons.forEachIndexed { index, button -> button.mark(index == source.ordinal) }
                refresh()
            }.apply { mark(bucketSource == source) })
        }
        content.addView(row)
        content.slider("Gap closure", "px", 0, BucketFill.MAX_GAP, bucketGap) {
            bucketGap = it
            preferences.edit().putInt("bucketGap", it).apply()
            refresh()
        }
        content.addView(TextView(this).apply {
            text = "Zero keeps every opening. Larger values close small breaks in a temporary boundary. The drawing layers are preserved."
        })
        showPanel("Bucket fill", content, heightDp = 270)
    }

    private fun bucketRequest(x: Int, y: Int): BucketRequest? {
        val doc = canvas.document ?: return null
        val layer = doc.selected ?: return null
        if (doc.bucketProblem(layer) != null || !doc.bounds.contains(x, y)) return null
        return BucketRequest(doc, layer, doc.revision, x, y, canvas.color, bucketSource, bucketGap)
    }

    private fun requestStillValid(request: BucketRequest): Boolean =
        canvas.document === request.doc && canvas.tool == TracingView.Tool.BUCKET &&
            request.doc.revision == request.revision && request.doc.bucketProblem(request.layer) == null &&
            canvas.color == request.color && bucketSource == request.source && bucketGap == request.gap

    private fun clearPreparedBucket(label: String? = null) {
        canvas.showBucketPreview(null, label)
        preparedBucket?.discard()
        preparedBucket = null
        readyBucket = null
    }

    private fun previewBucket(x: Int, y: Int) {
        if (busy || commitBucket) return
        val request = bucketRequest(x, y)
        if (request == null) {
            cancelBucketPreview()
            return
        }
        if (request == desiredBucket) return
        desiredBucket = request
        clearPreparedBucket("Preparing fill…")
        bucketCancellation?.set(true)
        root.removeCallbacks(launchBucket)
        // Coalesce drag events. At most one worker reads the document at a time.
        if (runningBucket == null) root.postDelayed(launchBucket, 55)
        refresh()
    }

    private fun cancelBucketPreview() {
        if (commitBucket || (desiredBucket == null && runningBucket == null && readyBucket == null)) return
        desiredBucket = null
        root.removeCallbacks(launchBucket)
        bucketCancellation?.set(true)
        clearPreparedBucket()
        refresh()
    }

    private fun startBucket(x: Int, y: Int) {
        if (busy) return
        val request = bucketRequest(x, y)
        if (request == null) {
            cancelBucketPreview()
            canvas.document?.let { doc -> doc.bucketProblem(doc.selected)?.let(::notify) }
            return
        }
        commitBucket = true
        busy = true
        canvas.cancelInteraction()
        root.removeCallbacks(launchBucket)
        if (readyBucket == request) {
            val prepared = preparedBucket
            preparedBucket = null
            finishBucket(request, Result.success(prepared))
            return
        }

        if (desiredBucket != request) {
            desiredBucket = request
            bucketCancellation?.set(true)
        }
        clearPreparedBucket()
        bucketProgress = AlertDialog.Builder(this).setTitle("Bucket fill")
            .setMessage("Finding connected pixels…")
            .setNegativeButton("Cancel") { _, _ -> cancelBucketRelease() }
            .setOnCancelListener { cancelBucketRelease() }
            .create()
        root.postDelayed(showBucketProgress, 180)
        if (runningBucket == null) launchBucketWork()
        refresh()
    }

    private fun cancelBucketRelease() {
        if (!commitBucket) return
        desiredBucket = null
        bucketCancellation?.set(true)
        clearPreparedBucket()
        if (runningBucket == null) finishBucket(null, Result.success(null))
    }

    private fun launchBucketWork() {
        val request = desiredBucket ?: return
        if (runningBucket != null) return
        if (!requestStillValid(request)) {
            if (commitBucket) finishBucket(null, Result.success(null)) else cancelBucketPreview()
            return
        }
        val cancellation = AtomicBoolean()
        runningBucket = request
        bucketCancellation = cancellation
        refresh()
        io.execute {
            val result = try {
                Result.success(request.doc.prepareBucket(request.layer, request.x, request.y,
                    request.color, request.source, request.gap, cancellation::get))
            } catch (error: Exception) {
                Result.failure(error)
            } catch (_: OutOfMemoryError) {
                Result.failure(java.io.IOException("There isn’t enough memory for this fill."))
            }
            runOnUiThread {
                runningBucket = null
                bucketCancellation = null
                if (isDestroyed || isFinishing) {
                    result.getOrNull()?.discard()
                    return@runOnUiThread
                }
                if (cancellation.get() || request != desiredBucket || !requestStillValid(request)) {
                    result.getOrNull()?.discard()
                    if (desiredBucket != null) {
                        if (commitBucket) launchBucketWork() else root.postDelayed(launchBucket, 55)
                    } else if (commitBucket) finishBucket(null, Result.success(null))
                    refresh()
                    return@runOnUiThread
                }
                if (commitBucket) {
                    finishBucket(request, result)
                } else {
                    result.fold({ prepared ->
                        readyBucket = request
                        preparedBucket = prepared
                        canvas.showBucketPreview(prepared, if (prepared != null) "Bucket preview" else "No change")
                    }, {
                        // A failed preview is never displayed as an approximate region.
                        canvas.showBucketPreview(null, "Release to try fill")
                    })
                    refresh()
                }
            }
        }
    }

    private fun finishBucket(request: BucketRequest?, result: Result<DrawingDocument.BucketEdit?>) {
        clearPreparedBucket()
        desiredBucket = null
        root.removeCallbacks(showBucketProgress)
        bucketProgress?.dismiss()
        bucketProgress = null
        commitBucket = false
        busy = false
        if (request != null && requestStillValid(request)) {
            result.fold({ prepared ->
                if (prepared != null) {
                    if (prepared.commit()) recentColours.record(request.color)
                    else notify("The layer or canvas changed. Try the fill again.")
                }
            }, { error ->
                if (error !is CancellationException) notify((error as? java.io.IOException)?.message ?: "Could not fill the region.")
            })
        } else result.getOrNull()?.discard()
        if (!isDestroyed && !isFinishing) updateDocument()
    }

    private fun showPickerSource() {
        val content = dialogContent()
        for (source in EyedropperLoupe.Source.entries) {
            content.addView(Button(this).apply {
                text = source.label
                mark(canvas.pickerSource == source)
                setOnClickListener {
                    canvas.pickerSource = source
                    selectTool(TracingView.Tool.EYEDROPPER)
                    showPickerSource()
                }
            })
        }
        val row = toolbar()
        for (pixels in listOf(1, 3, 5)) {
            row.button("$pixels × $pixels", "Sample $pixels by $pixels pixels") {
                canvas.pickerSize = pixels
                preferences.edit().putInt("pickerSize", pixels).apply()
                closePanel()
                selectTool(TracingView.Tool.EYEDROPPER)
            }.mark(canvas.pickerSize == pixels)
        }
        content.addView(row)
        showPanel("Eyedropper source and size", content)
    }

    private fun showSettings() {
        val content = dialogContent()
        val tabs = toolbar()
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val buttons = ArrayList<Button>()
        fun directions(picker: Boolean) {
            val row = toolbar()
            val choices = TracingView.OffsetDirection.entries
            val items = ArrayList<Button>()
            val selected = if (picker) canvas.pickerOffsetDirection else canvas.offsetDirection
            for (direction in choices) {
                items.add(row.button(direction.label(), (if (picker) "Picker " else "Drawing ") + direction.label()) {
                    if (picker) canvas.pickerOffsetDirection = direction else canvas.offsetDirection = direction
                    preferences.edit().putInt(if (picker) "pickerDirection" else "drawingDirection", direction.ordinal).apply()
                    items.forEachIndexed { i, button -> button.mark(choices[i] == direction) }
                }.apply { mark(selected == direction) })
            }
            body.addView(row)
        }
        fun section(index: Int) {
            buttons.forEachIndexed { i, button -> button.mark(i == index) }
            body.removeAllViews()
            when (index) {
                0 -> {
                    body.slider("Finger offset", "dp", 0, TracingView.MAX_OFFSET_DP, canvas.offset) {
                        canvas.offset = it
                        preferences.edit().putInt("drawingOffset", it).apply()
                    }
                    directions(false)
                    body.toggle("Preview offset strokes", canvas.previewOffset) {
                        canvas.previewOffset = it
                        preferences.edit().putBoolean("previewOffset", it).apply()
                    }
                    body.slider("Eyedropper offset", "dp", 0, TracingView.MAX_OFFSET_DP, canvas.pickerOffset) {
                        canvas.pickerOffset = it
                        preferences.edit().putInt("pickerOffset", it).apply()
                    }
                    directions(true)
                }
                1 -> {
                    body.toggle("Two-finger undo and three-finger redo", canvas.historyTaps) {
                        canvas.historyTaps = it
                        preferences.edit().putBoolean("historyTaps", it).apply()
                    }
                    body.toggle("Four-finger interface toggle", canvas.immersiveTap) {
                        canvas.immersiveTap = it
                        preferences.edit().putBoolean("immersiveTap", it).apply()
                    }
                    body.toggle("Rotation lock", canvas.rotationLocked) {
                        canvas.rotationLocked = it
                        refresh()
                    }
                    body.toggle("Pixel grid at high zoom", canvas.pixelGrid) {
                        canvas.pixelGrid = it
                        preferences.edit().putBoolean("pixelGrid", it).apply()
                    }
                }
                2 -> {
                    body.toggle("Lock photo", preferences.getBoolean("lockPhoto", true)) {
                        preferences.edit().putBoolean("lockPhoto", it).apply()
                    }
                    body.toggle("Show photo", preferences.getBoolean("showPhoto", true)) {
                        preferences.edit().putBoolean("showPhoto", it).apply()
                    }
                    body.slider("Photo opacity", "%", 0, 100, preferences.getInt("photoOpacity", 20)) {
                        preferences.edit().putInt("photoOpacity", it).apply()
                    }
                    body.toggle("Add drawing layer", preferences.getBoolean("addDrawingLayer", true)) {
                        preferences.edit().putBoolean("addDrawingLayer", it).apply()
                    }
                }
            }
        }
        listOf("Tools", "Gestures", "New photo").forEachIndexed { index, label ->
            buttons.add(tabs.button(label, "$label settings") { section(index) })
        }
        content.addView(tabs)
        content.addView(body)
        section(0)
        showPanel("Tracing settings", content, heightDp = 410)
    }

    private fun updateDocument() {
        if (canvas.inspectionLayer != null && !canvas.fullPhotoInspection) canvas.endInspection()
        canvas.invalidate()
        refresh()
    }

    private fun showLayers() {
        val doc = canvas.document ?: return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(10), dp(8))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list) }
        val footer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(footer)
        fun layerPanelHeight() = (235 + doc.layers.size.coerceAtMost(6) * 48 + if (canvas.inspectionLayer != null) 48 else 0).coerceIn(285, 540)
        fun rebuild() {
            list.removeAllViews()
            footer.removeAllViews()
            val selected = doc.selected
            for (layer in doc.layers.asReversed()) {
                val row = toolbar().apply {
                    if (layer === selected) background = roundedSurface(0xff34383c.toInt())
                }
                row.addView(android.widget.ImageView(this).apply {
                    setImageBitmap(layer.raster.content)
                    setBackgroundColor(0xff4b5055.toInt())
                    contentDescription = "Layer preview"
                }, LinearLayout.LayoutParams(dp(36), dp(36)))
                row.button(layer.name, "Select layer ${layer.name}") {
                    doc.select(layer); updateDocument(); rebuild()
                }.apply { gravity = Gravity.CENTER_VERTICAL; mark(layer === selected); textSize = 14f }
                row.iconButton(if (layer.visible) ToolbarIcon.Glyph.EYE else ToolbarIcon.Glyph.EYE_OFF,
                    if (layer.visible) "Hide ${layer.name}" else "Show ${layer.name}") {
                    doc.setVisible(layer, !layer.visible); updateDocument(); rebuild()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                    mark(canvas.inspectionLayer === layer)
                    tooltipText = "Tap visibility · hold to solo ${layer.name}"
                    setOnLongClickListener {
                        if (canvas.inspectionLayer === layer) canvas.endInspection() else canvas.inspect(layer)
                        rebuild()
                        true
                    }
                }
                row.iconButton(if (layer.locked) ToolbarIcon.Glyph.LOCK else ToolbarIcon.Glyph.UNLOCK,
                    if (layer.locked) "Unlock ${layer.name}" else "Lock ${layer.name}") {
                    doc.setLocked(layer, !layer.locked); updateDocument(); rebuild()
                }.apply { layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)); mark(layer.locked) }
                list.addView(row)
            }
            canvas.inspectionLayer?.let { solo ->
                val exit = toolbar()
                exit.button("Exit solo · ${solo.name}", "Exit layer solo") { canvas.endInspection(); rebuild() }.mark(true)
                footer.addView(exit)
            }
            if (selected != null) {
                val index = doc.layers.indexOf(selected)
                val actions = toolbar()
                actions.iconButton(ToolbarIcon.Glyph.UP, "Move layer up") {
                    doc.reorder(selected, 1); updateDocument(); rebuild()
                }.isEnabled = index < doc.layers.lastIndex
                actions.iconButton(ToolbarIcon.Glyph.DOWN, "Move layer down") {
                    doc.reorder(selected, -1); updateDocument(); rebuild()
                }.isEnabled = index > 0
                actions.iconButton(ToolbarIcon.Glyph.TRANSFORM, "Transform selected layer") {
                    closePanel(); canvas.beginTransform(selected)
                }.isEnabled = !selected.locked
                val fillProblem = doc.fillProblem(selected)
                actions.iconButton(ToolbarIcon.Glyph.FILL, "Fill layer") {
                    if (fillProblem != null) notify(fillProblem)
                    else if (!doc.fill(selected, canvas.color)) notify("Could not allocate the filled layer.")
                    else recentColours.record(canvas.color)
                    updateDocument(); rebuild()
                }.apply {
                    isEnabled = fillProblem == null
                    tooltipText = fillProblem ?: "Fill layer"
                    if (fillProblem != null) contentDescription = "Fill layer · $fillProblem"
                }
                val mergeProblem = doc.mergeDownProblem(selected)
                actions.iconButton(ToolbarIcon.Glyph.MERGE, "Merge down") {
                    val problem = doc.mergeDownProblem(selected)
                    if (problem != null) notify(problem)
                    else if (!doc.mergeDown(selected)) notify("Could not allocate the merged layer.")
                    updateDocument(); rebuild()
                }.apply {
                    isEnabled = mergeProblem == null
                    tooltipText = mergeProblem ?: "Merge down"
                    if (mergeProblem != null) contentDescription = "Merge down · $mergeProblem"
                }
                val more = actions.button("More", "Layer actions") {}
                more.setOnClickListener {
                    showMenu(more, listOf(
                        "Rename" to {
                            val name = EditText(this).apply { setSingleLine(); setText(selected.name) }
                            AlertDialog.Builder(this).setTitle("Layer name").setView(name)
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Save") { _, _ ->
                                    doc.rename(selected, name.text.toString()); updateDocument(); rebuild()
                                }.show()
                            Unit
                        },
                        "Duplicate layer" to {
                            if (!doc.duplicate(selected)) notify("Could not allocate a duplicate layer.")
                            updateDocument(); rebuild()
                        },
                        "Clear" to { if (selected.locked) notify("Unlock the layer first.") else { doc.clear(selected); updateDocument(); rebuild() } },
                        "Delete" to { if (selected.locked) notify("Unlock the layer first.") else { doc.delete(selected); updateDocument(); rebuild() } },
                    ))
                }
                footer.addView(actions)
                if (fillProblem != null) footer.addView(TextView(this).apply { text = fillProblem; textSize = 11f })
                val opacityRow = toolbar()
                val opacityLabel = opacityRow.button("Opacity ${selected.opacity}%", "Set layer opacity") {
                    var opacity = selected.opacity
                    val controls = dialogContent()
                    controls.slider("Opacity", "%", 0, 100, opacity) { opacity = it }
                    AlertDialog.Builder(this).setTitle(selected.name).setView(controls)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Apply") { _, _ -> doc.setOpacity(selected, opacity); updateDocument(); rebuild() }.show()
                }
                opacityLabel.textSize = 13f
                opacityRow.addView(Switch(this).apply {
                    text = "Include in PNG"
                    isChecked = selected.exportIncluded
                    setOnCheckedChangeListener { _, value ->
                        val hadSolo = canvas.inspectionLayer != null
                        doc.setExportIncluded(selected, value); updateDocument()
                        if (hadSolo) rebuild()
                    }
                }, LinearLayout.LayoutParams(-2, dp(48)))
                footer.addView(opacityRow)
            }
            val add = toolbar()
            add.button("+ Add layer", "Add drawing layer") { doc.add(); updateDocument(); rebuild(); scroll.post { scroll.fullScroll(View.FOCUS_UP) } }
            footer.addView(add)
            if (panel != null) { panelHeightDp = layerPanelHeight(); positionChrome() }
        }
        rebuild()
        showPanel("Layers", content, scrolling = false, heightDp = layerPanelHeight())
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
        refreshChrome()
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
        val dimensionsRow = LinearLayout(this)
        content.addView(dimensionsRow)
        fun field(label: String, size: Int) = EditText(this).apply {
            contentDescription = label
            hint = label
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
            setText(size.toString())
            val column = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            column.addView(TextView(this@MainActivity).apply { text = label })
            column.addView(this)
            dimensionsRow.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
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
        val positionRow = LinearLayout(this)
        val sizeRow = LinearLayout(this)
        content.addView(positionRow)
        content.addView(sizeRow)
        fun addField(row: LinearLayout, label: String, initial: Int) = EditText(this).apply {
            hint = label
            contentDescription = label
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
            setSingleLine()
            setText(initial.toString())
            val column = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            column.addView(TextView(this@MainActivity).apply { text = label })
            column.addView(this)
            row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val left = addField(positionRow, "Left (px)", bounds.left)
        val top = addField(positionRow, "Top (px)", bounds.top)
        val width = addField(sizeRow, "Width (px)", bounds.width())
        val height = addField(sizeRow, "Height (px)", bounds.height())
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
        showMenu(angle, listOf(0, 90, 180, 270).map { degrees ->
            "$degrees°" to { canvas.rotateTo(degrees.toFloat()) }
        })
    }

    private fun selectTool(tool: TracingView.Tool) {
        canvas.tool = tool
        refresh()
    }

    private fun refresh() {
        val doc = canvas.document
        val active = doc != null && !busy
        canvas.isEnabled = active && !canvas.fullPhotoInspection
        empty.isEnabled = !busy
        emptyHint.text = if (busy) "Opening…" else "Tap to open a photo or project"
        empty.visibility = if (doc == null) View.VISIBLE else View.GONE
        canvas.editsBlocked = runningBucket != null
        val idle = !busy && desiredBucket == null && runningBucket == null && canvas.edit == null && !canvas.fullPhotoInspection
        open.isEnabled = idle
        canvasTools.isEnabled = active && idle
        undo.isEnabled = active && idle && doc?.canUndo == true
        redo.isEnabled = active && idle && doc?.canRedo == true
        for (control in listOf(layers, pencil, eraser, picker, bucket, size, angle, fit, sampleSource)) control.isEnabled = active && idle
        settings.isEnabled = idle
        immersiveButton.isEnabled = active && idle
        val sampling = canvas.tool == TracingView.Tool.EYEDROPPER
        val filling = canvas.tool == TracingView.Tool.BUCKET
        size.visibility = if (sampling || filling) View.GONE else View.VISIBLE
        swatch.visibility = if (canvas.tool == TracingView.Tool.PENCIL || filling) View.VISIBLE else View.GONE
        swatch.isEnabled = active && idle
        sampleSource.visibility = if (sampling || filling) View.VISIBLE else View.GONE
        val optionsWidth = dp(if (filling) 56 else 96)
        val optionsParams = sampleSource.layoutParams as LinearLayout.LayoutParams
        if (optionsParams.width != optionsWidth) {
            optionsParams.width = optionsWidth
            sampleSource.layoutParams = optionsParams
        }
        sampleSource.contentDescription = if (filling) "Bucket settings · Gap $bucketGap pixels. Tap for settings or drag horizontally." else "Eyedropper source"
        sampleSource.setLabel(if (filling) "Gap ${bucketGap}px" else (when (canvas.pickerSource) {
            EyedropperLoupe.Source.PHOTO -> "Photo"
            EyedropperLoupe.Source.SELECTED -> "Layer"
            EyedropperLoupe.Source.COMPOSITE -> "Visible"
        }) + " ${canvas.pickerSize}×${canvas.pickerSize}")
        refreshChrome()
        photo.isEnabled = active && desiredBucket == null && runningBucket == null && canvas.edit == null && doc?.importedPhoto != null
        photo.mark(canvas.fullPhotoInspection || doc?.importedPhoto?.visible == true)
        photo.contentDescription = if (canvas.fullPhotoInspection) "Original photo comparison · release or tap to exit" else "Toggle reference photo"
        photo.tooltipText = "Tap to toggle photo · hold for original comparison"
        pencil.mark(canvas.tool == TracingView.Tool.PENCIL)
        eraser.mark(canvas.tool == TracingView.Tool.ERASER)
        picker.mark(canvas.tool == TracingView.Tool.EYEDROPPER)
        bucket.mark(filling)
        bucket.contentDescription = "Bucket fill · Touch and hold for settings"
        picker.contentDescription = "Pick colour · ${canvas.pickerSource.label}. Touch and hold to choose source."
        refreshAngle()
        angle.mark(canvas.rotationLocked)
        size.setLabel("${canvas.diameter} px")
        size.contentDescription = "Brush diameter ${canvas.diameter} pixels. Tap for exact size or drag horizontally."
        swatchColor.setColor(canvas.color)
        swatchColor.setStroke(dp(1), 0xffb9bfc4.toInt())
        swatch.contentDescription = "Choose colour · #%06X".format(Locale.ROOT, canvas.color and 0xffffff)
        swatch.tooltipText = "Tap for colours · hold to swap previous colour"
    }

    private fun refreshAngle() {
        val degrees = Math.floorMod(canvas.angle.roundToInt(), 360)
        val label = "$degrees°"
        if (angle.text == label && angle.contentDescription.startsWith("$degrees degrees")) return
        angle.text = label
        angle.contentDescription = "$degrees degrees. Tap to reset. Touch and hold for angle choices."
    }

    private fun roundedSurface(color: Int = 0xff202428.toInt()) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(16).toFloat()
        setStroke(dp(1), 0xff383d41.toInt())
    }

    private fun capsule() = GradientDrawable().apply {
        setColor(0xf2212529.toInt())
        cornerRadius = dp(24).toFloat()
    }

    private fun toolbar() = LinearLayout(this).apply {
        isClickable = true
        setBackgroundColor(0xe8212529.toInt())
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(2), 0, dp(2), 0)
    }

    private fun LinearLayout.iconButton(glyph: ToolbarIcon.Glyph, description: String, action: () -> Unit): Button {
        val button = ToolIconButton(glyph, description, action)
        addView(button, LinearLayout.LayoutParams(0, dp(48), 1f))
        return button
    }

    private inner class ToolIconButton(glyph: ToolbarIcon.Glyph, description: String, action: () -> Unit) :
        Button(this@MainActivity, null, android.R.attr.borderlessButtonStyle) {
        private val normalIcon = ToolbarIcon(glyph, Color.WHITE, dp(23))
        private val selectedIcon = ToolbarIcon(glyph, 0xfff3b366.toInt(), dp(23))
        private val disabledIcon = ToolbarIcon(glyph, 0xff6b7278.toInt(), dp(23))

        init {
            contentDescription = description
            tooltipText = description
            setOnClickListener { action() }
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val icon = when {
                !isEnabled -> disabledIcon
                isSelected -> selectedIcon
                else -> normalIcon
            }
            val edge = icon.intrinsicWidth
            val x = (width - edge) / 2
            val y = (height - edge) / 2
            icon.setBounds(x, y, x + edge, y + edge)
            icon.draw(canvas)
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }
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
        setPadding(dp(14), dp(8), dp(14), dp(4))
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

    private fun handleBack() {
        when {
            canvas.fullPhotoInspection -> endPhotoComparison()
            panel != null -> closePanel()
            canvas.edit != null -> canvas.discardEdit()
            busy -> cancelBucketRelease()
            desiredBucket != null || runningBucket != null -> canvas.cancelInteraction()
            immersive -> toggleImmersive()
            else -> confirmReplacement { finish() }
        }
    }

    @SuppressLint("GestureBackNavigation") // Android 13+ uses the registered platform callback.
    @Deprecated("Back handling on Android 12 and earlier.")
    override fun onBackPressed() = handleBack()

    override fun onPause() {
        canvas.cancelInteraction()
        cancelBucketRelease()
        endPhotoComparison()
        if (canvas.inspectionLayer != null) closePanel()
        super.onPause()
    }

    override fun onDestroy() {
        unregisterBack?.invoke()
        desiredBucket = null
        bucketCancellation?.set(true)
        root.removeCallbacks(launchBucket)
        root.removeCallbacks(showBucketProgress)
        clearPreparedBucket()
        io.shutdown()
        super.onDestroy()
    }

    companion object {
        @Suppress("DEPRECATION")
        private const val EDGE_FLAGS = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        private const val OPEN_PHOTO = 1
        private const val EXPORT_PNG = 2
        private const val SAVE_PROJECT = 3
    }
}
