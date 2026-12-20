package com.privatescreenfixer.app.model

import com.privatescreenfixer.app.config.AppDefaults
import org.json.JSONArray
import org.json.JSONObject

/**
 * Physical geometry of the compensation spot stored in portrait (ROTATION_0) pixels,
 * along with the reference display resolution used during calibration so it adapts
 * cleanly if the device switches between FHD+ and QHD+ (e.g. Samsung Galaxy S24 Ultra).
 */
data class SpotGeometry(
    val centerX: Int,
    val centerY: Int,
    val diameterPx: Int,
    val widthAdjustPx: Int = 0,
    val heightAdjustPx: Int = 0,
    val featherPx: Int = AppDefaults.DEFAULT_FEATHER_PX,
    val refPortraitWidth: Int = 1080,
    val refPortraitHeight: Int = 2340
) {
    val effectiveWidthPx: Int
        get() = (diameterPx + widthAdjustPx).coerceAtLeast(AppDefaults.MIN_DIAMETER_PX)

    val effectiveHeightPx: Int
        get() = (diameterPx + heightAdjustPx).coerceAtLeast(AppDefaults.MIN_DIAMETER_PX)

    fun scaledToResolution(portraitWidth: Int, portraitHeight: Int): SpotGeometry {
        if (portraitWidth <= 0 || portraitHeight <= 0) return this
        if (portraitWidth == refPortraitWidth && portraitHeight == refPortraitHeight) return this
        val scaleX = portraitWidth.toFloat() / refPortraitWidth.coerceAtLeast(1).toFloat()
        val scaleY = portraitHeight.toFloat() / refPortraitHeight.coerceAtLeast(1).toFloat()
        val scaleAvg = (scaleX + scaleY) * 0.5f
        return copy(
            centerX = (centerX * scaleX).toInt(),
            centerY = (centerY * scaleY).toInt(),
            diameterPx = (diameterPx * scaleAvg).toInt().coerceAtLeast(AppDefaults.MIN_DIAMETER_PX),
            widthAdjustPx = (widthAdjustPx * scaleX).toInt(),
            heightAdjustPx = (heightAdjustPx * scaleY).toInt(),
            featherPx = (featherPx * scaleAvg).toInt(),
            refPortraitWidth = portraitWidth,
            refPortraitHeight = portraitHeight
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("centerX", centerX)
        put("centerY", centerY)
        put("diameterPx", diameterPx)
        put("widthAdjustPx", widthAdjustPx)
        put("heightAdjustPx", heightAdjustPx)
        put("featherPx", featherPx)
        put("refPortraitWidth", refPortraitWidth)
        put("refPortraitHeight", refPortraitHeight)
    }

    companion object {
        fun defaultForDisplay(portraitWidth: Int, portraitHeight: Int): SpotGeometry {
            val w = if (portraitWidth > 0) portraitWidth else 1080
            val h = if (portraitHeight > 0) portraitHeight else 2340
            return SpotGeometry(
                centerX = (w * AppDefaults.DEFAULT_X_RATIO).toInt(),
                centerY = (h * AppDefaults.DEFAULT_Y_RATIO).toInt(),
                diameterPx = (w * AppDefaults.DEFAULT_DIAMETER_RATIO).toInt()
                    .coerceIn(AppDefaults.MIN_DIAMETER_PX, AppDefaults.MAX_DIAMETER_PX),
                featherPx = AppDefaults.DEFAULT_FEATHER_PX,
                refPortraitWidth = w,
                refPortraitHeight = h
            )
        }

        fun fromJson(json: JSONObject, fallbackWidth: Int, fallbackHeight: Int): SpotGeometry {
            val def = defaultForDisplay(fallbackWidth, fallbackHeight)
            return SpotGeometry(
                centerX = json.optInt("centerX", def.centerX),
                centerY = json.optInt("centerY", def.centerY),
                diameterPx = json.optInt("diameterPx", def.diameterPx),
                widthAdjustPx = json.optInt("widthAdjustPx", 0),
                heightAdjustPx = json.optInt("heightAdjustPx", 0),
                featherPx = json.optInt("featherPx", AppDefaults.DEFAULT_FEATHER_PX),
                refPortraitWidth = json.optInt("refPortraitWidth", def.refPortraitWidth),
                refPortraitHeight = json.optInt("refPortraitHeight", def.refPortraitHeight)
            )
        }
    }
}

/**
 * Optical appearance of the circle (color, opacity, micro-louver optical texture,
 * center light damping, perceptual temperature/tint, and subtle edge ring compensation).
 */
data class SpotStyle(
    val colorRgb: Int = AppDefaults.DEFAULT_COLOR_RGB,
    val opacityPercent: Float = AppDefaults.DEFAULT_OPACITY_PERCENT,
    val edgeRingOpacityPercent: Float = AppDefaults.DEFAULT_EDGE_RING_OPACITY_PERCENT,
    val edgeRingWidthPx: Int = AppDefaults.DEFAULT_EDGE_RING_WIDTH_PX,
    val edgeRingColorRgb: Int = AppDefaults.DEFAULT_COLOR_RGB,
    val louverTexturePercent: Float = 0f,
    val matteGrainPercent: Float = 0f,
    val centerDampingPercent: Float = 0f,
    val patternMode: Int = PATTERN_NONE,
    val blackAbsorptionPercent: Float = 88f,
    val temperatureShift: Int = 0,
    val tintShift: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("colorRgb", colorRgb and 0xFFFFFF)
        put("opacityPercent", opacityPercent.toDouble())
        put("edgeRingOpacityPercent", edgeRingOpacityPercent.toDouble())
        put("edgeRingWidthPx", edgeRingWidthPx)
        put("edgeRingColorRgb", edgeRingColorRgb and 0xFFFFFF)
        put("louverTexturePercent", louverTexturePercent.toDouble())
        put("matteGrainPercent", matteGrainPercent.toDouble())
        put("centerDampingPercent", centerDampingPercent.toDouble())
        put("patternMode", patternMode)
        put("blackAbsorptionPercent", blackAbsorptionPercent.toDouble())
        put("temperatureShift", temperatureShift)
        put("tintShift", tintShift)
    }

    companion object {
        const val PATTERN_NONE = 0
        const val PATTERN_MICRO_LOUVER = 1
        const val PATTERN_PRIVACY_MESH = 2
        const val PATTERN_MATTE_GRAIN = 3

        fun fromJson(json: JSONObject): SpotStyle = SpotStyle(
            colorRgb = json.optInt("colorRgb", AppDefaults.DEFAULT_COLOR_RGB) and 0xFFFFFF,
            opacityPercent = json.optDouble("opacityPercent", AppDefaults.DEFAULT_OPACITY_PERCENT.toDouble()).toFloat(),
            edgeRingOpacityPercent = json.optDouble("edgeRingOpacityPercent", 0.0).toFloat(),
            edgeRingWidthPx = json.optInt("edgeRingWidthPx", AppDefaults.DEFAULT_EDGE_RING_WIDTH_PX),
            edgeRingColorRgb = json.optInt("edgeRingColorRgb", AppDefaults.DEFAULT_COLOR_RGB) and 0xFFFFFF,
            louverTexturePercent = json.optDouble("louverTexturePercent", 0.0).toFloat(),
            matteGrainPercent = json.optDouble("matteGrainPercent", 0.0).toFloat(),
            centerDampingPercent = json.optDouble("centerDampingPercent", 0.0).toFloat(),
            patternMode = json.optInt(
                "patternMode",
                if (json.optDouble("louverTexturePercent", 0.0) > 1.0) PATTERN_MICRO_LOUVER else PATTERN_NONE
            ),
            blackAbsorptionPercent = json.optDouble("blackAbsorptionPercent", 88.0).toFloat(),
            temperatureShift = json.optInt("temperatureShift", 0),
            tintShift = json.optInt("tintShift", 0)
        )
    }
}

