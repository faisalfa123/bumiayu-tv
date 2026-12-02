package com.bumiayu.tvlauncher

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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.bumiayu.tvlauncher.apps.AppAutoInstaller
import com.bumiayu.tvlauncher.apps.AppGalleryController
import com.bumiayu.tvlauncher.apps.AppGalleryPolicy
import com.bumiayu.tvlauncher.core.NativeCore
import com.bumiayu.tvlauncher.guide.GuideAndOnboardingController
import com.bumiayu.tvlauncher.livetv.ChannelLaunchPolicy
import com.bumiayu.tvlauncher.livetv.LaunchAction
import com.bumiayu.tvlauncher.livetv.LiveTvViewController
import com.bumiayu.tvlauncher.model.Channel
import com.bumiayu.tvlauncher.model.SignalStatus
import com.bumiayu.tvlauncher.overlay.MiSideDrawerController
import com.bumiayu.tvlauncher.overlay.ScreenFilterOverlay
import com.bumiayu.tvlauncher.player.PlayerActivity
import com.bumiayu.tvlauncher.security.RamGuardian
import com.bumiayu.tvlauncher.theme.ThemeManager
import com.bumiayu.tvlauncher.vault.StealthVaultDialog
import com.bumiayu.tvlauncher.voice.YouTubeVoiceBridgeActivity
import com.bumiayu.tvlauncher.ui.BrandIconType
import com.bumiayu.tvlauncher.ui.BrandLogoView
import com.bumiayu.tvlauncher.ui.HeaderStatusController
import com.bumiayu.tvlauncher.ui.IdleScreensaverOverlay
import com.bumiayu.tvlauncher.ui.SlidingFocusFrameView
import java.util.concurrent.Executors

class MainActivity : Activity() {

    companion object {
        const val TIZENTUBE_PKG = "io.gh.reisxd.tizentube.cobalt"
        const val APTOIDE_TV_PKG = "cm.aptoide.pt.tv"
        const val ACTION_RESET_HOME = "com.bumiayu.tvlauncher.ACTION_RESET_HOME"
        const val ACTION_REFRESH_THEME = "com.bumiayu.tvlauncher.ACTION_REFRESH_THEME"
        const val ACTION_REFRESH_CHANNELS = "com.bumiayu.tvlauncher.ACTION_REFRESH_CHANNELS"
        private const val PREFS_NAME = "bumiayu_v3_prefs"
    }

    private lateinit var rootFrame: FrameLayout
    private lateinit var mainLayout: LinearLayout
    private lateinit var headerBar: LinearLayout
    private lateinit var statusRightText: TextView
    private lateinit var contentArea: FrameLayout
    private lateinit var focusOverlay: SlidingFocusFrameView
    private lateinit var idleOverlay: IdleScreensaverOverlay

    private lateinit var breadcrumbText: TextView
    private lateinit var guideHintText: TextView

    // Hero stage views
    private lateinit var heroStage: FrameLayout
    private lateinit var heroTintView: View
    private lateinit var heroTitleText: TextView
    private lateinit var heroDescText: TextView

    private lateinit var homeScroll: ScrollView
    private lateinit var homeContent: LinearLayout
    private lateinit var pinnedShelfSection: LinearLayout
    private lateinit var pinnedShelfRow: LinearLayout
    private lateinit var liveTvController: LiveTvViewController
    private lateinit var appGalleryController: AppGalleryController
    private lateinit var guideController: GuideAndOnboardingController

    private lateinit var headerController: HeaderStatusController
    private lateinit var audioManager: AudioManager
    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val tabButtons = mutableListOf<TextView>()
    private val tabIndicators = mutableListOf<View>()
    private var activeTabIndex = 0

    private val homeFixedCards = mutableListOf<View>()
    private val homeChannelCards = mutableListOf<View>()
    private val homeChannelDots = mutableMapOf<String, View>()

    private val secretCombo = listOf(
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_DOWN
    )
    private val recentKeys = mutableListOf<Int>()

    private var okDownAtMs: Long = 0L
    private var longOkHandled = false

    private val clockTickRunnable = object : Runnable {
        override fun run() {
            updateHeaderStatusUi()
            RamGuardian.checkAndSilentTrim(this@MainActivity)
            mainHandler.postDelayed(this, 30_000L)
        }
    }

