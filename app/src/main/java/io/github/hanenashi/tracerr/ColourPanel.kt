package io.github.hanenashi.tracerr

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

internal class ColourPanel(
    context: Context,
    private val prefs: SharedPreferences,
    current: Int,
    private val onChoose: (Int) -> Unit,
    photoColours: List<Int> = PhotoPalette.fallback,
    onRegenerate: (() -> Unit)? = null,
    onCustomChanged: (Boolean) -> Unit = {},
    recentColours: List<Int> = emptyList(),
) : LinearLayout(context) {
    private val hsv = FloatArray(3)
    private var updating = false
    private var chosen = current or Color.BLACK
    private val sliders = ArrayList<SeekBar>()
    private val swatch = View(context)
    private val hex = EditText(context)
    private val presetGroup = LinearLayout(context).apply { orientation = VERTICAL }
    private val customGroup = LinearLayout(context).apply { orientation = VERTICAL; visibility = GONE }

    init {
        orientation = VERTICAL
        setPadding(dp(10), dp(4), dp(10), dp(10))
        addView(presetGroup)
        addView(customGroup)
        if (recentColours.isNotEmpty()) {
            presetGroup.addView(TextView(context).apply { text = "Recent colours" })
            val recent = LinearLayout(context)
            for (color in recentColours) {
                recent.addView(View(context).apply {
                    background = colourBackground(color)
                    contentDescription = "Recent colour ${format(color)}"
                    setOnClickListener { onChoose(color) }
                }, LayoutParams(dp(48), dp(48)).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            presetGroup.addView(android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(recent)
            })
        }
        presetGroup.addView(TextView(context).apply { text = "Photo palette" })
        for (batch in photoColours.chunked(5)) {
            val row = LinearLayout(context)
            for (color in batch) {
                row.addView(View(context).apply {
                    background = colourBackground(color)
                    contentDescription = "Photo colour ${format(color)}"
                    setOnClickListener { onChoose(color) }
                }, LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            // Keep the swatch widths consistent even for a low-colour image.
            repeat(5 - batch.size) { row.addView(View(context), LayoutParams(0, dp(48), 1f)) }
            presetGroup.addView(row)
        }
        if (onRegenerate != null) {
            presetGroup.addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                text = "Regenerate photo palette"
                isAllCaps = false
                setOnClickListener { onRegenerate() }
            }, LayoutParams(-1, dp(48)))
        }
        presetGroup.addView(TextView(context).apply { text = "Personal presets · hold to replace" })
        for (offset in presets.indices step 5) {
            val row = LinearLayout(context)
            for (index in offset until minOf(offset + 5, presets.size)) {
                val slot = View(context)
                fun updateSlot() {
                    val color = prefs.getInt("colourPreset$index", presets[index])
                    slot.background = colourBackground(color)
                    slot.contentDescription = "Preset ${index + 1} ${format(color)}"
                }
                updateSlot()
                slot.setOnClickListener { onChoose(prefs.getInt("colourPreset$index", presets[index])) }
                slot.setOnLongClickListener {
                    val value = validHex()
                    if (value == null) {
                        hex.error = "Enter six RGB hex digits"
                    } else {
                        prefs.edit().putInt("colourPreset$index", value).apply()
                        updateSlot()
                    }
                    true
                }
                row.addView(slot, LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            presetGroup.addView(row)
        }
        val customButton = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = "Custom colour…"
            isAllCaps = false
            setOnClickListener { presetGroup.visibility = GONE; customGroup.visibility = VISIBLE; onCustomChanged(true) }
        }
        presetGroup.addView(customButton, LayoutParams(-1, dp(48)))
        val preview = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        preview.addView(swatch, LayoutParams(dp(48), dp(48)))
        hex.apply {
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
            hint = "#RRGGBB"
            contentDescription = "RGB hex colour"
            filters = arrayOf(InputFilter.LengthFilter(7))
        }
        preview.addView(hex, LayoutParams(0, dp(48), 1f))
        customGroup.addView(preview)
        for ((index, title) in listOf("Hue", "Saturation", "Value").withIndex()) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(context).apply { text = title }, LayoutParams(dp(88), -2))
            val slider = SeekBar(context).apply {
                max = if (index == 0) 359 else 100
                contentDescription = title
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (updating) return
                        hsv[index] = if (index == 0) progress.toFloat() else progress / 100f
                        setPreview(Color.HSVToColor(hsv), syncSliders = false)
                    }
                })
            }
            sliders.add(slider)
            row.addView(slider, LayoutParams(0, dp(48), 1f))
            customGroup.addView(row)
        }
        val apply = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            setTextColor(0xfff3b366.toInt())
            isAllCaps = false
            text = "Apply colour"
            setOnClickListener {
                val value = validHex()
                if (value == null) hex.error = "Enter six RGB hex digits"
                else onChoose(value)
            }
        }
        val actions = LinearLayout(context)
        actions.addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = "Cancel"
            isAllCaps = false
            setOnClickListener {
                setPreview(current or Color.BLACK, syncSliders = true)
                customGroup.visibility = GONE
                presetGroup.visibility = VISIBLE
                onCustomChanged(false)
            }
        }, LayoutParams(0, dp(48), 1f))
        actions.addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = "Presets"
            isAllCaps = false
            setOnClickListener {
                if (validHex() == null) hex.error = "Enter six RGB hex digits"
                else { customGroup.visibility = GONE; presetGroup.visibility = VISIBLE; onCustomChanged(false) }
            }
        }, LayoutParams(0, dp(48), 1f))
        actions.addView(apply, LayoutParams(0, dp(48), 1.3f))
        customGroup.addView(actions)
        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (updating) return
                val value = validHex() ?: return
                chosen = value
                swatch.background = colourBackground(value)
                Color.colorToHSV(value, hsv)
                updating = true
                syncSliders()
                updating = false
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        setPreview(chosen, syncSliders = true)
    }

    private fun validHex(): Int? {
        val value = hex.text.toString().removePrefix("#")
        if (value.length != 6 || value.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
        return value.toIntOrNull(16)?.takeIf { it in 0..0xffffff }?.or(Color.BLACK)
    }

    private fun setPreview(color: Int, syncSliders: Boolean) {
        chosen = color
        updating = true
        swatch.background = colourBackground(color)
        hex.setText(format(color))
        if (syncSliders) {
            Color.colorToHSV(color, hsv)
            syncSliders()
        }
        updating = false
    }

    private fun syncSliders() {
        sliders[0].progress = hsv[0].roundToInt().coerceIn(0, 359)
        sliders[1].progress = (hsv[1] * 100).roundToInt()
        sliders[2].progress = (hsv[2] * 100).roundToInt()
    }

    private fun colourBackground(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(5).toFloat()
        setStroke(dp(1), 0xffc3c7ca.toInt())
    }

    private fun format(color: Int) = "#%06X".format(Locale.ROOT, color and 0xffffff)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        val presets = intArrayOf(
            Color.BLACK, 0xff404040.toInt(), 0xff808080.toInt(), 0xffc0c0c0.toInt(), Color.WHITE,
            Color.RED, 0xffffa000.toInt(), Color.YELLOW, Color.GREEN, Color.BLUE,
        )
    }
}
