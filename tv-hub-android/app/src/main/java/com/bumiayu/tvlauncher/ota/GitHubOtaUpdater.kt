package com.bumiayu.tvlauncher.ota

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object GitHubOtaUpdater {
    private const val RELEASES_API = "https://api.github.com/repos/faisalfa123/bumiayu-tv/releases/latest"
    private val exec = Executors.newSingleThreadExecutor()

    fun checkAndInstallLatest(
        context: Context,
        currentVersionCode: Int = 300,
        onStatus: (String) -> Unit
    ) {
        exec.execute {
            try {
                onStatus("Memeriksa rilis terbaru di GitHub...")
                val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 8000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "BumiayuTV-Updater/3.0")
                }
                if (conn.responseCode != 200) {
                    onStatus("Belum ada rilis OTA baru (HTTP ${conn.responseCode}).")
                    return@execute
                }
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                conn.disconnect()

                val tag = json.optString("tag_name", "")
                val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "armeabi-v7a"
                val expectedToken = when {
                    abi.contains("arm64") -> "arm64-v8a"
                    abi.contains("x86_64") -> "x86_64"
                    abi.contains("x86") -> "x86-32bit"
                    else -> "armeabi-v7a"
                }

                val assets = json.optJSONArray("assets") ?: return@execute
                var downloadUrl: String? = null
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (name.contains(expectedToken) && name.endsWith(".apk")) {
                        downloadUrl = a.optString("browser_download_url")
                        break
                    }
                }
                if (downloadUrl == null) {
                    onStatus("Versi terbaru $tag sudah aktif.")
                    return@execute
                }

                onStatus("Mengunduh pembaruan $tag ($expectedToken)...")
                val otaDir = File(context.cacheDir, "ota").apply { mkdirs() }
                val apkFile = File(otaDir, "bumiayu-update.apk")
                val dlConn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 20000
                }
                dlConn.inputStream.use { inp ->
                    apkFile.outputStream().use { out -> inp.copyTo(out) }
                }
                dlConn.disconnect()

                val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
                } else {
                    Uri.fromFile(apkFile)
                }
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(installIntent)
                onStatus("Membuka penginstal pembaruan $tag...")
            } catch (e: Exception) {
                onStatus("Gagal cek update: ${e.message}")
            }
        }
    }
}
