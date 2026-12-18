package com.kr5gsa.snap

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Scrolling live speed graph for the Reels / Shorts gauge (v0.4.0).
 * Every sample (one per 250 ms) is appended at the right edge; older samples scroll left.
 * Up to 60 points (= 15 s) are shown. The y-axis auto-scales to a nice ceiling.
 */
class SpeedGraphView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val MAX_POINTS = 60          // 15 s at 250 ms
        private const val ACCENT = 0xFFC8FF3D.toInt()
    }

    private val samples = ArrayList<Float>(MAX_POINTS + 1)
    private val density = resources.displayMetrics.density

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x1FFFFFFF
        strokeWidth = 1f * density
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF
        textSize = 11f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ACCENT
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ACCENT
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55C8FF3D
        style = Paint.Style.FILL
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF
        textSize = 13f * density
        textAlign = Paint.Align.CENTER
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

        val padLeft = 46f * density
        val padRight = 12f * density
        val padTop = 30f * density
        val padBottom = 26f * density
        val plotL = padLeft
        val plotR = w - padRight
        val plotT = padTop
        val plotB = h - padBottom
        if (plotB - plotT < 20f * density) return

        val maxVal = niceCeil(maxOf(samples.maxOrNull() ?: 0f, 10f))

        // grid + axis labels (0 / 25 / 50 / 75 / 100 % of the nice ceiling)
        for (i in 0..4) {
            val frac = i / 4f
            val y = plotB - frac * (plotB - plotT)
            canvas.drawLine(plotL, y, plotR, y, gridPaint)
            canvas.drawText(formatAxis(maxVal * frac), 4f * density, y + 4f * density, axisPaint)
        }

        if (samples.isEmpty()) {
            canvas.drawText(
                "측정을 시작하면 실시간 속도 그래프가 그려집니다",
                (plotL + plotR) / 2f, (plotT + plotB) / 2f, hintPaint
            )
            return
        }

        val n = samples.size
        val step = (plotR - plotL) / (MAX_POINTS - 1).toFloat()
        val x0 = plotR - (n - 1) * step

        val line = Path()
        var lastX = x0
        var lastY = plotB
        for (i in 0 until n) {
            val x = x0 + i * step
            val frac = (samples[i] / maxVal).coerceIn(0f, 1f)
            val y = plotB - frac * (plotB - plotT)
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
            lastX = x
            lastY = y
        }

        val area = Path(line).apply {
            lineTo(lastX, plotB)
            lineTo(x0, plotB)
            close()
        }
        fillPaint.shader = LinearGradient(
            0f, plotT, 0f, plotB,
            intArrayOf(0x66C8FF3D, 0x22C8FF3D, 0x00C8FF3D),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(area, fillPaint)
        canvas.drawPath(line, linePaint)

        // glow + head dot at the newest sample
        canvas.drawCircle(lastX, lastY, 10f * density, glowPaint)
        canvas.drawCircle(lastX, lastY, 4.5f * density, dotPaint)

        // peak label (top-right)
        if (peakMbps > 0f) {
            axisPaint.textAlign = Paint.Align.RIGHT
            axisPaint.color = ACCENT
            canvas.drawText(String.format(Locale.US, "최고 %.0f Mbps", peakMbps), plotR, 16f * density, axisPaint)
            axisPaint.textAlign = Paint.Align.LEFT
            axisPaint.color = 0x66FFFFFF
        }
    }

    private fun formatAxis(v: Float): String =
        if (v >= 100f) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)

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