/**
 * Named visual profile so the user can switch colors/opacity for different usage scenarios
 * (e.g. Bright Apps / Daytime, Dark Theme / Nighttime, Video / Gaming).
 */
data class SpotProfile(
    val id: String,
    val name: String,
    val style: SpotStyle
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("style", style.toJson())
    }

    companion object {
        fun fromJson(json: JSONObject): SpotProfile = SpotProfile(
            id = json.optString("id", "custom_${System.currentTimeMillis()}"),
            name = json.optString("name", "Perfil"),
            style = SpotStyle.fromJson(json.optJSONObject("style") ?: JSONObject())
        )

        fun defaultProfiles(): List<SpotProfile> = listOf(
            SpotProfile(
                id = "day_light",
                name = "Uso Claro / Dia",
                style = SpotStyle(
                    colorRgb = 0x10141C,
                    opacityPercent = 34f
                )
            ),
            SpotProfile(
                id = "night_dark",
                name = "Apps Escuros / Noite",
                style = SpotStyle(
                    colorRgb = 0x080A0E,
                    opacityPercent = 22f
                )
            ),
            SpotProfile(
                id = "media_video",
                name = "Vídeos e Jogos",
                style = SpotStyle(
                    colorRgb = 0x121214,
                    opacityPercent = 28f
                )
            ),
            SpotProfile(
                id = "reading_warm",
                name = "Leitura / Quente",
                style = SpotStyle(
                    colorRgb = 0x24190D,
                    opacityPercent = 35f
                )
            )
        )
    }
}

