package com.kr5gsa.snap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

enum class HudStyle(val label: String) {
    NRC_BOLD("NRC 볼드"),
    STRAVA_GLASS("스트라바 글래스"),
    SA_PASS("SA 패스 카드"),
    MINIMAL("미니멀")
}

/**
 * v0.8.0: 수동 혼잡도 칩을 없애고, 측정된 지연(latency)·지터(jitter)에서 자동으로 판정하는
 * 안정성 라벨입니다. 아직 측정 전이면 UNKNOWN(표시 생략).
 */
enum class StabilityLevel(
    val label: String,
    val color: Int,
    val onColor: Int
) {
    ULTRA_LOW("초저지연 안정", 0xFFD7FF2E.toInt(), 0xFF101418.toInt()),
    STABLE("안정 구간", 0xFF3DDCFF.toInt(), 0xFF101418.toInt()),
    NORMAL("보통 구간", 0xFFFFD60A.toInt(), 0xFF101418.toInt()),
    LOADED("고부하 구간", 0xFFFC5200.toInt(), 0xFFFFFFFF.toInt()),
    UNKNOWN("측정 대기", 0xFF8A93A3.toInt(), 0xFFFFFFFF.toInt());

    companion object {
        /** 측정된 지연·지터(ms)로 안정성을 자동 판정합니다. 지연이 없으면(미측정) UNKNOWN. */
        fun from(latencyMs: Double?, jitterMs: Double? = null): StabilityLevel {
            if (latencyMs == null || latencyMs <= 0.0) return UNKNOWN
            val jitter = jitterMs?.takeIf { it >= 0.0 } ?: 0.0
            return when {
                latencyMs <= 20.0 && jitter <= 5.0 -> ULTRA_LOW
                latencyMs <= 35.0 && jitter <= 12.0 -> STABLE
                latencyMs <= 70.0 && jitter <= 25.0 -> NORMAL
                else -> LOADED
            }
        }

        fun byLabel(label: String?): StabilityLevel =
            values().firstOrNull { it != UNKNOWN && it.label == label?.trim() } ?: UNKNOWN
    }
}

const val DEFAULT_TAGLINE = "KT 5G SA"

data class HudData(
    val badge: String = "5G SA 단독모드",
    val stability: StabilityLevel = StabilityLevel.UNKNOWN,
    val style: HudStyle = HudStyle.NRC_BOLD,
    val tagline: String = DEFAULT_TAGLINE,
    val download: String = "0",
    val upload: String = "0",
    val latency: String = "0",
    val jitter: String = "0",
    val location: String = "위치 감지 중",
    val timestamp: String = "",
    val is5g: Boolean = true
)

object HudRenderer {

    const val W = 1080
    const val H = 1350

    private const val VOLT = 0xFFD7FF2E.toInt()
    private const val ORANGE = 0xFFFC5200.toInt()
    private const val SA_BLUE = 0xFF1F5BFF.toInt()
    private const val IVORY = 0xFFF4EFE4.toInt()
    private const val INK = 0xFF101418.toInt()

