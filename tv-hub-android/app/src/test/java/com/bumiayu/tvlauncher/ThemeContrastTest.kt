package com.bumiayu.tvlauncher

import com.bumiayu.tvlauncher.theme.ThemeManager
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test
    fun obsidianAndDaylightThemesMeetWcagAa() {
        val dark = ThemeManager.ObsidianWarmCinema
        assertTrue(ThemeManager.contrastRatio(dark.textPrimary, dark.background) >= 4.5)
        assertTrue(ThemeManager.contrastRatio(dark.textPrimary, dark.surfaceCard) >= 4.5)
        assertTrue(ThemeManager.contrastRatio(dark.textSecondary, dark.surfaceCard) >= 4.5)

        val light = ThemeManager.DaylightWarm
        assertTrue(ThemeManager.contrastRatio(light.textPrimary, light.background) >= 4.5)
        assertTrue(ThemeManager.contrastRatio(light.textPrimary, light.surfaceCard) >= 4.5)
        assertTrue(ThemeManager.contrastRatio(light.textSecondary, light.surfaceCard) >= 4.5)
    }
}
