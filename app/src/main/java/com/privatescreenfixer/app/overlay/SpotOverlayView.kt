package com.privatescreenfixer.app.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Custom View that renders the optical compensation circle/oval with:
 * - Dithered anti-aliased base color & radial edge feathering
 * - Center luminance damping (tames perpendicular raw photon hotspot in clear glass cutouts)
 * - Micro-Louver & Matte optical texture (mimics the microscopic vertical privacy blinds and
 *   anti-glare diffusion of physical privacy screen protectors so bare glass stops looking "glossy/bright")
 * - Optional rim compensation ring and alignment crosshair.
 */
class SpotOverlayView(context: Context) : View(context) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val centerDampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val texturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.argb(210, 76, 224, 179)
    }

    private val ovalRect = RectF()
    private val innerTextureRect = RectF()
    private val ringRect = RectF()
    private val shaderMatrix = Matrix()
    private val centerMatrix = Matrix()

    private var colorRgb: Int = 0x101318
    private var spotFillAlpha: Int = 255
    private var featherPx: Int = 4
    private var louverAlpha255: Int = 0
    private var matteAlpha255: Int = 0
    private var patternMode: Int = 0
    private var centerDampAlpha255: Int = 0
    private var edgeRingAlpha: Int = 0
    private var edgeRingWidthPx: Int = 3
    private var edgeRingColorRgb: Int = 0x101318
    private var showCrosshair: Boolean = false

    private var cachedTextureShader: BitmapShader? = null
    private var cachedLouverAlpha: Int = -1
    private var cachedMatteAlpha: Int = -1
    private var cachedPatternMode: Int = -1

    fun updateRenderParams(
        colorRgb: Int,
        fillAlpha255: Int,
        featherPx: Int,
        patternMode: Int,
        louverAlpha255: Int,
        matteAlpha255: Int,
        centerDampAlpha255: Int,
        edgeRingAlpha255: Int,
        edgeRingWidthPx: Int,
        edgeRingColorRgb: Int,
        showCrosshair: Boolean
    ) {
        this.colorRgb = colorRgb and 0xFFFFFF
        this.spotFillAlpha = fillAlpha255.coerceIn(0, 255)
        this.featherPx = featherPx.coerceAtLeast(0)
        this.patternMode = patternMode
        this.louverAlpha255 = louverAlpha255.coerceIn(0, 255)
        this.matteAlpha255 = matteAlpha255.coerceIn(0, 255)
        this.centerDampAlpha255 = centerDampAlpha255.coerceIn(0, 255)
        this.edgeRingAlpha = edgeRingAlpha255.coerceIn(0, 255)
        this.edgeRingWidthPx = edgeRingWidthPx.coerceAtLeast(0)
        this.edgeRingColorRgb = edgeRingColorRgb and 0xFFFFFF
        this.showCrosshair = showCrosshair

        if (this.patternMode != cachedPatternMode ||
            this.louverAlpha255 != cachedLouverAlpha ||
            this.matteAlpha255 != cachedMatteAlpha
        ) {
            cachedPatternMode = this.patternMode
            cachedLouverAlpha = this.louverAlpha255
            cachedMatteAlpha = this.matteAlpha255
            cachedTextureShader = if (this.patternMode != 0 && (this.louverAlpha255 > 0 || this.matteAlpha255 > 0)) {
                buildVirtualPrivacyShader(this.patternMode, this.louverAlpha255, this.matteAlpha255)
            } else {
                null
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 2f || h <= 2f) return

        val cx = w * 0.5f
        val cy = h * 0.5f
        val rx = w * 0.5f - 1f
        val ry = h * 0.5f - 1f
        if (rx <= 1f || ry <= 1f) return

        ovalRect.set(cx - rx, cy - ry, cx + rx, cy + ry)

        val r = Color.red(colorRgb)
        val g = Color.green(colorRgb)
        val b = Color.blue(colorRgb)
        val coreColor = Color.argb(spotFillAlpha, r, g, b)

        // 1. Base optical tint + smooth radial edge feathering
        if (featherPx <= 0) {
            fillPaint.shader = null
            fillPaint.color = coreColor
            canvas.drawOval(ovalRect, fillPaint)
        } else {
            val baseRadius = max(rx, ry)
            val innerStop = ((baseRadius - featherPx * 2f) / baseRadius).coerceIn(0.05f, 0.97f)
            val midStop = ((baseRadius - featherPx * 0.7f) / baseRadius).coerceIn(innerStop + 0.01f, 0.99f)
            val midColor = Color.argb((spotFillAlpha * 0.55f).toInt(), r, g, b)
            val edgeColor = Color.argb(0, r, g, b)

            val gradient = RadialGradient(
                0f,
                0f,
                1f,
                intArrayOf(coreColor, coreColor, midColor, edgeColor),
                floatArrayOf(0f, innerStop, midStop, 1f),
                Shader.TileMode.CLAMP
            )
            shaderMatrix.reset()
            shaderMatrix.postScale(rx, ry)
            shaderMatrix.postTranslate(cx, cy)
            gradient.setLocalMatrix(shaderMatrix)
            fillPaint.shader = gradient
            canvas.drawOval(ovalRect, fillPaint)
        }

        // 2. Center perpendicular glow damping (pure light-absorbing black dome in center)
        if (centerDampAlpha255 > 0) {
            val centerCore = Color.argb(centerDampAlpha255, 0, 0, 0)
            val centerMid = Color.argb((centerDampAlpha255 * 0.45f).roundToInt(), 0, 0, 0)
            val centerEdge = Color.argb(0, 0, 0, 0)
            val dampGrad = RadialGradient(
                0f,
                0f,
                1f,
                intArrayOf(centerCore, centerMid, centerEdge),
                floatArrayOf(0f, 0.55f, 0.95f),
                Shader.TileMode.CLAMP
            )
            centerMatrix.reset()
            centerMatrix.postScale(rx, ry)
            centerMatrix.postTranslate(cx, cy)
            dampGrad.setLocalMatrix(centerMatrix)
            centerDampPaint.shader = dampGrad
            canvas.drawOval(ovalRect, centerDampPaint)
        }

        // 3. Physical privacy-film micro-louver & anti-glare matte grain simulation
        val texShader = cachedTextureShader
        if (texShader != null) {
            val inset = min(featherPx * 0.85f, min(rx, ry) * 0.25f)
            innerTextureRect.set(cx - rx + inset, cy - ry + inset, cx + rx - inset, cy + ry - inset)
            texturePaint.shader = texShader
            canvas.drawOval(innerTextureRect, texturePaint)
        }

        // 4. Optional refractive cut-edge ring compensation
        if (edgeRingAlpha > 0 && edgeRingWidthPx > 0) {
            val stroke = edgeRingWidthPx.toFloat()
            val inset = featherPx.toFloat() + stroke * 0.5f
            if (rx > inset && ry > inset) {
                ringRect.set(cx - rx + inset, cy - ry + inset, cx + rx - inset, cy + ry - inset)
                ringPaint.strokeWidth = stroke
                ringPaint.color = Color.argb(
                    edgeRingAlpha,
                    Color.red(edgeRingColorRgb),
                    Color.green(edgeRingColorRgb),
                    Color.blue(edgeRingColorRgb)
                )
                canvas.drawOval(ringRect, ringPaint)
            }
        }

        // 5. Optional calibration alignment crosshair
        if (showCrosshair) {
            val inset = max(1f, featherPx.toFloat())
            ringRect.set(cx - rx + inset, cy - ry + inset, cx + rx - inset, cy + ry - inset)
            canvas.drawOval(ringRect, crosshairPaint)
            val tick = 14f
            canvas.drawLine(cx - tick, cy, cx + tick, cy, crosshairPaint)
            canvas.drawLine(cx, cy - tick, cx, cy + tick, crosshairPaint)
        }
    }

    /**
     * Generates a seamless 48x48 virtual privacy-screen pattern:
     * - Mode 1 (Micro-Persiana Anti-Moiré): vertical micro-louvers with jittered pitch to avoid
     *   Diamond Pentile Moiré rainbows on Samsung Galaxy Ultra AMOLED panels.
     * - Mode 2 (Malha de Película Virtual): high-frequency diagonal/checkerboard micro-mesh
     *   used by software privacy-screen filter apps (pure #000000 black dots that absorb extra
     *   glare on bright white backgrounds while remaining 100% invisible on dark/black backgrounds).
     * - Mode 3 (Fosco Orgânico): pure fine matte anti-glare diffusion speckle without lines.
     */
    private fun buildVirtualPrivacyShader(mode: Int, louverAlpha: Int, matteAlpha: Int): BitmapShader {
        val size = 48
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val rng = Random(42024)
        val pixels = IntArray(size * size)
        // Irregular period-6 louver mask (48 is divisible by 6) avoids 2px Pentile subpixel resonance
        val antiMoireMask = intArrayOf(100, 18, 88, 12, 95, 22, 16)

        for (y in 0 until size) {
            val rowShift = if (y % 2 == 0) 0 else 1
            for (x in 0 until size) {
                val grain01 = rng.nextFloat()
                val combinedAlpha = when (mode) {
                    1 -> {
                        val louverWeight = antiMoireMask[(x + (y / 3)) % 6] / 100f
                        val lComp = (louverAlpha * louverWeight).roundToInt()
                        val mComp = (grain01 * matteAlpha * 0.6f).roundToInt()
                        (lComp + mComp).coerceIn(0, 255)
                    }
                    2 -> {
                        // Software privacy-filter checkerboard + micro-diagonal mesh
                        val isMeshNode = ((x + rowShift) % 2 == 0) || ((x + y) % 4 == 0)
                        val meshComp = if (isMeshNode) louverAlpha else (louverAlpha * 0.08f).roundToInt()
                        val mComp = (grain01 * matteAlpha * 0.45f).roundToInt()
                        (meshComp + mComp).coerceIn(0, 255)
                    }
                    else -> {
                        // Pure organic matte anti-glare grain
                        val strength = max(louverAlpha, matteAlpha)
                        ((0.25f + 0.75f * grain01) * strength).roundToInt().coerceIn(0, 255)
                    }
                }
                // Pure #000000 black micro-elements guarantee ZERO grey lift on dark/black screens
                pixels[y * size + x] = Color.argb(combinedAlpha, 0, 0, 0)
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
}
