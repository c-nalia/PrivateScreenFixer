package com.privatescreenfixer.app.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import kotlin.math.roundToInt

/**
 * Clean, reusable UI component builders with dark AMOLED-friendly styling
 * and hold-to-repeat support for pixel-accurate buttons.
 */
object UiKit {

    const val COLOR_BG = 0xFF0F1117.toInt()
    const val COLOR_CARD = 0xFF181C26.toInt()
    const val COLOR_ELEVATED = 0xFF232938.toInt()
    const val COLOR_PRIMARY = 0xFF6C9EFF.toInt()
    const val COLOR_ACCENT = 0xFF4CE0B3.toInt()
    const val COLOR_WARNING = 0xFFFFB74D.toInt()
    const val COLOR_TEXT = 0xFFF3F5FA.toInt()
    const val COLOR_TEXT_MUTED = 0xFFA4AEC4.toInt()
    const val COLOR_BORDER = 0xFF2B3244.toInt()

    private val repeatHandler = Handler(Looper.getMainLooper())

    fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).roundToInt()

    fun roundedBg(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 16,
        strokeColor: Int = 0,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(context, radiusDp).toFloat()
        setColor(fillColor)
        if (strokeColor != 0) {
            setStroke(dp(context, strokeWidthDp), strokeColor)
        }
    }

    fun card(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(context, COLOR_CARD, radiusDp = 18, strokeColor = COLOR_BORDER)
        val pad = dp(context, 16)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(context, 14)
        }
    }

    fun sectionTitle(context: Context, title: String, subtitle: String? = null): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(context, 10)
            }
        }
        box.addView(TextView(context).apply {
            text = title
            setTextColor(COLOR_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
            setTypeface(typeface, Typeface.BOLD)
        })
        if (!subtitle.isNullOrBlank()) {
            box.addView(TextView(context).apply {
                text = subtitle
                setTextColor(COLOR_TEXT_MUTED)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(0, dp(context, 2), 0, 0)
            })
        }
        return box
    }

    fun actionButton(
        context: Context,
        label: String,
        bgColor: Int = COLOR_ELEVATED,
        textColor: Int = COLOR_TEXT,
        weight: Float = 0f,
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        background = roundedBg(context, bgColor, radiusDp = 12)
        minHeight = dp(context, 42)
        minimumHeight = dp(context, 42)
        setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
        layoutParams = if (weight > 0f) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
        } else {
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        setOnClickListener { onClick() }
    }

    /**
     * Button that triggers immediately on tap and repeats smoothly while held down.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun repeatableButton(
        context: Context,
        label: String,
        widthDp: Int = 56,
        heightDp: Int = 44,
        bgColor: Int = COLOR_ELEVATED,
        onStep: () -> Unit
    ): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextColor(COLOR_TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTypeface(typeface, Typeface.BOLD)
        background = roundedBg(context, bgColor, radiusDp = 12, strokeColor = COLOR_BORDER)
        minWidth = dp(context, widthDp)
        minimumWidth = dp(context, widthDp)
        minHeight = dp(context, heightDp)
        minimumHeight = dp(context, heightDp)
        setPadding(0, 0, 0, 0)
        layoutParams = LinearLayout.LayoutParams(dp(context, widthDp), dp(context, heightDp))

        var repeating = false
        val repeater = object : Runnable {
            override fun run() {
                if (repeating && isPressed) {
                    onStep()
                    repeatHandler.postDelayed(this, 55L)
                }
            }
        }

        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    onStep()
                    repeating = true
                    repeatHandler.postDelayed(repeater, 340L)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    repeating = false
                    repeatHandler.removeCallbacks(repeater)
                    true
                }
                else -> false
            }
        }
    }

    class FineSliderControl(
        val root: View,
        private val valueLabel: TextView,
        private val seekBar: SeekBar,
        private val minVal: Int,
        private val maxVal: Int,
        private val formatter: (Int) -> String
    ) {
        private var suppressCallback = false

        fun setValue(value: Int) {
            val clamped = value.coerceIn(minVal, maxVal)
            suppressCallback = true
            seekBar.max = (maxVal - minVal).coerceAtLeast(1)
            seekBar.progress = clamped - minVal
            valueLabel.text = formatter(clamped)
            suppressCallback = false
        }

        fun updateRange(newMax: Int, currentValue: Int) {
            val safeMax = newMax.coerceAtLeast(minVal + 1)
            suppressCallback = true
            seekBar.max = safeMax - minVal
            val clamped = currentValue.coerceIn(minVal, safeMax)
            seekBar.progress = clamped - minVal
            valueLabel.text = formatter(clamped)
            suppressCallback = false
        }

        internal fun isSuppressed(): Boolean = suppressCallback
    }

    /**
     * Slider row paired with [-] and [+] repeatable fine buttons and tap-to-edit value label.
     */
    fun fineSliderRow(
        context: Context,
        title: String,
        minVal: Int,
        maxVal: Int,
        initialVal: Int,
        stepSize: Int = 1,
        allowDirectInput: Boolean = true,
        formatter: (Int) -> String,
        onValueChanged: (Int) -> Unit
    ): FineSliderControl {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(context, 10)
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleTv = TextView(context).apply {
            text = title
            setTextColor(COLOR_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val valueTv = TextView(context).apply {
            text = formatter(initialVal)
            setTextColor(COLOR_ACCENT)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(context, 8), dp(context, 2), dp(context, 8), dp(context, 2))
            if (allowDirectInput) {
                background = roundedBg(context, COLOR_ELEVATED, radiusDp = 8)
            }
        }
        header.addView(titleTv)
        header.addView(valueTv)
        wrapper.addView(header)

        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 4), 0, 0)
        }

        val seek = SeekBar(context).apply {
            max = (maxVal - minVal).coerceAtLeast(1)
            progress = (initialVal - minVal).coerceIn(0, max)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        lateinit var control: FineSliderControl

        val minusBtn = repeatableButton(context, "−", widthDp = 38, heightDp = 36) {
            val cur = minVal + seek.progress
            val next = (cur - stepSize).coerceAtLeast(minVal)
            if (next != cur) {
                control.setValue(next)
                onValueChanged(next)
            }
        }

        val plusBtn = repeatableButton(context, "+", widthDp = 38, heightDp = 36) {
            val curMax = minVal + seek.max
            val cur = minVal + seek.progress
            val next = (cur + stepSize).coerceAtMost(curMax)
            if (next != cur) {
                control.setValue(next)
                onValueChanged(next)
            }
        }

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val actual = minVal + progress
                valueTv.text = formatter(actual)
                if (fromUser && !control.isSuppressed()) {
                    onValueChanged(actual)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        if (allowDirectInput) {
            valueTv.setOnClickListener {
                val curMax = minVal + seek.max
                val curVal = minVal + seek.progress
                promptExactNumber(context, title, curVal, minVal, curMax) { entered ->
                    control.setValue(entered)
                    onValueChanged(entered)
                }
            }
        }

        controlsRow.addView(minusBtn)
        controlsRow.addView(seek)
        controlsRow.addView(plusBtn)
        wrapper.addView(controlsRow)

        control = FineSliderControl(wrapper, valueTv, seek, minVal, maxVal, formatter)
        return control
    }

    fun switchRow(
        context: Context,
        title: String,
        subtitle: String? = null,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ): Pair<View, SwitchCompat> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 6), 0, dp(context, 6))
        }

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(context, 10)
            }
        }
        textCol.addView(TextView(context).apply {
            text = title
            setTextColor(COLOR_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        })
        if (!subtitle.isNullOrBlank()) {
            textCol.addView(TextView(context).apply {
                text = subtitle
                setTextColor(COLOR_TEXT_MUTED)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            })
        }

        val sw = SwitchCompat(context).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }

        row.addView(textCol)
        row.addView(sw)
        return row to sw
    }

    fun horizontalChipStrip(context: Context): Pair<HorizontalScrollView, LinearLayout> {
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scroll.addView(row)
        return scroll to row
    }

    fun spaceH(context: Context, dpVal: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, dpVal), 1)
    }

    fun spaceV(context: Context, dpVal: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(context, dpVal))
    }

    fun promptExactNumber(
        context: Context,
        title: String,
        current: Int,
        minVal: Int,
        maxVal: Int,
        onConfirm: (Int) -> Unit
    ) {
        val input = EditText(context).apply {
            inputType = if (minVal < 0) {
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            } else {
                InputType.TYPE_CLASS_NUMBER
            }
            setText(current.toString())
            setSelection(text.length)
            setTextColor(Color.WHITE)
            setHintTextColor(COLOR_TEXT_MUTED)
            hint = "$minVal .. $maxVal"
        }
        val pad = dp(context, 20)
        val holder = LinearLayout(context).apply {
            setPadding(pad, dp(context, 10), pad, 0)
            addView(
                input,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        AlertDialog.Builder(context)
            .setTitle("$title ($minVal a $maxVal)")
            .setView(holder)
            .setPositiveButton("Aplicar") { _, _ ->
                val parsed = input.text.toString().trim().toIntOrNull()
                if (parsed != null) {
                    onConfirm(parsed.coerceIn(minVal, maxVal))
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
