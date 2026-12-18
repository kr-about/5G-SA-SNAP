package com.kr5gsa.snap

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Compact live waveform / equalizer-style speed graph for the Reels / Shorts gauge (v0.6.0).
 *
 * Every sample (one per 250 ms) is appended at the right edge and older samples scroll left;
 * up to 60 points (= 15 s) are drawn as glowing rounded vertical bars growing up from the
 * bottom baseline — like a modern live audio waveform — with a bright-to-dim gradient fill
 * and a highlighted peak bar + glowing head dot. The y-axis auto-scales to a nice ceiling.
 */
class SpeedGraphView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val MAX_POINTS = 60          // 15 s at 250 ms
        private const val ACCENT = 0xFFC8FF3D.toInt()
        private const val ACCENT_BRIGHT = 0xFFF2FFB8.toInt()
        private const val ACCENT_DIM = 0xFF5E8C1C.toInt()
    }

    private val samples = ArrayList<Float>(MAX_POINTS + 1)
    private val density = resources.displayMetrics.density
    private val rect = RectF()

    private val floorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33FFFFFF
        style = Paint.Style.FILL
    }
    private val glowSoftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x22C8FF3D
        style = Paint.Style.FILL
    }
    private val glowBrightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66C8FF3D
        style = Paint.Style.FILL
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ACCENT_BRIGHT
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ACCENT_BRIGHT
        style = Paint.Style.FILL
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xBBFFFFFF.toInt()
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f * density, 0f, 1f * density, 0xCC000000.toInt())
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ACCENT_BRIGHT
        textSize = 10f * density
        textAlign = Paint.Align.RIGHT
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setShadowLayer(4f * density, 0f, 1.2f * density, 0xCC000000.toInt())
    }

    private var peakMbps = 0f

    fun addSample(mbps: Float) {
        val v = if (mbps.isNaN() || mbps < 0f) 0f else mbps
        samples.add(v)
        while (samples.size > MAX_POINTS) samples.removeAt(0)
        if (v > peakMbps) peakMbps = v
        invalidate()
    }

    fun reset() {
        samples.clear()
        peakMbps = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val edge = 2f * density
        val baseline = h - 5f * density
        val topLimit = 18f * density       // leaves room for the peak label above the bars
        val plotH = baseline - topLimit
        if (plotH < 8f * density) return

        val plotL = edge
        val plotR = w - edge
        val slotW = (plotR - plotL) / MAX_POINTS.toFloat()
        val barW = slotW * 0.62f
        val radius = barW / 2f

        // Faint floor markers across all 60 slots (equalizer track)
        val floorH = 2f * density
        for (i in 0 until MAX_POINTS) {
            val slotRight = plotR - i * slotW
            val left = slotRight - slotW + (slotW - barW) / 2f
            rect.set(left, baseline - floorH, left + barW, baseline)
            canvas.drawRoundRect(rect, radius, radius, floorPaint)
        }

        if (samples.isEmpty()) {
            canvas.drawText(
                "측정을 시작하면 실시간 파형이 그려집니다",
                w / 2f, baseline - plotH * 0.45f, hintPaint
            )
            return
        }

        val maxVal = niceCeil(maxOf(samples.maxOrNull() ?: 0f, 10f))

        // Shared vertical gradient: bright lime top → accent middle → dim base
        barPaint.shader = LinearGradient(
            0f, topLimit, 0f, baseline,
            intArrayOf(ACCENT_BRIGHT, ACCENT, ACCENT_DIM),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )

        val n = samples.size
        var peakIndex = -1
        var peakValue = 0f
        for (i in 0 until n) {
            if (samples[i] >= peakValue) {
                peakValue = samples[i]
                peakIndex = i
            }
        }

        for (i in 0 until n) {
            val frac = (samples[i] / maxVal).coerceIn(0f, 1f)
            val barH = (frac * plotH).coerceAtLeast(3f * density)
            val slotRight = plotR - (n - 1 - i) * slotW
            val left = slotRight - slotW + (slotW - barW) / 2f
            val top = baseline - barH
            val isPeak = i == peakIndex && peakValue > 0f
            rect.set(left, top, left + barW, baseline)

            if (isPeak) {
                // Peak highlight: soft glow halo, bright solid bar and glowing head dot
                val pad = 2f * density
                rect.set(left - pad, top - pad, left + barW + pad, baseline)
                canvas.drawRoundRect(rect, radius + pad, radius + pad, glowBrightPaint)
                rect.set(left, top, left + barW, baseline)
                canvas.drawRoundRect(rect, radius, radius, peakPaint)
                val cx = left + barW / 2f
                canvas.drawCircle(cx, top, 5.5f * density, glowBrightPaint)
                canvas.drawCircle(cx, top, 2.2f * density, dotPaint)
            } else {
                // Soft outer glow + glowing gradient bar
                val pad = 1f * density
                rect.set(left - pad, top - pad, left + barW + pad, baseline)
                canvas.drawRoundRect(rect, radius + pad, radius + pad, glowSoftPaint)
                rect.set(left, top, left + barW, baseline)
                canvas.drawRoundRect(rect, radius, radius, barPaint)
            }
        }

        // Peak label (top-right)
        if (peakMbps > 0f) {
            canvas.drawText(
                String.format(Locale.US, "PEAK %.0f Mbps", peakMbps),
                plotR, 11f * density, labelPaint
            )
        }
    }

    private fun niceCeil(v: Float): Float {
        val target = maxOf(v * 1.12f, 10f).toDouble()
        val exp = floor(log10(target))
        val base = 10.0.pow(exp)
        val f = target / base
        val nf = when {
            f <= 1.0 -> 1.0
            f <= 2.0 -> 2.0
            f <= 2.5 -> 2.5
            f <= 5.0 -> 5.0
            else -> 10.0
        }
        return (nf * base).toFloat()
    }
}