    private val probeLoopRunnable = object : Runnable {
        override fun run() {
            runBackgroundProbeForVisibleChannels()
            mainHandler.postDelayed(this, 10 * 60 * 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadUserPreferences()

        headerController = HeaderStatusController(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        initNativeCatalogFast()
        buildRootUi()
        setContentView(rootFrame)

        applyThemeToUi()
        switchTab(0, focusFirstContent = true)

        bgExecutor.execute {
            runBackgroundProbeForVisibleChannels()
            headerController.refreshTimeAndWeatherAsync(ThemeManager.isEnglish) {
                mainHandler.post { updateHeaderStatusUi() }
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        when (intent?.action) {
            ACTION_RESET_HOME -> resetToDashboardTop()
            ACTION_REFRESH_THEME -> {
                loadUserPreferences()
                applyThemeToUi()
            }
            ACTION_REFRESH_CHANNELS -> {
                refreshHomeChannelsFromCore()
                bgExecutor.execute { runBackgroundProbeForVisibleChannels() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        idleOverlay.resetIdleTimer()
        updateHeaderStatusUi()
        mainHandler.removeCallbacks(clockTickRunnable)
        mainHandler.post(clockTickRunnable)
        mainHandler.removeCallbacks(probeLoopRunnable)
        mainHandler.postDelayed(probeLoopRunnable, 10 * 60 * 1000L)
    }

    override fun onPause() {
        super.onPause()
        idleOverlay.pauseTimer()
        mainHandler.removeCallbacks(clockTickRunnable)
        mainHandler.removeCallbacks(probeLoopRunnable)
    }

    override fun onStop() {
        super.onStop()
        // Smart hibernation (<8MB): release non-essential caches when backgrounded
        RamGuardian.clearAppTempCache(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            RamGuardian.clearAppTempCache(this)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun loadUserPreferences() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ThemeManager.isDarkMode = prefs.getBoolean("dark_mode", true)
        ThemeManager.isLargeText = prefs.getBoolean("large_text", false)
        ThemeManager.isClickSoundEnabled = prefs.getBoolean("click_sound", true)
        ThemeManager.isEnglish = prefs.getBoolean("english_lang", false)
    }

    private fun initNativeCatalogFast() {
        if (!NativeCore.isLoaded) return
        val bytes = try {
            assets.open("catalog.bin").use { it.readBytes() }
        } catch (_: Exception) {
            ByteArray(0)
        }
        if (bytes.isNotEmpty()) {
            NativeCore.initCore(filesDir.absolutePath, bytes)
        }
    }

    private fun buildRootUi() {
        rootFrame = FrameLayout(this)
        focusOverlay = SlidingFocusFrameView(this)

        mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        buildHeaderBar()
        mainLayout.addView(headerBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(60)
        ))

        contentArea = FrameLayout(this)
        buildHomePane()
        contentArea.addView(homeScroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        liveTvController = LiveTvViewController(this, rootFrame, focusOverlay) { crumb ->
            updateBreadcrumb(crumb)
        }

        appGalleryController = AppGalleryController(
            context = this,
            rootFrame = rootFrame,
            focusOverlay = focusOverlay,
            onBreadcrumb = { crumb -> updateBreadcrumb(crumb) },
            onPinnedChanged = { refreshPinnedAppsShelf() },
            onM3uImported = { liveTvController.renderCurrentSubfilter() }
        )

        guideController = GuideAndOnboardingController(
            context = this,
            rootFrame = rootFrame,
            focusOverlay = focusOverlay,
            onThemeOrFontChanged = {
                applyThemeToUi()
                recreate()
            }
        )
        refreshPinnedAppsShelf()

        mainLayout.addView(contentArea, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        buildBottomGuideBar()

        rootFrame.addView(mainLayout, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        rootFrame.addView(focusOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        idleOverlay = IdleScreensaverOverlay(this)
        rootFrame.addView(idleOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }

    private fun buildHeaderBar() {
        headerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(32), dp(8), dp(32), dp(8))
        }

        // Left Brand
        val brandGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brandIcon = BrandLogoView(this).apply {
            iconType = BrandIconType.LIVE_TV
            accentColor = ThemeManager.current().accentGold
            primaryTextColor = ThemeManager.current().accentGold
        }
        val brandTitle = TextView(this).apply {
            text = "Bumiayu TV"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), 0, dp(24), 0)
        }
        brandGroup.addView(brandIcon, LinearLayout.LayoutParams(dp(28), dp(28)))
        brandGroup.addView(brandTitle)
        headerBar.addView(brandGroup)

        // Center Tabs
        val tabNames = if (ThemeManager.isEnglish) {
            listOf("Home", "Live TV", "Apps", "Guide")
        } else {
            listOf("Beranda", "Live TV", "Aplikasi", "Panduan")
        }

        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabButtons.clear()
        tabIndicators.clear()

        tabNames.forEachIndexed { idx, label ->
            val tabWrap = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(dp(16), dp(6), dp(16), dp(4))
                setOnClickListener {
                    playClickSound()
                    switchTab(idx, focusFirstContent = true)
                }
                setOnFocusChangeListener { v, hasFocus ->
                    if (hasFocus) {
                        playClickSound()
                        focusOverlay.snapOrSlideTo(v, rootFrame, 1.04f)
                        switchTab(idx, focusFirstContent = false)
                        updateBreadcrumb(if (ThemeManager.isEnglish) "Tab > $label" else "Menu > $label")
                    }
                }
            }
            val tv = TextView(this).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(16f))
                typeface = Typeface.DEFAULT_BOLD
            }
            val indicator = View(this).apply {
                visibility = View.INVISIBLE
            }
            tabWrap.addView(tv, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            tabWrap.addView(indicator, LinearLayout.LayoutParams(dp(36), dp(3)).apply {
                topMargin = dp(4)
            })
            tabButtons.add(tv)
            tabIndicators.add(indicator)
            tabsRow.addView(tabWrap)
        }

        headerBar.addView(tabsRow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        statusRightText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        headerBar.addView(statusRightText)
    }

    private fun buildHomePane() {
        homeScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
        }
        homeContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(4), dp(32), dp(24))
        }

        // Top 40% Cinematic Hero Stage
        val heroHeight = (resources.displayMetrics.heightPixels * 0.34f).toInt().coerceAtLeast(dp(210))
        heroStage = FrameLayout(this).apply {
            setPadding(dp(24), dp(18), dp(24), dp(18))
        }
        heroTintView = View(this)
        heroStage.addView(heroTintView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val heroTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroTitleText = TextView(this).apply {
            text = "YouTube"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(32f))
            typeface = Typeface.DEFAULT_BOLD
        }
        heroDescText = TextView(this).apply {
            text = "Streaming video bebas iklan 60fps ringan (TizenTube). Tekan Mic di remote untuk cari suara langsung."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(16f))
            setPadding(0, dp(8), 0, 0)
            maxLines = 2
        }
        heroTextCol.addView(heroTitleText)
        heroTextCol.addView(heroDescText)
        heroStage.addView(heroTextCol, FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.65f).toInt(),
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        homeContent.addView(heroStage, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            heroHeight
        ).apply {
            bottomMargin = dp(14)
        })

        // Row 1: Pintu Utama
        val row1Title = makeSectionTitle(if (ThemeManager.isEnglish) "Main Doors" else "Pintu Utama")
        homeContent.addView(row1Title)

        val row1Grid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(16))
        }
        homeFixedCards.clear()

        val cardSpecs = listOf(
            Quad("YouTube", "Ad-Free 60fps (TizenTube)", BrandIconType.YOUTUBE_OFFICIAL, 0x33DC2626),
            Quad("Semua Live TV", "+200 Siaran Nasional & Dunia", BrandIconType.LIVE_TV, 0x33F59E0B),
            Quad("Store TV", "Unduh Aplikasi TV (Aptoide)", BrandIconType.STORE_TV, 0x3316A34A),
            Quad("App Gallery & Input", "HDMI, Miracast, USB & Aplikasi", BrandIconType.APP_GALLERY, 0x3338BDF8)
        )

        cardSpecs.forEachIndexed { idx, spec ->
            val card = createMainDoorCard(spec.first, spec.second, spec.third, spec.fourth, idx)
            homeFixedCards.add(card)
            val lp = LinearLayout.LayoutParams(0, dp(112), 1f).apply {
                if (idx < cardSpecs.size - 1) rightMargin = dp(14)
            }
            row1Grid.addView(card, lp)
        }
        homeContent.addView(row1Grid)

        // Row 2: Saluran Nasional Utama Tetap
        val row2Title = makeSectionTitle(if (ThemeManager.isEnglish) "National Channels" else "Saluran Nasional Utama")
        homeContent.addView(row2Title)

        val row2Scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
        }
        val row2Row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), dp(24), dp(16))
        }
        row2Scroll.addView(row2Row)
        homeContent.addView(row2Scroll)
        populateFixedTop10Row(row2Row)

        // Row 3: Aplikasi Disematkan (Hidden when empty)
        pinnedShelfSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        pinnedShelfSection.addView(makeSectionTitle(if (ThemeManager.isEnglish) "Pinned Apps" else "Aplikasi Disematkan"))
        pinnedShelfRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(12))
        }
        pinnedShelfSection.addView(pinnedShelfRow)
        homeContent.addView(pinnedShelfSection)

        homeScroll.addView(homeContent)
    }

    private fun createMainDoorCard(
        title: String,
        subtitle: String,
        iconType: BrandIconType,
        heroTint: Int,
        index: Int
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
            alpha = 0.80f
        }
        val icon = BrandLogoView(this).apply {
            this.iconType = iconType
            this.accentColor = ThemeManager.current().accentGold
            this.primaryTextColor = ThemeManager.current().textPrimary
        }
        val titleTv = TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(17f))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
        }
        val subTv = TextView(this).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(icon, LinearLayout.LayoutParams(dp(56), dp(38)).apply { bottomMargin = dp(6) })
        card.addView(titleTv)
        card.addView(subTv)

        card.setOnFocusChangeListener { v, hasFocus ->
            animateCardFocus(v, hasFocus)
            if (hasFocus) {
                playClickSound()
                focusOverlay.snapOrSlideTo(v, rootFrame, 1.07f)
                updateHeroStage(title, subtitle, heroTint)
                updateBreadcrumb("Beranda > Pintu Utama > $title (${index + 1}/4)")
            }
        }

        card.setOnClickListener {
            playClickSound()
            when (index) {
                0 -> launchExternalApp(TIZENTUBE_PKG, "YouTube (TizenTube)")
                1 -> switchTab(1, focusFirstContent = true)
                2 -> launchExternalApp(APTOIDE_TV_PKG, "Store TV (Aptoide TV)")
                3 -> switchTab(2, focusFirstContent = true)
            }
        }
        return card
    }

    private fun populateFixedTop10Row(container: LinearLayout) {
        container.removeAllViews()
        homeChannelCards.clear()
        homeChannelDots.clear()

        val channels = if (NativeCore.isLoaded) {
            Channel.parseList(NativeCore.getChannelsJson("fixed_top10", ""))
        } else {
            emptyList()
        }

        channels.forEachIndexed { idx, ch ->
            val card = FrameLayout(this).apply {
                isFocusable = true
                isFocusableInTouchMode = true
                alpha = 0.80f
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }

            val numTv = TextView(this).apply {
                text = String.format("%02d", ch.number)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
            }
            card.addView(numTv, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ))

            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colorForStatus(ch.status))
                }
            }
            homeChannelDots[ch.id] = dot
            card.addView(dot, FrameLayout.LayoutParams(dp(10), dp(10), Gravity.TOP or Gravity.END))

            val centerCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            val logo = BrandLogoView(this).apply {
                iconType = BrandIconType.CHANNEL_BADGE
                labelText = ch.name
                accentColor = ThemeManager.current().accentGold
            }
            val nameTv = TextView(this).apply {
                text = ch.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(15f))
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            centerCol.addView(logo, LinearLayout.LayoutParams(dp(116), dp(42)).apply {
                topMargin = dp(12)
                bottomMargin = dp(6)
            })
            centerCol.addView(nameTv)
            card.addView(centerCol, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))

            card.setOnFocusChangeListener { v, hasFocus ->
                animateCardFocus(v, hasFocus)
                if (hasFocus) {
                    playClickSound()
                    focusOverlay.snapOrSlideTo(v, rootFrame, 1.07f)
                    val statusDesc = when (ch.status) {
                        SignalStatus.GREEN -> "Sinyal Utama Aktif"
                        SignalStatus.YELLOW -> "Berjalan via Server Cadangan"
                        SignalStatus.RED -> "Siaran Sedang Gangguan"
                        SignalStatus.GREY -> "Menunggu Pemeriksaan Sinyal"
                    }
                    updateHeroStage(ch.name, "${ch.groupTitle} | $statusDesc", 0x33F59E0B)
                    updateBreadcrumb("Beranda > Saluran Nasional > ${ch.name} (${idx + 1}/${channels.size})")
                }
            }

            card.setOnClickListener {
                playClickSound()
                onChannelCardClicked(ch)
            }

            homeChannelCards.add(card)
            container.addView(card, LinearLayout.LayoutParams(dp(168), dp(104)).apply {
                rightMargin = dp(12)
            })
        }

        // Tail Card: Lihat Semua (+200 Channel)
        val seeAllCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            alpha = 0.80f
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val seeAllTv = TextView(this).apply {
            text = if (ThemeManager.isEnglish) "See All\n(+200 Channels)" else "Lihat Semua\n(+200 Channel)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(15f))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        seeAllCard.addView(seeAllTv)
        seeAllCard.setOnFocusChangeListener { v, hasFocus ->
            animateCardFocus(v, hasFocus)
            if (hasFocus) {
                playClickSound()
                focusOverlay.snapOrSlideTo(v, rootFrame, 1.07f)
                updateHeroStage("Semua Siaran Live TV", "TV Nasional, Lokal Banyumas/Jateng, TVRI Daerah, >150 Dunia & M3U", 0x33F59E0B)
                updateBreadcrumb("Beranda > Saluran Nasional > Lihat Semua")
            }
        }
        seeAllCard.setOnClickListener {
            playClickSound()
            switchTab(1, focusFirstContent = true)
        }
        homeChannelCards.add(seeAllCard)
        container.addView(seeAllCard, LinearLayout.LayoutParams(dp(168), dp(104)))
    }

    private fun refreshHomeChannelsFromCore() {
        val row2 = (homeContent.getChildAt(4) as? HorizontalScrollView)?.getChildAt(0) as? LinearLayout
        if (row2 != null) {
            populateFixedTop10Row(row2)
            applyThemeToUi()
        }
    }

    private fun onChannelCardClicked(ch: Channel) {
        when (val action = ChannelLaunchPolicy.onGridClick(ch.status)) {
            is LaunchAction.ShowToast -> Toast.makeText(this, action.message, Toast.LENGTH_SHORT).show()
            else -> {
                val allNat = if (NativeCore.isLoaded) {
                    Channel.parseList(NativeCore.getChannelsJson("fixed_top10", ""))
                } else {
                    listOf(ch)
                }
                val idx = allNat.indexOfFirst { it.id == ch.id }.coerceAtLeast(0)
                val intent = Intent(this, PlayerActivity::class.java).apply {
                    putExtra(PlayerActivity.EXTRA_CHANNELS_JSON, Channel.toJsonString(allNat))
                    putExtra(PlayerActivity.EXTRA_START_INDEX, idx)
                }
                startActivity(intent)
            }
        }
    }

    private fun runBackgroundProbeForVisibleChannels() {
        if (!NativeCore.isLoaded) return
        val online = headerController.isNetworkOnline()
        val idsJson = if (homeChannelDots.isNotEmpty()) {
            val arr = org.json.JSONArray()
            homeChannelDots.keys.forEach { arr.put(it) }
            arr.toString()
        } else {
            "[]"
        }
        val resJson = NativeCore.probeBatchJson(idsJson, online)
        val arr = try {
            org.json.JSONArray(resJson)
        } catch (_: Exception) {
            return
        }
        mainHandler.post {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val status = SignalStatus.fromString(item.optString("status"))
                homeChannelDots[id]?.let { dot ->
                    (dot.background as? GradientDrawable)?.setColor(colorForStatus(status))
                }
            }
        }
    }

    private fun buildBottomGuideBar() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(32), dp(8), dp(32), dp(10))
        }
        breadcrumbText = TextView(this).apply {
            text = "Lokasi: Beranda > Pintu Utama > YouTube (1/4)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        guideHintText = TextView(this).apply {
            text = "OK: Buka | Tahan OK: Opsi | Lingkaran O: Menu Utama | MI: Pengaturan Cepat"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        bar.addView(breadcrumbText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(guideHintText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        mainLayout.addView(bar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(40)
        ))
    }

    private fun makeSectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(18f))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, dp(2))
        }
    }

    private fun animateCardFocus(view: View, hasFocus: Boolean) {
        val scale = if (hasFocus) 1.07f else 1.0f
        val targetAlpha = if (hasFocus) 1.0f else 0.80f
        view.animate().cancel()
        view.animate()
            .scaleX(scale)
            .scaleY(scale)
            .alpha(targetAlpha)
            .setDuration(160L)
            .start()
    }

    private fun updateHeroStage(title: String, desc: String, rightTint: Int) {
        heroTitleText.text = title
        heroDescText.text = desc
        val palette = ThemeManager.current()
        heroTintView.animate().cancel()
        heroTintView.alpha = 0.25f
        heroTintView.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(palette.heroStageBg, rightTint)
        ).apply {
            cornerRadius = dp(12).toFloat()
        }
        heroTintView.animate().alpha(1f).setDuration(220L).start()
    }

    private fun updateBreadcrumb(loc: String) {
        val prefix = if (ThemeManager.isEnglish) "Location: " else "Lokasi: "
        breadcrumbText.text = prefix + loc
    }

    private fun updateHeaderStatusUi() {
        val snap = headerController.getCurrentSnapshot(ThemeManager.isEnglish)
        val wifiStr = if (snap.isOnline) "Wi-Fi Online" else "Wi-Fi Offline"
        val parts = mutableListOf(snap.dateLabel)
        snap.weatherLabel?.let { parts.add(it) }
        parts.add(wifiStr)
        parts.add(snap.timeLabel)
        statusRightText.text = parts.joinToString("  |  ")
    }

    fun switchTab(index: Int, focusFirstContent: Boolean) {
        if (index !in 0..3) return
        activeTabIndex = index
        val palette = ThemeManager.current()

        tabButtons.forEachIndexed { i, tv ->
            val active = i == index
            tv.setTextColor(if (active) palette.textPrimary else palette.textSecondary)
            tabIndicators[i].visibility = if (active) View.VISIBLE else View.INVISIBLE
            tabIndicators[i].setBackgroundColor(palette.accentGold)
        }

        val targetPane: View = when (index) {
            0 -> homeScroll
            1 -> liveTvController.rootContainer
            2 -> appGalleryController.rootContainer
            else -> guideController.rootContainer
        }
        targetPane.setBackgroundColor(palette.background)
        targetPane.visibility = View.VISIBLE
        if (targetPane.parent !== contentArea || contentArea.childCount != 1) {
            contentArea.removeAllViews()
            contentArea.addView(
                targetPane,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        contentArea.invalidate()
        focusOverlay.clearFocusFrame()

        if (focusFirstContent) {
            when (index) {
                0 -> if (homeFixedCards.isNotEmpty()) {
                    homeScroll.post {
                        homeScroll.scrollTo(0, 0)
                        homeFixedCards[0].requestFocus()
                    }
                }
                1 -> liveTvController.focusFirstSubtab()
                2 -> appGalleryController.focusFirstItem()
                3 -> guideController.focusFirstItem()
            }
        }
    }

    fun resetToDashboardTop() {
        switchTab(0, focusFirstContent = true)
    }

    private fun applyThemeToUi() {
        val palette = ThemeManager.current()
        rootFrame.setBackgroundColor(palette.background)
        headerBar.setBackgroundColor(palette.background)
        statusRightText.setTextColor(palette.textSecondary)
        heroTitleText.setTextColor(palette.textPrimary)
        heroDescText.setTextColor(palette.textSecondary)
        breadcrumbText.setTextColor(palette.textSecondary)
        guideHintText.setTextColor(palette.textSecondary)
        focusOverlay.updateThemeColor()

        val cardBg = GradientDrawable().apply {
            setColor(palette.surfaceCard)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), palette.borderSubtle)
        }
        for (card in homeFixedCards) {
            card.background = cardBg.constantState?.newDrawable()?.mutate()
        }
        for (card in homeChannelCards) {
            card.background = cardBg.constantState?.newDrawable()?.mutate()
        }
        liveTvController.applyTheme()
        appGalleryController.rebuild()
        guideController.rebuildUi()
    }

    private fun refreshPinnedAppsShelf() {
        pinnedShelfRow.removeAllViews()
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = org.json.JSONArray(prefs.getString("pinned_pkgs_json", "[]") ?: "[]")
        if (arr.length() == 0) {
            pinnedShelfSection.visibility = View.GONE
            return
        }
        pinnedShelfSection.visibility = View.VISIBLE
        val pm = packageManager
        val p = ThemeManager.current()
        for (i in 0 until arr.length()) {
            val pkg = arr.optString(i)
            val appInfo = try { pm.getApplicationInfo(pkg, 0) } catch (_: Exception) { continue }
            val label = AppGalleryPolicy.displayNameForPackage(pkg, pm.getApplicationLabel(appInfo).toString())
            val btn = TextView(this).apply {
                text = label
                isFocusable = true
                isFocusableInTouchMode = true
                gravity = Gravity.CENTER
                setTextColor(p.textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(15f))
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    setColor(p.surfaceCard)
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), p.borderSubtle)
                }
                setOnClickListener { launchExternalApp(pkg, label) }
                setOnFocusChangeListener { v, hasFocus ->
                    animateCardFocus(v, hasFocus)
                    if (hasFocus) {
                        focusOverlay.snapOrSlideTo(v, rootFrame, 1.07f)
                        updateBreadcrumb("Beranda > Aplikasi Disematkan > $label")
                    }
                }
            }
            pinnedShelfRow.addView(btn, LinearLayout.LayoutParams(dp(170), dp(72)).apply { rightMargin = dp(12) })
        }
    }

    private fun colorForStatus(status: SignalStatus): Int {
        val p = ThemeManager.current()
        return when (status) {
            SignalStatus.GREEN -> p.statusGreen
            SignalStatus.YELLOW -> p.statusYellow
            SignalStatus.RED -> p.statusRed
            SignalStatus.GREY -> p.statusGrey
        }
    }

    private fun playClickSound() {
        if (ThemeManager.isClickSoundEnabled) {
            audioManager.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.45f)
        }
    }

    private val localScreenFilter by lazy { ScreenFilterOverlay(this) }
    private val localMiDrawer by lazy {
        MiSideDrawerController(this, localScreenFilter) { finish() }
    }

    private fun launchExternalApp(pkg: String, label: String) {
        val pm = packageManager
        val resolvedPkg = if (AppGalleryPolicy.isStoreTvPackage(pkg)) {
            AppAutoInstaller.findInstalledStoreTvPackage(this) ?: pkg
        } else {
            pkg
        }
        val intent = pm.getLeanbackLaunchIntentForPackage(resolvedPkg) ?: pm.getLaunchIntentForPackage(resolvedPkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } else {
            when {
                AppGalleryPolicy.isStoreTvPackage(pkg) -> AppAutoInstaller.installStoreTv(this)
                pkg == TIZENTUBE_PKG -> AppAutoInstaller.installTizenTube(this)
                else -> Toast.makeText(this, "$label belum terpasang di TV", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        idleOverlay.resetIdleTimer()
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (MiSideDrawerController.isMiTriggerKey(event)) {
                localMiDrawer.toggle()
                return true
            }
            if (MiSideDrawerController.isMicTriggerKey(event)) {
                startActivity(Intent(this, YouTubeVoiceBridgeActivity::class.java))
                return true
            }
            recentKeys.add(event.keyCode)
            if (recentKeys.size > secretCombo.size) {
                recentKeys.removeAt(0)
            }
            if (activeTabIndex == 2 && recentKeys == secretCombo) {
                recentKeys.clear()
                StealthVaultDialog.open(this)
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER) {
                if (event.repeatCount == 0) {
                    okDownAtMs = event.eventTime
                    longOkHandled = false
                } else if (!longOkHandled && (event.eventTime - okDownAtMs) >= 700L) {
                    longOkHandled = true
                    Toast.makeText(this, "Menu Opsi Cepat Kartu", Toast.LENGTH_SHORT).show()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onBackPressed() {
        if (idleOverlay.isIdleActive) {
            idleOverlay.deactivateIdle()
            return
        }
        if (activeTabIndex != 0) {
            switchTab(0, focusFirstContent = true)
            return
        }
        // Locked on Home so user never exits into blank system screen
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
