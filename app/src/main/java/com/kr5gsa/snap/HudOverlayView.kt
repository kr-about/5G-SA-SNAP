package com.kr5gsa.snap

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View

/**
 * Live HUD layer drawn on top of the camera preview / selected photo.
 * Uses the same renderer as the exported image (1080x1350 design space), scaled to the view.
 *
 * v0.8.0: [videoMode] = true 면 9:16 영상(쇼츠·릴스)용 스토리 HUD([HudRenderer.drawStoryHud])를
 * 화면 비율에 맞춰 균등 스케일로 그립니다.
 */
class HudOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var data: HudData = HudData()
        set(value) {
            field = value
            invalidate()
        }

    var videoMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        if (videoMode) {
            HudRenderer.drawStoryHud(canvas, data, width.toFloat(), height.toFloat())
            return
        }
        val sx = width / HudRenderer.W.toFloat()
        val sy = height / HudRenderer.H.toFloat()
        canvas.save()
        canvas.scale(sx, sy)
        HudRenderer.drawHud(canvas, data)
        canvas.restore()
    }
}
