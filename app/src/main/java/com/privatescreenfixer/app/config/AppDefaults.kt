package com.privatescreenfixer.app.config

import android.graphics.Color

/**
 * Centralized defaults, presets, and tuning constants.
 * Easy to customize when adapting or extending the project on GitHub.
 */
object AppDefaults {

    // Position ratios relative to portrait physical screen dimensions.
    // Galaxy S24 Ultra ultrasonic sensor sits horizontally centered (~50%) and ~78.2% from top.
    const val DEFAULT_X_RATIO = 0.50f
    const val DEFAULT_Y_RATIO = 0.782f
    const val CENTER_Y_RATIO = 0.50f

    // Default cutout diameter ratio (~27% of portrait width -> ~292px on 1080p, ~388px on 1440p)
    const val DEFAULT_DIAMETER_RATIO = 0.27f

    // Bounds for geometry (in physical pixels)
    const val MIN_DIAMETER_PX = 20
    const val MAX_DIAMETER_PX = 1000
    const val MAX_OVAL_OFFSET_PX = 200
    const val MAX_FEATHER_PX = 80
    const val MAX_EDGE_RING_WIDTH_PX = 30

    // Default optical compensation values for privacy screen protectors
    const val DEFAULT_OPACITY_PERCENT = 32f
    const val DEFAULT_COLOR_RGB = 0x101318 // Neutral slightly cool charcoal tint typical of privacy films
    const val DEFAULT_FEATHER_PX = 4
    const val DEFAULT_EDGE_RING_OPACITY_PERCENT = 0f
    const val DEFAULT_EDGE_RING_WIDTH_PX = 3

    // Temporary fingerprint scan pause duration (e.g., for in-app banking biometrics)
    const val DEFAULT_PAUSE_SECONDS = 15

    // Safe cap under Android 12+ untrusted overlay touch pass-through threshold (0.80f)
    const val STANDARD_OVERLAY_MAX_SAFE_ALPHA = 0.79f

    data class ColorPreset(
        val id: String,
        val label: String,
        val description: String,
        val colorRgb: Int,
        val suggestedOpacity: Float
    )

    val COLOR_PRESETS: List<ColorPreset> = listOf(
        ColorPreset(
            id = "smoke_neutral",
            label = "Fumê Neutro",
            description = "Escurecimento puro para películas privativas cinza/pretas",
            colorRgb = Color.rgb(12, 12, 14),
            suggestedOpacity = 32f
        ),
        ColorPreset(
            id = "privacy_cool",
            label = "Película Fria",
            description = "Compensa películas com leve tom azulado/acinzentado",
            colorRgb = Color.rgb(14, 20, 30),
            suggestedOpacity = 34f
        ),
        ColorPreset(
            id = "privacy_warm",
            label = "Película Grafite Quente",
            description = "Compensa películas com micro-persiana de tom levemente âmbar/marrom",
            colorRgb = Color.rgb(26, 20, 14),
            suggestedOpacity = 32f
        ),
        ColorPreset(
            id = "amoled_night",
            label = "Modo Escuro / Noite",
            description = "Suave para uso noturno e apps com tema escuro",
            colorRgb = Color.rgb(6, 6, 8),
            suggestedOpacity = 22f
        ),
        ColorPreset(
            id = "reading_amber",
            label = "Conforto / Leitura",
            description = "Reduz o brilho branco azulado do recorte em fundos claros",
            colorRgb = Color.rgb(38, 26, 10),
            suggestedOpacity = 36f
        ),
        ColorPreset(
            id = "soft_lighten",
            label = "Clarear / Difusor",
            description = "Tom claro translúcido para uniformizar fundos específicos",
            colorRgb = Color.rgb(225, 230, 238),
            suggestedOpacity = 18f
        )
    )
}
