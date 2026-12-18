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

enum class SlicingMode(
    val chip: String,
    val korean: String,
    val tagline: String,
    val explain: String
) {
    VIP_SLICE(
        "VIP SLICE", "혼잡지역 우선망", "붐비는 곳에서도, 내 트래픽이 먼저 간다",
        "혼잡지역 우선망 — 사람이 몰리는 경기장·역에서도 우선 대역폭을 할당받아 끊김이 적어요."
    ),
    URLLC(
        "URLLC", "초저지연", "1ms의 지연도 용납하지 않는 초저지연",
        "초저지연 — 원격제어·클라우드 게임처럼 반응 속도가 중요한 실시간 통신에 특화됐어요."
    ),
    EMBB(
        "eMBB", "초고속", "터지는 속도, 5G SA의 진짜 체감",
        "초고속 — 고화질 영상 스트리밍과 대용량 전송에 최적화된 초광대역 망이에요."
    ),
    B2B_DEDICATED(
        "B2B DEDICATED", "전용망", "우리만을 위한 전용망, 끊김 없는 연결",
        "전용망 — 일반 트래픽과 분리된 기업·현장 전용 독립 슬라이스예요."
    )
}

data class HudData(
    val badge: String = "5G SA",
    val slicing: SlicingMode = SlicingMode.VIP_SLICE,
    val style: HudStyle = HudStyle.NRC_BOLD,
    val tagline: String = SlicingMode.VIP_SLICE.tagline,
    val download: String = "0",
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

    // ---------------------------------------------------------------- style: NRC 볼드

    private fun drawNrc(c: Canvas, d: HudData) {
        topGradient(c, 440f, 0xB3000000.toInt())
        bottomGradient(c, 640f, 0xF5000000.toInt())

        // 5G SA badge pill
        c.drawRoundRect(RectF(56f, 56f, 316f, 136f), 40f, 40f, fill(VOLT))
        centered(c, d.badge.ifBlank { "5G SA" }, 186f, 96f, text(46f, Color.BLACK, 1))
        fitText(c, "5G SA 인증샷", 1024f, 108f, text(32f, 0xD9FFFFFF.toInt()), 420f, alignRight = true)

        // tagline
        fitText(c, d.tagline, 60f, 846f, text(46f, 0xF2FFFFFF.toInt()), 960f)

        // slicing
        val chipPaint = text(58f, VOLT, 1)
        c.drawText(d.slicing.chip, 60f, 922f, chipPaint)
        val chipW = chipPaint.measureText(d.slicing.chip)
        fitText(
            c, "·  ${d.slicing.korean}", 60f + chipW + 24f, 922f,
            text(46f, Color.WHITE), 960f - chipW - 24f
        )

        // giant download number
        val numPaint = text(214f, VOLT, 3)
        val num = d.download.ifBlank { "0" }
        c.drawText(num, 54f, 1132f, numPaint)
        val numW = numPaint.measureText(num)
        fitText(c, "Mbps", 54f + numW + 20f, 1132f, text(58f, Color.WHITE, 1), 1020f - (54f + numW + 20f))

        // latency / jitter line
        val y = 1196f
        var x = 60f
        val labelP = text(34f, 0xB3FFFFFF.toInt(), 0, 0.08f)
        val valueP = text(46f, Color.WHITE, 1)
        val lat = "${d.latency.ifBlank { "0" }} ms"
        val jit = "${d.jitter.ifBlank { "0" }} ms"
        c.drawText("LATENCY", x, y, labelP)
        x += labelP.measureText("LATENCY") + 14f
        c.drawText(lat, x, y, valueP)
        x += valueP.measureText(lat) + 44f
        c.drawText("JITTER", x, y, labelP)
        x += labelP.measureText("JITTER") + 14f
        c.drawText(jit, x, y, valueP)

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

        // glass badge top-left
        val badgeRect = RectF(56f, 56f, 330f, 136f)
        c.drawRoundRect(badgeRect, 40f, 40f, fill(0x9913171D.toInt()))
        c.drawRoundRect(badgeRect, 40f, 40f, stroke(0x4DFFFFFF, 2f))
        c.drawCircle(98f, 96f, 11f, fill(ORANGE))
        centered(c, d.badge.ifBlank { "5G SA" }, 206f, 96f, text(42f, Color.WHITE, 1))
        fitText(c, "5G SA 인증샷", 1024f, 104f, text(30f, 0xD9FFFFFF.toInt()), 400f, alignRight = true)

        // main glass card
        val card = RectF(48f, 786f, 1032f, 1304f)
        c.drawRoundRect(card, 48f, 48f, fill(0xA612161C.toInt()))
        c.drawRoundRect(card, 48f, 48f, stroke(0x47FFFFFF, 2.5f))

        val left = 96f
        val right = 984f

        // row 1: badge · slicing chip ... korean label
        var x = left
        val head = text(44f, ORANGE, 1)
        val badge = d.badge.ifBlank { "5G SA" }
        c.drawText(badge, x, 872f, head)
        x += head.measureText(badge) + 16f
        val dotP = text(44f, 0xB3FFFFFF.toInt())
        c.drawText("·", x, 872f, dotP)
        x += dotP.measureText("·") + 16f
        c.drawText(d.slicing.chip, x, 872f, text(42f, Color.WHITE, 1))
        fitText(c, d.slicing.korean, right, 872f, text(34f, 0xCCFFFFFF.toInt()), 300f, alignRight = true)

        fitText(c, d.tagline, left, 936f, text(42f, 0xE6FFFFFF.toInt()), 888f)

        // three glass metric blocks
        val top = 972f
        val bottom = 1150f
        val w1 = 372f
        val w2 = 236f
        val w3 = 888f - w1 - w2 - 48f
        val x1 = left
        val x2 = x1 + w1 + 24f
        val x3 = x2 + w2 + 24f
        drawGlassMetric(c, x1, top, x1 + w1, bottom, "DOWNLOAD", d.download.ifBlank { "0" }, "Mbps")
        drawGlassMetric(c, x2, top, x2 + w2, bottom, "LATENCY", d.latency.ifBlank { "0" }, "ms")
        drawGlassMetric(c, x3, top, x3 + w3, bottom, "JITTER", d.jitter.ifBlank { "0" }, "ms")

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
        c.drawText(label, l + 24f, t + 48f, text(23f, 0xB3FFFFFF.toInt(), 0, 0.09f))

        val vp = text(72f, Color.WHITE, 1)
        val unitP = text(28f, 0xB3FFFFFF.toInt())
        val avail = (r - l) - 48f
        var size = 72f
        while (vp.measureText(value) + 8f + unitP.measureText(unit) > avail && size > 30f) {
            size -= 4f
            vp.textSize = size
        }
        val baseline = t + 136f
        c.drawText(value, l + 24f, baseline, vp)
        c.drawText(unit, l + 24f + vp.measureText(value) + 8f, baseline, unitP)
    }

    // ---------------------------------------------------------------- style: SA 패스 카드

    private fun drawPass(c: Canvas, d: HudData) {
        topGradient(c, 320f, 0x59000000)

        val badgeRect = RectF(56f, 56f, 336f, 134f)
        c.drawRoundRect(badgeRect, 39f, 39f, fill(0xD9101418.toInt()))
        centered(c, d.badge.ifBlank { "5G SA" }, 196f, 95f, text(42f, IVORY, 1))
        fitText(c, "5G SA 인증샷", 1024f, 104f, text(30f, 0xE6FFFFFF.toInt()), 400f, alignRight = true)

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

        // slicing + tagline
        val chipP = text(52f, SA_BLUE, 1)
        c.drawText(d.slicing.chip, 64f, 940f, chipP)
        val cw = chipP.measureText(d.slicing.chip)
        fitText(c, "·  ${d.slicing.korean}", 64f + cw + 20f, 940f, text(42f, INK), 960f - cw - 20f)
        fitText(c, d.tagline, 64f, 1002f, text(36f, 0xCC101418.toInt()), 952f)

        // metrics below the cut
        val labels = listOf("DOWNLOAD", "LATENCY", "JITTER")
        val values = listOf(
            d.download.ifBlank { "0" },
            d.latency.ifBlank { "0" },
            d.jitter.ifBlank { "0" }
        )
        val units = listOf("Mbps", "ms", "ms")
        val xs = listOf(64f, 416f, 716f)
        val widths = listOf(320f, 270f, 300f)
        for (i in labels.indices) {
            c.drawText(labels[i], xs[i], 1104f, text(25f, 0x8C101418.toInt(), 0, 0.1f))
            val vp = text(74f, INK, 1)
            val up = text(30f, 0x99101418.toInt())
            var size = 74f
            while (vp.measureText(values[i]) + 8f + up.measureText(units[i]) > widths[i] && size > 34f) {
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
        c.drawText(d.badge.ifBlank { "5G SA" }, 86f, 104f, text(40f, Color.WHITE, 2, 0.22f))
        fitText(c, "5G SA 인증샷", 1024f, 100f, text(26f, 0xB3FFFFFF.toInt(), 2, 0.12f), 320f, alignRight = true)

        fitText(c, d.tagline, 64f, 966f, text(38f, 0xF2FFFFFF.toInt(), 2), 940f)
        fitText(
            c, "${d.badge.ifBlank { "5G SA" }}  ·  ${d.slicing.chip}", 64f, 1024f,
            text(30f, 0xCCFFFFFF.toInt(), 0, 0.18f), 940f
        )

        val num = d.download.ifBlank { "0" }
        val numP = text(132f, Color.WHITE, 2)
        c.drawText(num, 60f, 1148f, numP)
        val nw = numP.measureText(num)
        fitText(c, "Mbps", 60f + nw + 16f, 1148f, text(42f, 0xCCFFFFFF.toInt(), 2), 1020f - (60f + nw + 16f))

        c.drawText(
            "Latency ${d.latency.ifBlank { "0" }} ms   ·   Jitter ${d.jitter.ifBlank { "0" }} ms",
            64f, 1208f, text(40f, 0xD9FFFFFF.toInt(), 2)
        )

        c.drawRect(64f, 1238f, 560f, 1240f, fill(0x4DFFFFFF))

        fitText(c, d.location, 64f, 1288f, text(34f, 0xCCFFFFFF.toInt(), 2), 600f)
        fitText(c, d.timestamp, 1016f, 1288f, text(28f, 0x99FFFFFF.toInt(), 2), 300f, alignRight = true)
    }
}
