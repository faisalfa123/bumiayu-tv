package com.bumiayu.tvlauncher.livetv

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.bumiayu.tvlauncher.theme.ThemeManager

class InlineQuickSearchBar(
    context: Context,
    private val onQueryChanged: (String) -> Unit
) : LinearLayout(context) {

    private var currentQuery = StringBuilder()
    private val queryLabel: TextView
    private val keysRow: LinearLayout

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    init {
        orientation = VERTICAL
        setPadding(0, dp(4), 0, dp(6))

        val topLine = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        queryLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            text = "Cari Cepat: (Pilih huruf di bawah)"
        }
        topLine.addView(queryLabel)
        addView(topLine)

        val scroller = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
        }
        keysRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, dp(6), 0, dp(2))
        }

        val tokens = listOf("Hapus", "Reset") + ('A'..'Z').map { it.toString() } + ('0'..'9').map { it.toString() }
        for (tok in tokens) {
            val btn = TextView(context).apply {
                text = tok
                isFocusable = true
                isFocusableInTouchMode = true
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                val w = if (tok.length > 1) dp(64) else dp(32)
                setPadding(dp(6), dp(5), dp(6), dp(5))
                layoutParams = LayoutParams(w, dp(32)).apply {
                    rightMargin = dp(6)
                }
                setOnClickListener {
                    when (tok) {
                        "Hapus" -> if (currentQuery.isNotEmpty()) currentQuery.deleteCharAt(currentQuery.length - 1)
                        "Reset" -> currentQuery.clear()
                        else -> currentQuery.append(tok)
                    }
                    refreshQueryUi()
                }
            }
            keysRow.addView(btn)
        }
        scroller.addView(keysRow)
        addView(scroller, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        applyTheme()
    }

    private fun refreshQueryUi() {
        val q = currentQuery.toString()
        queryLabel.text = if (q.isEmpty()) "Cari Cepat: (Pilih huruf di bawah)" else "Cari Cepat: \"$q\""
        onQueryChanged(q)
    }

    fun applyTheme() {
        val p = ThemeManager.current()
        queryLabel.setTextColor(p.textSecondary)
        val bg = GradientDrawable().apply {
            setColor(p.surfaceCard)
            cornerRadius = dp(6).toFloat()
            setStroke(dp(1), p.borderSubtle)
        }
        for (i in 0 until keysRow.childCount) {
            val tv = keysRow.getChildAt(i) as? TextView ?: continue
            tv.setTextColor(p.textPrimary)
            tv.background = bg.constantState?.newDrawable()?.mutate()
        }
    }
}