enum class AppRuleMode {
    HIDE_OVERLAY,
    USE_PROFILE
}

/**
 * Per-app rule (requires optional Accessibility mode to detect foreground package).
 */
data class AppRule(
    val packageName: String,
    val appLabel: String,
    val mode: AppRuleMode,
    val profileId: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("appLabel", appLabel)
        put("mode", mode.name)
        if (profileId != null) put("profileId", profileId)
    }

    companion object {
        fun fromJson(json: JSONObject): AppRule = AppRule(
            packageName = json.optString("packageName"),
            appLabel = json.optString("appLabel"),
            mode = runCatching { AppRuleMode.valueOf(json.optString("mode")) }
                .getOrDefault(AppRuleMode.HIDE_OVERLAY),
            profileId = json.optString("profileId").takeIf { it.isNotBlank() }
        )
    }
}

/**
 * Global behavior settings.
 */
data class GlobalSettings(
    val overlayEnabled: Boolean = false,
    val onlyWhenUnlocked: Boolean = true,
    val followScreenRotation: Boolean = true,
    val autoSwitchDarkTheme: Boolean = false,
    val lightThemeProfileId: String = "day_light",
    val darkThemeProfileId: String = "night_dark",
    val adaptToScreenBrightness: Boolean = false,
    val brightnessAdaptationStrength: Float = 12f,
    val dynamicContrastEnabled: Boolean = false,
    val dynamicBrightBoostPercent: Float = 10f,
    val autoHideOnSystemBiometric: Boolean = true,
    val startOnBoot: Boolean = true,
    val showCalibrationCrosshair: Boolean = false,
    val activeProfileId: String = "day_light"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("overlayEnabled", overlayEnabled)
        put("onlyWhenUnlocked", onlyWhenUnlocked)
        put("followScreenRotation", followScreenRotation)
        put("autoSwitchDarkTheme", autoSwitchDarkTheme)
        put("lightThemeProfileId", lightThemeProfileId)
        put("darkThemeProfileId", darkThemeProfileId)
        put("adaptToScreenBrightness", adaptToScreenBrightness)
        put("brightnessAdaptationStrength", brightnessAdaptationStrength.toDouble())
        put("dynamicContrastEnabled", dynamicContrastEnabled)
        put("dynamicBrightBoostPercent", dynamicBrightBoostPercent.toDouble())
        put("autoHideOnSystemBiometric", autoHideOnSystemBiometric)
        put("startOnBoot", startOnBoot)
        put("showCalibrationCrosshair", showCalibrationCrosshair)
        put("activeProfileId", activeProfileId)
    }

    companion object {
        fun fromJson(json: JSONObject): GlobalSettings = GlobalSettings(
            overlayEnabled = json.optBoolean("overlayEnabled", false),
            onlyWhenUnlocked = json.optBoolean("onlyWhenUnlocked", true),
            followScreenRotation = json.optBoolean("followScreenRotation", true),
            autoSwitchDarkTheme = json.optBoolean("autoSwitchDarkTheme", false),
            lightThemeProfileId = json.optString("lightThemeProfileId", "day_light"),
            darkThemeProfileId = json.optString("darkThemeProfileId", "night_dark"),
            adaptToScreenBrightness = json.optBoolean("adaptToScreenBrightness", false),
            brightnessAdaptationStrength = json.optDouble("brightnessAdaptationStrength", 12.0).toFloat(),
            dynamicContrastEnabled = json.optBoolean("dynamicContrastEnabled", false),
            dynamicBrightBoostPercent = json.optDouble("dynamicBrightBoostPercent", 10.0).toFloat(),
            autoHideOnSystemBiometric = json.optBoolean("autoHideOnSystemBiometric", true),
            startOnBoot = json.optBoolean("startOnBoot", true),
            showCalibrationCrosshair = json.optBoolean("showCalibrationCrosshair", false),
            activeProfileId = json.optString("activeProfileId", "day_light")
        )
    }
}

/**
 * Complete snapshot of user configuration (supports 1-click JSON export/import).
 */
data class FullConfiguration(
    val geometry: SpotGeometry,
    val activeStyle: SpotStyle,
    val profiles: List<SpotProfile>,
    val appRules: List<AppRule>,
    val settings: GlobalSettings
) {
    fun toJsonString(): String = JSONObject().apply {
        put("version", 1)
        put("geometry", geometry.toJson())
        put("activeStyle", activeStyle.toJson())
        put("profiles", JSONArray().apply { profiles.forEach { put(it.toJson()) } })
        put("appRules", JSONArray().apply { appRules.forEach { put(it.toJson()) } })
        put("settings", settings.toJson())
    }.toString(2)
}
