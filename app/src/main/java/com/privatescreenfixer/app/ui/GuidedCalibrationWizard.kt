package com.privatescreenfixer.app.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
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
import android.widget.Toast
import com.privatescreenfixer.app.model.SpotStyle
import com.privatescreenfixer.app.overlay.DisplayCoordinates
import com.privatescreenfixer.app.overlay.OverlayEngine
import com.privatescreenfixer.app.storage.ConfigRepository
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive 7-step full-screen visual calibration wizard requiring ZERO color theory.
 *
 * Uses a 2-Point Contrast Compression Solver (Dark-Background Point + Bright-Background Point)
 * so the user can darken bright/white backgrounds MORE strongly without over-darkening dark apps,
 * then calibrates Red, Green, and Blue OLED subpixels independently ("Mais clara ou mais escura?"),
 * and finishes with Micro-Louver privacy texture + center hotspot damping.
 */
object GuidedCalibrationWizard {

    private const val BG_DARK_LEVEL = 42f
    private const val BG_BRIGHT_LEVEL = 242f

    @SuppressLint("SetTextI18n")
    fun show(context: Context, onFinished: () -> Unit = {}) {
        val repo = ConfigRepository.getInstance(context)
        val engine = OverlayEngine.getInstance(context)
        val portrait = DisplayCoordinates.getPortraitScreenSize(context)

        val originalConfig = repo.getConfig()
        val originalStyle = originalConfig.activeStyle
        val originalCrosshair = originalConfig.settings.showCalibrationCrosshair

        val maxAlpha01 = (engine.getMaxAllowedOpacityPercent() / 100f).coerceIn(0.20f, 1.0f)
        val minTransmission = (1f - maxAlpha01).coerceIn(0.05f, 0.85f)

        // Initialize 2-point curve (darkRatio at level 42, and per-channel brightRatio at level 242)
        val initAlpha = (originalStyle.opacityPercent / 100f).coerceIn(0.02f, maxAlpha01)
        val initR = Color.red(originalStyle.colorRgb)
        val initG = Color.green(originalStyle.colorRgb)
        val initB = Color.blue(originalStyle.colorRgb)
        val avgF = (initR + initG + initB) / 3f

        var darkRatio = ((BG_DARK_LEVEL * (1f - initAlpha) + avgF * initAlpha) / BG_DARK_LEVEL)
            .coerceIn(minTransmission, 0.98f)

        var brightR = ((BG_BRIGHT_LEVEL * (1f - initAlpha) + initR * initAlpha) / BG_BRIGHT_LEVEL)
            .coerceIn(minTransmission, 0.98f)
        var brightG = ((BG_BRIGHT_LEVEL * (1f - initAlpha) + initG * initAlpha) / BG_BRIGHT_LEVEL)
            .coerceIn(minTransmission, 0.98f)
        var brightB = ((BG_BRIGHT_LEVEL * (1f - initAlpha) + initB * initAlpha) / BG_BRIGHT_LEVEL)
            .coerceIn(minTransmission, 0.98f)

        var louverPct = originalStyle.louverTexturePercent
        var mattePct = originalStyle.matteGrainPercent
        var centerDampPct = originalStyle.centerDampingPercent
        var patternMode = originalStyle.patternMode

        var currentStep = 1
        var step7BgIndex = 0
        val step7Backgrounds = listOf(
            "Branco Puro" to Color.rgb(255, 255, 255),
            "Cinza Claro" to Color.rgb(222, 226, 232),
            "Cinza Escuro" to Color.rgb(42, 44, 50),
            "Leitura Quente" to Color.rgb(246, 239, 223)
        )

        /**
         * Solves the 2-point linear contrast equation:
         *   Out_c(242) = 242*(1 - alpha) + F_c*alpha = 242 * bright_c
         *   Out(42)    =  42*(1 - alpha) + F*alpha   =  42 * darkRatio
         * Allowing bright screens to receive stronger attenuation while keeping dark screens subtle!
         */
        fun applyLiveStyle() {
            val yLo = BG_DARK_LEVEL * darkRatio
            val yHiR = BG_BRIGHT_LEVEL * brightR
            val yHiG = BG_BRIGHT_LEVEL * brightG
            val yHiB = BG_BRIGHT_LEVEL * brightB

            val span = BG_BRIGHT_LEVEL - BG_DARK_LEVEL // 200f
            val slopeR = (yHiR - yLo) / span
            val slopeG = (yHiG - yLo) / span
            val slopeB = (yHiB - yLo) / span

            val minSlope = min(min(slopeR, min(slopeG, slopeB)), min(brightR, min(brightG, brightB)))
            val alpha01 = (1f - minSlope).coerceIn(0.02f, maxAlpha01)
            val oneMinusA = 1f - alpha01

            val fR = (((yHiR - BG_BRIGHT_LEVEL * oneMinusA) / alpha01)).roundToInt().coerceIn(0, 255)
            val fG = (((yHiG - BG_BRIGHT_LEVEL * oneMinusA) / alpha01)).roundToInt().coerceIn(0, 255)
            val fB = (((yHiB - BG_BRIGHT_LEVEL * oneMinusA) / alpha01)).roundToInt().coerceIn(0, 255)
            val rgb = Color.rgb(fR, fG, fB) and 0xFFFFFF

            val updated = SpotStyle(
                colorRgb = rgb,
                opacityPercent = (alpha01 * 100f).coerceIn(0f, engine.getMaxAllowedOpacityPercent()),
                edgeRingOpacityPercent = originalStyle.edgeRingOpacityPercent,
                edgeRingWidthPx = originalStyle.edgeRingWidthPx,
                edgeRingColorRgb = rgb,
                louverTexturePercent = louverPct,
                matteGrainPercent = mattePct,
                centerDampingPercent = centerDampPct,
                patternMode = patternMode,
                blackAbsorptionPercent = ((1f - ((fR + fG + fB) / (3f * 255f))) * 100f).coerceIn(0f, 100f),
                temperatureShift = ((brightR - brightB) * 350f).roundToInt().coerceIn(-100, 100),
                tintShift = (((brightR + brightB) * 0.5f - brightG) * 350f).roundToInt().coerceIn(-100, 100)
            )
            repo.updateActiveStyle(updated)
        }

        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(false)

        val root = FrameLayout(context)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedBg(
                context,
                Color.argb(240, 18, 22, 32),
                radiusDp = 20,
                strokeColor = UiKit.COLOR_BORDER
            )
            val pad = UiKit.dp(context, 16)
            setPadding(pad, UiKit.dp(context, 14), pad, UiKit.dp(context, 14))
        }

