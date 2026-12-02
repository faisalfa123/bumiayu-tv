package com.bumiayu.tvlauncher.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class BumiayuPalette(
    val isDark: Boolean,
    val background: Int,
    val heroStageBg: Int,
    val surfaceCard: Int,
    val surfaceCardFocused: Int,
    val drawerBg: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val focusRing: Int,
    val accentGold: Int,
    val borderSubtle: Int,
    val statusGreen: Int,
    val statusYellow: Int,
    val statusRed: Int,
    val statusGrey: Int
)

object ThemeManager {
    val ObsidianWarmCinema = BumiayuPalette(
        isDark = true,
        background = 0xFF0B0C0E.toInt(),
        heroStageBg = 0xFF14161B.toInt(),
        surfaceCard = 0xFF1C1F26.toInt(),
        surfaceCardFocused = 0xFF252A34.toInt(),
        drawerBg = 0xE60D1117.toInt(),
        textPrimary = 0xFFF8FAFC.toInt(),
        textSecondary = 0xFFCBD5E1.toInt(),
        focusRing = 0xFFF8FAFC.toInt(),
        accentGold = 0xFFF59E0B.toInt(),
        borderSubtle = 0x26FFFFFF,
        statusGreen = 0xFF22C55E.toInt(),
        statusYellow = 0xFFFACC15.toInt(),
        statusRed = 0xFFEF4444.toInt(),
        statusGrey = 0xFF94A3B8.toInt()
    )

    val DaylightWarm = BumiayuPalette(
        isDark = false,
        background = 0xFFF5F3EF.toInt(),
        heroStageBg = 0xFFEBE7DF.toInt(),
        surfaceCard = 0xFFFFFFFF.toInt(),
        surfaceCardFocused = 0xFFF8FAFC.toInt(),
        drawerBg = 0xF2F5F3EF.toInt(),
        textPrimary = 0xFF111827.toInt(),
        textSecondary = 0xFF374151.toInt(),
        focusRing = 0xFF111827.toInt(),
        accentGold = 0xFFD97706.toInt(),
        borderSubtle = 0x26000000,
        statusGreen = 0xFF16A34A.toInt(),
        statusYellow = 0xFFCA8A04.toInt(),
        statusRed = 0xFFDC2626.toInt(),
        statusGrey = 0xFF64748B.toInt()
    )

    @Volatile
    var isDarkMode: Boolean = true

    @Volatile
    var isLargeText: Boolean = false

    @Volatile
    var isClickSoundEnabled: Boolean = true

    @Volatile
    var isEnglish: Boolean = false

    fun current(): BumiayuPalette = if (isDarkMode) ObsidianWarmCinema else DaylightWarm

    fun scaledSp(baseSp: Float): Float = if (isLargeText) baseSp * 1.2f else baseSp

    private fun linearChannel(c: Int): Double {
        val v = (c and 0xFF) / 255.0
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    fun relativeLuminance(argb: Int): Double {
        val r = linearChannel(argb shr 16)
        val g = linearChannel(argb shr 8)
        val b = linearChannel(argb)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }
}
