package com.bumiayu.tvlauncher.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.bumiayu.tvlauncher.core.NativeCore
import com.bumiayu.tvlauncher.livetv.ChannelLaunchPolicy
import com.bumiayu.tvlauncher.model.Channel
import com.bumiayu.tvlauncher.model.SignalStatus
import com.bumiayu.tvlauncher.model.StreamSource
import com.bumiayu.tvlauncher.overlay.MiSideDrawerController
import com.bumiayu.tvlauncher.overlay.ScreenFilterOverlay
import com.bumiayu.tvlauncher.theme.ThemeManager
import com.bumiayu.tvlauncher.voice.YouTubeVoiceBridgeActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlayerActivity : Activity() {

    companion object {
        const val EXTRA_CHANNELS_JSON = "extra_channels_json"
        const val EXTRA_START_INDEX = "extra_start_index"
        const val EXTRA_LOCAL_VIDEO_URI = "extra_local_video_uri"
        const val EXTRA_LOCAL_VIDEO_TITLE = "extra_local_video_title"
        private const val PREFS_PLAYER = "bumiayu_player_prefs"
    }

    private lateinit var rootFrame: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var loadingSpinner: ProgressBar
    private lateinit var errorBanner: TextView

    // Cable TV OSD Banner (auto-hide 3.5s)
    private lateinit var osdBanner: LinearLayout
    private lateinit var osdTitle: TextView
    private lateinit var osdMeta: TextView
    private lateinit var osdDot: View

    // Quick Channel Drawer on Left (press OK)
    private lateinit var quickDrawer: LinearLayout
    private lateinit var quickCatText: TextView
    private lateinit var quickListContainer: LinearLayout

    // Options Dialog (Long-OK: Quality, Ratio, Volume, Normalize)
    private lateinit var optionsOverlay: LinearLayout

    private lateinit var mediaEngine: BroadcastMediaEngine
    private lateinit var audioManager: AudioManager
    private val handler = Handler(Looper.getMainLooper())

    private var channels: List<Channel> = emptyList()
    private var currentIndex: Int = 0
    private var currentServerIdx: Int = 0
    private var currentResolutionLabel: String = "Auto"
    private var isLocalVideoMode: Boolean = false

    private val quickCategories = listOf("all", "nasional", "daerah", "internasional", "m3u")
    private var quickCatIdx = 0

    private var okDownAtMs = 0L
    private var longOkHandled = false

    private val hideOsdRunnable = Runnable {
        osdBanner.animate().alpha(0f).setDuration(180L).withEndAction {
            osdBanner.visibility = View.GONE
        }.start()
    }

    private val bufferingWatchdogRunnable = Runnable {
        if (!isLocalVideoMode) {
            tryFailoverToNextServer()
        }
    }

    private val redZapTimeoutRunnable = Runnable {
        errorBanner.text = "Siaran Sedang Gangguan"
        errorBanner.visibility = View.VISIBLE
        loadingSpinner.visibility = View.GONE
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        mediaEngine = BroadcastMediaEngine(this)

        buildPlayerUi()
        setContentView(rootFrame)

        val localUri = intent.getStringExtra(EXTRA_LOCAL_VIDEO_URI)
        if (!localUri.isNullOrBlank()) {
            isLocalVideoMode = true
            val title = intent.getStringExtra(EXTRA_LOCAL_VIDEO_TITLE) ?: "Video USB"
            startLocalVideo(localUri, title)
            return
        }

        val json = intent.getStringExtra(EXTRA_CHANNELS_JSON) ?: "[]"
        channels = Channel.parseList(json)
        currentIndex = intent.getIntExtra(EXTRA_START_INDEX, 0).coerceIn(0, (channels.size - 1).coerceAtLeast(0))

        if (channels.isEmpty()) {
            Toast.makeText(this, "Tidak ada saluran tersedia", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        playCurrentChannel(isZap = false)
    }

    private fun buildPlayerUi() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        playerView = PlayerView(this).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        rootFrame.addView(playerView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        loadingSpinner = ProgressBar(this).apply {
            visibility = View.GONE
        }
        rootFrame.addView(loadingSpinner, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))

        errorBanner = TextView(this).apply {
            visibility = View.GONE
            setTextColor(0xFFF8FAFC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(24), dp(14), dp(24), dp(14))
            background = GradientDrawable().apply {
                setColor(0xD914161B.toInt())
                cornerRadius = dp(10).toFloat()
            }
        }
        rootFrame.addView(errorBanner, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))

        // Bottom Cable TV OSD Banner
        osdBanner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(24), dp(16), dp(24), dp(16))
            background = GradientDrawable().apply {
                setColor(0xE60B0C0E.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0x33F8FAFC)
            }
        }
        val topOsd = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        osdDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ThemeManager.current().statusGreen)
            }
        }
        osdTitle = TextView(this).apply {
            setTextColor(0xFFF8FAFC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), 0, dp(16), 0)
        }
        osdMeta = TextView(this).apply {
            setTextColor(0xFFCBD5E1.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(0, dp(6), 0, 0)
        }
        val osdHint = TextView(this).apply {
            text = "Atas/Bawah: Ganti Channel  |  Kiri/Kanan: Ganti Server  |  OK: Daftar Channel  |  Tahan OK: Kualitas & Rasio"
            setTextColor(0xFF94A3B8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(8), 0, 0)
        }
        topOsd.addView(osdDot, FrameLayout.LayoutParams(dp(12), dp(12)))
        topOsd.addView(osdTitle)
        osdBanner.addView(topOsd)
        osdBanner.addView(osdMeta)
        osdBanner.addView(osdHint)

        rootFrame.addView(osdBanner, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            setMargins(dp(32), 0, dp(32), dp(28))
        })

        // Left Quick Channel Drawer (OK)
        quickDrawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xEB0D1117.toInt())
            setPadding(dp(16), dp(20), dp(16), dp(20))
        }
        quickCatText = TextView(this).apply {
            setTextColor(ThemeManager.current().accentGold)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), 0, dp(8), dp(10))
        }
        val drawerScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        quickListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        drawerScroll.addView(quickListContainer)
        quickDrawer.addView(quickCatText)
        quickDrawer.addView(drawerScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        rootFrame.addView(quickDrawer, FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.32f).toInt(),
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.START
        ))

        // Long-OK Options Dialog
        optionsOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xEB14161B.toInt())
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }
        rootFrame.addView(optionsOverlay, FrameLayout.LayoutParams(
            dp(420),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))
    }

    private fun initExo() {
        val exo = mediaEngine.initPlayer(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> {
                        loadingSpinner.visibility = View.VISIBLE
                        handler.removeCallbacks(bufferingWatchdogRunnable)
                        handler.postDelayed(bufferingWatchdogRunnable, 4200L)
                    }
                    Player.STATE_READY -> {
                        loadingSpinner.visibility = View.GONE
                        errorBanner.visibility = View.GONE
                        handler.removeCallbacks(bufferingWatchdogRunnable)
                        handler.removeCallbacks(redZapTimeoutRunnable)
                        mediaEngine.updateAudioNormalizer(exoSessionId())
                    }
                    else -> {}
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) {
                    currentResolutionLabel = "${videoSize.height}p"
                    refreshOsdMeta()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                tryFailoverToNextServer()
            }
        })
        playerView.player = exo
    }

    private fun exoSessionId(): Int = mediaEngine.player?.audioSessionId ?: 0

    private fun startLocalVideo(uri: String, title: String) {
        initExo()
        osdTitle.text = title
        osdMeta.text = "Pemutar Video USB"
        showOsd()
        mediaEngine.playSource(StreamSource(url = uri, format = "mp4"))
    }

    private fun playCurrentChannel(isZap: Boolean) {
        if (channels.isEmpty()) return
        val ch = channels[currentIndex]
        currentServerIdx = ch.activeServerIdx.coerceIn(0, (ch.sources.size - 1).coerceAtLeast(0))
        applyChannelAspectRatio(ch.id)

        handler.removeCallbacks(redZapTimeoutRunnable)
        handler.removeCallbacks(bufferingWatchdogRunnable)
        errorBanner.visibility = View.GONE
        loadingSpinner.visibility = View.VISIBLE

        if (isZap && ch.status == SignalStatus.RED) {
            handler.postDelayed(redZapTimeoutRunnable, ChannelLaunchPolicy.RED_ZAP_RETRY_TIMEOUT_MS)
        }

        if (mediaEngine.player == null) {
            initExo()
        }
        val src = ch.sources.getOrNull(currentServerIdx)
        if (src != null) {
            mediaEngine.playSource(src)
        } else {
            errorBanner.text = "Siaran Sedang Gangguan"
            errorBanner.visibility = View.VISIBLE
            loadingSpinner.visibility = View.GONE
        }
        showOsdForChannel(ch)
    }

    private fun tryFailoverToNextServer() {
        if (channels.isEmpty()) return
        val ch = channels[currentIndex]
        if (currentServerIdx + 1 < ch.sources.size) {
            currentServerIdx++
            Toast.makeText(this, "Berpindah ke Server ${currentServerIdx + 1}/${ch.sources.size}", Toast.LENGTH_SHORT).show()
            mediaEngine.playSource(ch.sources[currentServerIdx])
            refreshOsdMeta()
        } else {
            loadingSpinner.visibility = View.GONE
            errorBanner.text = "Siaran Sedang Gangguan"
            errorBanner.visibility = View.VISIBLE
        }
    }

    private fun showOsdForChannel(ch: Channel) {
        val dotColor = when (ch.status) {
            SignalStatus.GREEN -> ThemeManager.current().statusGreen
            SignalStatus.YELLOW -> ThemeManager.current().statusYellow
            SignalStatus.RED -> ThemeManager.current().statusRed
            SignalStatus.GREY -> ThemeManager.current().statusGrey
        }
        (osdDot.background as? GradientDrawable)?.setColor(dotColor)
        osdTitle.text = String.format("%02d  %s", ch.number, ch.name)
        refreshOsdMeta()
        showOsd()
    }

    private fun refreshOsdMeta() {
        if (channels.isEmpty()) return
        val ch = channels[currentIndex]
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        osdMeta.text = "${ch.groupTitle}  |  $currentResolutionLabel  |  Server ${currentServerIdx + 1}/${ch.sources.size.coerceAtLeast(1)}  |  $time"
    }

    private fun showOsd() {
        osdBanner.animate().cancel()
        osdBanner.alpha = 1f
        osdBanner.visibility = View.VISIBLE
        handler.removeCallbacks(hideOsdRunnable)
        handler.postDelayed(hideOsdRunnable, 3500L)
    }

    private fun toggleQuickDrawer(show: Boolean) {
        if (!show) {
            quickDrawer.visibility = View.GONE
            return
        }
        optionsOverlay.visibility = View.GONE
        refreshQuickDrawerList()
        quickDrawer.visibility = View.VISIBLE
    }

    private fun refreshQuickDrawerList() {
        val cat = quickCategories[quickCatIdx]
        val label = when (cat) {
            "nasional" -> "TV Nasional"
            "daerah" -> "Lokal & Daerah"
            "internasional" -> "Internasional"
            "m3u" -> "M3U Playlist"
            else -> "Semua Saluran"
        }
        quickCatText.text = "<  $label  >"
        val list = if (NativeCore.isLoaded) {
            Channel.parseList(NativeCore.getChannelsJson(cat, ""))
        } else {
            channels
        }

        quickListContainer.removeAllViews()
        var firstFocus: View? = null
        list.take(60).forEachIndexed { idx, ch ->
            val row = TextView(this).apply {
                text = String.format("%02d  %s", ch.number, ch.name)
                setTextColor(0xFFF8FAFC.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                isFocusable = true
                isFocusableInTouchMode = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener {
                    channels = list
                    currentIndex = idx
                    toggleQuickDrawer(false)
                    playCurrentChannel(isZap = false)
                }
            }
            if (idx == 0) firstFocus = row
            quickListContainer.addView(row)
        }
        firstFocus?.requestFocus()
    }

    private fun showPlayerOptionsDialog() {
        quickDrawer.visibility = View.GONE
        optionsOverlay.removeAllViews()

        val title = TextView(this).apply {
            text = "Opsi Pemutar TV"
            setTextColor(0xFFF8FAFC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(12))
        }
        optionsOverlay.addView(title)

        val qualityBtn = makeOptionButton("Kualitas: ${mediaEngine.currentQuality.label}") {
            val presets = QualityPreset.values()
            val next = presets[(mediaEngine.currentQuality.ordinal + 1) % presets.size]
            mediaEngine.applyQualityPreset(next)
            showPlayerOptionsDialog()
        }
        val ratioBtn = makeOptionButton("Rasio Layar: ${currentRatioLabel()}") {
            cycleChannelAspectRatio()
            showPlayerOptionsDialog()
        }
        val normBtn = makeOptionButton("Perata Volume: ${if (mediaEngine.isAudioNormalizeEnabled) "Aktif" else "Mati"}") {
            mediaEngine.isAudioNormalizeEnabled = !mediaEngine.isAudioNormalizeEnabled
            mediaEngine.updateAudioNormalizer(exoSessionId())
            showPlayerOptionsDialog()
        }
        val volUpBtn = makeOptionButton("Volume + (Naikkan Suara)") {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
        }
        val volDownBtn = makeOptionButton("Volume - (Kecilkan Suara)") {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
        }

        optionsOverlay.addView(qualityBtn)
        optionsOverlay.addView(ratioBtn)
        optionsOverlay.addView(normBtn)
        optionsOverlay.addView(volUpBtn)
        optionsOverlay.addView(volDownBtn)

        optionsOverlay.visibility = View.VISIBLE
        qualityBtn.requestFocus()
    }

    private fun makeOptionButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(0xFFF8FAFC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(0xFF1C1F26.toInt())
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { onClick() }
        }
    }

    private fun currentRatioLabel(): String = when (playerView.resizeMode) {
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Isi Penuh 16:9"
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
        else -> "Proporsional Asli"
    }

    private fun applyChannelAspectRatio(channelId: String) {
        val prefs = getSharedPreferences(PREFS_PLAYER, Context.MODE_PRIVATE)
        playerView.resizeMode = prefs.getInt("ratio_$channelId", AspectRatioFrameLayout.RESIZE_MODE_FIT)
    }

    private fun cycleChannelAspectRatio() {
        val next = when (playerView.resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        playerView.resizeMode = next
        if (channels.isNotEmpty()) {
            getSharedPreferences(PREFS_PLAYER, Context.MODE_PRIVATE)
                .edit()
                .putInt("ratio_${channels[currentIndex].id}", next)
                .apply()
        }
    }

    private val localScreenFilter by lazy { ScreenFilterOverlay(this) }
    private val localMiDrawer by lazy {
        MiSideDrawerController(this, localScreenFilter) { finish() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (MiSideDrawerController.isMiTriggerKey(event)) {
                localMiDrawer.toggle()
                return true
            }
            if (MiSideDrawerController.isMicTriggerKey(event)) {
                startActivity(Intent(this, YouTubeVoiceBridgeActivity::class.java))
                return true
            }
            if (optionsOverlay.visibility == View.VISIBLE) {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    optionsOverlay.visibility = View.GONE
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
            if (quickDrawer.visibility == View.VISIBLE) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_BACK -> {
                        toggleQuickDrawer(false)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        quickCatIdx = (quickCatIdx + 1) % quickCategories.size
                        refreshQuickDrawerList()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        quickCatIdx = (quickCatIdx - 1 + quickCategories.size) % quickCategories.size
                        refreshQuickDrawerList()
                        return true
                    }
                }
                return super.dispatchKeyEvent(event)
            }

            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (!isLocalVideoMode && channels.isNotEmpty()) {
                        currentIndex = (currentIndex + 1) % channels.size
                        playCurrentChannel(isZap = true)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!isLocalVideoMode && channels.isNotEmpty()) {
                        currentIndex = (currentIndex - 1 + channels.size) % channels.size
                        playCurrentChannel(isZap = true)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!isLocalVideoMode) {
                        tryFailoverToNextServer()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!isLocalVideoMode && channels.isNotEmpty() && currentServerIdx > 0) {
                        currentServerIdx--
                        mediaEngine.playSource(channels[currentIndex].sources[currentServerIdx])
                        showOsdForChannel(channels[currentIndex])
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (event.repeatCount == 0) {
                        okDownAtMs = event.eventTime
                        longOkHandled = false
                    } else if (!longOkHandled && (event.eventTime - okDownAtMs) >= 700L) {
                        longOkHandled = true
                        showPlayerOptionsDialog()
                        return true
                    }
                    return true
                }
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            if ((event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER)
                && quickDrawer.visibility != View.VISIBLE
                && optionsOverlay.visibility != View.VISIBLE
            ) {
                if (!longOkHandled && !isLocalVideoMode) {
                    toggleQuickDrawer(true)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onBackPressed() {
        if (optionsOverlay.visibility == View.VISIBLE) {
            optionsOverlay.visibility = View.GONE
            return
        }
        if (quickDrawer.visibility == View.VISIBLE) {
            toggleQuickDrawer(false)
            return
        }
        mediaEngine.release()
        finish()
    }

    override fun onDestroy() {
        localMiDrawer.hide()
        localScreenFilter.cleanup()
        handler.removeCallbacksAndMessages(null)
        mediaEngine.release()
        super.onDestroy()
    }
}
