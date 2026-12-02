package com.bumiayu.tvlauncher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.bumiayu.tvlauncher.theme.ThemeManager

class SlidingFocusFrameView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val strokePx = 3f * density
    private val cornerPx = 12f * density

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        color = ThemeManager.current().focusRing
    }

    private val currentRect = RectF()
    private val startRect = RectF()
    private val targetRect = RectF()
    private var animator: ValueAnimator? = null
    private var hasInitialized = false

    init {
        isFocusable = false
        isClickable = false
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun clearFocusFrame() {
        animator?.cancel()
        hasInitialized = false
        visibility = GONE
    }

    fun updateThemeColor() {
        borderPaint.color = ThemeManager.current().focusRing
        invalidate()
    }

    fun snapOrSlideTo(targetView: View, container: View, scaleFactor: Float = 1.07f) {
        val rect = Rect()
        targetView.getDrawingRect(rect)
        if (targetView === container) return
        try {
            (container as? android.view.ViewGroup)?.offsetDescendantRectToMyCoords(targetView, rect)
        } catch (_: IllegalArgumentException) {
            return
        }

        val w = rect.width() * scaleFactor
        val h = rect.height() * scaleFactor
        val cx = rect.exactCenterX()
        val cy = rect.exactCenterY()
        val next = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)

        if (!hasInitialized) {
            currentRect.set(next)
            targetRect.set(next)
            hasInitialized = true
            visibility = VISIBLE
            invalidate()
            return
        }

        animator?.cancel()
        startRect.set(currentRect)
        targetRect.set(next)
        visibility = VISIBLE

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 160L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                currentRect.left = startRect.left + (targetRect.left - startRect.left) * t
                currentRect.top = startRect.top + (targetRect.top - startRect.top) * t
                currentRect.right = startRect.right + (targetRect.right - startRect.right) * t
                currentRect.bottom = startRect.bottom + (targetRect.bottom - startRect.bottom) * t
                invalidate()
            }
            start()
        }
    }

    fun bounceEdge(dx: Float, dy: Float) {
        animate().cancel()
        animate()
            .translationX(dx * 6f * density)
            .translationY(dy * 6f * density)
            .setDuration(75L)
            .withEndAction {
                animate().translationX(0f).translationY(0f).setDuration(90L).start()
            }
            .start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!hasInitialized || currentRect.width() <= 0f) return
        canvas.drawRoundRect(currentRect, cornerPx, cornerPx, borderPaint)
    }
}
