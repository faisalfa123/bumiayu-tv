package com.bumiayu.tvlauncher.guide

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bumiayu.tvlauncher.MainActivity
import com.bumiayu.tvlauncher.theme.ThemeManager
import com.bumiayu.tvlauncher.ui.SlidingFocusFrameView

class GuideAndOnboardingController(
    private val context: Context,
    private val rootFrame: FrameLayout,
    private val focusOverlay: SlidingFocusFrameView,
    private val onThemeOrFontChanged: () -> Unit
) {
    val rootContainer: ScrollView = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
    }
    private val body: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(32), dp(12), dp(32), dp(28))
    }
    private val prefs = context.getSharedPreferences("bumiayu_v3_prefs", Context.MODE_PRIVATE)

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    init {
        rootContainer.addView(body)
        rebuildUi()
    }

    fun focusFirstItem() {
        for (i in 0 until body.childCount) {
            val v = body.getChildAt(i)
            if (v.isFocusable) {
                v.requestFocus()
                return
            }
        }
    }

    fun rebuildUi() {
        body.removeAllViews()
        val p = ThemeManager.current()

        // Permission Helper Card for pure-USB installers without PC ADB
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            val permCard = makeCardBox()
            val title = TextView(context).apply {
                text = "Aktifkan Izin Tombol MI (Khusus Instalasi Tanpa PC)"
                setTextColor(p.accentGold)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                typeface = Typeface.DEFAULT_BOLD
            }
            val desc = TextView(context).apply {
                text = "Anda menginstal tanpa toolkit PC. Klik tombol di bawah untuk mengizinkan Laci Pengaturan MI muncul di atas aplikasi lain."
                setTextColor(p.textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(4), 0, dp(10))
            }
            val btn = makeButton("Buka Izin Overlay & Aksesibilitas") {
                try {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            permCard.addView(title)
            permCard.addView(desc)
            permCard.addView(btn)
            body.addView(permCard, cardMargin())
        }

        // Settings Toggles Row (Large Text, Language, Theme)
        val prefRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val textBtn = makeButton("Teks Besar (Orang Tua): ${if (ThemeManager.isLargeText) "Aktif 120%" else "Normal"}") {
            ThemeManager.isLargeText = !ThemeManager.isLargeText
            prefs.edit().putBoolean("large_text", ThemeManager.isLargeText).apply()
            rebuildUi()
            onThemeOrFontChanged()
        }
        val langBtn = makeButton("Bahasa: ${if (ThemeManager.isEnglish) "English" else "Indonesia"}") {
            ThemeManager.isEnglish = !ThemeManager.isEnglish
            prefs.edit().putBoolean("english_lang", ThemeManager.isEnglish).apply()
            rebuildUi()
            onThemeOrFontChanged()
        }
        prefRow.addView(textBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(12) })
        prefRow.addView(langBtn)
        body.addView(prefRow, cardMargin())

        // 2-Column Guide: Remote Map + Color Legend & 5 Sections
        val split = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        val leftCard = makeCardBox()
        val leftTitle = TextView(context).apply {
            text = "1. Peta Tombol Fisik Remote Xiaomi"
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val diagram = XiaomiRemoteDiagramView(context)
        leftCard.addView(leftTitle)
        leftCard.addView(diagram, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)))
        split.addView(leftCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(14) })

        val rightCard = makeCardBox()
        val sections = listOf(
            "2. Arti Lingkaran Warna Channel" to
                "Hijau: Server utama aktif cepat.\nKuning: Jalan lewat server cadangan.\nMerah: Sedang gangguan / server mati.\nAbu-abu: Menunggu Wi-Fi TV tersambung.",
            "3. Cara Ganti Channel & Server Saat Nonton" to
                "Tekan Atas/Bawah untuk ganti saluran, Kiri/Kanan untuk pindah server cadangan, OK untuk Daftar Channel, Tahan OK untuk Kualitas HD & Rasio.",
            "4. Store TV, Input HDMI & Miracast" to
                "Store TV di Beranda menggantikan Play Store. Buka App Gallery untuk memilih HDMI 1/2/3/AV, proyeksi Miracast HP, atau memutar video USB.",
            "5. Solusi Cepat Jika TV Terasa Lambat" to
                "Tekan tombol MI di remote kapan saja lalu pilih 'Bersihkan RAM & Cache Sampah' tanpa mematikan tontonan."
        )
        sections.forEach { (head, txt) ->
            val hTv = TextView(context).apply {
                text = head
                setTextColor(p.accentGold)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(6), 0, dp(2))
            }
            val bTv = TextView(context).apply {
                text = txt
                setTextColor(p.textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(14f))
                setPadding(0, 0, 0, dp(8))
            }
            rightCard.addView(hTv)
            rightCard.addView(bTv)
        }
        split.addView(rightCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(split)
    }

    private fun makeCardBox(): LinearLayout {
        val p = ThemeManager.current()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                setColor(p.surfaceCard)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), p.borderSubtle)
            }
        }
    }

    private fun makeButton(label: String, onClick: () -> Unit): TextView {
        val p = ThemeManager.current()
        return TextView(context).apply {
            text = label
            isFocusable = true
            isFocusableInTouchMode = true
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(9), dp(14), dp(9))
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

    private fun cardMargin(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        }
}
