package com.privatescreenfixer.app.overlay

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.privatescreenfixer.app.model.SpotGeometry

/**
 * Pure coordinate and physical display metrics helper.
 * Ensures the spot stays locked to the exact physical cutout on the glass protector
 * across status-bar hiding (immersive mode), resolution changes, and 90°/180°/270° screen rotations.
 */
object DisplayCoordinates {

    data class DisplaySnapshot(
        val currentWidth: Int,
        val currentHeight: Int,
        val portraitWidth: Int,
        val portraitHeight: Int,
        val rotation: Int,
        val displayState: Int
    )

    data class TransformedSpot(
        val centerX: Int,
        val centerY: Int,
        val widthPx: Int,
        val heightPx: Int
    )

    @Suppress("DEPRECATION")
    fun getDisplaySnapshot(context: Context): DisplaySnapshot {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
        val rotation = display?.rotation ?: Surface.ROTATION_0
        val state = display?.state ?: Display.STATE_ON

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val width: Int
        val height: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            width = bounds.width()
            height = bounds.height()
        } else {
            val pt = Point()
            display?.getRealSize(pt)
            width = if (pt.x > 0) pt.x else 1080
            height = if (pt.y > 0) pt.y else 2340
        }

        val isLandscape = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        val portraitW = if (isLandscape) minOf(width, height) else width
        val portraitH = if (isLandscape) maxOf(width, height) else height

        return DisplaySnapshot(
            currentWidth = width,
            currentHeight = height,
            portraitWidth = portraitW,
            portraitHeight = portraitH,
            rotation = rotation,
            displayState = state
        )
    }

    fun getPortraitScreenSize(context: Context): Pair<Int, Int> {
        val snap = getDisplaySnapshot(context)
        return snap.portraitWidth to snap.portraitHeight
    }

    /**
     * Maps portrait (ROTATION_0) physical glass coordinates into the active display rotation.
     */
    fun mapToActiveRotation(
        geometry: SpotGeometry,
        snapshot: DisplaySnapshot,
        followRotation: Boolean
    ): TransformedSpot {
        val aligned = geometry.scaledToResolution(snapshot.portraitWidth, snapshot.portraitHeight)
        val w0 = snapshot.portraitWidth
        val h0 = snapshot.portraitHeight
        val x0 = aligned.centerX
        val y0 = aligned.centerY
        val spotW = aligned.effectiveWidthPx
        val spotH = aligned.effectiveHeightPx

        if (!followRotation) {
            return TransformedSpot(x0, y0, spotW, spotH)
        }

        return when (snapshot.rotation) {
            Surface.ROTATION_90 -> TransformedSpot(
                centerX = y0,
                centerY = w0 - x0,
                widthPx = spotH,
                heightPx = spotW
            )
            Surface.ROTATION_180 -> TransformedSpot(
                centerX = w0 - x0,
                centerY = h0 - y0,
                widthPx = spotW,
                heightPx = spotH
            )
            Surface.ROTATION_270 -> TransformedSpot(
                centerX = h0 - y0,
                centerY = x0,
                widthPx = spotH,
                heightPx = spotW
            )
            else -> TransformedSpot(
                centerX = x0,
                centerY = y0,
                widthPx = spotW,
                heightPx = spotH
            )
        }
    }
}
