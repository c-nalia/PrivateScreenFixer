package com.privatescreenfixer.app.overlay

import android.graphics.Color
import kotlin.math.roundToInt

/**
 * Converts intuitive, human-friendly perceptual controls (no color theory needed)
 * into an RGB filter color:
 *
 * - [blackAbsorptionPercent] (0..100):
 *     100% = pure light-absorbing black base (cuts maximum raw photon emission without grey wash)
 *       0% = brighter neutral diffuser base
 * - [temperatureShift] (-100..+100):
 *     Negative = cooler / bluish tint (counteracts warm/yellowish cutout)
 *     Positive = warmer / amber tint (counteracts harsh cool-white/bluish OLED light)
 * - [tintShift] (-100..+100):
 *     Negative = slightly greenish compensation
 *     Positive = slightly rosy/magenta compensation (counteracts green OLED polarizer cast)
 */
object OpticalColorHelper {

    fun computeColorRgb(
        blackAbsorptionPercent: Float,
        temperatureShift: Int,
        tintShift: Int
    ): Int {
        val absorption = (blackAbsorptionPercent / 100f).coerceIn(0f, 1f)
        // Base luminance: 0 at 100% black absorption, up to 72 for softer diffuser
        val base = ((1f - absorption) * 72f)

        // Temperature: + shifts toward warm amber (+R, +0.35G, -B), - shifts toward cool (+B, +0.15G, -R)
        val temp = (temperatureShift.coerceIn(-100, 100) / 100f)
        val tempR = if (temp > 0f) temp * 46f else temp * 14f
        val tempG = if (temp > 0f) temp * 20f else -temp * 8f
        val tempB = if (temp < 0f) -temp * 48f else -temp * 18f

        // Tint: + shifts toward magenta (+R, -G, +B), - shifts toward green (-R, +G, -B)
        val tint = (tintShift.coerceIn(-100, 100) / 100f)
        val tintR = if (tint > 0f) tint * 26f else tint * 10f
        val tintG = -tint * 28f
        val tintB = if (tint > 0f) tint * 22f else tint * 8f

        val r = (base + tempR + tintR).roundToInt().coerceIn(0, 255)
        val g = (base + tempG + tintG).roundToInt().coerceIn(0, 255)
        val b = (base + tempB + tintB).roundToInt().coerceIn(0, 255)

        return Color.rgb(r, g, b) and 0xFFFFFF
    }
}
