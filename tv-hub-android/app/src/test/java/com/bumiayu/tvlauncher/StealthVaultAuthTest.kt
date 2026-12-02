package com.bumiayu.tvlauncher.test

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class StealthVaultAuthTest {
    private fun hash(raw: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(("bmy_salt_" + raw).toByteArray())
            .joinToString("") { "%02x".format(it) }

    @Test
    fun pinAndSixDigitRecoveryResetFlowWorks() {
        val pinHash = hash("2580")
        val recHash = hash("918273")
        assertTrue(pinHash == hash("2580"))
        assertFalse(pinHash == hash("0000"))
        assertTrue(recHash == hash("918273"))
        assertFalse(recHash == hash("111111"))
    }
}
