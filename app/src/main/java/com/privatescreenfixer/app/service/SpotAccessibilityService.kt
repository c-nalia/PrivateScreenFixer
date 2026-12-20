package com.privatescreenfixer.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.privatescreenfixer.app.overlay.DisplayCoordinates
import com.privatescreenfixer.app.overlay.OverlayEngine
import com.privatescreenfixer.app.storage.ConfigRepository
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Optional AccessibilityService host.
 *
 * When enabled by the user:
 * 1. Upgrades the spot window to TYPE_ACCESSIBILITY_OVERLAY (allowing >80% opacity on Android 12+
 *    without touch blocking, plus rendering over system bars).
 * 2. Detects foreground package transitions for per-app color/opacity profiles & banking auto-hide.
 * 3. On Android 11+ (API 30+), optionally samples 12 pixels in a ring around the circle when
 *    Dynamic Contrast is enabled so bright white screens automatically receive extra darkening
 *    while dark/black AMOLED screens drop tint lift to zero.
 */
class SpotAccessibilityService : AccessibilityService() {

    private val sampleExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastSampleTimestampMs: Long = 0L
    private var sampleScheduled: Boolean = false

    private val delayedSampleRunnable = Runnable {
        sampleScheduled = false
        captureSurroundingLuminanceIfNeeded()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val engine = OverlayEngine.getInstance(this)
        engine.attachAccessibilityHost(this)
        OverlayForegroundService.syncServiceState(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            val cls = event.className?.toString()
            OverlayEngine.getInstance(this).onForegroundWindowChanged(pkg, cls)
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            type == AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            scheduleLuminanceSample()
        }
    }

    private fun scheduleLuminanceSample() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val cfg = ConfigRepository.getInstance(this).getConfig()
        if (!cfg.settings.overlayEnabled || !cfg.settings.dynamicContrastEnabled) return

        val now = System.currentTimeMillis()
        val elapsed = now - lastSampleTimestampMs
        if (elapsed >= 1100L) {
            captureSurroundingLuminanceIfNeeded()
        } else if (!sampleScheduled) {
            sampleScheduled = true
            mainHandler.postDelayed(delayedSampleRunnable, (1150L - elapsed).coerceAtLeast(150L))
        }
    }

    private fun captureSurroundingLuminanceIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val repo = ConfigRepository.getInstance(this)
        val cfg = repo.getConfig()
        if (!cfg.settings.overlayEnabled || !cfg.settings.dynamicContrastEnabled) return

        lastSampleTimestampMs = System.currentTimeMillis()
        val snapshot = DisplayCoordinates.getDisplaySnapshot(this)
        val spot = DisplayCoordinates.mapToActiveRotation(
            cfg.geometry,
            snapshot,
            cfg.settings.followScreenRotation
        )
        val ringRx = (spot.widthPx * 0.5f) + cfg.geometry.featherPx + 14f
        val ringRy = (spot.heightPx * 0.5f) + cfg.geometry.featherPx + 14f

        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            sampleExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val hwBuffer = screenshot.hardwareBuffer
                    try {
                        val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                        if (hwBitmap != null) {
                            val swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()
                            if (swBitmap != null) {
                                val lum01 = sampleRingLuminance(
                                    swBitmap,
                                    spot.centerX,
                                    spot.centerY,
                                    ringRx,
                                    ringRy
                                )
                                swBitmap.recycle()
                                OverlayEngine.getInstance(this@SpotAccessibilityService)
                                    .onSurroundingLuminanceSampled(lum01)
                            }
                        }
                    } catch (_: Throwable) {
                    } finally {
                        runCatching { hwBuffer.close() }
                    }
                }

                override fun onFailure(errorCode: Int) = Unit
            }
        )
    }

    private fun sampleRingLuminance(
        bmp: Bitmap,
        cx: Int,
        cy: Int,
        rx: Float,
        ry: Float
    ): Float {
        val w = bmp.width
        val h = bmp.height
        if (w <= 4 || h <= 4) return 0.5f

        var sum = 0f
        var count = 0
        for (i in 0 until 12) {
            val angle = (i * Math.PI * 2.0) / 12.0
            val px = (cx + cos(angle) * rx).roundToInt().coerceIn(0, w - 1)
            val py = (cy + sin(angle) * ry).roundToInt().coerceIn(0, h - 1)
            val c = bmp.getPixel(px, py)
            val lum = (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f
            sum += lum
            count++
        }
        return if (count > 0) (sum / count).coerceIn(0f, 1f) else 0.5f
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        mainHandler.removeCallbacks(delayedSampleRunnable)
        sampleExecutor.shutdownNow()
        OverlayEngine.getInstance(this).detachAccessibilityHost()
        super.onDestroy()
    }
}
