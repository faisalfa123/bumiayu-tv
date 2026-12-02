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
    private val keyButtons = mutableListOf<TextView>()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    init {
        orientation = VERTICAL
        setPadding(0, dp(2), 0, dp(4))

        queryLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            text = "Cari Cepat: (Pilih huruf di bawah)"
        }
        addView(queryLabel)

        val row1Tokens = listOf("Hapus", "Reset") + ('A'..'P').map { it.toString() }
        val row2Tokens = ('Q'..'Z').map { it.toString() } + ('0'..'9').map { it.toString() }

        addView(buildKeyRow(row1Tokens))
        addView(buildKeyRow(row2Tokens))
        applyTheme()
    }

    private fun buildKeyRow(tokens: List<String>): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, dp(4), 0, dp(2))
        }
        for (tok in tokens) {
            val btn = TextView(context).apply {
                text = tok
                isFocusable = true
                isFocusableInTouchMode = true
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                val w = if (tok.length > 1) dp(56) else dp(30)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                layoutParams = LayoutParams(w, dp(28)).apply {
                    rightMargin = dp(4)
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
            keyButtons.add(btn)
            row.addView(btn)
        }
        return row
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
        for (tv in keyButtons) {
            tv.setTextColor(p.textPrimary)
            tv.background = bg.constantState?.newDrawable()?.mutate()
        }
    }
}
