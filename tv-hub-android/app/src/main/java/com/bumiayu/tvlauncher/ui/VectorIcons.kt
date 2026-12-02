package com.bumiayu.tvlauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

enum class BrandIconType {
    YOUTUBE_OFFICIAL,
    LIVE_TV,
    STORE_TV,
    APP_GALLERY,
    CHANNEL_BADGE
}

class BrandLogoView(context: Context) : View(context) {
    var iconType: BrandIconType = BrandIconType.LIVE_TV
    var labelText: String = ""
    var accentColor: Int = 0xFFF59E0B.toInt()
    var primaryTextColor: Int = 0xFFF8FAFC.toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f

        when (iconType) {
            BrandIconType.YOUTUBE_OFFICIAL -> drawYouTube(canvas, cx, cy, h * 0.58f)
            BrandIconType.STORE_TV -> drawStoreTriangle(canvas, cx, cy, h * 0.55f)
            BrandIconType.LIVE_TV -> drawTvOutline(canvas, cx, cy, h * 0.52f, primaryTextColor)
            BrandIconType.APP_GALLERY -> drawGridApps(canvas, cx, cy, h * 0.50f, primaryTextColor)
            BrandIconType.CHANNEL_BADGE -> drawChannelWordmark(canvas, cx, cy, w, h)
        }
    }

    private fun drawYouTube(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val bw = size * 1.45f
        val bh = size
        val rect = RectF(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
        paint.style = Paint.Style.FILL
        paint.color = 0xFFFF0000.toInt()
        canvas.drawRoundRect(rect, bh * 0.24f, bh * 0.24f, paint)

        val tri = Path()
        val r = bh * 0.26f
        tri.moveTo(cx - r * 0.65f, cy - r)
        tri.lineTo(cx + r * 1.15f, cy)
        tri.lineTo(cx - r * 0.65f, cy + r)
        tri.close()
        paint.color = Color.WHITE
        canvas.drawPath(tri, paint)
    }

    private fun drawStoreTriangle(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val half = size * 0.5f
        val left = cx - half * 0.85f
        val right = cx + half * 1.05f
        val top = cy - half
        val bottom = cy + half

        paint.style = Paint.Style.FILL
        // Blue left base
        val p1 = Path().apply {
            moveTo(left, top)
            lineTo(cx + half * 0.1f, cy)
            lineTo(left, bottom)
            close()
        }
        paint.color = 0xFF00D2FF.toInt()
        canvas.drawPath(p1, paint)

        // Green top
        val p2 = Path().apply {
            moveTo(left, top)
            lineTo(cx + half * 0.55f, cy - half * 0.35f)
            lineTo(cx + half * 0.1f, cy)
            close()
        }
        paint.color = 0xFF00E676.toInt()
        canvas.drawPath(p2, paint)

        // Red bottom
        val p3 = Path().apply {
            moveTo(left, bottom)
            lineTo(cx + half * 0.1f, cy)
            lineTo(cx + half * 0.55f, cy + half * 0.35f)
            close()
        }
        paint.color = 0xFFFF3D00.toInt()
        canvas.drawPath(p3, paint)

        // Gold tip
        val p4 = Path().apply {
            moveTo(cx + half * 0.55f, cy - half * 0.35f)
            lineTo(right, cy)
            lineTo(cx + half * 0.55f, cy + half * 0.35f)
            lineTo(cx + half * 0.1f, cy)
            close()
        }
        paint.color = 0xFFFFC400.toInt()
        canvas.drawPath(p4, paint)
    }

    private fun drawTvOutline(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f * resources.displayMetrics.density
        paint.color = color
        val bw = size * 1.35f
        val bh = size * 0.9f
        val rect = RectF(cx - bw / 2f, cy - bh / 2f + size * 0.08f, cx + bw / 2f, cy + bh / 2f + size * 0.08f)
        canvas.drawRoundRect(rect, size * 0.15f, size * 0.15f, paint)
        canvas.drawLine(cx - size * 0.25f, rect.top - size * 0.2f, cx, rect.top, paint)
        canvas.drawLine(cx + size * 0.25f, rect.top - size * 0.2f, cx, rect.top, paint)
    }

    private fun drawGridApps(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f * resources.displayMetrics.density
        paint.color = color
        val box = size * 0.38f
        val gap = size * 0.12f
        for (r in 0..1) {
            for (c in 0..1) {
                val x = cx - box - gap / 2f + c * (box + gap)
                val y = cy - box - gap / 2f + r * (box + gap)
                canvas.drawRoundRect(RectF(x, y, x + box, y + box), box * 0.2f, box * 0.2f, paint)
            }
        }
    }

    private fun drawChannelWordmark(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float) {
        val shortName = labelText.ifBlank { "TV" }
        val badgeColor = when (shortName.lowercase()) {
            "rcti" -> 0xFF1D4ED8.toInt()
            "mnctv" -> 0xFF1E3A8A.toInt()
            "gtv" -> 0xFF9333EA.toInt()
            "sctv" -> 0xFF0284C7.toInt()
            "indosiar" -> 0xFF16A34A.toInt()
            "trans tv" -> 0xFF334155.toInt()
            "trans 7" -> 0xFF0F766E.toInt()
            "tv one" -> 0xFFDC2626.toInt()
            "metro tv" -> 0xFF1E40AF.toInt()
            else -> accentColor
        }
        paint.style = Paint.Style.FILL
        paint.color = badgeColor
        val pillW = (w * 0.62f).coerceAtLeast(84f)
        val pillH = h * 0.56f
        canvas.drawRoundRect(
            RectF(cx - pillW / 2f, cy - pillH / 2f, cx + pillW / 2f, cy + pillH / 2f),
            10f * resources.displayMetrics.density,
            10f * resources.displayMetrics.density,
            paint
        )
        textPaint.color = Color.WHITE
        val textSize = if (shortName.length > 10) pillH * 0.30f else pillH * 0.42f
        textPaint.textSize = textSize
        val display = if (shortName.length > 14) shortName.take(12) + ".." else shortName
        val yOffset = (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(display, cx, cy - yOffset, textPaint)
    }
}
