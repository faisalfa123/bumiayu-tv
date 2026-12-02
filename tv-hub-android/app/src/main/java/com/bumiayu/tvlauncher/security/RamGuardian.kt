package com.bumiayu.tvlauncher.security

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.io.File

object RamGuardian {
    private const val CRITICAL_RAM_MB = 50L

    fun getAvailableRamMb(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 256L
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.availMem / (1024L * 1024L)
    }

    fun getAvailableStorageGb(): String {
        val path = Environment.getDataDirectory()
        val stat = StatFs(path.path)
        val availBytes = stat.availableBlocksLong * stat.blockSizeLong
        val gb = availBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f GB", gb)
    }

    fun checkAndSilentTrim(context: Context): Boolean {
        val availMb = getAvailableRamMb(context)
        if (availMb < CRITICAL_RAM_MB) {
            clearAppTempCache(context)
            System.gc()
            return true
        }
        return false
    }

    fun clearAppTempCache(context: Context): Long {
        var freed = 0L
        freed += deleteChildren(context.cacheDir)
        context.externalCacheDir?.let { freed += deleteChildren(it) }
        return freed
    }

    fun killBackgroundProcesses(context: Context): Long {
        val before = getAvailableRamMb(context)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null) {
            val protected = setOf(
                context.packageName,
                "com.android.systemui",
                "com.google.android.katniss"
            )
            val running = am.runningAppProcesses ?: emptyList()
            for (proc in running) {
                for (pkg in proc.pkgList) {
                    if (pkg !in protected) {
                        try {
                            am.killBackgroundProcesses(pkg)
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
        clearAppTempCache(context)
        val after = getAvailableRamMb(context)
        return (after - before).coerceAtLeast(0L)
    }

    private fun deleteChildren(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var bytes = 0L
        dir.listFiles()?.forEach { f ->
            if (f.name == "channels_cache.bin") return@forEach
            if (f.isDirectory) {
                bytes += deleteChildren(f)
                f.delete()
            } else {
                bytes += f.length()
                f.delete()
            }
        }
        return bytes
    }
}
