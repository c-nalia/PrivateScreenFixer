package com.privatescreenfixer.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.privatescreenfixer.app.storage.ConfigRepository
import kotlin.math.roundToInt

/**
 * Floating mini calibration pad that can stay over any app or white test screen,
 * letting the user align the circle pixel-by-pixel in real usage context and then lock it.
 */
class FloatingCalibrator private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val repository = ConfigRepository.getInstance(appContext)
    private val engine = OverlayEngine.getInstance(appContext)

    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var statusText: TextView? = null
    private var stepPx: Int = 1

    fun isShowing(): Boolean = panelView != null

    fun show() {
        if (panelView != null) return
        if (!Settings.canDrawOverlays(appContext) && !engine.isAccessibilityHostActive()) return

        // Turn on crosshair guide while floating calibrator is open
        val cfg = repository.getConfig()
        if (!cfg.settings.overlayEnabled || !cfg.settings.showCalibrationCrosshair) {
            repository.updateSettings(
                cfg.settings.copy(
                    overlayEnabled = true,
                    showCalibrationCrosshair = true
                )
            )
        }

        val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(90)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val root = buildFloatingPanel(wm, params)
        runCatching {
            wm.addView(root, params)
            panelView = root
            panelParams = params
            updateCoordinatesLabel()
        }
    }

    fun dismiss(disableCrosshair: Boolean = true) {
        val view = panelView ?: return
        val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        runCatching {
            if (view.parent != null) wm.removeView(view)
        }
        panelView = null
        panelParams = null
        statusText = null

        if (disableCrosshair) {
            val cfg = repository.getConfig()
            if (cfg.settings.showCalibrationCrosshair) {
                repository.updateSettings(cfg.settings.copy(showCalibrationCrosshair = false))
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun buildFloatingPanel(
        wm: WindowManager,
        params: WindowManager.LayoutParams
    ): View {
        val container = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(238, 22, 26, 36))
                setStroke(dp(1), Color.argb(140, 108, 158, 255))
            }
        }

        val dragHeader = TextView(appContext).apply {
            text = "≡ Arraste este painel • Ajuste ao Pixel"
            setTextColor(Color.rgb(164, 174, 196))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6))
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        dragHeader.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).roundToInt()
                    params.y = initialY + (event.rawY - touchY).roundToInt()
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                else -> false
            }
        }
        container.addView(dragHeader)

        val coordLabel = TextView(appContext).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }
        statusText = coordLabel
        container.addView(coordLabel)

        // Row 1: Step selector & Up arrow
        val rowTop = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val stepBtn = miniButton("1 px")
        stepBtn.setOnClickListener {
            stepPx = when (stepPx) {
                1 -> 5
                5 -> 20
                else -> 1
            }
            stepBtn.text = "$stepPx px"
        }
        rowTop.addView(stepBtn)
        rowTop.addView(spacer(dp(8)))
        rowTop.addView(miniButton("▲") { moveBy(0, -stepPx) })
        rowTop.addView(spacer(dp(8)))
        rowTop.addView(miniButton("Mira") {
            val s = repository.getConfig().settings
            repository.updateSettings(s.copy(showCalibrationCrosshair = !s.showCalibrationCrosshair))
        })
        container.addView(rowTop)

        container.addView(spacerV(dp(6)))

        // Row 2: Left, Down, Right
        val rowMid = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowMid.addView(miniButton("◀") { moveBy(-stepPx, 0) })
        rowMid.addView(spacer(dp(8)))
        rowMid.addView(miniButton("▼") { moveBy(0, stepPx) })
        rowMid.addView(spacer(dp(8)))
        rowMid.addView(miniButton("▶") { moveBy(stepPx, 0) })
        container.addView(rowMid)

        container.addView(spacerV(dp(8)))

        // Row 3: Size -/+ & Opacity -/+
        val rowTune = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowTune.addView(miniButton("Tam -") { adjustSize(-stepPx) })
        rowTune.addView(spacer(dp(6)))
        rowTune.addView(miniButton("Tam +") { adjustSize(stepPx) })
        rowTune.addView(spacer(dp(10)))
        rowTune.addView(miniButton("Cor -") { adjustOpacity(-1f) })
        rowTune.addView(spacer(dp(6)))
        rowTune.addView(miniButton("Cor +") { adjustOpacity(1f) })
        container.addView(rowTune)

        container.addView(spacerV(dp(8)))

        val lockBtn = Button(appContext).apply {
            text = "Travar Posição ✓"
            isAllCaps = false
            setTextColor(Color.rgb(15, 17, 23))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.rgb(76, 224, 179))
            }
            setPadding(dp(14), dp(6), dp(14), dp(6))
            minHeight = dp(36)
            minimumHeight = dp(36)
            setOnClickListener { dismiss(disableCrosshair = true) }
        }
        container.addView(lockBtn)

        return container
    }

    private fun moveBy(dx: Int, dy: Int) {
        val portrait = DisplayCoordinates.getPortraitScreenSize(appContext)
        repository.nudgePosition(dx, dy, portrait.first, portrait.second)
        updateCoordinatesLabel()
    }

    private fun adjustSize(delta: Int) {
        val g = repository.getConfig().geometry
        repository.updateGeometry(g.copy(diameterPx = (g.diameterPx + delta).coerceIn(20, 1000)))
        updateCoordinatesLabel()
    }

    private fun adjustOpacity(deltaPercent: Float) {
        val style = repository.getConfig().activeStyle
        val maxCap = engine.getMaxAllowedOpacityPercent()
        repository.updateActiveStyle(
            style.copy(opacityPercent = (style.opacityPercent + deltaPercent).coerceIn(0f, maxCap))
        )
        updateCoordinatesLabel()
    }

    @SuppressLint("SetTextI18n")
    private fun updateCoordinatesLabel() {
        val cfg = repository.getConfig()
        val g = cfg.geometry
        statusText?.text =
            "X:${g.centerX}px  Y:${g.centerY}px  Ø:${g.diameterPx}px  ${cfg.activeStyle.opacityPercent.roundToInt()}%"
    }

    private fun miniButton(label: String, onClick: (() -> Unit)? = null): Button {
        return Button(appContext).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            minWidth = dp(52)
            minimumWidth = dp(52)
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                setColor(Color.rgb(42, 50, 68))
            }
            if (onClick != null) {
                setOnClickListener { onClick() }
            }
        }
    }

    private fun spacer(widthPx: Int): View = View(appContext).apply {
        layoutParams = LinearLayout.LayoutParams(widthPx, 1)
    }

    private fun spacerV(heightPx: Int): View = View(appContext).apply {
        layoutParams = LinearLayout.LayoutParams(1, heightPx)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            appContext.resources.displayMetrics
        ).roundToInt()

    companion object {
        @Volatile
        private var INSTANCE: FloatingCalibrator? = null

        fun getInstance(context: Context): FloatingCalibrator {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: FloatingCalibrator(context).also { INSTANCE = it }
            }
        }
    }
}
