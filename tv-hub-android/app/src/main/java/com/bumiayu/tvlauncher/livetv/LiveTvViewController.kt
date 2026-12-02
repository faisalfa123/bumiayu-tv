package com.bumiayu.tvlauncher.livetv

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumiayu.tvlauncher.core.NativeCore
import com.bumiayu.tvlauncher.model.Channel
import com.bumiayu.tvlauncher.model.SignalStatus
import com.bumiayu.tvlauncher.player.PlayerActivity
import com.bumiayu.tvlauncher.theme.ThemeManager
import com.bumiayu.tvlauncher.ui.BrandIconType
import com.bumiayu.tvlauncher.ui.BrandLogoView
import com.bumiayu.tvlauncher.ui.SlidingFocusFrameView
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class LiveTvViewController(
    private val context: Context,
    private val rootFrame: FrameLayout,
    private val focusOverlay: SlidingFocusFrameView,
    private val onBreadcrumb: (String) -> Unit
) {
    val rootContainer: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(32), dp(8), dp(32), dp(8))
    }

    private val subTabs = listOf(
        "all" to "Semua",
        "nasional" to "TV Nasional",
        "daerah" to "Lokal & TVRI Daerah",
        "internasional" to "Internasional",
        "m3u" to "M3U Playlist",
        "fav" to "Favorit"
    )
    private var activeSubFilter = "all"
    private var currentSearchQuery = ""

    private val subTabViews = mutableListOf<TextView>()
    private val quickSearchBar: InlineQuickSearchBar
    private val m3uActionRow: LinearLayout
    private val contentScroll: ScrollView
    private val shelvesHolder: LinearLayout
    private val sharedCardPool = RecyclerView.RecycledViewPool()

    private val bgExec = Executors.newSingleThreadExecutor()
    private val prefs = context.getSharedPreferences("bumiayu_fav_prefs", Context.MODE_PRIVATE)

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    init {
        // Sub-filter strip
        val subBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }
        subTabs.forEachIndexed { idx, (key, label) ->
            val pill = TextView(context).apply {
                text = label
                isFocusable = true
                isFocusableInTouchMode = true
                setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(15f))
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(16), dp(8), dp(16), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(10) }
                setOnClickListener {
                    activeSubFilter = key
                    updateSubtabStyles()
                    renderCurrentSubfilter()
                }
                setOnFocusChangeListener { v, hasFocus ->
                    if (hasFocus) {
                        focusOverlay.snapOrSlideTo(v, rootFrame, 1.05f)
                        onBreadcrumb("Live TV > $label")
                    }
                }
            }
            subTabViews.add(pill)
            subBar.addView(pill)
        }
        rootContainer.addView(subBar)

        quickSearchBar = InlineQuickSearchBar(context) { query ->
            currentSearchQuery = query
            renderCurrentSubfilter()
        }
        rootContainer.addView(quickSearchBar)

        // M3U Action Bar (visible on m3u subtab)
        m3uActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(4), 0, dp(8))
        }
        val addUrlBtn = makeActionPill("+ Tambah Link M3U (URL)") { promptAddM3uUrl() }
        m3uActionRow.addView(addUrlBtn)
        rootContainer.addView(m3uActionRow)

        contentScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
        }
        shelvesHolder = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(24))
        }
        contentScroll.addView(shelvesHolder)
        rootContainer.addView(contentScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        updateSubtabStyles()
        renderCurrentSubfilter()
    }

    fun focusFirstSubtab() {
        subTabViews.firstOrNull()?.requestFocus()
    }

    fun applyTheme() {
        updateSubtabStyles()
        quickSearchBar.applyTheme()
        renderCurrentSubfilter()
    }

    private fun makeActionPill(title: String, onClick: () -> Unit): TextView {
        val p = ThemeManager.current()
        return TextView(context).apply {
            text = title
            isFocusable = true
            isFocusableInTouchMode = true
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(p.surfaceCard)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), p.accentGold)
            }
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) focusOverlay.snapOrSlideTo(v, rootFrame, 1.05f)
            }
        }
    }

    private fun updateSubtabStyles() {
        val p = ThemeManager.current()
        subTabs.forEachIndexed { idx, (key, _) ->
            val pill = subTabViews[idx]
            val active = key == activeSubFilter
            pill.setTextColor(if (active) p.background else p.textPrimary)
            pill.background = GradientDrawable().apply {
                setColor(if (active) p.accentGold else p.surfaceCard)
                cornerRadius = dp(20).toFloat()
                if (!active) setStroke(dp(1), p.borderSubtle)
            }
        }
        m3uActionRow.visibility = if (activeSubFilter == "m3u") View.VISIBLE else View.GONE
    }

    fun renderCurrentSubfilter() {
        shelvesHolder.removeAllViews()
        val allChannels = loadChannelsForFilter(activeSubFilter, currentSearchQuery)

        if (allChannels.isEmpty()) {
            val emptyTv = TextView(context).apply {
                text = if (activeSubFilter == "fav") {
                    "Belum ada saluran Favorit. Tahan tombol OK pada kartu saluran untuk menambahkan."
                } else {
                    "Tidak ada saluran yang cocok."
                }
                setTextColor(ThemeManager.current().textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(dp(8), dp(24), dp(8), dp(24))
            }
            shelvesHolder.addView(emptyTv)
            return
        }

        if (activeSubFilter == "nasional" || activeSubFilter == "fav" || activeSubFilter == "m3u" || currentSearchQuery.isNotEmpty()) {
            addGridShelf(allChannels)
            return
        }

        if (activeSubFilter == "all") {
            val nat = allChannels.filter { it.category == "nasional" }
            val reg = allChannels.filter { it.category == "daerah" }
            val intl = allChannels.filter { it.category == "internasional" }
            if (nat.isNotEmpty()) addHorizontalShelf("TV Nasional Utama", nat)
            if (reg.isNotEmpty()) addHorizontalShelf("Lokal Banyumas, Jateng & TVRI Daerah", reg)
            if (intl.isNotEmpty()) {
                intl.groupBy { it.groupTitle.ifBlank { "Internasional" } }.forEach { (grp, items) ->
                    addHorizontalShelf("Internasional - $grp", items)
                }
            }
        } else {
            allChannels.groupBy { it.groupTitle.ifBlank { "Saluran" } }.forEach { (grp, items) ->
                addHorizontalShelf(grp, items)
            }
        }
    }

    private fun loadChannelsForFilter(filter: String, query: String): List<Channel> {
        if (!NativeCore.isLoaded) return emptyList()
        return if (filter == "fav") {
            val favOrder = getFavoriteIds()
            val all = Channel.parseList(NativeCore.getChannelsJson("all", query))
            val map = all.associateBy { it.id }
            favOrder.mapNotNull { map[it] }
        } else {
            Channel.parseList(NativeCore.getChannelsJson(filter, query))
        }
    }

    private fun addGridShelf(items: List<Channel>) {
        val rv = RecyclerView(context).apply {
            setRecycledViewPool(sharedCardPool)
            layoutManager = GridLayoutManager(context, 4)
            isNestedScrollingEnabled = false
            adapter = ChannelAdapter(items, isGrid = true)
        }
        shelvesHolder.addView(rv, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    private fun addHorizontalShelf(title: String, items: List<Channel>) {
        val header = TextView(context).apply {
            text = "$title (${items.size})"
            setTextColor(ThemeManager.current().textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(17f))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, dp(6))
        }
        shelvesHolder.addView(header)

        val rv = RecyclerView(context).apply {
            setRecycledViewPool(sharedCardPool)
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            isNestedScrollingEnabled = false
            adapter = ChannelAdapter(items, isGrid = false)
        }
        shelvesHolder.addView(rv, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(124)
        ))
    }

    private fun launchChannel(items: List<Channel>, index: Int) {
        val ch = items[index]
        when (val action = ChannelLaunchPolicy.onGridClick(ch.status)) {
            is LaunchAction.ShowToast -> Toast.makeText(context, action.message, Toast.LENGTH_SHORT).show()
            else -> {
                val intent = Intent(context, PlayerActivity::class.java).apply {
                    putExtra(PlayerActivity.EXTRA_CHANNELS_JSON, Channel.toJsonString(items))
                    putExtra(PlayerActivity.EXTRA_START_INDEX, index)
                }
                context.startActivity(intent)
            }
        }
    }

    private fun getFavoriteIds(): MutableList<String> {
        val raw = prefs.getString("fav_ids_json", "[]") ?: "[]"
        val out = mutableListOf<String>()
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            out.add(arr.optString(i))
        }
        return out
    }

    private fun saveFavoriteIds(ids: List<String>) {
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        prefs.edit().putString("fav_ids_json", arr.toString()).apply()
    }

    private fun toggleFavorite(ch: Channel) {
        val list = getFavoriteIds()
        if (list.contains(ch.id)) {
            list.remove(ch.id)
            Toast.makeText(context, "${ch.name} dihapus dari Favorit", Toast.LENGTH_SHORT).show()
        } else {
            list.add(0, ch.id)
            Toast.makeText(context, "${ch.name} ditambahkan ke Favorit", Toast.LENGTH_SHORT).show()
        }
        saveFavoriteIds(list)
        if (activeSubFilter == "fav") renderCurrentSubfilter()
    }

    private fun moveFavoriteUp(ch: Channel) {
        val list = getFavoriteIds()
        val idx = list.indexOf(ch.id)
        if (idx > 0) {
            list.removeAt(idx)
            list.add(idx - 1, ch.id)
            saveFavoriteIds(list)
            renderCurrentSubfilter()
        }
    }

    private fun promptAddM3uUrl() {
        val input = EditText(context).apply {
            hint = "https://contoh.com/playlist.m3u"
            setTextColor(ThemeManager.current().textPrimary)
        }
        android.app.AlertDialog.Builder(context)
            .setTitle("Impor Playlist M3U dari URL")
            .setView(input)
            .setPositiveButton("Impor") { _, _ ->
                val urlStr = input.text.toString().trim()
                if (urlStr.startsWith("http")) {
                    bgExec.execute {
                        try {
                            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 6000
                                readTimeout = 8000
                            }
                            val text = conn.inputStream.bufferedReader().use { it.readText() }
                            conn.disconnect()
                            val res = NativeCore.importM3uAndPersist(text)
                            rootContainer.post {
                                Toast.makeText(context, "Berhasil impor M3U ($res)", Toast.LENGTH_SHORT).show()
                                renderCurrentSubfilter()
                            }
                        } catch (e: Exception) {
                            rootContainer.post {
                                Toast.makeText(context, "Gagal unduh M3U: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private inner class ChannelAdapter(
        private val items: List<Channel>,
        private val isGrid: Boolean
    ) : RecyclerView.Adapter<ChannelAdapter.VH>() {

        inner class VH(val frame: FrameLayout, val numTv: TextView, val dot: View, val logo: BrandLogoView, val nameTv: TextView) :
            RecyclerView.ViewHolder(frame)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val frame = FrameLayout(context).apply {
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = if (isGrid) {
                    RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(108)).apply {
                        setMargins(dp(6), dp(6), dp(6), dp(6))
                    }
                } else {
                    RecyclerView.LayoutParams(dp(180), dp(108)).apply {
                        rightMargin = dp(12)
                    }
                }
            }
            val numTv = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
            }
            frame.addView(numTv, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ))

            val dot = View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
            }
            frame.addView(dot, FrameLayout.LayoutParams(dp(10), dp(10), Gravity.TOP or Gravity.END))

            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            val logo = BrandLogoView(context).apply { iconType = BrandIconType.CHANNEL_BADGE }
            val nameTv = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(15f))
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(logo, LinearLayout.LayoutParams(dp(116), dp(42)).apply {
                topMargin = dp(10)
                bottomMargin = dp(6)
            })
            col.addView(nameTv)
            frame.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

            return VH(frame, numTv, dot, logo, nameTv)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val ch = items[position]
            val p = ThemeManager.current()
            holder.numTv.text = String.format("%02d", ch.number)
            holder.numTv.setTextColor(p.textSecondary)
            holder.nameTv.text = ch.name
            holder.nameTv.setTextColor(p.textPrimary)
            holder.logo.labelText = ch.name
            holder.logo.accentColor = p.accentGold
            holder.logo.invalidate()

            val dotColor = when (ch.status) {
                SignalStatus.GREEN -> p.statusGreen
                SignalStatus.YELLOW -> p.statusYellow
                SignalStatus.RED -> p.statusRed
                SignalStatus.GREY -> p.statusGrey
            }
            (holder.dot.background as? GradientDrawable)?.setColor(dotColor)

            holder.frame.alpha = if (ch.status == SignalStatus.RED) 0.48f else 0.85f
            holder.frame.background = GradientDrawable().apply {
                setColor(p.surfaceCard)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), p.borderSubtle)
            }

            holder.frame.setOnFocusChangeListener { v, hasFocus ->
                v.animate().cancel()
                v.animate()
                    .scaleX(if (hasFocus) 1.07f else 1f)
                    .scaleY(if (hasFocus) 1.07f else 1f)
                    .alpha(if (hasFocus) 1f else if (ch.status == SignalStatus.RED) 0.48f else 0.85f)
                    .setDuration(150L)
                    .start()
                if (hasFocus) {
                    focusOverlay.snapOrSlideTo(v, rootFrame, 1.07f)
                    onBreadcrumb("Live TV > ${ch.groupTitle} > ${ch.name}")
                }
            }
            holder.frame.setOnClickListener {
                launchChannel(items, position)
            }
            holder.frame.setOnLongClickListener {
                if (activeSubFilter == "fav") {
                    moveFavoriteUp(ch)
                } else {
                    toggleFavorite(ch)
                }
                true
            }
        }
    }
}