        val stepBadgeTv = TextView(context).apply {
            setTextColor(UiKit.COLOR_ACCENT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
        }
        card.addView(stepBadgeTv)

        val titleTv = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, UiKit.dp(context, 2), 0, UiKit.dp(context, 4))
        }
        card.addView(titleTv)

        val promptTv = TextView(context).apply {
            setTextColor(UiKit.COLOR_TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.8f)
        }
        card.addView(promptTv)

        val readoutTv = TextView(context).apply {
            typeface = Typeface.MONOSPACE
            setTextColor(UiKit.COLOR_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(context, 7), 0, UiKit.dp(context, 7))
        }
        card.addView(readoutTv)

        val dynamicControlsBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        card.addView(dynamicControlsBox)

        card.addView(UiKit.spaceV(context, 10))

        val navRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val cancelBtn = UiKit.actionButton(context, "Cancelar") {
            repo.updateActiveStyle(originalStyle)
            repo.updateSettings(repo.getConfig().settings.copy(showCalibrationCrosshair = originalCrosshair))
            dialog.dismiss()
            onFinished()
        }
        val backBtn = UiKit.actionButton(context, "← Voltar") {}
        val nextBtn = UiKit.actionButton(
            context,
            "Ficou Igual →",
            bgColor = UiKit.COLOR_ACCENT,
            textColor = Color.rgb(12, 16, 24),
            weight = 1f
        ) {}

        navRow.addView(cancelBtn)
        navRow.addView(UiKit.spaceH(context, 6))
        navRow.addView(backBtn)
        navRow.addView(UiKit.spaceH(context, 8))
        navRow.addView(nextBtn)
        card.addView(navRow)

        val cardLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        ).apply {
            val m = UiKit.dp(context, 14)
            setMargins(m, UiKit.dp(context, 42), m, m)
        }
        root.addView(card, cardLp)

        fun updateReadout() {
            val st = repo.getConfig().activeStyle
            val hex = String.format("#%06X", st.colorRgb and 0xFFFFFF)
            val darkCut = ((1f - darkRatio) * 100f).roundToInt()
            val brightCut = ((1f - ((brightR + brightG + brightB) / 3f)) * 100f).roundToInt()
            readoutTv.text =
                "Corte Escuras: $darkCut% • Corte Claras: $brightCut% • Op:${String.format("%.1f", st.opacityPercent)}% ($hex)"
        }

        fun buildLighterDarkerButtons(
            lighterLabel: String,
            darkerLabel: String,
            onBolinhaIsLighter: (Float) -> Unit,
            onBolinhaIsDarker: (Float) -> Unit
        ): View {
            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }

            val mainRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            mainRow.addView(
                UiKit.repeatableButton(context, lighterLabel, widthDp = 150, heightDp = 46) {
                    onBolinhaIsLighter(0.012f)
                    applyLiveStyle()
                    updateReadout()
                }.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    layoutParams = LinearLayout.LayoutParams(0, UiKit.dp(context, 46), 1f)
                }
            )
            mainRow.addView(UiKit.spaceH(context, 8))
            mainRow.addView(
                UiKit.repeatableButton(context, darkerLabel, widthDp = 150, heightDp = 46) {
                    onBolinhaIsDarker(0.012f)
                    applyLiveStyle()
                    updateReadout()
                }.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    layoutParams = LinearLayout.LayoutParams(0, UiKit.dp(context, 46), 1f)
                }
            )
            box.addView(mainRow)
            box.addView(UiKit.spaceV(context, 6))

            val fineRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            fineRow.addView(
                UiKit.actionButton(context, "Fino: +Escuro", weight = 1f) {
                    onBolinhaIsLighter(0.004f)
                    applyLiveStyle()
                    updateReadout()
                }
            )
            fineRow.addView(UiKit.spaceH(context, 8))
            fineRow.addView(
                UiKit.actionButton(context, "Fino: +Claro", weight = 1f) {
                    onBolinhaIsDarker(0.004f)
                    applyLiveStyle()
                    updateReadout()
                }
            )
            box.addView(fineRow)
            return box
        }

        fun renderStep() {
            dynamicControlsBox.removeAllViews()
            backBtn.visibility = if (currentStep > 1) View.VISIBLE else View.GONE

            val wantCrosshair = (currentStep == 1)
            if (repo.getConfig().settings.showCalibrationCrosshair != wantCrosshair) {
                repo.updateSettings(repo.getConfig().settings.copy(showCalibrationCrosshair = wantCrosshair))
            }

            when (currentStep) {
                1 -> {
                    root.setBackgroundColor(Color.rgb(235, 238, 244))
                    stepBadgeTv.text = "PASSO 1 DE 7 • POSIÇÃO DA BOLINHA"
                    titleTv.text = "Confirme o encaixe sobre o furo"
                    promptTv.text =
                        "Sua posição salva já está carregada! Se precisar de 1px de ajuste, use as setas abaixo; caso já esteja perfeita, avance para o teste de luminosidade."
                    nextBtn.text = "Posição OK • Iniciar →"

                    val row1 = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    row1.addView(UiKit.repeatableButton(context, "◀", 46, 40) {
                        repo.nudgePosition(-1, 0, portrait.first, portrait.second)
                        updateReadout()
                    })
                    row1.addView(UiKit.spaceH(context, 6))
                    row1.addView(UiKit.repeatableButton(context, "▲", 46, 40) {
                        repo.nudgePosition(0, -1, portrait.first, portrait.second)
                        updateReadout()
                    })
                    row1.addView(UiKit.spaceH(context, 6))
                    row1.addView(UiKit.repeatableButton(context, "▼", 46, 40) {
                        repo.nudgePosition(0, 1, portrait.first, portrait.second)
                        updateReadout()
                    })
                    row1.addView(UiKit.spaceH(context, 6))
                    row1.addView(UiKit.repeatableButton(context, "▶", 46, 40) {
                        repo.nudgePosition(1, 0, portrait.first, portrait.second)
                        updateReadout()
                    })
                    row1.addView(UiKit.spaceH(context, 10))
                    row1.addView(UiKit.repeatableButton(context, "Ø −", 50, 40) {
                        val g = repo.getConfig().geometry
                        repo.updateGeometry(g.copy(diameterPx = (g.diameterPx - 1).coerceAtLeast(20)))
                        updateReadout()
                    })
                    row1.addView(UiKit.spaceH(context, 6))
                    row1.addView(UiKit.repeatableButton(context, "Ø +", 50, 40) {
                        val g = repo.getConfig().geometry
                        repo.updateGeometry(g.copy(diameterPx = (g.diameterPx + 1).coerceAtMost(1000)))
                        updateReadout()
                    })
                    dynamicControlsBox.addView(row1)
                }

                2 -> {
                    root.setBackgroundColor(Color.rgb(42, 42, 44))
                    stepBadgeTv.text = "PASSO 2 DE 7 • PONTO DE CORES ESCURAS"
                    titleTv.text = "No fundo ESCURO, como está a bolinha?"
                    promptTv.text =
                        "Marcamos primeiro o ponto escuro para travá-lo! Assim, no próximo passo poderemos escurecer mais as cores claras SEM deixar a bolinha escura demais nos apps escuros."
                    nextBtn.text = "Escuro OK • Ir p/ Claras →"

                    dynamicControlsBox.addView(
                        buildLighterDarkerButtons(
                            lighterLabel = "☀ Está MAIS CLARA\n(Escurecer Escuras)",
                            darkerLabel = "🌑 Está MAIS ESCURA\n(Clarear Escuras)",
                            onBolinhaIsLighter = { step ->
                                darkRatio = (darkRatio - step).coerceIn(minTransmission, 0.98f)
                            },
                            onBolinhaIsDarker = { step ->
                                darkRatio = (darkRatio + step).coerceIn(minTransmission, 0.98f)
                            }
                        )
                    )
                }

                3 -> {
                    root.setBackgroundColor(Color.rgb(242, 242, 242))
                    stepBadgeTv.text = "PASSO 3 DE 7 • COMPRESSÃO DE CORES CLARAS"
                    titleTv.text = "Agora no fundo BRANCO/CLARO!"
                    promptTv.text =
                        "O ponto escuro do passo anterior está protegido! Se a bolinha ainda parecer acesa/clara no branco, toque em 'Está Mais Clara' para abafar só as cores claras."
                    nextBtn.text = "Branco Igual ✓"

                    dynamicControlsBox.addView(
                        buildLighterDarkerButtons(
                            lighterLabel = "☀ Está MAIS CLARA\n(Abafar Luz Clara)",
                            darkerLabel = "🌑 Está MAIS ESCURA\n(Aliviar Clara)",
                            onBolinhaIsLighter = { step ->
                                brightR = (brightR - step).coerceIn(minTransmission, 0.98f)
                                brightG = (brightG - step).coerceIn(minTransmission, 0.98f)
                                brightB = (brightB - step).coerceIn(minTransmission, 0.98f)
                            },
                            onBolinhaIsDarker = { step ->
                                brightR = (brightR + step).coerceIn(minTransmission, 0.98f)
                                brightG = (brightG + step).coerceIn(minTransmission, 0.98f)
                                brightB = (brightB + step).coerceIn(minTransmission, 0.98f)
                            }
                        )
                    )
                }

                4 -> {
                    root.setBackgroundColor(Color.rgb(232, 32, 32))
                    stepBadgeTv.text = "PASSO 4 DE 7 • CANAL VERMELHO ISOLADO"
                    titleTv.text = "Na tela VERMELHA, mais clara ou mais escura?"
                    promptTv.text =
                        "Só os pixels vermelhos estão acesos. Não precisa saber teoria de cor: apenas diga se a bolinha parece mais clara/acesa ou mais escura que o vermelho ao redor!"
                    nextBtn.text = "Vermelho Igual ✓"

                    dynamicControlsBox.addView(
                        buildLighterDarkerButtons(
                            lighterLabel = "🔴 Está MAIS CLARA\n(Menos Vermelho)",
                            darkerLabel = "⚫ Está MAIS ESCURA\n(Mais Vermelho)",
                            onBolinhaIsLighter = { step ->
                                brightR = (brightR - step).coerceIn(minTransmission, 0.98f)
                            },
                            onBolinhaIsDarker = { step ->
                                brightR = (brightR + step).coerceIn(minTransmission, 0.98f)
                            }
                        )
                    )
                }

                5 -> {
                    root.setBackgroundColor(Color.rgb(26, 206, 72))
                    stepBadgeTv.text = "PASSO 5 DE 7 • CANAL VERDE ISOLADO"
                    titleTv.text = "Na tela VERDE, mais clara ou mais escura?"
                    promptTv.text =
                        "Agora só os pixels verdes estão acesos (o vermelho já ficou salvo). Deixe o brilho da bolinha igual ao verde ao redor."
                    nextBtn.text = "Verde Igual ✓"

                    dynamicControlsBox.addView(
                        buildLighterDarkerButtons(
                            lighterLabel = "🟢 Está MAIS CLARA\n(Menos Verde)",
                            darkerLabel = "⚫ Está MAIS ESCURA\n(Mais Verde)",
                            onBolinhaIsLighter = { step ->
                                brightG = (brightG - step).coerceIn(minTransmission, 0.98f)
                            },
                            onBolinhaIsDarker = { step ->
                                brightG = (brightG + step).coerceIn(minTransmission, 0.98f)
                            }
                        )
                    )
                }

                6 -> {
                    root.setBackgroundColor(Color.rgb(34, 98, 246))
                    stepBadgeTv.text = "PASSO 6 DE 7 • CANAL AZUL ISOLADO"
                    titleTv.text = "Na tela AZUL, mais clara ou mais escura?"
                    promptTv.text =
                        "Agora só os pixels azuis estão acesos (vermelho e verde seguem travados). Iguale o brilho azul da bolinha com o resto da tela."
                    nextBtn.text = "Azul Igual ✓"

                    dynamicControlsBox.addView(
                        buildLighterDarkerButtons(
                            lighterLabel = "🔵 Está MAIS CLARA\n(Menos Azul)",
                            darkerLabel = "⚫ Está MAIS ESCURA\n(Mais Azul)",
                            onBolinhaIsLighter = { step ->
                                brightB = (brightB - step).coerceIn(minTransmission, 0.98f)
                            },
                            onBolinhaIsDarker = { step ->
                                brightB = (brightB + step).coerceIn(minTransmission, 0.98f)
                            }
                        )
                    )
                }

                7 -> {
                    val bgPair = step7Backgrounds[step7BgIndex]
                    root.setBackgroundColor(bgPair.second)
                    stepBadgeTv.text = "PASSO 7 DE 7 • TEXTURA MICRO-PERSIANA & PROVA FINAL"
                    titleTv.text = "Tirar aspecto de 'vidro liso' nas cores claras"
                    promptTv.text =
                        "A película tem micro-persianas foscas e o furo é vidro liso. Teste uma textura abaixo e toque no fundo da tela (${bgPair.first}) para conferir no claro e no escuro!"
                    nextBtn.text = "Salvar Calibração ✓"

                    val presetsRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    val modes = listOf(
                        "Liso" to Triple(SpotStyle.PATTERN_NONE, 0f, 0f),
                        "Persiana" to Triple(SpotStyle.PATTERN_MICRO_LOUVER, 40f, 22f),
                        "Malha" to Triple(SpotStyle.PATTERN_PRIVACY_MESH, 38f, 18f),
                        "Fosco" to Triple(SpotStyle.PATTERN_MATTE_GRAIN, 36f, 44f)
                    )
                    modes.forEachIndexed { idx, item ->
                        val active = patternMode == item.second.first
                        presetsRow.addView(
                            UiKit.actionButton(
                                context,
                                item.first,
                                bgColor = if (active) UiKit.COLOR_PRIMARY else UiKit.COLOR_ELEVATED,
                                textColor = if (active) Color.rgb(12, 16, 24) else UiKit.COLOR_TEXT,
                                weight = 1f
                            ) {
                                patternMode = item.second.first
                                louverPct = item.second.second
                                mattePct = item.second.third
                                applyLiveStyle()
                                renderStep()
                            }
                        )
                        if (idx < modes.lastIndex) presetsRow.addView(UiKit.spaceH(context, 6))
                    }
                    dynamicControlsBox.addView(presetsRow)
                    dynamicControlsBox.addView(UiKit.spaceV(context, 8))

                    val centerRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    centerRow.addView(
                        UiKit.actionButton(context, "Abafar Centro −", weight = 1f) {
                            centerDampPct = (centerDampPct - 8f).coerceAtLeast(0f)
                            applyLiveStyle()
                            updateReadout()
                        }
                    )
                    centerRow.addView(UiKit.spaceH(context, 6))
                    centerRow.addView(
                        UiKit.actionButton(context, "Abafar Centro +", weight = 1f) {
                            centerDampPct = (centerDampPct + 8f).coerceAtMost(60f)
                            applyLiveStyle()
                            updateReadout()
                        }
                    )
                    centerRow.addView(UiKit.spaceH(context, 6))
                    centerRow.addView(
                        UiKit.actionButton(context, "Fundo: ${bgPair.first}", weight = 1f) {
                            step7BgIndex = (step7BgIndex + 1) % step7Backgrounds.size
                            renderStep()
                        }
                    )
                    dynamicControlsBox.addView(centerRow)
                }
            }
            updateReadout()
        }

        backBtn.setOnClickListener {
            if (currentStep > 1) {
                currentStep--
                renderStep()
            }
        }

        nextBtn.setOnClickListener {
            if (currentStep < 7) {
                currentStep++
                renderStep()
            } else {
                repo.updateSettings(repo.getConfig().settings.copy(showCalibrationCrosshair = false))
                Toast.makeText(
                    context,
                    "Calibração óptica salva com sucesso!",
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
                onFinished()
            }
        }

        root.setOnClickListener {
            if (currentStep == 7) {
                step7BgIndex = (step7BgIndex + 1) % step7Backgrounds.size
                renderStep()
            }
        }

        applyLiveStyle()
        renderStep()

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
