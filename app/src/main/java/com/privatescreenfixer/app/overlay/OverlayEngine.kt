package com.privatescreenfixer.app.overlay

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import com.privatescreenfixer.app.config.AppDefaults
import com.privatescreenfixer.app.model.AppRuleMode
import com.privatescreenfixer.app.model.FullConfiguration
import com.privatescreenfixer.app.model.SpotStyle
import com.privatescreenfixer.app.storage.ConfigRepository
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Central overlay coordinator.
 *
 * Handles:
 * - Seamless switching between Standard Overlay (TYPE_APPLICATION_OVERLAY) and
 *   Trusted Accessibility Overlay (TYPE_ACCESSIBILITY_OVERLAY) when enabled.
 * - Android 12+ (API 31+) touch pass-through compliance by keeping window alpha below
 *   InputManager.maximumObscuringOpacityForTouch in standard mode.
 * - Hiding automatically on Lock Screen and Samsung Always-On Display (AOD).
 * - Tracking 0°/90°/180°/270° physical glass rotation and resolution changes (FHD+ <-> QHD+).
 * - Per-app rules, system biometric prompt detection, dark-mode switching, and brightness adaptation.
 */
class OverlayEngine private constructor(context: Context) : ConfigRepository.Listener {

    private val appContext = context.applicationContext
    private val repository = ConfigRepository.getInstance(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var accessibilityContext: Context? = null
    private var attachedWindowManager: WindowManager? = null
    private var attachedWindowType: Int = 0
    private var spotView: SpotOverlayView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var foregroundPackage: String? = null
    private var biometricPromptVisible: Boolean = false
    private var pausedUntilElapsedMs: Long = 0L
    private var surroundingLuminance01: Float = -1f

    private val resumeRunnable = Runnable { refreshOverlay() }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                refreshOverlay()
            }
        }
    }

    private val brightnessObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            if (repository.getConfig().settings.adaptToScreenBrightness) {
                refreshOverlay()
            }
        }
    }

    private var observersRegistered = false

    init {
        repository.addListener(this)
    }

    override fun onConfigurationChanged(config: FullConfiguration) {
        mainHandler.post { refreshOverlay() }
    }

    fun registerSystemObservers() {
        if (observersRegistered) return
        observersRegistered = true
        val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.registerDisplayListener(displayListener, mainHandler)
        runCatching {
            appContext.contentResolver.registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
                false,
                brightnessObserver
            )
        }
    }

    fun unregisterSystemObservers() {
        if (!observersRegistered) return
        observersRegistered = false
        val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.unregisterDisplayListener(displayListener)
        runCatching {
            appContext.contentResolver.unregisterContentObserver(brightnessObserver)
        }
    }

    fun attachAccessibilityHost(serviceContext: Context) {
        mainHandler.post {
            accessibilityContext = serviceContext
            detachViewInternal()
            refreshOverlay()
        }
    }

    fun detachAccessibilityHost() {
        mainHandler.post {
            accessibilityContext = null
            foregroundPackage = null
            biometricPromptVisible = false
            surroundingLuminance01 = -1f
            detachViewInternal()
            refreshOverlay()
        }
    }

    fun onSurroundingLuminanceSampled(luminance01: Float) {
        val clamped = luminance01.coerceIn(0f, 1f)
        if (kotlin.math.abs(clamped - surroundingLuminance01) >= 0.03f) {
            surroundingLuminance01 = clamped
            mainHandler.post { refreshOverlay() }
        }
    }

    fun isAccessibilityHostActive(): Boolean = accessibilityContext != null

    fun onForegroundWindowChanged(packageName: String?, className: String?) {
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return
        // Ignore our own overlay windows or keyboard popups overriding the active app
        if (pkg == "com.samsung.android.honeyboard" || pkg == "com.google.android.inputmethod.latin") {
            return
        }

        val lowerClass = className?.lowercase().orEmpty()
        val isBiometricWindow = (pkg == "com.android.systemui" || pkg.contains("biometric")) &&
            (lowerClass.contains("biometric") || lowerClass.contains("fingerprint") || lowerClass.contains("auth"))

        if (isBiometricWindow) {
            if (!biometricPromptVisible) {
                biometricPromptVisible = true
                mainHandler.post { refreshOverlay() }
            }
            return
        }

        // Do not overwrite actual foreground app with transient SystemUI shade events unless biometric
        if (pkg != "com.android.systemui") {
            val changed = (foregroundPackage != pkg) || biometricPromptVisible
            foregroundPackage = pkg
            biometricPromptVisible = false
            if (changed) {
                mainHandler.post { refreshOverlay() }
            }
        } else if (biometricPromptVisible) {
            biometricPromptVisible = false
            mainHandler.post { refreshOverlay() }
        }
    }

    fun pauseTemporarily(seconds: Int = AppDefaults.DEFAULT_PAUSE_SECONDS) {
        mainHandler.post {
            pausedUntilElapsedMs = System.currentTimeMillis() + (seconds * 1000L)
            mainHandler.removeCallbacks(resumeRunnable)
            mainHandler.postDelayed(resumeRunnable, seconds * 1000L + 100L)
            refreshOverlay()
        }
    }

    fun clearTemporaryPause() {
        mainHandler.post {
            pausedUntilElapsedMs = 0L
            mainHandler.removeCallbacks(resumeRunnable)
            refreshOverlay()
        }
    }

    fun isTemporarilyPaused(): Boolean = System.currentTimeMillis() < pausedUntilElapsedMs

    fun getRemainingPauseSeconds(): Int {
        val diff = pausedUntilElapsedMs - System.currentTimeMillis()
        return if (diff <= 0L) 0 else ((diff + 999L) / 1000L).toInt()
    }

    fun canDrawOverlay(): Boolean {
        return accessibilityContext != null || Settings.canDrawOverlays(appContext)
    }

    fun getMaxAllowedOpacityPercent(): Float {
        if (accessibilityContext != null) return 100f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val im = appContext.getSystemService(Context.INPUT_SERVICE) as? InputManager
            val systemCap = im?.maximumObscuringOpacityForTouch ?: 0.8f
            return (min(systemCap - 0.01f, AppDefaults.STANDARD_OVERLAY_MAX_SAFE_ALPHA) * 100f)
                .coerceIn(10f, 100f)
        }
        return 100f
    }

    fun refreshOverlay() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { refreshOverlay() }
            return
        }

        val config = repository.getConfig()
        if (!config.settings.overlayEnabled || !canDrawOverlay() || isTemporarilyPaused()) {
            detachViewInternal()
            return
        }

        val snapshot = DisplayCoordinates.getDisplaySnapshot(appContext)
        if (!shouldShowForDeviceState(config, snapshot)) {
            detachViewInternal()
            return
        }

        if (config.settings.autoHideOnSystemBiometric && biometricPromptVisible) {
            detachViewInternal()
            return
        }

        // Evaluate per-app rule if foreground package is known
        val activeRule = foregroundPackage?.let { pkg ->
            config.appRules.firstOrNull { it.packageName == pkg }
        }
        if (activeRule?.mode == AppRuleMode.HIDE_OVERLAY) {
            detachViewInternal()
            return
        }

        val effectiveStyle = resolveEffectiveStyle(config, activeRule?.profileId)
        val desiredOpacity01 = (effectiveStyle.opacityPercent / 100f).coerceIn(0f, 1f)
        if (desiredOpacity01 <= 0.002f && !config.settings.showCalibrationCrosshair) {
            detachViewInternal()
            return
        }

        val a11yCtx = accessibilityContext
        val useAccessibilityWindow = a11yCtx != null
        val hostContext = a11yCtx ?: appContext
        val targetWindowType = if (useAccessibilityWindow) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }

        if (spotView != null && attachedWindowType != targetWindowType) {
            detachViewInternal()
        }

        val transformed = DisplayCoordinates.mapToActiveRotation(
            geometry = config.geometry,
            snapshot = snapshot,
            followRotation = config.settings.followScreenRotation
        )

        val featherMargin = config.geometry.featherPx * 2
        val winW = max(transformed.widthPx + featherMargin, 16)
        val winH = max(transformed.heightPx + featherMargin, 16)
        val winX = transformed.centerX - (winW / 2)
        val winY = transformed.centerY - (winH / 2)

        // Compute window alpha vs internal draw alpha so Android 12+ never blocks touches
        val maxWindowAlpha = if (useAccessibilityWindow) {
            1.0f
        } else {
            (getMaxAllowedOpacityPercent() / 100f).coerceIn(0.1f, 1.0f)
        }

        val rawSpotAlpha01 = min(desiredOpacity01, maxWindowAlpha)
        val louver01 = ((effectiveStyle.louverTexturePercent / 100f).coerceIn(0f, 1f)) * 0.42f
        val matte01 = ((effectiveStyle.matteGrainPercent / 100f).coerceIn(0f, 1f)) * 0.24f
        val centerDamp01 = ((effectiveStyle.centerDampingPercent / 100f).coerceIn(0f, 1f)) * 0.30f

        // Keep average perceived opacity steady when micro-louver stripes are active
        val compensatedBaseAlpha01 = (rawSpotAlpha01 - (louver01 * 0.36f) - (matte01 * 0.25f))
            .coerceAtLeast(0.01f)

        val edgeAlpha01 = min((effectiveStyle.edgeRingOpacityPercent / 100f).coerceIn(0f, 1f), maxWindowAlpha)
        val crosshairMinAlpha = if (config.settings.showCalibrationCrosshair) min(0.75f, maxWindowAlpha) else 0f
        val peakNeededAlpha = compensatedBaseAlpha01 + louver01 + matte01 + centerDamp01
        val windowAlpha = max(max(peakNeededAlpha, edgeAlpha01), crosshairMinAlpha)
            .coerceIn(0.01f, maxWindowAlpha)

        fun norm255(alpha01: Float): Int =
            if (windowAlpha > 0f) ((alpha01 / windowAlpha) * 255f).roundToInt().coerceIn(0, 255) else 0

        val fillAlpha255 = norm255(compensatedBaseAlpha01)
        val louverAlpha255 = norm255(louver01)
        val matteAlpha255 = norm255(matte01)
        val centerDampAlpha255 = norm255(centerDamp01)
        val ringAlpha255 = norm255(edgeAlpha01)

        val wm = hostContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = layoutParams ?: createOverlayLayoutParams(targetWindowType).also {
            layoutParams = it
        }
        params.type = targetWindowType
        params.width = winW
        params.height = winH
        params.x = winX
        params.y = winY
        params.alpha = windowAlpha

        val view = spotView ?: SpotOverlayView(hostContext).also { spotView = it }
        view.updateRenderParams(
            colorRgb = effectiveStyle.colorRgb,
            fillAlpha255 = fillAlpha255,
            featherPx = config.geometry.featherPx,
            patternMode = effectiveStyle.patternMode,
            louverAlpha255 = louverAlpha255,
            matteAlpha255 = matteAlpha255,
            centerDampAlpha255 = centerDampAlpha255,
            edgeRingAlpha255 = ringAlpha255,
            edgeRingWidthPx = effectiveStyle.edgeRingWidthPx,
            edgeRingColorRgb = effectiveStyle.edgeRingColorRgb,
            showCrosshair = config.settings.showCalibrationCrosshair
        )

        runCatching {
            if (view.parent == null) {
                wm.addView(view, params)
                attachedWindowManager = wm
                attachedWindowType = targetWindowType
            } else {
                wm.updateViewLayout(view, params)
            }
        }.onFailure {
            detachViewInternal()
        }
    }

    fun hideImmediately() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { detachViewInternal() }
        } else {
            detachViewInternal()
        }
    }

    private fun shouldShowForDeviceState(
        config: FullConfiguration,
        snapshot: DisplayCoordinates.DisplaySnapshot
    ): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        // Hide whenever screen is off or in Samsung Always-On Display (STATE_DOZE / STATE_DOZE_SUSPEND)
        if (!pm.isInteractive || snapshot.displayState != Display.STATE_ON) {
            return false
        }
        if (config.settings.onlyWhenUnlocked) {
            val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (km.isKeyguardLocked || km.isDeviceLocked) {
                return false
            }
        }
        return true
    }

    private fun resolveEffectiveStyle(
        config: FullConfiguration,
        overrideProfileId: String?
    ): SpotStyle {
        val baseStyle = when {
            overrideProfileId != null -> {
                config.profiles.firstOrNull { it.id == overrideProfileId }?.style ?: config.activeStyle
            }
            config.settings.autoSwitchDarkTheme -> {
                val nightMask = appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                val targetId = if (nightMask == Configuration.UI_MODE_NIGHT_YES) {
                    config.settings.darkThemeProfileId
                } else {
                    config.settings.lightThemeProfileId
                }
                config.profiles.firstOrNull { it.id == targetId }?.style ?: config.activeStyle
            }
            else -> config.activeStyle
        }

        var resultStyle = baseStyle

        if (config.settings.adaptToScreenBrightness) {
            // Screen brightness ranges 0..255; centered at ~128 -> gently scale opacity +/- strength
            val rawBrightness = runCatching {
                Settings.System.getInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            }.getOrDefault(128).coerceIn(0, 255)
            val normalizedDelta = ((rawBrightness - 128) / 127f).coerceIn(-1f, 1f)
            val adjustedOpacity = (resultStyle.opacityPercent + normalizedDelta * config.settings.brightnessAdaptationStrength)
                .coerceIn(0f, 100f)
            resultStyle = resultStyle.copy(opacityPercent = adjustedOpacity)
        }

        if (config.settings.dynamicContrastEnabled && accessibilityContext != null && surroundingLuminance01 >= 0f) {
            // Boost darkening on bright content (lum > 0.45) and force pure black floor on dark content (lum < 0.20)
            val lum = surroundingLuminance01
            val delta = ((lum - 0.35f) / 0.65f).coerceIn(-0.4f, 1.0f) * config.settings.dynamicBrightBoostPercent
            val dynOpacity = (resultStyle.opacityPercent + delta).coerceIn(0f, 100f)
            val rgbScale = (lum / 0.35f).coerceIn(0f, 1f)
            val dynRgb = android.graphics.Color.rgb(
                (android.graphics.Color.red(resultStyle.colorRgb) * rgbScale).roundToInt(),
                (android.graphics.Color.green(resultStyle.colorRgb) * rgbScale).roundToInt(),
                (android.graphics.Color.blue(resultStyle.colorRgb) * rgbScale).roundToInt()
            ) and 0xFFFFFF
            resultStyle = resultStyle.copy(opacityPercent = dynOpacity, colorRgb = dynRgb)
        }

        return resultStyle
    }

    @Suppress("DEPRECATION")
    private fun createOverlayLayoutParams(windowType: Int): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR

        return WindowManager.LayoutParams(
            100,
            100,
            windowType,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun detachViewInternal() {
        val view = spotView
        val wm = attachedWindowManager
        if (view != null && wm != null) {
            runCatching {
                if (view.parent != null) {
                    wm.removeViewImmediate(view)
                }
            }
        }
        spotView = null
        attachedWindowManager = null
        layoutParams = null
    }

    companion object {
        @Volatile
        private var INSTANCE: OverlayEngine? = null

        fun getInstance(context: Context): OverlayEngine {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: OverlayEngine(context).also { INSTANCE = it }
            }
        }
    }
}
