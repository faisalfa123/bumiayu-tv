package com.bumiayu.tvlauncher.overlay

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.bumiayu.tvlauncher.MainActivity
import com.bumiayu.tvlauncher.ota.GitHubOtaUpdater
import com.bumiayu.tvlauncher.security.RamGuardian
import com.bumiayu.tvlauncher.theme.ThemeManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MiSideDrawerController(
    private val context: Context,
    private val screenFilter: ScreenFilterOverlay,
    private val onSleepNow: () -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("bumiayu_v3_prefs", Context.MODE_PRIVATE)

    private var drawerHost: FrameLayout? = null
    private var panelContainer: LinearLayout? = null
    private var statusPillsText: TextView? = null
    private var volumeRowText: TextView? = null
    private var dimRowText: TextView? = null
    private var sleepRowText: TextView? = null

    private var sleepMinutesRemaining = 0
    private val sleepOptions = listOf(0, 15, 30, 60, 90, 120)

    private val autoCloseRunnable = Runnable { hide() }
    private val sleepTickRunnable = object : Runnable {
        override fun run() {
            if (sleepMinutesRemaining <= 0) return
            sleepMinutesRemaining--
            if (sleepMinutesRemaining == 1) {
                Toast.makeText(context, "TV akan tidur dalam 60 detik (Tekan tombol apa saja untuk batal)", Toast.LENGTH_LONG).show()
            }
            if (sleepMinutesRemaining <= 0) {
                onSleepNow()
            } else {
                refreshDynamicRows()
                handler.postDelayed(this, 60_000L)
            }
        }
    }

    val isVisible: Boolean
        get() = drawerHost != null

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private fun overlayType(): Int {
        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        if (!canOverlay && context is android.app.Activity) {
            return WindowManager.LayoutParams.TYPE_APPLICATION
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        }
    }

    fun toggle() {
        if (isVisible) hide() else show()
    }

    fun show() {
        if (isVisible) return
        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        if (!canOverlay && context !is android.app.Activity) {
            Toast.makeText(context, "Izinkan Overlay untuk membuka Laci Pengaturan MI", Toast.LENGTH_SHORT).show()
            return
        }

        val p = ThemeManager.current()
        val widthPx = (context.resources.displayMetrics.widthPixels * 0.32f).toInt().coerceAtLeast(dp(340))

        val host = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                resetAutoClose()
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (event.keyCode == KeyEvent.KEYCODE_BACK ||
                        event.keyCode == KeyEvent.KEYCODE_MENU ||
                        event.keyCode == KeyEvent.KEYCODE_F1
                    ) {
                        hide()
                        return true
                    }
                    if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && panelContainer?.focusedChild == volumeRowText) {
                        adjustVolume(-1)
                        return true
                    }
                    if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && panelContainer?.focusedChild == volumeRowText) {
                        adjustVolume(+1)
                        return true
                    }
                    if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && panelContainer?.focusedChild != volumeRowText) {
                        hide()
                        return true
                    }
                }
                return super.dispatchKeyEvent(event)
            }
        }

        val drawer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.drawerBg)
            setPadding(dp(18), dp(20), dp(18), dp(18))
            translationX = widthPx.toFloat()
        }
        panelContainer = drawer

        // Header
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(context).apply {
            text = "Pengaturan Cepat (MI)"
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val timeTv = TextView(context).apply {
            text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            setTextColor(p.accentGold)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.END
        }
        headerRow.addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(timeTv)
        drawer.addView(headerRow)

        // Status Pills: RAM, Storage, Remote Battery
        statusPillsText = TextView(context).apply {
            setTextColor(p.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(6), 0, dp(12))
        }
        drawer.addView(statusPillsText)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        volumeRowText = makeDrawerRow("") { adjustVolume(0) }
        dimRowText = makeDrawerRow("") {
            val nextDim = if (screenFilter.dimPercent >= 60) 0 else screenFilter.dimPercent + 20
            screenFilter.setDimLevel(nextDim)
            refreshDynamicRows()
        }
        val blackoutRow = makeDrawerRow("Gelapkan Layar (Audio Jalan)") {
            hide()
            screenFilter.setBlackoutAudioOnly(true)
        }
        sleepRowText = makeDrawerRow("") {
            val curIdx = sleepOptions.indexOfFirst { it >= sleepMinutesRemaining }.coerceAtLeast(0)
            sleepMinutesRemaining = sleepOptions[(curIdx + 1) % sleepOptions.size]
            handler.removeCallbacks(sleepTickRunnable)
            if (sleepMinutesRemaining > 0) {
                handler.postDelayed(sleepTickRunnable, 60_000L)
            }
            refreshDynamicRows()
        }
        val wifiRow = makeDrawerRow("Wi-Fi & Jaringan") { openSetting(Settings.ACTION_WIFI_SETTINGS) }
        val btRow = makeDrawerRow("Bluetooth, Speaker & HDMI-CEC") { openSetting(Settings.ACTION_BLUETOOTH_SETTINGS) }
        val inputRow = makeDrawerRow("Pindah Input (HDMI / AV / Antena)") { openTvInputs() }
        val miraRow = makeDrawerRow("Miracast / Proyeksi Layar HP") { openMiracast() }
        val ramRow = makeDrawerRow("Bersihkan RAM & Cache Sampah") {
            val freed = RamGuardian.killBackgroundProcesses(context)
            refreshDynamicRows()
            Toast.makeText(context, "RAM & Cache dibersihkan (+${freed}MB)", Toast.LENGTH_SHORT).show()
        }
        val probeRow = makeDrawerRow("Cek Ulang Sinyal Live TV") {
            hide()
            context.startActivity(Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_REFRESH_CHANNELS
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        }
        val clickRow = makeDrawerRow("Suara Klik Remote: ${if (ThemeManager.isClickSoundEnabled) "Aktif" else "Mati"}") {
            ThemeManager.isClickSoundEnabled = !ThemeManager.isClickSoundEnabled
            prefs.edit().putBoolean("click_sound", ThemeManager.isClickSoundEnabled).apply()
            hide()
            show()
        }
        val themeRow = makeDrawerRow("Tema: ${if (ThemeManager.isDarkMode) "Gelap Sinematik" else "Terang Siang"}") {
            ThemeManager.isDarkMode = !ThemeManager.isDarkMode
            prefs.edit().putBoolean("dark_mode", ThemeManager.isDarkMode).apply()
            context.startActivity(Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_REFRESH_THEME
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
            hide()
        }
        val otaRow = makeDrawerRow("Cek Update Aplikasi (GitHub)") {
            GitHubOtaUpdater.checkAndInstallLatest(context) { msg ->
                handler.post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
            }
        }
        val sysRow = makeDrawerRow("Pengaturan Android Penuh") { openSetting(Settings.ACTION_SETTINGS) }

        listOf(
            volumeRowText!!, dimRowText!!, blackoutRow, sleepRowText!!,
            wifiRow, btRow, inputRow, miraRow, ramRow, probeRow,
            clickRow, themeRow, otaRow, sysRow
        ).forEach { list.addView(it) }

        scroll.addView(list)
        drawer.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        host.addView(drawer, FrameLayout.LayoutParams(widthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        try {
            wm.addView(host, lp)
            drawerHost = host
            refreshDynamicRows()
            drawer.animate().translationX(0f).setDuration(180L).start()
            volumeRowText?.requestFocus()
            resetAutoClose()
        } catch (_: Exception) {
        }
    }

    fun hide() {
        handler.removeCallbacks(autoCloseRunnable)
        drawerHost?.let { host ->
            try { wm.removeView(host) } catch (_: Exception) {}
        }
        drawerHost = null
        panelContainer = null
    }

    private fun resetAutoClose() {
        handler.removeCallbacks(autoCloseRunnable)
        handler.postDelayed(autoCloseRunnable, 15_000L)
    }

    private fun adjustVolume(dir: Int) {
        if (dir > 0) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
        } else if (dir < 0) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
        } else {
            val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (cur == 0) {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            } else {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
            }
        }
        refreshDynamicRows()
    }

    private fun refreshDynamicRows() {
        val ramMb = RamGuardian.getAvailableRamMb(context)
        val storage = RamGuardian.getAvailableStorageGb()
        val remoteBat = readRemoteBatteryPercent()
        val batText = if (remoteBat != null) " | Remot: $remoteBat%" else ""
        statusPillsText?.text = "RAM: ${ramMb}MB | Ruang: $storage$batText"

        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val pct = (curVol * 100) / maxVol
        volumeRowText?.text = "Volume TV (Kiri/Kanan): [ -  $pct%  + ]"
        dimRowText?.text = "Redup Malam: ${screenFilter.dimPercent}%"
        sleepRowText?.text = if (sleepMinutesRemaining > 0) "Sleep Timer: $sleepMinutesRemaining Menit" else "Sleep Timer: Mati (15-120m)"
    }

    private fun readRemoteBatteryPercent(): Int? {
        return try {
            val adapter = BluetoothAdapter.getDefaultAdapter() ?: return null
            for (dev in adapter.bondedDevices) {
                val method = BluetoothDevice::class.java.getMethod("getBatteryLevel")
                val lvl = method.invoke(dev) as? Int ?: -1
                if (lvl in 1..100) return lvl
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun makeDrawerRow(label: String, onClick: () -> Unit): TextView {
        val p = ThemeManager.current()
        return TextView(context).apply {
            text = label
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                setColor(p.surfaceCard)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), p.borderSubtle)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(7) }
            setOnFocusChangeListener { v, hasFocus ->
                (v.background as? GradientDrawable)?.setStroke(
                    dp(if (hasFocus) 2 else 1),
                    if (hasFocus) p.focusRing else p.borderSubtle
                )
            }
            setOnClickListener { onClick() }
        }
    }

    private fun openSetting(action: String) {
        hide()
        try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        }
    }

    private fun openTvInputs() {
        hide()
        try {
            context.startActivity(Intent("android.media.tv.action.VIEW_INPUTS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(context, "Buka Input dari App Gallery", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openMiracast() {
        hide()
        val pm = context.packageManager
        val miraPkgs = listOf("com.xiaomi.mitv.wfd", "com.android.settings")
        for (pkg in miraPkgs) {
            val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
        }
        openSetting(Settings.ACTION_CAST_SETTINGS)
    }

    companion object {
        fun isMiTriggerKey(event: KeyEvent): Boolean {
            val code = event.keyCode
            val scan = event.scanCode
            return code == KeyEvent.KEYCODE_MENU ||
                code == KeyEvent.KEYCODE_F1 ||
                code == KeyEvent.KEYCODE_SETTINGS ||
                code == KeyEvent.KEYCODE_BOOKMARK ||
                code == KeyEvent.KEYCODE_GUIDE ||
                scan == 139 || scan == 249 || scan == 127
        }

        fun isMicTriggerKey(event: KeyEvent): Boolean {
            val code = event.keyCode
            return code == KeyEvent.KEYCODE_SEARCH ||
                code == KeyEvent.KEYCODE_VOICE_ASSIST ||
                code == KeyEvent.KEYCODE_ASSIST
        }
    }
}
