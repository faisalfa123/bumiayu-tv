package com.bumiayu.tvlauncher.apps

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.provider.Settings
import android.widget.Toast

data class TvPortOption(
    val label: String,
    val inputId: String?,
    val isConnected: Boolean
)

object TvInputAndMiracastHelper {
    fun listTvPorts(context: Context): List<TvPortOption> {
        val mgr = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (mgr == null) {
            return listOf(
                TvPortOption("HDMI 1", null, false),
                TvPortOption("HDMI 2", null, false),
                TvPortOption("HDMI 3", null, false),
                TvPortOption("AV / Komposit", null, false),
                TvPortOption("Antena TV", null, false)
            )
        }
        val list = mutableListOf<TvPortOption>()
        for (info in mgr.tvInputList) {
            val label = info.loadLabel(context)?.toString()?.trim().orEmpty()
            if (label.isBlank()) continue
            val state = try {
                mgr.getInputState(info.id)
            } catch (_: Exception) {
                TvInputManager.INPUT_STATE_DISCONNECTED
            }
            val connected = state == TvInputManager.INPUT_STATE_CONNECTED
            list.add(TvPortOption(label, info.id, connected))
        }
        if (list.isEmpty()) {
            return listOf(
                TvPortOption("HDMI 1", null, false),
                TvPortOption("HDMI 2", null, false),
                TvPortOption("AV", null, false)
            )
        }
        return list
    }

    fun showInputChooserDialog(context: Context) {
        val ports = listTvPorts(context)
        val labels = ports.map { port ->
            if (port.isConnected) "${port.label}  [Tercolok Aktif]" else port.label
        }.toTypedArray()

        AlertDialog.Builder(context)
            .setTitle("Pilih Sumber Input TV")
            .setItems(labels) { _, which ->
                val chosen = ports[which]
                if (chosen.inputId != null) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(chosen.inputId))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        return@setItems
                    } catch (_: Exception) {
                    }
                }
                openSystemInputsFallback(context)
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun openSystemInputsFallback(context: Context) {
        try {
            context.startActivity(Intent("android.media.tv.action.VIEW_INPUTS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(context, "Menu Input TV tidak tersedia", Toast.LENGTH_SHORT).show()
        }
    }

    fun showMiracastAndCastDialog(context: Context) {
        val items = arrayOf(
            "Miracast / Layar HP & Laptop (Wi-Fi Direct)",
            "Google Cast (Proyeksi dari YouTube / Chrome)",
            "Panduan Singkat Sambung Layar HP"
        )
        AlertDialog.Builder(context)
            .setTitle("Miracast & Proyeksi Layar")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> launchMiracastReceiver(context)
                    1 -> openCastSettings(context)
                    2 -> AlertDialog.Builder(context)
                        .setTitle("Cara Sambung Layar HP ke TV")
                        .setMessage(
                            "1. Pastikan HP dan TV terhubung ke Wi-Fi yang sama.\n" +
                            "2. Pilih 'Miracast / Layar HP' di TV agar siap menerima.\n" +
                            "3. Di HP Android, buka Setelan Cepat > Proyeksi / Smart View / Cast, lalu pilih nama Mi TV 4A Anda."
                        )
                        .setPositiveButton("Mengerti", null)
                        .show()
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun launchMiracastReceiver(context: Context) {
        val pm = context.packageManager
        for (pkg in listOf("com.xiaomi.mitv.wfd", "com.android.settings")) {
            val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
        }
        openCastSettings(context)
    }

    private fun openCastSettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