    /** Renders the base photo (center-cropped to 4:5) with the selected HUD style on top. */
    fun render(base: Bitmap, data: HudData): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        drawBase(canvas, base)
        drawHud(canvas, data)
        return out
    }

    /** Draws the base photo center-cropped onto the 1080x1350 design canvas. */
    fun drawBase(canvas: Canvas, base: Bitmap) {
        val wf = W.toFloat()
        val hf = H.toFloat()
        val scale = maxOf(wf / base.width, hf / base.height)
        val dw = base.width * scale
        val dh = base.height * scale
        val left = (wf - dw) / 2f
        val top = (hf - dh) / 2f
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(base, null, RectF(left, top, left + dw, top + dh), paint)
    }

    /** Draws only the HUD layer in 1080x1350 design coordinates. */
    fun drawHud(canvas: Canvas, d: HudData) {
        canvas.save()
        canvas.clipRect(0f, 0f, W.toFloat(), H.toFloat())
        when (d.style) {
            HudStyle.NRC_BOLD -> drawNrc(canvas, d)
            HudStyle.STRAVA_GLASS -> drawStrava(canvas, d)
            HudStyle.SA_PASS -> drawPass(canvas, d)
            HudStyle.MINIMAL -> drawMinimal(canvas, d)
        }
        canvas.restore()
    }

    /**
     * v0.8.0: 9:16 영상(쇼츠·릴스)용 HUD. 가로 폭을 기준으로 균등 스케일하고, 높이는 화면 비율에 맞춰
     * 아래쪽(측정값·위치·시각)을 영상 하단에 고정해 그립니다.
     */
    fun drawStoryHud(canvas: Canvas, d: HudData, w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val k = w / W.toFloat()
        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.scale(k, k)
        drawStory(canvas, d, W.toFloat(), h / k)
        canvas.restore()
    }

    // ---------------------------------------------------------------- helpers

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    /** weight: 0 medium, 1 black, 2 light, 3 condensed bold */
    private fun text(size: Float, color: Int, weight: Int = 0, spacing: Float = 0f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            letterSpacing = spacing
            typeface = when (weight) {
                1 -> Typeface.create("sans-serif-black", Typeface.NORMAL)
                2 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
                3 -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
                else -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
        }

    private fun fitText(
        canvas: Canvas,
        s: String,
        x: Float,
        baseline: Float,
        p: Paint,
        maxWidth: Float,
        alignRight: Boolean = false
    ) {
        if (s.isEmpty()) return
        val paint = Paint(p)
        val w = paint.measureText(s)
        if (w > maxWidth && w > 0f) paint.textSize = paint.textSize * (maxWidth / w)
        val dx = if (alignRight) x - paint.measureText(s) else x
        canvas.drawText(s, dx, baseline, paint)
    }

    private fun centered(canvas: Canvas, s: String, cx: Float, cy: Float, p: Paint) {
        val fm = p.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(s, cx - p.measureText(s) / 2f, baseline, p)
    }

    /** Draws text centered on (cx, cy), shrinking the text size when it is wider than maxWidth. */
    private fun centeredFit(canvas: Canvas, s: String, cx: Float, cy: Float, p: Paint, maxWidth: Float) {
        if (s.isEmpty()) return
        val paint = Paint(p)
        val w = paint.measureText(s)
        if (w > maxWidth && w > 0f) paint.textSize = paint.textSize * (maxWidth / w)
        centered(canvas, s, cx, cy, paint)
    }

    private fun topGradient(canvas: Canvas, bottom: Float, startColor: Int) {
        val p = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, bottom, startColor, 0x00000000, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, W.toFloat(), bottom, p)
    }

    private fun bottomGradient(canvas: Canvas, top: Float, endColor: Int, startColor: Int = 0x00000000) {
        val p = Paint().apply {
            shader = LinearGradient(0f, top, 0f, H.toFloat(), startColor, endColor, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, top, W.toFloat(), H.toFloat(), p)
    }

    private fun pin(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = fill(color)
        canvas.drawCircle(cx, cy - r * 0.25f, r, p)
        val path = Path().apply {
            moveTo(cx - r * 0.72f, cy + r * 0.2f)
            lineTo(cx + r * 0.72f, cy + r * 0.2f)
            lineTo(cx, cy + r * 1.5f)
            close()
        }
        canvas.drawPath(path, p)
    }

    /** Draws the automatic stability label as a bold, colour-coded pill badge. */
    private fun drawStabilityPill(
        c: Canvas,
        x: Float,
        top: Float,
        level: StabilityLevel,
        fontSize: Float,
        maxWidth: Float = 960f
    ) {
        if (level == StabilityLevel.UNKNOWN) return
        val textPaint = text(fontSize, level.onColor, 1)
        val padH = fontSize * 0.62f
        val h = fontSize * 1.55f
        val w = (textPaint.measureText(level.label) + padH * 2f).coerceAtMost(maxWidth)
        val rect = RectF(x, top, x + w, top + h)
        c.drawRoundRect(rect, h / 2f, h / 2f, fill(level.color))
        centeredFit(c, level.label, x + w / 2f, top + h / 2f, textPaint, w - padH * 1.2f)
    }

    private class StatPart(val label: String, val value: String)

    /**
     * Draws a single inline stats row (LABEL value  LABEL value ...) between x0 and x1,
     * scaling all text down uniformly when the row would overflow.
     */
    private fun drawInlineStats(
        c: Canvas,
        x0: Float,
        x1: Float,
        baseline: Float,
        parts: List<StatPart>,
        labelSize: Float,
        valueSize: Float,
        labelColor: Int,
        valueColor: Int,
        gap: Float
    ) {
        if (parts.isEmpty()) return
        val labelP = text(labelSize, labelColor, 0, 0.08f)
        val valueP = text(valueSize, valueColor, 1)
        val inner = 14f
        var total = 0f
        for (p in parts) {
            total += labelP.measureText(p.label) + inner + valueP.measureText(p.value)
        }
        total += gap * (parts.size - 1)
        val maxW = (x1 - x0).coerceAtLeast(1f)
        val scale = if (total > maxW && total > 0f) maxW / total else 1f
        labelP.textSize *= scale
        valueP.textSize *= scale
        var x = x0
        for (p in parts) {
            c.drawText(p.label, x, baseline, labelP)
            x += labelP.measureText(p.label) + inner * scale
            c.drawText(p.value, x, baseline, valueP)
            x += valueP.measureText(p.value) + gap * scale
        }
    }

    // ---------------------------------------------------------------- style: NRC 볼드

    private fun drawNrc(c: Canvas, d: HudData) {
        topGradient(c, 440f, 0xB3000000.toInt())
        bottomGradient(c, 640f, 0xF5000000.toInt())

        // 5G SA badge pill (width follows the badge text so long Korean labels still fit)
        val badgeText = d.badge.ifBlank { "5G SA 단독모드" }
        val badgePaint = text(46f, Color.BLACK, 1)
        val pillW = (badgePaint.measureText(badgeText) + 72f).coerceIn(260f, 560f)
        c.drawRoundRect(RectF(56f, 56f, 56f + pillW, 136f), 40f, 40f, fill(VOLT))
        centeredFit(c, badgeText, 56f + pillW / 2f, 96f, badgePaint, pillW - 36f)

        // tagline
        fitText(c, d.tagline, 60f, 842f, text(46f, 0xF2FFFFFF.toInt()), 960f)

        // 자동 안정성 배지 (측정 전에는 표시하지 않음)
        drawStabilityPill(c, 60f, 870f, d.stability, 46f, maxWidth = 960f)

        // giant download number
        val numPaint = text(214f, VOLT, 3)
        val num = d.download.ifBlank { "0" }
        c.drawText(num, 54f, 1132f, numPaint)
        val numW = numPaint.measureText(num)
        fitText(c, "Mbps", 54f + numW + 20f, 1132f, text(58f, Color.WHITE, 1), 1020f - (54f + numW + 20f))
        fitText(
            c, "DOWN", 1020f, 1004f, text(34f, 0xB3FFFFFF.toInt(), 0, 0.14f), 240f, alignRight = true
        )

        // latency / jitter / upload line
        val y = 1196f
        drawInlineStats(
            c, 60f, 1020f, y,
            listOf(
                StatPart("LATENCY", "${d.latency.ifBlank { "0" }} ms"),
                StatPart("JITTER", "${d.jitter.ifBlank { "0" }} ms"),
                StatPart("UPLOAD", "${d.upload.ifBlank { "0" }} Mbps")
            ),
            labelSize = 34f, valueSize = 46f,
            labelColor = 0xB3FFFFFF.toInt(), valueColor = Color.WHITE, gap = 40f
        )

        // divider
        c.drawRect(60f, 1224f, 1020f, 1227f, fill(0x33FFFFFF))

        // location + timestamp
        pin(c, 78f, 1268f, 13f, VOLT)
        fitText(c, d.location, 112f, 1278f, text(42f, Color.WHITE), 880f)
        fitText(c, d.timestamp, 112f, 1322f, text(32f, VOLT), 880f)
    }

    // ---------------------------------------------------------------- style: 스트라바 글래스

    private fun drawStrava(c: Canvas, d: HudData) {
        topGradient(c, 300f, 0x73000000)
        bottomGradient(c, 560f, 0xB3000000.toInt())

        // glass badge top-left (width follows the badge text)
        val badgeText = d.badge.ifBlank { "5G SA 단독모드" }
        val badgePaint = text(42f, Color.WHITE, 1)
        val badgeW = (badgePaint.measureText(badgeText) + 124f).coerceIn(274f, 560f)
        val badgeRect = RectF(56f, 56f, 56f + badgeW, 136f)
        c.drawRoundRect(badgeRect, 40f, 40f, fill(0x9913171D.toInt()))
        c.drawRoundRect(badgeRect, 40f, 40f, stroke(0x4DFFFFFF, 2f))
        c.drawCircle(98f, 96f, 11f, fill(ORANGE))
        fitText(c, badgeText, 122f, 110f, badgePaint, badgeW - 92f)

        // main glass card
        val card = RectF(48f, 786f, 1032f, 1304f)
        c.drawRoundRect(card, 48f, 48f, fill(0xA612161C.toInt()))
        c.drawRoundRect(card, 48f, 48f, stroke(0x47FFFFFF, 2.5f))

        val left = 96f
        val right = 984f

        // row 1: badge · 자동 안정성 (scaled together to fit the card width)
        val badge = d.badge.ifBlank { "5G SA 단독모드" }
        val stability = d.stability
        val head = text(42f, ORANGE, 1)
        var x = left
        if (stability == StabilityLevel.UNKNOWN) {
            fitText(c, badge, left, 872f, head, right - left)
        } else {
            val dotP = text(42f, 0xB3FFFFFF.toInt())
            val chipP = text(40f, stability.color, 1)
            val gap = 30f
            val rowW = head.measureText(badge) + gap + dotP.measureText("·") + gap + chipP.measureText(stability.label)
            val scale = if (rowW > right - left) (right - left) / rowW else 1f
            head.textSize *= scale
            dotP.textSize *= scale
            chipP.textSize *= scale
            c.drawText(badge, x, 872f, head)
            x += head.measureText(badge) + gap * scale
            c.drawText("·", x, 872f, dotP)
            x += dotP.measureText("·") + gap * scale
            c.drawText(stability.label, x, 872f, chipP)
        }

        fitText(c, d.tagline, left, 936f, text(42f, 0xE6FFFFFF.toInt()), 888f)

        // four glass metric blocks: DOWNLOAD · UPLOAD · LATENCY · JITTER
        val top = 972f
        val bottom = 1150f
        val wDl = 264f
        val wSmall = (888f - wDl - 24f * 3f) / 3f
        val x1 = left
        val x2 = x1 + wDl + 24f
        val x3 = x2 + wSmall + 24f
        val x4 = x3 + wSmall + 24f
        drawGlassMetric(c, x1, top, x1 + wDl, bottom, "DOWNLOAD", d.download.ifBlank { "0" }, "Mbps")
        drawGlassMetric(c, x2, top, x2 + wSmall, bottom, "UPLOAD", d.upload.ifBlank { "0" }, "Mbps")
        drawGlassMetric(c, x3, top, x3 + wSmall, bottom, "LATENCY", d.latency.ifBlank { "0" }, "ms")
        drawGlassMetric(c, x4, top, x4 + wSmall, bottom, "JITTER", d.jitter.ifBlank { "0" }, "ms")

        c.drawRect(left, 1186f, right, 1188.5f, fill(0x40FFFFFF))

        pin(c, 110f, 1234f, 13f, ORANGE)
        fitText(c, d.location, 142f, 1244f, text(38f, Color.WHITE), 842f)
        val sub = if (d.timestamp.isBlank()) "5G SA SNAP" else "${d.timestamp}  ·  5G SA SNAP"
        fitText(c, sub, 142f, 1286f, text(29f, 0xB3FFFFFF.toInt()), 842f)
    }

    private fun drawGlassMetric(
        c: Canvas,
        l: Float,
        t: Float,
        r: Float,
        b: Float,
        label: String,
        value: String,
        unit: String
    ) {
        val rect = RectF(l, t, r, b)
        c.drawRoundRect(rect, 28f, 28f, fill(0x26FFFFFF))
        c.drawRoundRect(rect, 28f, 28f, stroke(0x33FFFFFF, 2f))
        val pad = 18f
        val labelPaint = text(21f, 0xB3FFFFFF.toInt(), 0, 0.08f)
        fitText(c, label, l + pad, t + 44f, labelPaint, (r - l) - pad * 2f)

        val vp = text(72f, Color.WHITE, 1)
        val unitP = text(26f, 0xB3FFFFFF.toInt())
        val avail = (r - l) - pad * 2f
        var size = 72f
        while (vp.measureText(value) + 6f + unitP.measureText(unit) > avail && size > 28f) {
            size -= 4f
            vp.textSize = size
        }
        val baseline = t + 136f
        c.drawText(value, l + pad, baseline, vp)
        c.drawText(unit, l + pad + vp.measureText(value) + 6f, baseline, unitP)
    }

    // ---------------------------------------------------------------- style: SA 패스 카드

    private fun drawPass(c: Canvas, d: HudData) {
        topGradient(c, 320f, 0x59000000)

        val badgeText = d.badge.ifBlank { "5G SA 단독모드" }
        val badgePaint = text(42f, IVORY, 1)
        val badgeW = (badgePaint.measureText(badgeText) + 76f).coerceIn(280f, 560f)
        val badgeRect = RectF(56f, 56f, 56f + badgeW, 134f)
        c.drawRoundRect(badgeRect, 39f, 39f, fill(0xD9101418.toInt()))
        centeredFit(c, badgeText, 56f + badgeW / 2f, 95f, badgePaint, badgeW - 36f)

        // ivory ticket with notch cut-outs
        val cutY = 1040f
        c.saveLayer(0f, 720f, W.toFloat(), H.toFloat(), null)
        c.drawRoundRect(RectF(0f, 738f, W.toFloat(), H + 100f), 72f, 72f, fill(IVORY))
        val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        c.drawCircle(0f, cutY, 42f, clear)
        c.drawCircle(W.toFloat(), cutY, 42f, clear)
        c.restore()

        val dash = stroke(0x55101418, 3f).apply {
            pathEffect = DashPathEffect(floatArrayOf(20f, 16f), 0f)
        }
        c.drawLine(56f, cutY, W - 56f, cutY, dash)

        // header
        c.drawText("5G SA PASS", 64f, 836f, text(64f, INK, 1))
        fitText(c, d.timestamp, 1016f, 836f, text(30f, 0x99101418.toInt()), 340f, alignRight = true)
        c.drawRect(64f, 862f, 1016f, 869f, fill(SA_BLUE))

        // 자동 안정성 배지 + tagline
        drawStabilityPill(c, 64f, 886f, d.stability, 42f, maxWidth = 952f)
        fitText(c, d.tagline, 64f, 1010f, text(36f, 0xCC101418.toInt()), 952f)

        // metrics below the cut
        val labels = listOf("DOWNLOAD", "UPLOAD", "LATENCY", "JITTER")
        val values = listOf(
            d.download.ifBlank { "0" },
            d.upload.ifBlank { "0" },
            d.latency.ifBlank { "0" },
            d.jitter.ifBlank { "0" }
        )
        val units = listOf("Mbps", "Mbps", "ms", "ms")
        val xs = listOf(64f, 318f, 544f, 764f)
        val widths = listOf(236f, 208f, 200f, 252f)
        for (i in labels.indices) {
            c.drawText(labels[i], xs[i], 1104f, text(25f, 0x8C101418.toInt(), 0, 0.1f))
            val vp = text(74f, INK, 1)
            val up = text(30f, 0x99101418.toInt())
            var size = 74f
            while (vp.measureText(values[i]) + 8f + up.measureText(units[i]) > widths[i] && size > 30f) {
                size -= 4f
                vp.textSize = size
            }
            c.drawText(values[i], xs[i], 1186f, vp)
            c.drawText(units[i], xs[i] + vp.measureText(values[i]) + 8f, 1186f, up)
        }

        // bottom row
        pin(c, 78f, 1276f, 12f, SA_BLUE)
        fitText(c, d.location, 108f, 1288f, text(36f, INK), 620f)
        fitText(
            c, "${d.badge.ifBlank { "5G SA" }} SNAP", 1016f, 1288f,
            text(28f, 0x80101418.toInt(), 0, 0.06f), 260f, alignRight = true
        )
    }

    // ---------------------------------------------------------------- style: 미니멀

    private fun drawMinimal(c: Canvas, d: HudData) {
        topGradient(c, 260f, 0x55000000)
        bottomGradient(c, 740f, 0xE0000000.toInt())

        c.drawRect(56f, 58f, 64f, 114f, fill(Color.WHITE))
        fitText(c, d.badge.ifBlank { "5G SA 단독모드" }, 86f, 104f, text(40f, Color.WHITE, 1, 0.12f), 620f)

        fitText(c, d.tagline, 64f, 966f, text(38f, 0xF2FFFFFF.toInt(), 2), 940f)
        val prefixBase = d.badge.ifBlank { "5G SA 단독모드" }
        val p1 = text(30f, 0xCCFFFFFF.toInt(), 0, 0.18f)
        if (d.stability == StabilityLevel.UNKNOWN) {
            fitText(c, prefixBase, 64f, 1024f, p1, 940f)
        } else {
            val prefix = "$prefixBase  ·  "
            val p2 = text(30f, d.stability.color, 1, 0.18f)
            val rowW = p1.measureText(prefix) + p2.measureText(d.stability.label)
            val scale = if (rowW > 940f) 940f / rowW else 1f
            p1.textSize *= scale
            p2.textSize *= scale
            c.drawText(prefix, 64f, 1024f, p1)
            c.drawText(d.stability.label, 64f + p1.measureText(prefix), 1024f, p2)
        }

        val num = d.download.ifBlank { "0" }
        val numP = text(132f, Color.WHITE, 2)
        c.drawText(num, 60f, 1148f, numP)
        val nw = numP.measureText(num)
        fitText(c, "Mbps", 60f + nw + 16f, 1148f, text(42f, 0xCCFFFFFF.toInt(), 2), 1020f - (60f + nw + 16f))

        fitText(
            c,
            "UL ${d.upload.ifBlank { "0" }} Mbps   ·   Latency ${d.latency.ifBlank { "0" }} ms   ·   Jitter ${d.jitter.ifBlank { "0" }} ms",
            64f, 1208f, text(38f, 0xD9FFFFFF.toInt(), 2), 940f
        )

        c.drawRect(64f, 1238f, 560f, 1240f, fill(0x4DFFFFFF))

        fitText(c, d.location, 64f, 1288f, text(34f, 0xCCFFFFFF.toInt(), 2), 600f)
        fitText(c, d.timestamp, 1016f, 1288f, text(28f, 0x99FFFFFF.toInt(), 2), 300f, alignRight = true)
    }

    // ---------------------------------------------------------------- 9:16 story HUD (video mode)

    private fun drawStory(c: Canvas, d: HudData, width: Float, height: Float) {
        val topP = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, 440f, 0xB3000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, width, 440f, topP)
        val bottomP = Paint().apply {
            shader = LinearGradient(0f, height - 660f, 0f, height, 0x00000000, 0xF5000000.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, height - 660f, width, height, bottomP)

        // top-left: 5G SA badge pill + stability pill
        val badgeText = d.badge.ifBlank { "5G SA 단독모드" }
        val badgePaint = text(46f, Color.BLACK, 1)
        val pillW = (badgePaint.measureText(badgeText) + 72f).coerceIn(260f, 560f)
        c.drawRoundRect(RectF(56f, 56f, 56f + pillW, 136f), 40f, 40f, fill(VOLT))
        centeredFit(c, badgeText, 56f + pillW / 2f, 96f, badgePaint, pillW - 36f)

        if (d.stability != StabilityLevel.UNKNOWN) {
            val st = d.stability
            val stPaint = text(38f, st.color, 1)
            val stMax = (width - 56f - 56f) - pillW - 16f
            val stW = (stPaint.measureText(st.label) + 56f).coerceAtMost(stMax)
            if (stW > 120f) {
                val x = 56f + pillW + 16f
                val rect = RectF(x, 62f, x + stW, 130f)
                c.drawRoundRect(rect, 34f, 34f, fill(0x99101418.toInt()))
                c.drawRoundRect(rect, 34f, 34f, stroke(0x55FFFFFF, 2f))
                centeredFit(c, st.label, x + stW / 2f, 96f, stPaint, stW - 32f)
            }
        }

        val left = 60f
        val right = width - 60f

        // tagline
        fitText(c, d.tagline, left, height - 540f, text(44f, 0xF2FFFFFF.toInt()), right - left)

        // giant download number
        val num = d.download.ifBlank { "0" }
        val numP = text(190f, VOLT, 3)
        c.drawText(num, left - 4f, height - 332f, numP)
        val numW = numP.measureText(num)
        fitText(
            c, "Mbps", left + numW + 18f, height - 332f, text(54f, Color.WHITE, 1),
            (right - (left + numW + 18f)).coerceAtLeast(120f)
        )

        // latency / jitter / upload row
        drawInlineStats(
            c, left, right, height - 232f,
            listOf(
                StatPart("LATENCY", "${d.latency.ifBlank { "0" }} ms"),
                StatPart("JITTER", "${d.jitter.ifBlank { "0" }} ms"),
                StatPart("UPLOAD", "${d.upload.ifBlank { "0" }} Mbps")
            ),
            labelSize = 32f, valueSize = 44f,
            labelColor = 0xB3FFFFFF.toInt(), valueColor = Color.WHITE, gap = 36f
        )

        // divider
        c.drawRect(left, height - 192f, right, height - 189f, fill(0x33FFFFFF))

        // location + timestamp
        pin(c, left + 18f, height - 134f, 13f, VOLT)
        fitText(c, d.location, left + 52f, height - 124f, text(42f, Color.WHITE), right - left - 52f)
        fitText(c, d.timestamp, left + 52f, height - 76f, text(32f, VOLT), right - left - 52f)
    }
}
