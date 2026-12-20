package com.privatescreenfixer.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.privatescreenfixer.app.config.AppDefaults
import com.privatescreenfixer.app.model.FullConfiguration
import com.privatescreenfixer.app.model.SpotStyle
import com.privatescreenfixer.app.overlay.DisplayCoordinates
import com.privatescreenfixer.app.overlay.FloatingCalibrator
import com.privatescreenfixer.app.overlay.OpticalColorHelper
import com.privatescreenfixer.app.overlay.OverlayEngine
import com.privatescreenfixer.app.service.OverlayForegroundService
import com.privatescreenfixer.app.storage.ConfigRepository
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity(), ConfigRepository.Listener {

    private lateinit var repository: ConfigRepository
    private lateinit var engine: OverlayEngine

    private var nudgeStepPx: Int = 1
    private var suppressUiUpdates: Boolean = false

    // UI references for live state sync
    private lateinit var masterSwitch: SwitchCompat
    private lateinit var permissionStatusBanner: TextView
    private lateinit var overlayPermButton: Button
    private lateinit var accessibilityModeButton: Button
    private lateinit var coordinatesSummaryTv: TextView
    private lateinit var stepChipContainer: LinearLayout

    private lateinit var xSlider: UiKit.FineSliderControl
    private lateinit var ySlider: UiKit.FineSliderControl
    private lateinit var diameterSlider: UiKit.FineSliderControl
    private lateinit var ovalWidthSlider: UiKit.FineSliderControl
    private lateinit var ovalHeightSlider: UiKit.FineSliderControl
    private lateinit var featherSlider: UiKit.FineSliderControl

    private lateinit var colorSwatchView: View
    private lateinit var hexButton: Button
    private lateinit var opacityCapHintTv: TextView
    private lateinit var opacitySlider: UiKit.FineSliderControl
    private lateinit var patternChipsRow: LinearLayout
    private lateinit var louverTextureSlider: UiKit.FineSliderControl
    private lateinit var centerDampSlider: UiKit.FineSliderControl
    private lateinit var temperatureSlider: UiKit.FineSliderControl
    private lateinit var tintSlider: UiKit.FineSliderControl
    private lateinit var redSlider: UiKit.FineSliderControl
    private lateinit var greenSlider: UiKit.FineSliderControl
    private lateinit var blueSlider: UiKit.FineSliderControl
    private lateinit var edgeRingOpacitySlider: UiKit.FineSliderControl
    private lateinit var edgeRingWidthSlider: UiKit.FineSliderControl

    private lateinit var profileChipsRow: LinearLayout
    private lateinit var crosshairSwitch: SwitchCompat
    private lateinit var unlockedOnlySwitch: SwitchCompat
    private lateinit var rotationSwitch: SwitchCompat
    private lateinit var darkThemeSwitch: SwitchCompat
    private lateinit var brightnessAdaptSwitch: SwitchCompat
    private lateinit var dynamicContrastSwitch: SwitchCompat
    private lateinit var bootSwitch: SwitchCompat
    private lateinit var appRulesSummaryTv: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = ConfigRepository.getInstance(this)
        engine = OverlayEngine.getInstance(this)

        val portrait = DisplayCoordinates.getPortraitScreenSize(this)
        repository.ensureResolutionAligned(portrait.first, portrait.second)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(UiKit.COLOR_BG)
            isFillViewport = true
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiKit.dp(this@MainActivity, 16)
            setPadding(pad, UiKit.dp(this@MainActivity, 20), pad, UiKit.dp(this@MainActivity, 32))
        }

        content.addView(buildHeader())
        content.addView(buildMasterAndQuickActionsCard())
        content.addView(buildPixelPositionCard(portrait.first, portrait.second))
        content.addView(buildOpticalColorCard())
        content.addView(buildProfilesAndRulesCard())
        content.addView(buildBackupCard())

        scroll.addView(content)
        setContentView(scroll)

        requestNotificationPermissionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        repository.addListener(this)
        val portrait = DisplayCoordinates.getPortraitScreenSize(this)
        val cfg = repository.ensureResolutionAligned(portrait.first, portrait.second)
        syncUiFromConfig(cfg)
        OverlayForegroundService.syncServiceState(this)
    }

    override fun onPause() {
        repository.removeListener(this)
        super.onPause()
    }

    override fun onConfigurationChanged(config: FullConfiguration) {
        runOnUiThread {
            if (!suppressUiUpdates) {
                syncUiFromConfig(config)
            }
        }
    }

    private fun buildHeader(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = UiKit.dp(this@MainActivity, 14)
            }
        }
        box.addView(TextView(this).apply {
            text = "PrivateScreenFixer"
            setTextColor(UiKit.COLOR_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = "Compensação óptica pixel a pixel para o recorte do leitor digital em películas privativas"
            setTextColor(UiKit.COLOR_TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, UiKit.dp(this@MainActivity, 3), 0, 0)
        })
        return box
    }

    private fun buildMasterAndQuickActionsCard(): View {
        val card = UiKit.card(this)

        val (toggleRow, sw) = UiKit.switchRow(
            context = this,
            title = "Ativar Bolinha de Compensação",
            subtitle = "Aplica o filtro sobre o recorte claro da película quando desbloqueado",
            checked = repository.getConfig().settings.overlayEnabled
        ) { enabled ->
            if (suppressUiUpdates) return@switchRow
            if (enabled && !engine.canDrawOverlay()) {
                masterSwitch.isChecked = false
                promptOverlayPermission()
                return@switchRow
            }
            val s = repository.getConfig().settings
            repository.updateSettings(s.copy(overlayEnabled = enabled))
            OverlayForegroundService.syncServiceState(this)
        }
        masterSwitch = sw
        card.addView(toggleRow)

        permissionStatusBanner = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            val p = UiKit.dp(this@MainActivity, 10)
            setPadding(p, UiKit.dp(this@MainActivity, 8), p, UiKit.dp(this@MainActivity, 8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = UiKit.dp(this@MainActivity, 8)
                bottomMargin = UiKit.dp(this@MainActivity, 8)
            }
        }
        card.addView(permissionStatusBanner)

        val permButtonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        overlayPermButton = UiKit.actionButton(
            context = this,
            label = "Permissão de Sobrepor",
            bgColor = UiKit.COLOR_PRIMARY,
            textColor = Color.rgb(12, 16, 24),
            weight = 1f
        ) {
            promptOverlayPermission()
        }
        permButtonsRow.addView(overlayPermButton)
        permButtonsRow.addView(UiKit.spaceH(this, 8))

        accessibilityModeButton = UiKit.actionButton(
            context = this,
            label = "Modo Por-App (Opcional)",
            weight = 1f
        ) {
            showAccessibilityExplanationDialog()
        }
        permButtonsRow.addView(accessibilityModeButton)
        card.addView(permButtonsRow)

        card.addView(UiKit.spaceV(this, 10))

        // Prominent 1-Tap Guided Visual Color & Light Calibration Wizard
        card.addView(
            UiKit.actionButton(
                context = this,
                label = "✦ Calibração Guiada de Cor e Luz (Passo a Passo)",
                bgColor = UiKit.COLOR_ACCENT,
                textColor = Color.rgb(12, 16, 24)
            ) {
                ensureOverlayActiveBeforeTool {
                    GuidedCalibrationWizard.show(this) {
                        syncUiFromConfig(repository.getConfig())
                    }
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = UiKit.dp(this@MainActivity, 8)
                }
            }
        )

        // Quick Calibration Tools Row
        val toolsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toolsRow.addView(
            UiKit.actionButton(
                context = this,
                label = "Tela Branca / Teste",
                bgColor = UiKit.COLOR_ELEVATED,
                weight = 1f
            ) {
                ensureOverlayActiveBeforeTool {
                    TestBackdropDialog.show(this)
                }
            }
        )
        toolsRow.addView(UiKit.spaceH(this, 8))
        toolsRow.addView(
            UiKit.actionButton(
                context = this,
                label = "Calibrador Flutuante",
                bgColor = UiKit.COLOR_ELEVATED,
                weight = 1f
            ) {
                ensureOverlayActiveBeforeTool {
                    val fc = FloatingCalibrator.getInstance(this)
                    if (fc.isShowing()) {
                        fc.dismiss(disableCrosshair = true)
                    } else {
                        fc.show()
                        Toast.makeText(
                            this,
                            "Painel flutuante aberto! Você pode minimizar o app e alinhar sobre qualquer tela.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        )
        card.addView(toolsRow)

        card.addView(UiKit.spaceV(this, 8))

        val pauseRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pauseRow.addView(
            UiKit.actionButton(
                context = this,
                label = "Pausar 15s (Usar Digital em App)",
                weight = 1f
            ) {
                engine.pauseTemporarily(AppDefaults.DEFAULT_PAUSE_SECONDS)
                Toast.makeText(this, "Bolinha oculta por 15 segundos", Toast.LENGTH_SHORT).show()
            }
        )
        card.addView(pauseRow)

        return card
    }

    @SuppressLint("SetTextI18n")
    private fun buildPixelPositionCard(portraitW: Int, portraitH: Int): View {
        val card = UiKit.card(this)
        card.addView(
            UiKit.sectionTitle(
                this,
                "Posição e Tamanho (Pixel a Pixel)",
                "Toque nas setas para mover 1 px exato (segure para mover rápido) ou toque nos números para digitar"
            )
        )

        coordinatesSummaryTv = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextColor(UiKit.COLOR_ACCENT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
            background = UiKit.roundedBg(this@MainActivity, UiKit.COLOR_ELEVATED, radiusDp = 10)
            val p = UiKit.dp(this@MainActivity, 8)
            setPadding(p, p, p, p)
        }
        card.addView(coordinatesSummaryTv)
        card.addView(UiKit.spaceV(this, 10))

        // Step size selector (1px, 2px, 5px, 20px)
        val stepRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stepRow.addView(TextView(this).apply {
            text = "Passo das setas:"
            setTextColor(UiKit.COLOR_TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        stepChipContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        stepRow.addView(stepChipContainer)
        card.addView(stepRow)
        renderStepChips()

        card.addView(UiKit.spaceV(this, 12))

        // D-Pad layout
        val dpadBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        dpadBox.addView(
            UiKit.repeatableButton(this, "▲", widthDp = 68, heightDp = 46) {
                nudge(0, -nudgeStepPx)
            }
        )
        dpadBox.addView(UiKit.spaceV(this, 6))

        val midRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        midRow.addView(
            UiKit.repeatableButton(this, "◀", widthDp = 68, heightDp = 46) {
                nudge(-nudgeStepPx, 0)
            }
        )
        midRow.addView(UiKit.spaceH(this, 8))
        midRow.addView(
            UiKit.actionButton(this, "Centralizar X") {
                val p = DisplayCoordinates.getPortraitScreenSize(this)
                val g = repository.getConfig().geometry
                repository.updateGeometry(g.copy(centerX = p.first / 2))
            }
        )
        midRow.addView(UiKit.spaceH(this, 8))
        midRow.addView(
            UiKit.repeatableButton(this, "▶", widthDp = 68, heightDp = 46) {
                nudge(nudgeStepPx, 0)
            }
        )
        dpadBox.addView(midRow)
        dpadBox.addView(UiKit.spaceV(this, 6))

        dpadBox.addView(
            UiKit.repeatableButton(this, "▼", widthDp = 68, heightDp = 46) {
                nudge(0, nudgeStepPx)
            }
        )
        card.addView(dpadBox)

        card.addView(UiKit.spaceV(this, 10))

        // Quick preset positions (S24 Ultra ultrasonic position vs exact center)
        val posPresetsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        posPresetsRow.addView(
            UiKit.actionButton(this, "Posição Digital (~78%)", weight = 1f) {
                val p = DisplayCoordinates.getPortraitScreenSize(this)
                val g = repository.getConfig().geometry
                repository.updateGeometry(
                    g.copy(
                        centerX = (p.first * AppDefaults.DEFAULT_X_RATIO).roundToInt(),
                        centerY = (p.second * AppDefaults.DEFAULT_Y_RATIO).roundToInt()
                    )
                )
            }
        )
        posPresetsRow.addView(UiKit.spaceH(this, 8))
        posPresetsRow.addView(
            UiKit.actionButton(this, "Meio da Tela (50%)", weight = 1f) {
                val p = DisplayCoordinates.getPortraitScreenSize(this)
                val g = repository.getConfig().geometry
                repository.updateGeometry(
                    g.copy(
                        centerX = p.first / 2,
                        centerY = (p.second * AppDefaults.CENTER_Y_RATIO).roundToInt()
                    )
                )
            }
        )
        card.addView(posPresetsRow)

        val (crossRow, crossSw) = UiKit.switchRow(
            context = this,
            title = "Mostrar Mira Guia de Alinhamento",
            subtitle = "Desenha um anel fino e cruz central enquanto você alinha no furo da película",
            checked = repository.getConfig().settings.showCalibrationCrosshair
        ) { checked ->
            if (!suppressUiUpdates) {
                val s = repository.getConfig().settings
                repository.updateSettings(s.copy(showCalibrationCrosshair = checked))
            }
        }
        crosshairSwitch = crossSw
        card.addView(UiKit.spaceV(this, 6))
        card.addView(crossRow)
        card.addView(UiKit.spaceV(this, 8))

        val g = repository.getConfig().geometry

        xSlider = UiKit.fineSliderRow(
            context = this,
            title = "Posição Horizontal (X)",
            minVal = 0,
            maxVal = portraitW.coerceAtLeast(100),
            initialVal = g.centerX,
            formatter = { "$it px" }
        ) { newX ->
            if (!suppressUiUpdates) {
                repository.updateGeometry(repository.getConfig().geometry.copy(centerX = newX))
            }
        }
        card.addView(xSlider.root)

        ySlider = UiKit.fineSliderRow(
            context = this,
            title = "Posição Vertical (Y)",
            minVal = 0,
            maxVal = portraitH.coerceAtLeast(100),
            initialVal = g.centerY,
            formatter = { "$it px" }
        ) { newY ->
            if (!suppressUiUpdates) {
                repository.updateGeometry(repository.getConfig().geometry.copy(centerY = newY))
            }
        }
        card.addView(ySlider.root)

        diameterSlider = UiKit.fineSliderRow(
            context = this,
            title = "Diâmetro da Bolinha",
            minVal = AppDefaults.MIN_DIAMETER_PX,
            maxVal = AppDefaults.MAX_DIAMETER_PX,
            initialVal = g.diameterPx,
            formatter = { "$it px" }
        ) { newD ->
            if (!suppressUiUpdates) {
                repository.updateGeometry(repository.getConfig().geometry.copy(diameterPx = newD))
            }
        }
        card.addView(diameterSlider.root)

        featherSlider = UiKit.fineSliderRow(
            context = this,
            title = "Suavização da Borda (Esfumaçado)",
            minVal = 0,
            maxVal = AppDefaults.MAX_FEATHER_PX,
            initialVal = g.featherPx,
            formatter = { "$it px" }
        ) { newF ->
            if (!suppressUiUpdates) {
                repository.updateGeometry(repository.getConfig().geometry.copy(featherPx = newF))
            }
        }
        card.addView(featherSlider.root)

        ovalWidthSlider = UiKit.fineSliderRow(
            context = this,
            title = "Ajuste Fino Largura Oval",
            minVal = -AppDefaults.MAX_OVAL_OFFSET_PX,
            maxVal = AppDefaults.MAX_OVAL_OFFSET_PX,
            initialVal = g.widthAdjustPx,
            formatter = { if (it >= 0) "+$it px" else "$it px" }
        ) { adjW ->
            if (!suppressUiUpdates) {
                repository.updateGeometry(repository.getConfig().geometry.copy(widthAdjustPx = adjW))
            }
        }
        card.addView(ovalWidthSlider.root)

        ovalHeightSlider = UiKit.fineSliderRow(
            context = this,
            title = "Ajuste Fino Altura Oval",
            minVal = -AppDefaults.MAX_OVAL_OFFSET_PX,
            maxVal = AppDefaults.MAX_OVAL_OFFSET_PX,
            initialVal = g.heightAdjustPx,
            formatter = { if (it >= 0) "+$it px" else "$it px" }
        ) { adjH ->
            if (!suppressUiUpdates) {
                repository.updateGeometry(repository.getConfig().geometry.copy(heightAdjustPx = adjH))
            }
        }
        card.addView(ovalHeightSlider.root)

        return card
    }

    private fun buildOpticalColorCard(): View {
        val card = UiKit.card(this)
        card.addView(
            UiKit.sectionTitle(
                this,
                "Escurecimento, Cor e Borda Óptica",
                "Ajuste o tom exato para igualar a coloração da sua película privativa"
            )
        )

        // Color preview + Hex button
        val previewRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = UiKit.dp(this@MainActivity, 10)
            }
        }

        colorSwatchView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                UiKit.dp(this@MainActivity, 44),
                UiKit.dp(this@MainActivity, 44)
            ).apply {
                marginEnd = UiKit.dp(this@MainActivity, 12)
            }
        }
        previewRow.addView(colorSwatchView)

        previewRow.addView(TextView(this).apply {
            text = "Cor ativa do filtro\nToque no código Hex para digitar"
            setTextColor(UiKit.COLOR_TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        hexButton = UiKit.actionButton(this, "#101318") {
            promptHexColorDialog()
        }
        previewRow.addView(hexButton)
        card.addView(previewRow)

        // Preset color chips
        val (presetScroll, presetRow) = UiKit.horizontalChipStrip(this)
        AppDefaults.COLOR_PRESETS.forEach { preset ->
            val chip = UiKit.actionButton(this, preset.label) {
                val cur = repository.getConfig().activeStyle
                val cap = engine.getMaxAllowedOpacityPercent()
                repository.updateActiveStyle(
                    cur.copy(
                        colorRgb = preset.colorRgb and 0xFFFFFF,
                        opacityPercent = preset.suggestedOpacity.coerceAtMost(cap)
                    )
                )
            }
            presetRow.addView(chip)
            presetRow.addView(UiKit.spaceH(this, 8))
        }
        card.addView(presetScroll)
        card.addView(UiKit.spaceV(this, 12))

        val style = repository.getConfig().activeStyle
        val maxCapTenths = (engine.getMaxAllowedOpacityPercent() * 10f).roundToInt()

        // Opacity in 0.5% precision (stored as tenths 0..1000)
        opacitySlider = UiKit.fineSliderRow(
            context = this,
            title = "Opacidade / Escurecimento",
            minVal = 0,
            maxVal = maxCapTenths,
            initialVal = (style.opacityPercent * 10f).roundToInt(),
            stepSize = 5, // 0.5% per tap
            allowDirectInput = false,
            formatter = { tenths -> String.format("%.1f%%", tenths / 10f) }
        ) { tenths ->
            if (!suppressUiUpdates) {
                val cur = repository.getConfig().activeStyle
                repository.updateActiveStyle(cur.copy(opacityPercent = tenths / 10f))
            }
        }
        card.addView(opacitySlider.root)

        opacityCapHintTv = TextView(this).apply {
            setTextColor(UiKit.COLOR_TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, 0, 0, UiKit.dp(this@MainActivity, 10))
        }
        card.addView(opacityCapHintTv)

        // Virtual Privacy Film Pattern Selector (Malha / Micro-Persiana / Fosco)
        card.addView(TextView(this).apply {
            text = "Efeito de Película Privativa Virtual (Corta 'Luz Viva' em Cores Claras)"
            setTextColor(UiKit.COLOR_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, UiKit.dp(this@MainActivity, 2), 0, UiKit.dp(this@MainActivity, 6))
        })
        val (patternScroll, pRow) = UiKit.horizontalChipStrip(this)
        patternChipsRow = pRow
        card.addView(patternScroll)
        card.addView(UiKit.spaceV(this, 10))

        louverTextureSlider = UiKit.fineSliderRow(
            context = this,
            title = "Intensidade da Película Virtual / Fosco",
            minVal = 0,
            maxVal = 100,
            initialVal = style.louverTexturePercent.roundToInt(),
            formatter = { "$it%" }
        ) { pct ->
            if (!suppressUiUpdates) {
                val cur = repository.getConfig().activeStyle
                val nextMode = if (pct > 0 && cur.patternMode == SpotStyle.PATTERN_NONE) {
                    SpotStyle.PATTERN_PRIVACY_MESH
                } else if (pct == 0) {
                    SpotStyle.PATTERN_NONE
                } else {
                    cur.patternMode
                }
                repository.updateActiveStyle(
                    cur.copy(
                        patternMode = nextMode,
                        louverTexturePercent = pct.toFloat(),
                        matteGrainPercent = (pct * 0.6f)
                    )
                )
            }
        }
        card.addView(louverTextureSlider.root)

        centerDampSlider = UiKit.fineSliderRow(
            context = this,
            title = "Abafador de Luz no Centro do Furo",
            minVal = 0,
            maxVal = 60,
            initialVal = style.centerDampingPercent.roundToInt(),
            formatter = { "$it%" }
        ) { pct ->
            if (!suppressUiUpdates) {
                val cur = repository.getConfig().activeStyle
                repository.updateActiveStyle(cur.copy(centerDampingPercent = pct.toFloat()))
            }
        }
        card.addView(centerDampSlider.root)

        // Easy Perceptual Sliders (No Color Theory)
        temperatureSlider = UiKit.fineSliderRow(
            context = this,
            title = "Temperatura (Frio/Azul ↔ Quente/Âmbar)",
            minVal = -100,
            maxVal = 100,
            initialVal = style.temperatureShift,
            formatter = { if (it > 0) "+$it Quente" else if (it < 0) "$it Frio" else "0 Neutro" }
        ) { temp ->
            if (!suppressUiUpdates) {
                val cur = repository.getConfig().activeStyle
                val newRgb = OpticalColorHelper.computeColorRgb(
                    cur.blackAbsorptionPercent,
                    temp,
                    cur.tintShift
                )
                repository.updateActiveStyle(
                    cur.copy(
                        temperatureShift = temp,
                        colorRgb = newRgb,
                        edgeRingColorRgb = newRgb
                    )
                )
            }
        }
        card.addView(temperatureSlider.root)

        tintSlider = UiKit.fineSliderRow(
            context = this,
            title = "Equilíbrio (Esverdeado ↔ Rosado)",
            minVal = -100,
            maxVal = 100,
            initialVal = style.tintShift,
            formatter = { if (it > 0) "+$it Rosado" else if (it < 0) "$it Verde" else "0 Neutro" }
        ) { tint ->
            if (!suppressUiUpdates) {
                val cur = repository.getConfig().activeStyle
                val newRgb = OpticalColorHelper.computeColorRgb(
                    cur.blackAbsorptionPercent,
                    cur.temperatureShift,
                    tint
                )
                repository.updateActiveStyle(
                    cur.copy(
                        tintShift = tint,
                        colorRgb = newRgb,
                        edgeRingColorRgb = newRgb
                    )
                )
            }
        }
        card.addView(tintSlider.root)

        redSlider = UiKit.fineSliderRow(
            context = this,
            title = "Tom Vermelho (R)",
            minVal = 0,
            maxVal = 255,
            initialVal = Color.red(style.colorRgb),
            formatter = { it.toString() }
        ) { r ->
            if (!suppressUiUpdates) updateColorChannel(r = r)
        }
        card.addView(redSlider.root)

        greenSlider = UiKit.fineSliderRow(
            context = this,
            title = "Tom Verde (G)",
            minVal = 0,
            maxVal = 255,
            initialVal = Color.green(style.colorRgb),
            formatter = { it.toString() }
        ) { g ->
            if (!suppressUiUpdates) updateColorChannel(g = g)
        }
        card.addView(greenSlider.root)

        blueSlider = UiKit.fineSliderRow(
            context = this,
            title = "Tom Azul (B)",
            minVal = 0,
            maxVal = 255,
            initialVal = Color.blue(style.colorRgb),
            formatter = { it.toString() }
        ) { b ->
            if (!suppressUiUpdates) updateColorChannel(b = b)
        }
        card.addView(blueSlider.root)

        // Optional Edge Ring compensation for bright cut bevel on glass screen protectors
        edgeRingOpacitySlider = UiKit.fineSliderRow(
            context = this,
            title = "Anel de Compensação na Borda (Opcional)",
            minVal = 0,
            maxVal = (engine.getMaxAllowedOpacityPercent()).roundToInt(),
            initialVal = style.edgeRingOpacityPercent.roundToInt(),
            formatter = { "$it%" }
        ) { pct ->
            if (!suppressUiUpdates) {
                val cur = repository.getConfig().activeStyle
                repository.updateActiveStyle(
                    cur.copy(
                        edgeRingOpacityPercent = pct.toFloat(),
                        edgeRingColorRgb = cur.colorRgb
                    )
                )
            }
        }
        card.addView(edgeRingOpacitySlider.root)

        edgeRingWidthSlider = UiKit.fineSliderRow(
            context = this,
            title = "Espessura do Anel da Borda",
            minVal = 1,
            maxVal = AppDefaults.MAX_EDGE_RING_WIDTH_PX,
            initialVal = style.edgeRingWidthPx,
            formatter = { "$it px" }
        ) { wPx ->
            if (!suppressUiUpdates) {
                val cur = repository.getConfig().activeStyle
                repository.updateActiveStyle(cur.copy(edgeRingWidthPx = wPx))
            }
        }
        card.addView(edgeRingWidthSlider.root)

        return card
    }

    private fun buildProfilesAndRulesCard(): View {
        val card = UiKit.card(this)
        card.addView(
            UiKit.sectionTitle(
                this,
                "Perfis de Uso e Comportamento",
                "Alterne rápido conforme o uso (apps claros, modo noturno, vídeos) e controle quando exibir"
            )
        )

        val (profileScroll, chipsRow) = UiKit.horizontalChipStrip(this)
        profileChipsRow = chipsRow
        card.addView(profileScroll)
        card.addView(UiKit.spaceV(this, 8))

        val profileManageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        profileManageRow.addView(
            UiKit.actionButton(this, "+ Salvar Novo Perfil", weight = 1f) {
                promptCreateProfileDialog()
            }
        )
        profileManageRow.addView(UiKit.spaceH(this, 8))
        profileManageRow.addView(
            UiKit.actionButton(this, "Excluir Perfil Atual", weight = 1f) {
                val cfg = repository.getConfig()
                if (cfg.profiles.size <= 1) {
                    Toast.makeText(this, "Mantenha ao menos um perfil.", Toast.LENGTH_SHORT).show()
                } else {
                    repository.deleteProfile(cfg.settings.activeProfileId)
                }
            }
        )
        card.addView(profileManageRow)
        card.addView(UiKit.spaceV(this, 10))

        val s = repository.getConfig().settings

        val (unlockRow, unlockSw) = UiKit.switchRow(
            context = this,
            title = "Só aparecer quando desbloqueado",
            subtitle = "Oculta automaticamente na tela de bloqueio e no Always-On Display para não atrapalhar a digital",
            checked = s.onlyWhenUnlocked
        ) { checked ->
            if (!suppressUiUpdates) {
                repository.updateSettings(repository.getConfig().settings.copy(onlyWhenUnlocked = checked))
            }
        }
        unlockedOnlySwitch = unlockSw
        card.addView(unlockRow)

        val (rotRow, rotSw) = UiKit.switchRow(
            context = this,
            title = "Acompanhar rotação da tela (Paisagem / Retrato)",
            subtitle = "Mantém a bolinha presa ao furo físico do vidro ao girar o celular em vídeos e jogos",
            checked = s.followScreenRotation
        ) { checked ->
            if (!suppressUiUpdates) {
                repository.updateSettings(repository.getConfig().settings.copy(followScreenRotation = checked))
            }
        }
        rotationSwitch = rotSw
        card.addView(rotRow)

        val (darkRow, darkSw) = UiKit.switchRow(
            context = this,
            title = "Alternar conforme Tema Claro / Escuro do Android",
            subtitle = "Usa 'Uso Claro / Dia' no tema claro e 'Apps Escuros / Noite' no modo escuro",
            checked = s.autoSwitchDarkTheme
        ) { checked ->
            if (!suppressUiUpdates) {
                repository.updateSettings(repository.getConfig().settings.copy(autoSwitchDarkTheme = checked))
            }
        }
        darkThemeSwitch = darkSw
        card.addView(darkRow)

        val (brightRow, brightSw) = UiKit.switchRow(
            context = this,
            title = "Adaptar opacidade ao brilho da tela",
            subtitle = "Ajusta suavemente a intensidade conforme você aumenta ou reduz o brilho do celular",
            checked = s.adaptToScreenBrightness
        ) { checked ->
            if (!suppressUiUpdates) {
                repository.updateSettings(repository.getConfig().settings.copy(adaptToScreenBrightness = checked))
            }
        }
        brightnessAdaptSwitch = brightSw
        card.addView(brightRow)

        val (dynRow, dynSw) = UiKit.switchRow(
            context = this,
            title = "Contraste Dinâmico em Cores Claras (Modo Avançado)",
            subtitle = "Lê o brilho ao redor da bolinha (requer Acessibilidade) para escurecer mais em fundos brancos e zerar no preto AMOLED",
            checked = s.dynamicContrastEnabled
        ) { checked ->
            if (!suppressUiUpdates) {
                if (checked && !engine.isAccessibilityHostActive()) {
                    Toast.makeText(
                        this,
                        "Ative o 'Modo Por-App / Acessibilidade' acima para leitura dinâmica de cores claras!",
                        Toast.LENGTH_LONG
                    ).show()
                }
                repository.updateSettings(repository.getConfig().settings.copy(dynamicContrastEnabled = checked))
            }
        }
        dynamicContrastSwitch = dynSw
        card.addView(dynRow)

        val (bootRow, bootSw) = UiKit.switchRow(
            context = this,
            title = "Iniciar automaticamente ao ligar o celular",
            subtitle = "Restaura a proteção assim que o aparelho é reiniciado e desbloqueado",
            checked = s.startOnBoot
        ) { checked ->
            if (!suppressUiUpdates) {
                repository.updateSettings(repository.getConfig().settings.copy(startOnBoot = checked))
            }
        }
        bootSwitch = bootSw
        card.addView(bootRow)

        card.addView(UiKit.spaceV(this, 10))

        appRulesSummaryTv = TextView(this).apply {
            setTextColor(UiKit.COLOR_TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, 0, UiKit.dp(this@MainActivity, 6))
        }
        card.addView(appRulesSummaryTv)

        card.addView(
            UiKit.actionButton(
                context = this,
                label = "Regras por Aplicativo (Bancos, Vídeos, Jogos...)",
                bgColor = UiKit.COLOR_ELEVATED
            ) {
                AppRulesDialog.show(this) {
                    syncUiFromConfig(repository.getConfig())
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        )

        return card
    }

    private fun buildBackupCard(): View {
        val card = UiKit.card(this)
        card.addView(
            UiKit.sectionTitle(
                this,
                "Backup e Compartilhamento (JSON)",
                "Exporte ou importe suas coordenadas e perfis facilmente"
            )
        )

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            UiKit.actionButton(this, "Copiar JSON", weight = 1f) {
                val json = repository.getConfig().toJsonString()
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("PrivateScreenFixer", json))
                Toast.makeText(this, "Configuração copiada para a área de transferência!", Toast.LENGTH_SHORT).show()
            }
        )
        row.addView(UiKit.spaceH(this, 8))
        row.addView(
            UiKit.actionButton(this, "Importar JSON", weight = 1f) {
                promptImportJsonDialog()
            }
        )
        card.addView(row)
        return card
    }

    @SuppressLint("SetTextI18n")
    private fun syncUiFromConfig(cfg: FullConfiguration) {
        suppressUiUpdates = true
        try {
            val snap = DisplayCoordinates.getDisplaySnapshot(this)
            val hasOverlayPerm = Settings.canDrawOverlays(this)
            val hasA11y = engine.isAccessibilityHostActive()

            masterSwitch.isChecked = cfg.settings.overlayEnabled && (hasOverlayPerm || hasA11y)

            when {
                hasA11y -> {
                    permissionStatusBanner.text =
                        "✓ Modo Avançado ativo (Opacidade 0–100% + Regras automáticas por aplicativo)"
                    permissionStatusBanner.setTextColor(UiKit.COLOR_ACCENT)
                    permissionStatusBanner.background =
                        UiKit.roundedBg(this, Color.argb(40, 76, 224, 179), radiusDp = 10)
                    overlayPermButton.text = if (hasOverlayPerm) "Sobrepor: OK ✓" else "Permissão Sobrepor"
                    accessibilityModeButton.text = "Modo Por-App: Ativo ✓"
                }
                hasOverlayPerm -> {
                    permissionStatusBanner.text =
                        "✓ Permissão de sobreposição concedida • Toque passa 100% livre pela bolinha"
                    permissionStatusBanner.setTextColor(UiKit.COLOR_ACCENT)
                    permissionStatusBanner.background =
                        UiKit.roundedBg(this, Color.argb(35, 76, 224, 179), radiusDp = 10)
                    overlayPermButton.text = "Sobrepor: OK ✓"
                    accessibilityModeButton.text = "Modo Por-App (Opcional)"
                }
                else -> {
                    permissionStatusBanner.text =
                        "⚠ Passo 1: Conceda a permissão 'Aparecer sobre outros apps' para exibir a bolinha na tela."
                    permissionStatusBanner.setTextColor(UiKit.COLOR_WARNING)
                    permissionStatusBanner.background =
                        UiKit.roundedBg(this, Color.argb(40, 255, 183, 77), radiusDp = 10)
                    overlayPermButton.text = "Liberar Permissão Agora"
                    accessibilityModeButton.text = "Modo Por-App (Opcional)"
                }
            }

            val g = cfg.geometry
            coordinatesSummaryTv.text =
                "Centro: X=${g.centerX}px, Y=${g.centerY}px • Tam: ${g.effectiveWidthPx}×${g.effectiveHeightPx}px\nTela física detectada: ${snap.portraitWidth}×${snap.portraitHeight} px"

            xSlider.updateRange(snap.portraitWidth.coerceAtLeast(100), g.centerX)
            ySlider.updateRange(snap.portraitHeight.coerceAtLeast(100), g.centerY)
            diameterSlider.setValue(g.diameterPx)
            featherSlider.setValue(g.featherPx)
            ovalWidthSlider.setValue(g.widthAdjustPx)
            ovalHeightSlider.setValue(g.heightAdjustPx)
            crosshairSwitch.isChecked = cfg.settings.showCalibrationCrosshair

            val st = cfg.activeStyle
            val rgb = st.colorRgb and 0xFFFFFF
            val hex = String.format("#%06X", rgb)
            hexButton.text = hex
            colorSwatchView.background = UiKit.roundedBg(
                this,
                Color.rgb(Color.red(rgb), Color.green(rgb), Color.blue(rgb)),
                radiusDp = 12,
                strokeColor = Color.WHITE
            )

            val maxCap = engine.getMaxAllowedOpacityPercent()
            opacitySlider.updateRange((maxCap * 10f).roundToInt(), (st.opacityPercent * 10f).roundToInt())
            opacityCapHintTv.text = if (hasA11y) {
                "Modo Acessibilidade ativo: opacidade liberada até 100% sem bloquear toques."
            } else {
                "No Android 12+, o modo padrão vai até ${maxCap.roundToInt()}% para garantir que o toque na tela nunca seja bloqueado (películas privativas geralmente precisam de 20% a 45%)."
            }

            renderPatternChips(st)
            louverTextureSlider.setValue(st.louverTexturePercent.roundToInt())
            centerDampSlider.setValue(st.centerDampingPercent.roundToInt())
            temperatureSlider.setValue(st.temperatureShift)
            tintSlider.setValue(st.tintShift)

            redSlider.setValue(Color.red(rgb))
            greenSlider.setValue(Color.green(rgb))
            blueSlider.setValue(Color.blue(rgb))
            edgeRingOpacitySlider.updateRange(maxCap.roundToInt(), st.edgeRingOpacityPercent.roundToInt())
            edgeRingWidthSlider.setValue(st.edgeRingWidthPx)

            renderProfileChips(cfg)

            unlockedOnlySwitch.isChecked = cfg.settings.onlyWhenUnlocked
            rotationSwitch.isChecked = cfg.settings.followScreenRotation
            darkThemeSwitch.isChecked = cfg.settings.autoSwitchDarkTheme
            brightnessAdaptSwitch.isChecked = cfg.settings.adaptToScreenBrightness
            dynamicContrastSwitch.isChecked = cfg.settings.dynamicContrastEnabled
            bootSwitch.isChecked = cfg.settings.startOnBoot

            val rulesCount = cfg.appRules.size
            appRulesSummaryTv.text = if (rulesCount == 0) {
                "Nenhuma regra específica por aplicativo configurada."
            } else if (hasA11y) {
                "$rulesCount aplicativo(s) com regra automática ativa."
            } else {
                "$rulesCount regra(s) salva(s) • Ative o 'Modo Por-App (Opcional)' acima para detectar mudanças de app automaticamente."
            }
        } finally {
            suppressUiUpdates = false
        }
    }

    private fun renderStepChips() {
        stepChipContainer.removeAllViews()
        listOf(1, 2, 5, 20).forEach { step ->
            val selected = step == nudgeStepPx
            val btn = UiKit.actionButton(
                context = this,
                label = "${step}px",
                bgColor = if (selected) UiKit.COLOR_PRIMARY else UiKit.COLOR_ELEVATED,
                textColor = if (selected) Color.rgb(12, 16, 24) else UiKit.COLOR_TEXT
            ) {
                nudgeStepPx = step
                renderStepChips()
            }
            stepChipContainer.addView(btn)
            if (step != 20) stepChipContainer.addView(UiKit.spaceH(this, 6))
        }
    }

    private fun renderPatternChips(style: SpotStyle) {
        patternChipsRow.removeAllViews()
        val modes = listOf(
            SpotStyle.PATTERN_NONE to "Liso",
            SpotStyle.PATTERN_PRIVACY_MESH to "Malha Privativa (Xadrez)",
            SpotStyle.PATTERN_MICRO_LOUVER to "Micro-Persiana Anti-Moiré",
            SpotStyle.PATTERN_MATTE_GRAIN to "Fosco Anti-Brilho"
        )
        modes.forEach { (modeId, label) ->
            val active = style.patternMode == modeId
            val chip = UiKit.actionButton(
                context = this,
                label = if (active) "✓ $label" else label,
                bgColor = if (active) UiKit.COLOR_PRIMARY else UiKit.COLOR_ELEVATED,
                textColor = if (active) Color.rgb(12, 16, 24) else UiKit.COLOR_TEXT
            ) {
                val cur = repository.getConfig().activeStyle
                val nextStrength = if (modeId == SpotStyle.PATTERN_NONE) {
                    0f
                } else if (cur.louverTexturePercent < 10f) {
                    38f
                } else {
                    cur.louverTexturePercent
                }
                repository.updateActiveStyle(
                    cur.copy(
                        patternMode = modeId,
                        louverTexturePercent = nextStrength,
                        matteGrainPercent = nextStrength * 0.6f
                    )
                )
            }
            patternChipsRow.addView(chip)
            patternChipsRow.addView(UiKit.spaceH(this, 8))
        }
    }

    private fun renderProfileChips(cfg: FullConfiguration) {
        profileChipsRow.removeAllViews()
        cfg.profiles.forEach { profile ->
            val active = profile.id == cfg.settings.activeProfileId
            val chip = UiKit.actionButton(
                context = this,
                label = if (active) "✓ ${profile.name}" else profile.name,
                bgColor = if (active) UiKit.COLOR_ACCENT else UiKit.COLOR_ELEVATED,
                textColor = if (active) Color.rgb(12, 16, 24) else UiKit.COLOR_TEXT
            ) {
                repository.selectProfile(profile.id)
            }
            profileChipsRow.addView(chip)
            profileChipsRow.addView(UiKit.spaceH(this, 8))
        }
    }

    private fun nudge(dx: Int, dy: Int) {
        val portrait = DisplayCoordinates.getPortraitScreenSize(this)
        repository.nudgePosition(dx, dy, portrait.first, portrait.second)
    }

    private fun updateColorChannel(r: Int? = null, g: Int? = null, b: Int? = null) {
        val cur = repository.getConfig().activeStyle
        val newRgb = Color.rgb(
            r ?: Color.red(cur.colorRgb),
            g ?: Color.green(cur.colorRgb),
            b ?: Color.blue(cur.colorRgb)
        ) and 0xFFFFFF
        repository.updateActiveStyle(cur.copy(colorRgb = newRgb, edgeRingColorRgb = newRgb))
    }

    private fun ensureOverlayActiveBeforeTool(onReady: () -> Unit) {
        if (!engine.canDrawOverlay()) {
            promptOverlayPermission()
            return
        }
        val cfg = repository.getConfig()
        if (!cfg.settings.overlayEnabled) {
            repository.updateSettings(cfg.settings.copy(overlayEnabled = true))
            OverlayForegroundService.syncServiceState(this)
        }
        onReady()
    }

    private fun promptOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }.onFailure {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    private fun showAccessibilityExplanationDialog() {
        AlertDialog.Builder(this)
            .setTitle("Modo Avançado / Por Aplicativo (Opcional)")
            .setMessage(
                "O modo padrão de sobreposição já funciona perfeitamente até 79% de opacidade sem precisar de Acessibilidade.\n\n" +
                    "Ative o serviço de Acessibilidade do PrivateScreenFixer somente se você quiser:\n" +
                    "• Trocar automaticamente a cor/opacidade ou ocultar a bolinha ao abrir apps específicos (como apps de banco);\n" +
                    "• Usar opacidade entre 80% e 100% sem bloquear o toque no Android 12+.\n\n" +
                    "Dica Samsung One UI (S24 Ultra): se o Android mostrar 'Configuração restrita' por ser um APK instalado fora da loja, abra Configurações -> Aplicativos -> PrivateScreenFixer -> menu (⋮) no canto superior -> 'Permitir configurações restritas'."
            )
            .setPositiveButton("Abrir Acessibilidade") { _, _ ->
                runCatching {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }
            .setNeutralButton("Info do App") { _, _ ->
                runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun promptHexColorDialog() {
        val cur = repository.getConfig().activeStyle.colorRgb and 0xFFFFFF
        val input = EditText(this).apply {
            setText(String.format("#%06X", cur))
            setSelection(text.length)
            setTextColor(Color.WHITE)
            hint = "#RRGGBB"
            setHintTextColor(UiKit.COLOR_TEXT_MUTED)
        }
        val pad = UiKit.dp(this, 20)
        val box = LinearLayout(this).apply {
            setPadding(pad, UiKit.dp(this@MainActivity, 10), pad, 0)
            addView(
                input,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        AlertDialog.Builder(this)
            .setTitle("Cor em Hexadecimal (#RRGGBB)")
            .setView(box)
            .setPositiveButton("Aplicar") { _, _ ->
                val raw = input.text.toString().trim().removePrefix("#")
                if (raw.length == 6) {
                    val parsed = raw.toIntOrNull(16)
                    if (parsed != null) {
                        val st = repository.getConfig().activeStyle
                        repository.updateActiveStyle(st.copy(colorRgb = parsed, edgeRingColorRgb = parsed))
                    }
                } else {
                    Toast.makeText(this, "Use o formato #RRGGBB (6 dígitos hex)", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun promptCreateProfileDialog() {
        val input = EditText(this).apply {
            hint = "Ex: YouTube, WhatsApp, Brilho Alto..."
            setTextColor(Color.WHITE)
            setHintTextColor(UiKit.COLOR_TEXT_MUTED)
        }
        val pad = UiKit.dp(this, 20)
        val box = LinearLayout(this).apply {
            setPadding(pad, UiKit.dp(this@MainActivity, 10), pad, 0)
            addView(
                input,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        AlertDialog.Builder(this)
            .setTitle("Salvar cor/opacidade atual como novo perfil")
            .setView(box)
            .setPositiveButton("Salvar") { _, _ ->
                val name = input.text.toString()
                repository.saveNewProfile(name)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun promptImportJsonDialog() {
        val input = EditText(this).apply {
            hint = "Cole aqui o JSON exportado..."
            setTextColor(Color.WHITE)
            setHintTextColor(UiKit.COLOR_TEXT_MUTED)
            minLines = 4
        }
        val pad = UiKit.dp(this, 20)
        val box = LinearLayout(this).apply {
            setPadding(pad, UiKit.dp(this@MainActivity, 10), pad, 0)
            addView(
                input,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        AlertDialog.Builder(this)
            .setTitle("Importar Configuração JSON")
            .setView(box)
            .setPositiveButton("Importar") { _, _ ->
                val ok = repository.importJson(input.text.toString())
                if (ok) {
                    Toast.makeText(this, "Configuração importada com sucesso!", Toast.LENGTH_SHORT).show()
                    OverlayForegroundService.syncServiceState(this)
                } else {
                    Toast.makeText(this, "JSON inválido.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQ_NOTIF
                )
            }
        }
    }

    companion object {
        private const val REQ_NOTIF = 501
    }
}
