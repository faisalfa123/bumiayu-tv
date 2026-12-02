package com.bumiayu.tvlauncher.vault

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.bumiayu.tvlauncher.core.NativeCore
import com.bumiayu.tvlauncher.model.Channel
import com.bumiayu.tvlauncher.player.PlayerActivity
import com.bumiayu.tvlauncher.theme.ThemeManager

object StealthVaultDialog {

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun open(context: Context) {
        val auth = StealthVaultAuthManager(context)
        if (!auth.hasPinConfigured()) {
            showSetupDialog(context, auth)
        } else {
            showEnterPinDialog(context, auth)
        }
    }

    private fun showSetupDialog(context: Context, auth: StealthVaultAuthManager) {
        val p = ThemeManager.current()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 20), dp(context, 16), dp(context, 20), dp(context, 12))
        }
        val pinInput = EditText(context).apply {
            hint = "Buat PIN 4-Digit (contoh: 1234)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        val recInput = EditText(context).apply {
            hint = "Kode Pemulihan 6-Digit (jika lupa PIN)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        box.addView(pinInput)
        box.addView(recInput)

        AlertDialog.Builder(context)
            .setTitle("Pengaturan Awal Brankas 18+")
            .setView(box)
            .setPositiveButton("Simpan & Buka") { _, _ ->
                val pin = pinInput.text.toString().trim()
                val rec = recInput.text.toString().trim()
                if (auth.setupPinAndRecovery(pin, rec)) {
                    showUnlockedVault(context)
                } else {
                    Toast.makeText(context, "PIN wajib 4 angka dan Kode Pemulihan wajib 6 angka.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showEnterPinDialog(context: Context, auth: StealthVaultAuthManager) {
        val pinInput = EditText(context).apply {
            hint = "Masukkan PIN 4-Digit"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(context)
            .setTitle("Brankas Privasi 18+")
            .setView(pinInput)
            .setPositiveButton("Buka") { _, _ ->
                val pin = pinInput.text.toString().trim()
                if (auth.verifyPin(pin)) {
                    showUnlockedVault(context)
                } else {
                    Toast.makeText(context, "PIN salah.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Lupa PIN") { _, _ ->
                showRecoveryDialog(context, auth)
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showRecoveryDialog(context: Context, auth: StealthVaultAuthManager) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 20), dp(context, 12), dp(context, 20), dp(context, 12))
        }
        val recInput = EditText(context).apply {
            hint = "Kode Pemulihan 6-Digit"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val newPinInput = EditText(context).apply {
            hint = "PIN Baru 4-Digit"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        box.addView(recInput)
        box.addView(newPinInput)

        AlertDialog.Builder(context)
            .setTitle("Pulihkan PIN Brankas")
            .setView(box)
            .setPositiveButton("Ganti PIN") { _, _ ->
                if (auth.recoverWithCodeAndResetPin(recInput.text.toString().trim(), newPinInput.text.toString().trim())) {
                    Toast.makeText(context, "PIN berhasil diperbarui.", Toast.LENGTH_SHORT).show()
                    showUnlockedVault(context)
                } else {
                    Toast.makeText(context, "Kode pemulihan salah.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showUnlockedVault(context: Context) {
        val channels = if (NativeCore.isLoaded) {
            Channel.parseList(NativeCore.getAdultVaultChannelsJson())
        } else {
            emptyList()
        }

        val p = ThemeManager.current()
        val scroll = ScrollView(context)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 14), dp(context, 18), dp(context, 14))
        }

        if (channels.isEmpty()) {
            val emptyTv = TextView(context).apply {
                text = "Brankas 18+ masih kosong. Saluran berlabel dewasa dari impor M3U otomatis diisolasi aman ke dalam brankas ini."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            }
            col.addView(emptyTv)
        } else {
            channels.forEachIndexed { idx, ch ->
                val row = TextView(context).apply {
                    text = "${ch.name} (${ch.groupTitle})"
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setTextColor(p.textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10))
                    background = GradientDrawable().apply {
                        setColor(p.surfaceCard)
                        cornerRadius = dp(context, 8).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(context, 8) }
                    setOnClickListener {
                        context.startActivity(Intent(context, PlayerActivity::class.java).apply {
                            putExtra(PlayerActivity.EXTRA_CHANNELS_JSON, Channel.toJsonString(channels))
                            putExtra(PlayerActivity.EXTRA_START_INDEX, idx)
                        })
                    }
                }
                col.addView(row)
            }
        }
        scroll.addView(col)

        AlertDialog.Builder(context)
            .setTitle("Brankas Privasi Terbuka")
            .setView(scroll)
            .setNegativeButton("Kunci Kembali", null)
            .show()
    }
}
