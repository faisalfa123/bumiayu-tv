package com.bumiayu.tvlauncher.voice

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bumiayu.tvlauncher.MainActivity
import com.bumiayu.tvlauncher.theme.ThemeManager

class YouTubeVoiceBridgeActivity : Activity() {

    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var statusTv: TextView
    private lateinit var inputBox: EditText

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = ThemeManager.current()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xE60B0C0E.toInt())
            setPadding(dp(48), dp(36), dp(48), dp(36))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(24), dp(28), dp(24))
            background = GradientDrawable().apply {
                setColor(p.surfaceCard)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(2), p.accentGold)
            }
        }

        statusTv = TextView(this).apply {
            text = "Bicara untuk cari di YouTube..."
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(14))
        }

        inputBox = EditText(this).apply {
            hint = "Atau ketik kata kunci pencarian YouTube"
            setTextColor(p.textPrimary)
            setHintTextColor(p.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), 0, 0)
        }
        val searchBtn = TextView(this).apply {
            text = "Cari di YouTube"
            isFocusable = true
            isFocusableInTouchMode = true
            setTextColor(p.background)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply {
                setColor(p.accentGold)
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener {
                val q = inputBox.text.toString().trim()
                if (q.isNotEmpty()) launchTizenTubeSearch(q)
            }
        }
        val retryMicBtn = TextView(this).apply {
            text = "Ulangi Suara"
            isFocusable = true
            isFocusableInTouchMode = true
            setTextColor(p.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply {
                setColor(p.heroStageBg)
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(12) }
            setOnClickListener { startListening() }
        }

        btnRow.addView(searchBtn)
        btnRow.addView(retryMicBtn)
        card.addView(statusTv)
        card.addView(inputBox)
        card.addView(btnRow)
        root.addView(card, LinearLayout.LayoutParams(dp(560), ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        startListening()
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusTv.text = "Ketik pencarian untuk YouTube:"
            inputBox.requestFocus()
            return
        }
        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        statusTv.text = "Silakan bicara sekarang..."
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        statusTv.text = "Memproses suara..."
                    }
                    override fun onError(error: Int) {
                        statusTv.text = "Suara tidak terdengar. Silakan ketik atau ulangi:"
                    }
                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val query = matches?.firstOrNull()?.trim().orEmpty()
                        if (query.isNotEmpty()) {
                            launchTizenTubeSearch(query)
                        } else {
                            statusTv.text = "Silakan ketik kata kunci:"
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            statusTv.text = "Ketik kata kunci pencarian YouTube:"
        }
    }

    private fun launchTizenTubeSearch(query: String) {
        val searchUri = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
        val intent = Intent(Intent.ACTION_VIEW, searchUri).apply {
            setPackage(MainActivity.TIZENTUBE_PKG)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            val fallback = packageManager.getLeanbackLaunchIntentForPackage(MainActivity.TIZENTUBE_PKG)
            if (fallback != null) {
                startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                Toast.makeText(this, "YouTube (TizenTube) belum terpasang", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
    }
}
