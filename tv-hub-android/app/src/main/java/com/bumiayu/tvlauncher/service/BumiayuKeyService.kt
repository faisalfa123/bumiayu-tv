package com.bumiayu.tvlauncher.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.bumiayu.tvlauncher.MainActivity
import com.bumiayu.tvlauncher.overlay.MiSideDrawerController
import com.bumiayu.tvlauncher.overlay.ScreenFilterOverlay
import com.bumiayu.tvlauncher.voice.YouTubeVoiceBridgeActivity

class BumiayuKeyService : AccessibilityService() {

    private lateinit var screenFilter: ScreenFilterOverlay
    private lateinit var miDrawer: MiSideDrawerController
    private var currentForegroundPkg: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        screenFilter = ScreenFilterOverlay(this)
        miDrawer = MiSideDrawerController(this, screenFilter) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            currentForegroundPkg = pkg
        }
    }

    override fun onInterrupt() {
        if (::miDrawer.isInitialized) miDrawer.hide()
        if (::screenFilter.isInitialized) screenFilter.cleanup()
    }

    override fun onDestroy() {
        if (::miDrawer.isInitialized) miDrawer.hide()
        if (::screenFilter.isInitialized) screenFilter.cleanup()
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false

        if (::screenFilter.isInitialized && screenFilter.isBlackoutActive) {
            screenFilter.setBlackoutAudioOnly(false)
            return true
        }

        val code = event.keyCode
        val scan = event.scanCode

        // 1. Xiaomi MI Button (intercept globally without stopping active app/video)
        val isMiKey = code == KeyEvent.KEYCODE_MENU ||
            code == KeyEvent.KEYCODE_F1 ||
            code == KeyEvent.KEYCODE_SETTINGS ||
            scan == 139 || scan == 249
        if (isMiKey) {
            if (::miDrawer.isInitialized) miDrawer.toggle()
            return true
        }

        // 2. Circle Home Button (O): Always reset cleanly to Dashboard top
        if (code == KeyEvent.KEYCODE_HOME) {
            if (::miDrawer.isInitialized) miDrawer.hide()
            startActivity(Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_RESET_HOME
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
            return true
        }

        // 3. Mic Button: 100% route to YouTube (TizenTube) when outside TizenTube
        if ((code == KeyEvent.KEYCODE_SEARCH || code == KeyEvent.KEYCODE_VOICE_ASSIST) &&
            currentForegroundPkg != MainActivity.TIZENTUBE_PKG
        ) {
            if (::miDrawer.isInitialized) miDrawer.hide()
            startActivity(Intent(this, YouTubeVoiceBridgeActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            return true
        }

        return false
    }
}
