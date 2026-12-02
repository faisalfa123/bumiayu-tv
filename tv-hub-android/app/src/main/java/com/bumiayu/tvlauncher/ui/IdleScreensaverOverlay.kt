package com.bumiayu.tvlauncher.ui

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

class IdleScreensaverOverlay(context: Context) : FrameLayout(context) {
    private val handler = Handler(Looper.getMainLooper())
    private val clockText: TextView
    private val hintText: TextView
    private val container: LinearLayout

    var isIdleActive: Boolean = false
        private set

    private val idleTimeoutMs = 15 * 60 * 1000L

    private val enterIdleRunnable = Runnable { activateIdle() }
    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isIdleActive) return
            updateClockAndDrift()
            handler.postDelayed(this, 10_000L)
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        visibility = View.GONE
        isClickable = false
        isFocusable = false

        container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }

        clockText = TextView(context).apply {
            setTextColor(0x99F8FAFC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 52f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        hintText = TextView(context).apply {
            setTextColor(0x66CBD5E1.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            text = "Bumiayu TV - Tekan tombol remote untuk bangun"
            gravity = Gravity.CENTER
        }

        container.addView(clockText)
        container.addView(hintText)

        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        addView(container, lp)
    }

    fun resetIdleTimer() {
        handler.removeCallbacks(enterIdleRunnable)
        if (isIdleActive) {
            deactivateIdle()
        }
        handler.postDelayed(enterIdleRunnable, idleTimeoutMs)
    }

    fun pauseTimer() {
        handler.removeCallbacks(enterIdleRunnable)
        handler.removeCallbacks(tickRunnable)
    }

    private fun activateIdle() {
        isIdleActive = true
        alpha = 0f
        visibility = View.VISIBLE
        updateClockAndDrift()
        animate().alpha(1f).setDuration(300L).start()
        handler.postDelayed(tickRunnable, 10_000L)
    }

    fun deactivateIdle() {
        isIdleActive = false
        handler.removeCallbacks(tickRunnable)
        visibility = View.GONE
        container.translationX = 0f
        container.translationY = 0f
    }

    private fun updateClockAndDrift() {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        clockText.text = fmt.format(Date())
        val maxShiftX = (width * 0.2f).coerceAtLeast(80f)
        val maxShiftY = (height * 0.18f).coerceAtLeast(60f)
        val nx = (Random.nextFloat() * 2f - 1f) * maxShiftX
        val ny = (Random.nextFloat() * 2f - 1f) * maxShiftY
        container.animate().translationX(nx).translationY(ny).setDuration(800L).start()
    }
}
