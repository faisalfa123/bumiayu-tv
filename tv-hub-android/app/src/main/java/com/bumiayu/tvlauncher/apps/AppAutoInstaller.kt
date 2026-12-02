package com.bumiayu.tvlauncher.apps

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.bumiayu.tvlauncher.theme.ThemeManager
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object AppAutoInstaller {
    private val exec = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private const val APTOIDE_FALLBACK_APK =
        "https://pool.apk.aptoide.com/carolyne-silva/cm-aptoidetv-pt-542-72049303-6212d8ef0991eaf05b32f8f0141dadb8.apk"

    fun findInstalledStoreTvPackage(context: Context): String? {
        val pm = context.packageManager
        val candidates = listOf(
            AppGalleryPolicy.APTOIDE_TV_PKG,
            AppGalleryPolicy.APTOIDE_TV_PKG_ALT,
            "cm.aptoide.pt"
        )
        for (pkg in candidates) {
            val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
            if (intent != null) return pkg
        }
        return null
    }

    fun isPackageLaunchable(context: Context, pkg: String): Boolean {
        val pm = context.packageManager
        return (pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)) != null
    }

    fun installStoreTv(context: Context) {
        downloadAndInstall(
            context = context,
            appTitle = "Store TV (Aptoide TV)",
            fileName = "aptoide-tv-latest.apk",
            resolveUrl = { resolveAptoideTvApkUrl() }
        )
    }

    fun installTizenTube(context: Context) {
        val isArm64 = Build.SUPPORTED_ABIS.any { it.contains("arm64") }
        val asset = if (isArm64) "cobalt-arm64.apk" else "cobalt-arm.apk"
        val url = "https://github.com/reisxd/TizenTubeCobalt/releases/latest/download/$asset"
        downloadAndInstall(
            context = context,
            appTitle = "YouTube (TizenTube Cobalt)",
            fileName = asset,
            resolveUrl = { url }
        )
    }

    private fun resolveAptoideTvApkUrl(): String {
        return try {
            val conn = (URL("https://ws75.aptoide.com/api/7/apps/search?query=Aptoide+TV&limit=5")
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "BumiayuTV/3.0.1")
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().readText()
                val list = JSONObject(body).optJSONObject("datalist")?.optJSONArray("list")
                if (list != null) {
                    for (i in 0 until list.length()) {
                        val item = list.optJSONObject(i) ?: continue
                        val pkg = item.optString("package")
                        if (pkg == AppGalleryPolicy.APTOIDE_TV_PKG_ALT || pkg == AppGalleryPolicy.APTOIDE_TV_PKG) {
                            val path = item.optJSONObject("file")?.optString("path").orEmpty()
                            if (path.startsWith("http")) return path
                        }
                    }
                }
            }
            APTOIDE_FALLBACK_APK
        } catch (_: Exception) {
            APTOIDE_FALLBACK_APK
        }
    }

    private fun downloadAndInstall(
        context: Context,
        appTitle: String,
        fileName: String,
        resolveUrl: () -> String
    ) {
        val p = ThemeManager.current()
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.surfaceElevated)
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }
        val titleTv = TextView(context).apply {
            text = "Mengunduh $appTitle"
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val statusTv = TextView(context).apply {
            text = "Menyiapkan tautan resmi..."
            setTextColor(p.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(8), 0, dp(12))
        }
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
        }
        box.addView(titleTv)
        box.addView(statusTv)
        box.addView(bar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.CENTER_VERTICAL })

        val dialog = AlertDialog.Builder(context)
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Batal") { d, _ -> d.dismiss() }
            .create()
        dialog.show()

        exec.execute {
            try {
                val apkUrl = resolveUrl()
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(dir, fileName)
                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 12000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "BumiayuTV/3.0.1")
                }
                if (conn.responseCode !in 200..299) {
                    throw RuntimeException("HTTP ${conn.responseCode}")
                }
                val total = conn.contentLength
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(16384)
                        var readTotal = 0L
                        var n: Int
                        while (input.read(buf).also { n = it } != -1) {
                            output.write(buf, 0, n)
                            readTotal += n
                            if (total > 0) {
                                val pct = ((readTotal * 100) / total).toInt().coerceIn(0, 100)
                                mainHandler.post {
                                    bar.isIndeterminate = false
                                    bar.progress = pct
                                    statusTv.text = "Mengunduh... $pct% (${readTotal / 1024} KB)"
                                }
                            } else {
                                mainHandler.post {
                                    statusTv.text = "Mengunduh... ${readTotal / 1024} KB"
                                }
                            }
                        }
                    }
                }
                mainHandler.post {
                    if (dialog.isShowing) dialog.dismiss()
                    launchApkInstaller(context, outFile, appTitle)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (dialog.isShowing) dialog.dismiss()
                    Toast.makeText(
                        context,
                        "Gagal mengunduh $appTitle: ${e.message ?: "Cek Wi-Fi"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun launchApkInstaller(context: Context, apkFile: File, appTitle: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(context, "Izinkan 'Install unknown apps' lalu ulangi", Toast.LENGTH_LONG).show()
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        Toast.makeText(context, "Membuka pemasang $appTitle...", Toast.LENGTH_SHORT).show()
        context.startActivity(intent)
    }
}
