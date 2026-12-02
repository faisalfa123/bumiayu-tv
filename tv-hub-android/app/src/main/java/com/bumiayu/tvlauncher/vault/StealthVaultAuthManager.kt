package com.bumiayu.tvlauncher.vault

import android.content.Context
import java.security.MessageDigest

class StealthVaultAuthManager(context: Context) {
    private val prefs = context.getSharedPreferences("bumiayu_vault_auth", Context.MODE_PRIVATE)

    fun hasPinConfigured(): Boolean = !prefs.getString("pin_hash", null).isNullOrBlank()

    fun setupPinAndRecovery(pin: String, recoveryCode6: String): Boolean {
        if (pin.length != 4 || !pin.all { it.isDigit() }) return false
        if (recoveryCode6.length != 6 || !recoveryCode6.all { it.isDigit() }) return false
        prefs.edit()
            .putString("pin_hash", sha256(pin))
            .putString("recovery_hash", sha256(recoveryCode6))
            .apply()
        return true
    }

    fun verifyPin(pin: String): Boolean {
        val stored = prefs.getString("pin_hash", null) ?: return false
        return stored == sha256(pin)
    }

    fun recoverWithCodeAndResetPin(recoveryCode6: String, newPin: String): Boolean {
        val storedRec = prefs.getString("recovery_hash", null) ?: return false
        if (storedRec != sha256(recoveryCode6)) return false
        if (newPin.length != 4 || !newPin.all { it.isDigit() }) return false
        prefs.edit().putString("pin_hash", sha256(newPin)).apply()
        return true
    }

    fun resetAllByTool() {
        prefs.edit().clear().apply()
    }

    private fun sha256(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(("bmy_salt_" + raw).toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
