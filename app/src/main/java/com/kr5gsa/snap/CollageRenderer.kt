package com.kr5gsa.snap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/**
 * 2-photo comparison collage (v0.4.0): BEFORE / 일반 5G on top and AFTER / 5G SA on the bottom,
 * composited onto a 1080x1350 canvas with a location / hashtag footer. Used to compare a regular
 * 5G phone screenshot or photo against a 5G SA phone shot (no network toggle is faked).
 */
object CollageRenderer {

    const val W = 1080
    const val H = 1350

    private const val GAP = 12f
    private const val FOOTER = 96f
    private const val PHOTO_H = (H - GAP - FOOTER) / 2f   // 621 px

    private const val VOLT = 0xFFD7FF2E.toInt()
    private const val INK = 0xFF0B0D10.toInt()
    private const val PANEL = 0xFF0A0C11.toInt()

    fun render(
        before: Bitmap,
        after: Bitmap,
        location: String,
        hashtags: String,
        timestamp: String
    ): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(PANEL)

        val topRect = RectF(0f, 0f, W.toFloat(), PHOTO_H)
        val bottomRect = RectF(0f, PHOTO_H + GAP, W.toFloat(), PHOTO_H + GAP + PHOTO_H)
        drawCenterCrop(c, before, topRect)
        drawCenterCrop(c, after, bottomRect)

        // subtle dark gradient behind the badges
        drawTopShade(c, topRect)
        drawTopShade(c, bottomRect)

        // BEFORE / AFTER badges (top-left of each photo)
        drawBadge(c, 40f, topRect.top + 40f, "BEFORE", "일반 5G", filled = false)
        drawBadge(c, 40f, bottomRect.top + 40f, "AFTER", "5G SA", filled = true)

        // VS marker on the seam
        val cy = PHOTO_H + GAP / 2f
        c.drawCircle(W / 2f, cy, 46f, fill(INK))
        c.drawCircle(W / 2f, cy, 46f, stroke(VOLT, 4f))
        centered(c, "VS", W / 2f, cy, text(34f, VOLT, 1))

        // footer
        val footerTop = H - FOOTER
        c.drawRect(0f, footerTop, W.toFloat(), H.toFloat(), fill(PANEL))
        c.drawRect(0f, footerTop, W.toFloat(), footerTop + 2f, fill(0x33FFFFFF))

        pin(c, 46f, footerTop + 30f, 9f, VOLT)
        fitText(c, location.ifBlank { "위치 미확인" }, 68f, footerTop + 43f, text(32f, Color.WHITE, 0), 640f)
        fitText(c, timestamp, W - 36f, footerTop + 41f, text(24f, 0x99FFFFFF.toInt(), 2), 330f, alignRight = true)
        fitText(c, hashtags, 36f, footerTop + 80f, text(24f, VOLT, 0, 0.02f), W - 72f)
        return out
    }

    // ---------------------------------------------------------------- drawing helpers

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    private fun text(size: Float, color: Int, weight: Int = 0, spacing: Float = 0f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            letterSpacing = spacing
            typeface = when (weight) {
                1 -> Typeface.create("sans-serif-black", Typeface.NORMAL)
                2 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
                else -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
        }

    private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        if (bmp.width <= 0 || bmp.height <= 0) return
        val scale = maxOf(dst.width() / bmp.width, dst.height() / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val left = dst.left + (dst.width() - dw) / 2f
        val top = dst.top + (dst.height() - dh) / 2f
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.save()
        canvas.clipRect(dst)
        canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), paint)
        canvas.restore()
    }

    private fun drawTopShade(c: Canvas, rect: RectF) {
        val p = Paint().apply {
            shader = LinearGradient(
                0f, rect.top, 0f, rect.top + 210f,
                0x99000000.toInt(), 0x00000000, Shader.TileMode.CLAMP
            )
        }
        c.drawRect(rect.left, rect.top, rect.right, minOf(rect.top + 210f, rect.bottom), p)
    }

    private fun drawBadge(c: Canvas, x: Float, y: Float, head: String, body: String, filled: Boolean) {
        val ink = if (filled) INK else Color.WHITE
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 40f
            letterSpacing = 0.06f
            color = ink
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 38f
            color = ink
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val padH = 30f
        val gap = 18f
        val dot = 14f
        val contentW = headPaint.measureText(head) + gap + dot + gap + bodyPaint.measureText(body)
        val w = contentW + padH * 2f
        val h = 84f
        val rect = RectF(x, y, x + w, y + h)
        if (filled) {
            c.drawRoundRect(rect, h / 2f, h / 2f, fill(VOLT))
        } else {
            c.drawRoundRect(rect, h / 2f, h / 2f, fill(0xCC0A0C11.toInt()))
            c.drawRoundRect(rect, h / 2f, h / 2f, stroke(0x99FFFFFF.toInt(), 3f))
        }
        val cy = y + h / 2f
        var tx = x + padH
        centeredLeft(c, head, tx, cy, headPaint)
        tx += headPaint.measureText(head) + gap
        c.drawCircle(tx + dot / 2f, cy, dot / 2f, fill(if (filled) INK else VOLT))
        tx += dot + gap
        centeredLeft(c, body, tx, cy, bodyPaint)
    }

    private fun centeredLeft(canvas: Canvas, s: String, x: Float, cy: Float, p: Paint) {
        val fm = p.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(s, x, baseline, p)
    }

    private fun centered(canvas: Canvas, s: String, cx: Float, cy: Float, p: Paint) {
        val fm = p.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(s, cx - p.measureText(s) / 2f, baseline, p)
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
}
