package com.bumiayu.tvlauncher.guide

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.bumiayu.tvlauncher.theme.ThemeManager

class XiaomiRemoteDiagramView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f * d
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val p = ThemeManager.current()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val rw = (w * 0.25f).coerceAtLeast(86f * d)
        val rh = (h * 0.86f).coerceAtLeast(220f * d)
        val rx = w * 0.14f
        val ry = (h - rh) / 2f

        bodyPaint.color = 0xFF1A1D24.toInt()
        strokePaint.color = p.borderSubtle
        strokePaint.strokeWidth = 2f * d
        canvas.drawRoundRect(RectF(rx, ry, rx + rw, ry + rh), 18f * d, 18f * d, bodyPaint)
        canvas.drawRoundRect(RectF(rx, ry, rx + rw, ry + rh), 18f * d, 18f * d, strokePaint)

        val rcx = rx + rw / 2f
        val lineX = rx + rw + 14f * d
        labelPaint.color = p.textPrimary

        // 1. Power + Mic
        val micY = ry + rh * 0.18f
        accentPaint.color = p.accentGold
        canvas.drawCircle(rcx, ry + rh * 0.08f, 6f * d, strokePaint)
        canvas.drawCircle(rcx, micY, 7f * d, accentPaint)
        drawCallout(canvas, rcx + 9f * d, micY, lineX, micY, "Mic: Cari Suara ke YouTube", p.accentGold)

        // 2. D-Pad Ring + OK
        val dpadY = ry + rh * 0.38f
        val dpadR = rw * 0.34f
        strokePaint.color = p.textSecondary
        canvas.drawCircle(rcx, dpadY, dpadR, strokePaint)
        canvas.drawCircle(rcx, dpadY, dpadR * 0.38f, accentPaint)
        drawCallout(canvas, rcx + dpadR, dpadY, lineX, dpadY, "D-Pad & OK (Tahan OK = Opsi)", p.textSecondary)

        // 3. Middle 3-Button Row (MI left, < Back middle, O Circle right)
        val midY = ry + rh * 0.59f
        val btnR = 7.5f * d
        val miX = rcx - rw * 0.27f
        val backX = rcx
        val homeX = rcx + rw * 0.27f

        canvas.drawCircle(miX, midY, btnR, accentPaint)
        canvas.drawCircle(backX, midY, btnR, strokePaint)
        canvas.drawCircle(homeX, midY, btnR, accentPaint)

        drawCallout(canvas, homeX + btnR, midY, lineX, midY - 12f * d, "MI (Kiri): Laci Pengaturan Cepat", p.accentGold)
        drawCallout(canvas, backX, midY + btnR, lineX, midY + 14f * d, "< (Tengah): Kembali", p.textSecondary)
        drawCallout(canvas, homeX + btnR, midY + 4f * d, lineX, midY + 38f * d, "O (Kanan): Puncak Dashboard", p.accentGold)

        // 4. Volume + / -
        val volY = ry + rh * 0.77f
        canvas.drawRoundRect(RectF(rcx - 8f * d, volY - 16f * d, rcx + 8f * d, volY + 16f * d), 6f * d, 6f * d, strokePaint)
        drawCallout(canvas, rcx + 10f * d, volY, lineX, volY + 10f * d, "Volume +/- (Ada cadangan di MI)", p.textSecondary)
    }

    private fun drawCallout(canvas: Canvas, sx: Float, sy: Float, tx: Float, ty: Float, text: String, lineColor: Int) {
        strokePaint.color = lineColor
        strokePaint.strokeWidth = 1.5f * d
        canvas.drawLine(sx, sy, tx - 6f * d, ty, strokePaint)
        canvas.drawText(text, tx, ty + 4f * d, labelPaint)
    }
}
