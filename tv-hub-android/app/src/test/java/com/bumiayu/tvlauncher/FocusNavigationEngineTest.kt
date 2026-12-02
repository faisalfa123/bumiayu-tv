package com.bumiayu.tvlauncher

import android.view.KeyEvent
import com.bumiayu.tvlauncher.ui.FocusNavigationEngine
import com.bumiayu.tvlauncher.ui.FocusZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusNavigationEngineTest {
    @Test
    fun upFromBottomShelfMovesToPreviousShelfNotTopBar() {
        val engine = FocusNavigationEngine(shelves = listOf(4, 11, 3))
        val next = engine.move(
            currentZone = FocusZone.SHELF,
            shelfIdx = 2,
            itemIdx = 1,
            key = KeyEvent.KEYCODE_DPAD_UP
        )
        assertEquals(FocusZone.SHELF, next.position.zone)
        assertEquals(1, next.position.shelfIdx)
        assertEquals(1, next.position.itemIdx)
    }

    @Test
    fun rightAtEndOfShelfBouncesWithoutWrapping() {
        val engine = FocusNavigationEngine(shelves = listOf(4, 11))
        val next = engine.move(
            currentZone = FocusZone.SHELF,
            shelfIdx = 0,
            itemIdx = 3,
            key = KeyEvent.KEYCODE_DPAD_RIGHT
        )
        assertTrue(next.edgeBounced)
        assertEquals(3, next.position.itemIdx)
        assertEquals(0, next.position.shelfIdx)
    }
}
