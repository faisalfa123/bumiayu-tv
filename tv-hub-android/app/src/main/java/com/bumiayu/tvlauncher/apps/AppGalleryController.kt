package com.bumiayu.tvlauncher.apps

import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.bumiayu.tvlauncher.theme.ThemeManager
import com.bumiayu.tvlauncher.ui.BrandIconType
import com.bumiayu.tvlauncher.ui.BrandLogoView
import com.bumiayu.tvlauncher.ui.SlidingFocusFrameView
import com.bumiayu.tvlauncher.usb.UsbMediaAndBackupManager
import org.json.JSONArray
import org.json.JSONObject

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val banner: Drawable?
)

class AppGalleryController(
    private val context: Context,
    private val rootFrame: FrameLayout,
    private val focusOverlay: SlidingFocusFrameView,
    private val onBreadcrumb: (String) -> Unit,
    private val onPinnedChanged: () -> Unit,
    private val onM3uImported: () -> Unit
) {
    val rootContainer: ScrollView = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
    }
    private val content: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(32), dp(10), dp(32), dp(28))
    }
    private val prefs = context.getSharedPreferences("bumiayu_v3_prefs", Context.MODE_PRIVATE)
    private var firstUtilityCard: View? = null

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    init {
        rootContainer.addView(content)
        rebuild()
    }

    fun focusFirstItem() {
        firstUtilityCard?.requestFocus()
    }

    fun rebuild() {
        content.removeAllViews()
        firstUtilityCard = null
        val p = ThemeManager.current()

        // Shelf 1: Input & Sistem TV
        content.addView(makeTitle("Input & Utilitas Sistem TV"))
        val utilRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(16))
        }
        val utilities = listOf(
            "Input HDMI / AV" to { TvInputAndMiracastHelper.showInputChooserDialog(context) },
            "Miracast / Layar HP" to { TvInputAndMiracastHelper.showMiracastAndCastDialog(context) },
            "Flashdisk USB" to { UsbMediaAndBackupManager.showUsbBrowserDialog(context, onM3uImported) },
            "Backup Pengaturan" to { UsbMediaAndBackupManager.showBackupRestoreDialog(context) },
            "Pengaturan Sistem" to {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        )
        utilities.forEachIndexed { idx, (label, action) ->
            val card = makeUtilityCard(label, action)
            if (idx == 0) firstUtilityCard = card
            utilRow.addView(card, LinearLayout.LayoutParams(0, dp(90), 1f).apply {
                if (idx < utilities.size - 1) rightMargin = dp(10)
            })
        }
        content.addView(utilRow)

        // Shelf 2: Semua Aplikasi Terpasang
        content.addView(makeTitle("Semua Aplikasi Terpasang (Tahan OK untuk Opsi)"))
        val apps = queryLaunchableApps()
        val cols = 4
        var rowLayout: LinearLayout? = null
        apps.forEachIndexed { idx, app ->
            if (idx % cols == 0) {
                rowLayout = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(6), 0, dp(6))
                }
                content.addView(rowLayout)
            }
            val card = makeAppCard(app)
            rowLayout?.addView(card, LinearLayout.LayoutParams(0, dp(110), 1f).apply {
                if (idx % cols < cols - 1) rightMargin = dp(12)
            })
        }

        // Optional Hidden Advanced Local Web Shortcuts (only visible if user adds or opens dialog)
        val advBtn = makeUtilityCard("Pintasan Web Lokal (Opsional)", { showLocalWebShortcutDialog() })
        content.addView(advBtn, LinearLayout.LayoutParams(dp(260), dp(64)).apply { topMargin = dp(14) })
    }

    private fun makeTitle(text: String): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(ThemeManager.current().textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(18f))
            typeface = Typeface.DEFAULT_BOLD
        }
    }

    private fun makeUtilityCard(label: String, action: () -> Unit): View {
        val p = ThemeManager.current()
        return TextView(context).apply {
            text = label
            isFocusable = true
            isFocusableInTouchMode = true
            gravity = Gravity.CENTER
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(14f))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(p.surfaceCard)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), p.borderSubtle)
            }
            setOnClickListener { action() }
            setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    focusOverlay.snapOrSlideTo(v, rootFrame, 1.06f)
                    onBreadcrumb("Aplikasi > Utilitas > $label")
                }
            }
        }
    }

    private fun makeAppCard(app: InstalledAppItem): View {
        val p = ThemeManager.current()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(p.surfaceCard)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), p.borderSubtle)
            }
        }

        if (app.packageName == AppGalleryPolicy.TIZENTUBE_PKG) {
            card.addView(BrandLogoView(context).apply { iconType = BrandIconType.YOUTUBE_OFFICIAL },
                LinearLayout.LayoutParams(dp(72), dp(46)))
        } else if (app.packageName == AppGalleryPolicy.APTOIDE_TV_PKG) {
            card.addView(BrandLogoView(context).apply { iconType = BrandIconType.STORE_TV },
                LinearLayout.LayoutParams(dp(64), dp(46)))
        } else {
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(app.banner ?: app.icon)
            }
            card.addView(img, LinearLayout.LayoutParams(dp(84), dp(46)))
        }

        val nameTv = TextView(context).apply {
            text = app.label
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ThemeManager.scaledSp(14f))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(nameTv)

        card.setOnClickListener {
            val pm = context.packageManager
            val intent = pm.getLeanbackLaunchIntentForPackage(app.packageName) ?: pm.getLaunchIntentForPackage(app.packageName)
            if (intent != null) {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        card.setOnLongClickListener {
            showAppContextMenu(app)
            true
        }

        card.setOnFocusChangeListener { v, hasFocus ->
            v.animate().scaleX(if (hasFocus) 1.07f else 1f).scaleY(if (hasFocus) 1.07f else 1f).setDuration(150L).start()
            if (hasFocus) {
                focusOverlay.snapOrSlideTo(v, rootFrame, 1.07f)
                onBreadcrumb("Aplikasi > ${app.label}")
            }
        }
        return card
    }

    private fun showAppContextMenu(app: InstalledAppItem) {
        val opts = mutableListOf("Sematkan / Lepas di Beranda", "Paksa Berhenti (Hemat RAM)")
        if (AppGalleryPolicy.canUninstallPackage(app.packageName)) {
            opts.add("Copot Aplikasi (Uninstall)")
        }

        AlertDialog.Builder(context)
            .setTitle(app.label)
            .setItems(opts.toTypedArray()) { _, which ->
                when (which) {
                    0 -> togglePinApp(app.packageName)
                    1 -> {
                        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                        am?.killBackgroundProcesses(app.packageName)
                        Toast.makeText(context, "${app.label} dihentikan untuk menghemat RAM", Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun togglePinApp(pkg: String) {
        val arr = JSONArray(prefs.getString("pinned_pkgs_json", "[]") ?: "[]")
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) list.add(arr.optString(i))
        if (list.contains(pkg)) list.remove(pkg) else list.add(pkg)
        val out = JSONArray()
        list.forEach { out.put(it) }
        prefs.edit().putString("pinned_pkgs_json", out.toString()).apply()
        onPinnedChanged()
        Toast.makeText(context, "Daftar Beranda diperbarui", Toast.LENGTH_SHORT).show()
    }

    private fun showLocalWebShortcutDialog() {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        val nameIn = EditText(context).apply { hint = "Nama (misal: Senandung / Immich)" }
        val urlIn = EditText(context).apply { hint = "http://192.168.1.100:8080" }
        box.addView(nameIn)
        box.addView(urlIn)

        AlertDialog.Builder(context)
            .setTitle("Pintasan Web Lokal (Browser Eksternal)")
            .setView(box)
            .setPositiveButton("Buka di Browser") { _, _ ->
                val url = urlIn.text.toString().trim()
                if (url.startsWith("http")) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        Toast.makeText(context, "Tidak ada aplikasi browser TV terpasang", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun queryLaunchableApps(): List<InstalledAppItem> {
        val pm = context.packageManager
        val map = linkedMapOf<String, InstalledAppItem>()
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        )
        for (intent in intents) {
            val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == context.packageName || map.containsKey(pkg)) continue
                val origLabel = ri.loadLabel(pm)?.toString() ?: pkg
                val label = AppGalleryPolicy.displayNameForPackage(pkg, origLabel)
                val banner = try { pm.getApplicationBanner(pkg) } catch (_: Exception) { null }
                val icon = try { ri.loadIcon(pm) } catch (_: Exception) { null }
                map[pkg] = InstalledAppItem(pkg, label, icon, banner)
            }
        }
        return map.values.sortedBy { it.label.lowercase() }
    }
}
