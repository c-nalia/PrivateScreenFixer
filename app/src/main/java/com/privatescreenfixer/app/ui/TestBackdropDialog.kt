package com.privatescreenfixer.app.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.privatescreenfixer.app.overlay.DisplayCoordinates
import com.privatescreenfixer.app.overlay.OverlayEngine
import com.privatescreenfixer.app.storage.ConfigRepository
import kotlin.math.roundToInt

/**
 * Full-screen immersive color test canvas so the user can place pure white, neutral grays,
 * or common app background colors behind the physical screen-protector cutout and dial in
 * the exact opacity, position, and tint until the bright cutout disappears.
 */
object TestBackdropDialog {

    private data class BackdropSample(val label: String, val bgColor: Int, val darkText: Boolean)

    private val SAMPLES = listOf(
        BackdropSample("Branco Puro", Color.rgb(255, 255, 255), true),
        BackdropSample("Cinza Claro", Color.rgb(232, 235, 240), true),
        BackdropSample("Cinza Médio", Color.rgb(160, 165, 174), true),
        BackdropSample("Leitura Quente", Color.rgb(248, 241, 227), true),
        BackdropSample("Azul Claro", Color.rgb(220, 236, 255), true),
        BackdropSample("Cinza Escuro", Color.rgb(34, 38, 46), false),
        BackdropSample("Preto AMOLED", Color.rgb(0, 0, 0), false)
    )

    @SuppressLint("SetTextI18n")
    fun show(context: Context) {
        val repo = ConfigRepository.getInstance(context)
        val engine = OverlayEngine.getInstance(context)

        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        var sampleIndex = 0

        val root = FrameLayout(context).apply {
            setBackgroundColor(SAMPLES[0].bgColor)
        }

        val topHint = TextView(context).apply {
            text = "Toque no fundo para trocar a cor de teste"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(context, 42), 0, 0)
        }
        root.addView(
            topHint,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        val bottomPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedBg(
                context,
                Color.argb(232, 20, 24, 34),
                radiusDp = 20,
                strokeColor = UiKit.COLOR_BORDER
            )
            val pad = UiKit.dp(context, 14)
            setPadding(pad, pad, pad, pad)
        }

        val infoLabel = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
        }
        bottomPanel.addView(infoLabel)
        bottomPanel.addView(UiKit.spaceV(context, 8))

        fun refreshInfo() {
            val cfg = repo.getConfig()
            val sample = SAMPLES[sampleIndex]
            infoLabel.text =
                "Fundo: ${sample.label} • X:${cfg.geometry.centerX} Y:${cfg.geometry.centerY} • Ø:${cfg.geometry.diameterPx}px • Opacidade:${cfg.activeStyle.opacityPercent.roundToInt()}%"
        }

        val rowControls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val portrait = DisplayCoordinates.getPortraitScreenSize(context)

        rowControls.addView(UiKit.repeatableButton(context, "◀", 42, 38) {
            repo.nudgePosition(-1, 0, portrait.first, portrait.second)
            refreshInfo()
        })
        rowControls.addView(UiKit.spaceH(context, 4))
        rowControls.addView(UiKit.repeatableButton(context, "▲", 42, 38) {
            repo.nudgePosition(0, -1, portrait.first, portrait.second)
            refreshInfo()
        })
        rowControls.addView(UiKit.spaceH(context, 4))
        rowControls.addView(UiKit.repeatableButton(context, "▼", 42, 38) {
            repo.nudgePosition(0, 1, portrait.first, portrait.second)
            refreshInfo()
        })
        rowControls.addView(UiKit.spaceH(context, 4))
        rowControls.addView(UiKit.repeatableButton(context, "▶", 42, 38) {
            repo.nudgePosition(1, 0, portrait.first, portrait.second)
            refreshInfo()
        })
        rowControls.addView(UiKit.spaceH(context, 10))
        rowControls.addView(UiKit.repeatableButton(context, "Op −", 54, 38) {
            val st = repo.getConfig().activeStyle
            repo.updateActiveStyle(st.copy(opacityPercent = (st.opacityPercent - 1f).coerceAtLeast(0f)))
            refreshInfo()
        })
        rowControls.addView(UiKit.spaceH(context, 4))
        rowControls.addView(UiKit.repeatableButton(context, "Op +", 54, 38) {
            val st = repo.getConfig().activeStyle
            val cap = engine.getMaxAllowedOpacityPercent()
            repo.updateActiveStyle(st.copy(opacityPercent = (st.opacityPercent + 1f).coerceAtMost(cap)))
            refreshInfo()
        })
        bottomPanel.addView(rowControls)
        bottomPanel.addView(UiKit.spaceV(context, 8))

        val rowActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowActions.addView(
            UiKit.actionButton(context, "Mira Guia", weight = 1f) {
                val s = repo.getConfig().settings
                repo.updateSettings(s.copy(showCalibrationCrosshair = !s.showCalibrationCrosshair))
            }
        )
        rowActions.addView(UiKit.spaceH(context, 8))
        rowActions.addView(
            UiKit.actionButton(
                context,
                "Fechar Teste",
                bgColor = UiKit.COLOR_PRIMARY,
                textColor = Color.rgb(12, 16, 24),
                weight = 1f
            ) {
                dialog.dismiss()
            }
        )
        bottomPanel.addView(rowActions)

        val panelLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        ).apply {
            val margin = UiKit.dp(context, 14)
            setMargins(margin, UiKit.dp(context, 78), margin, margin)
        }
        root.addView(bottomPanel, panelLp)

        root.setOnClickListener {
            sampleIndex = (sampleIndex + 1) % SAMPLES.size
            val sample = SAMPLES[sampleIndex]
            root.setBackgroundColor(sample.bgColor)
            topHint.setTextColor(if (sample.darkText) Color.DKGRAY else Color.LTGRAY)
            refreshInfo()
        }

        refreshInfo()
        dialog.setContentView(root)
        dialog.window?.let { win ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                win.attributes = win.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                win.setDecorFitsSystemWindows(false)
                win.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                win.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    )
            }
        }
        dialog.show()
    }
}
