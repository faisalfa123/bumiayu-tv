package com.bumiayu.tvlauncher.ui

import android.view.KeyEvent

enum class FocusZone {
    TOP_TABS,
    SUBFILTER,
    SHELF
}

data class FocusPosition(
    val zone: FocusZone,
    val shelfIdx: Int,
    val itemIdx: Int
)

data class FocusMoveResult(
    val position: FocusPosition,
    val edgeBounced: Boolean
)

class FocusNavigationEngine(
    private val tabCount: Int = 4,
    private val subfilterCount: Int = 0,
    private val shelves: List<Int>,
    private val shelfColumns: List<Int> = shelves.map { it }
) {
    fun move(
        currentZone: FocusZone,
        shelfIdx: Int,
        itemIdx: Int,
        key: Int,
        activeTabIdx: Int = 0
    ): FocusMoveResult {
        return when (currentZone) {
            FocusZone.TOP_TABS -> moveInTopTabs(itemIdx, key)
            FocusZone.SUBFILTER -> moveInSubfilter(itemIdx, key, activeTabIdx)
            FocusZone.SHELF -> moveInShelves(shelfIdx, itemIdx, key, activeTabIdx)
        }
    }

    private fun moveInTopTabs(idx: Int, key: Int): FocusMoveResult {
        return when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (idx + 1 < tabCount) {
                    FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, idx + 1), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, idx), true)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (idx - 1 >= 0) {
                    FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, idx - 1), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, idx), true)
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (subfilterCount > 0) {
                    FocusMoveResult(FocusPosition(FocusZone.SUBFILTER, 0, 0), false)
                } else if (shelves.isNotEmpty() && shelves[0] > 0) {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, 0, 0), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, idx), true)
                }
            }
            else -> FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, idx), false)
        }
    }

    private fun moveInSubfilter(idx: Int, key: Int, activeTabIdx: Int): FocusMoveResult {
        return when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (idx + 1 < subfilterCount) {
                    FocusMoveResult(FocusPosition(FocusZone.SUBFILTER, 0, idx + 1), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.SUBFILTER, 0, idx), true)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (idx - 1 >= 0) {
                    FocusMoveResult(FocusPosition(FocusZone.SUBFILTER, 0, idx - 1), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.SUBFILTER, 0, idx), true)
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, activeTabIdx.coerceIn(0, tabCount - 1)), false)
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (shelves.isNotEmpty() && shelves[0] > 0) {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, 0, 0), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.SUBFILTER, 0, idx), true)
                }
            }
            else -> FocusMoveResult(FocusPosition(FocusZone.SUBFILTER, 0, idx), false)
        }
    }

    private fun moveInShelves(shelfIdx: Int, itemIdx: Int, key: Int, activeTabIdx: Int): FocusMoveResult {
        if (shelfIdx !in shelves.indices) {
            return FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, activeTabIdx), true)
        }
        val count = shelves[shelfIdx]
        val cols = shelfColumns.getOrElse(shelfIdx) { count }.coerceAtLeast(1)

        return when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (itemIdx + 1 < count) {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx, itemIdx + 1), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx, itemIdx), true)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (itemIdx - 1 >= 0) {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx, itemIdx - 1), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx, itemIdx), true)
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (itemIdx + cols < count) {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx, itemIdx + cols), false)
                } else if (shelfIdx + 1 < shelves.size && shelves[shelfIdx + 1] > 0) {
                    val nextCount = shelves[shelfIdx + 1]
                    val col = itemIdx % cols
                    val target = col.coerceAtMost(nextCount - 1)
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx + 1, target), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx, itemIdx), true)
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (itemIdx - cols >= 0) {
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx, itemIdx - cols), false)
                } else if (shelfIdx > 0) {
                    val prevCount = shelves[shelfIdx - 1]
                    val prevCols = shelfColumns.getOrElse(shelfIdx - 1) { prevCount }.coerceAtLeast(1)
                    val lastRowStart = ((prevCount - 1) / prevCols) * prevCols
                    val target = (lastRowStart + (itemIdx % cols)).coerceAtMost(prevCount - 1)
                    FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx - 1, target), false)
                } else if (subfilterCount > 0) {
                    FocusMoveResult(FocusPosition(FocusZone.SUBFILTER, 0, 0), false)
                } else {
                    FocusMoveResult(FocusPosition(FocusZone.TOP_TABS, 0, activeTabIdx.coerceIn(0, tabCount - 1)), false)
                }
            }
            else -> FocusMoveResult(FocusPosition(FocusZone.SHELF, shelfIdx, itemIdx), false)
        }
    }
}
