package com.bumiayu.tvlauncher.usb

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import com.bumiayu.tvlauncher.core.NativeCore
import com.bumiayu.tvlauncher.player.PlayerActivity
import org.json.JSONObject
import java.io.File

object UsbMediaAndBackupManager {

    fun findMountedUsbRoots(): List<File> {
        val roots = mutableListOf<File>()
        val storageDir = File("/storage")
        storageDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.canRead() &&
                child.name != "emulated" && child.name != "self"
            ) {
                roots.add(child)
            }
        }
        val mntMedia = File("/mnt/media_rw")
        if (roots.isEmpty() && mntMedia.exists()) {
            mntMedia.listFiles()?.forEach { child ->
                if (child.isDirectory && child.canRead()) roots.add(child)
            }
        }
        return roots
    }

    fun showUsbBrowserDialog(context: Context, onM3uImported: () -> Unit) {
        val roots = findMountedUsbRoots()
        if (roots.isEmpty()) {
            AlertDialog.Builder(context)
                .setTitle("Flashdisk USB")
                .setMessage("Belum ada Flashdisk USB yang terdeteksi. Colokkan USB berisi film (.mp4/.mkv), daftar saluran (.m3u), atau aplikasi (.apk), lalu buka kembali menu ini.")
                .setPositiveButton("Oke", null)
                .show()
            return
        }

        val mediaFiles = mutableListOf<File>()
        for (root in roots) {
            collectSupportedFiles(root, mediaFiles, depth = 0)
        }
        if (mediaFiles.isEmpty()) {
            Toast.makeText(context, "Flashdisk terdeteksi, namun tidak ada file .mp4, .mkv, .m3u, .apk, atau backup .json", Toast.LENGTH_LONG).show()
            return
        }

        val labels = mediaFiles.map { "${it.name} (${it.parentFile?.name ?: "USB"})" }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle("Isi Flashdisk USB (${mediaFiles.size} File)")
            .setItems(labels) { _, which ->
                handleSelectedFile(context, mediaFiles[which], onM3uImported)
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun collectSupportedFiles(dir: File, out: MutableList<File>, depth: Int) {
        if (depth > 3 || out.size >= 80) return
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory && !f.name.startsWith(".")) {
                collectSupportedFiles(f, out, depth + 1)
            } else if (f.isFile) {
                val lower = f.name.lowercase()
                if (lower.endsWith(".mp4") || lower.endsWith(".mkv") ||
                    lower.endsWith(".m3u") || lower.endsWith(".m3u8") ||
                    lower.endsWith(".apk") || lower == "bumiayu_backup.json"
                ) {
                    out.add(f)
                }
            }
        }
    }

    private fun handleSelectedFile(context: Context, file: File, onM3uImported: () -> Unit) {
        val lower = file.name.lowercase()
        when {
            lower.endsWith(".mp4") || lower.endsWith(".mkv") -> {
                context.startActivity(Intent(context, PlayerActivity::class.java).apply {
                    putExtra(PlayerActivity.EXTRA_LOCAL_VIDEO_URI, Uri.fromFile(file).toString())
                    putExtra(PlayerActivity.EXTRA_LOCAL_VIDEO_TITLE, file.name)
                })
            }
            lower.endsWith(".m3u") || lower.endsWith(".m3u8") -> {
                val text = file.readText()
                val res = if (NativeCore.isLoaded) NativeCore.importM3uAndPersist(text) else "{}"
                Toast.makeText(context, "Impor M3U USB selesai: $res", Toast.LENGTH_SHORT).show()
                onM3uImported()
            }
            lower.endsWith(".apk") -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                } else {
                    Uri.fromFile(file)
                }
                context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
            lower == "bumiayu_backup.json" -> {
                restoreSettingsJson(context, file.readText())
                Toast.makeText(context, "Pengaturan berhasil dipulihkan dari USB", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun showBackupRestoreDialog(context: Context) {
        val options = arrayOf(
            "Cadangkan ke Memori TV / USB (bumiayu_backup.json)",
            "Pulihkan dari Cadangan"
        )
        AlertDialog.Builder(context)
            .setTitle("Simpan & Pulihkan Pengaturan")
            .setItems(options) { _, which ->
                val json = exportSettingsJson(context)
                val targetDir = findMountedUsbRoots().firstOrNull() ?: context.filesDir
                val outFile = File(targetDir, "bumiayu_backup.json")
                if (which == 0) {
                    outFile.writeText(json)
                    Toast.makeText(context, "Tersimpan di ${outFile.absolutePath}", Toast.LENGTH_LONG).show()
                } else {
                    val existing = listOfNotNull(
                        findMountedUsbRoots().firstOrNull()?.let { File(it, "bumiayu_backup.json") },
                        File(context.filesDir, "bumiayu_backup.json")
                    ).firstOrNull { it.exists() }
                    if (existing != null) {
                        restoreSettingsJson(context, existing.readText())
                        Toast.makeText(context, "Cadangan berhasil dipulihkan!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "File bumiayu_backup.json tidak ditemukan", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun exportSettingsJson(context: Context): String {
        val root = JSONObject()
        val fav = context.getSharedPreferences("bumiayu_fav_prefs", Context.MODE_PRIVATE).getString("fav_ids_json", "[]")
        val v3 = context.getSharedPreferences("bumiayu_v3_prefs", Context.MODE_PRIVATE)
        root.put("fav_ids_json", fav)
        root.put("pinned_pkgs_json", v3.getString("pinned_pkgs_json", "[]"))
        root.put("dark_mode", v3.getBoolean("dark_mode", true))
        root.put("large_text", v3.getBoolean("large_text", false))
        root.put("click_sound", v3.getBoolean("click_sound", true))
        return root.toString(2)
    }

    private fun restoreSettingsJson(context: Context, raw: String) {
        val obj = JSONObject(raw)
        context.getSharedPreferences("bumiayu_fav_prefs", Context.MODE_PRIVATE)
            .edit().putString("fav_ids_json", obj.optString("fav_ids_json", "[]")).apply()
        context.getSharedPreferences("bumiayu_v3_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("pinned_pkgs_json", obj.optString("pinned_pkgs_json", "[]"))
            .putBoolean("dark_mode", obj.optBoolean("dark_mode", true))
            .putBoolean("large_text", obj.optBoolean("large_text", false))
            .putBoolean("click_sound", obj.optBoolean("click_sound", true))
            .apply()
    }
}
