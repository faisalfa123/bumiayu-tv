package com.bumiayu.tvlauncher.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

class ScreenFilterOverlay(private val context: Context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var dimView: View? = null
    private var blackoutView: FrameLayout? = null

    var dimPercent: Int = 0
        private set

    var isBlackoutActive: Boolean = false
        private set

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY
        }
    }

    fun canDrawOverlays(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else true
    }

    fun setDimLevel(percent: Int) {
        dimPercent = percent.coerceIn(0, 70)
        if (!canDrawOverlays()) return
        if (dimPercent == 0) {
            dimView?.let {
                try { wm.removeView(it) } catch (_: Exception) {}
                dimView = null
            }
            return
        }
        val alpha = (dimPercent / 100f * 255f).toInt().coerceIn(0, 180)
        val color = Color.argb(alpha, 0, 0, 0)
        if (dimView == null) {
            val view = View(context).apply { setBackgroundColor(color) }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            )
            try {
                wm.addView(view, lp)
                dimView = view
            } catch (_: Exception) {}
        } else {
            dimView?.setBackgroundColor(color)
        }
    }

    fun setBlackoutAudioOnly(enable: Boolean) {
        if (!canDrawOverlays()) return
        if (!enable) {
            isBlackoutActive = false
            blackoutView?.let {
                try { wm.removeView(it) } catch (_: Exception) {}
                blackoutView = null
            }
            return
        }
        if (blackoutView != null) return
        val frame = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    setBlackoutAudioOnly(false)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
            val hint = TextView(context).apply {
                text = "Layar Digelapkan (Audio Tetap Jalan)\nTekan tombol remote apa saja untuk menyalakan kembali"
                setTextColor(0x55F8FAFC.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
            }
            addView(hint, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ))
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.OPAQUE
        )
        try {
            wm.addView(frame, lp)
            frame.requestFocus()
            blackoutView = frame
            isBlackoutActive = true
        } catch (_: Exception) {}
    }

    fun cleanup() {
        setBlackoutAudioOnly(false)
        setDimLevel(0)
    }
}
