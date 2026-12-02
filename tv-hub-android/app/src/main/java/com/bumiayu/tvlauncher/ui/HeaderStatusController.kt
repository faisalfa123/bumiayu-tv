package com.bumiayu.tvlauncher.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

data class HeaderStatusSnapshot(
    val dateLabel: String,
    val timeLabel: String,
    val isOnline: Boolean,
    val weatherLabel: String?
)

class HeaderStatusController(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var timeOffsetMs: Long = 0L

    @Volatile
    private var cachedWeather: String? = null

    @Volatile
    private var lastWeatherFetchMs: Long = 0L

    fun isNetworkOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    }

    fun getCurrentSnapshot(isEnglish: Boolean): HeaderStatusSnapshot {
        val now = Date(System.currentTimeMillis() + timeOffsetMs)
        val locale = if (isEnglish) Locale.ENGLISH else Locale("id", "ID")
        val dateFmt = SimpleDateFormat("EEE, dd MMM", locale)
        val timeFmt = SimpleDateFormat("HH:mm", locale)
        val tz = TimeZone.getDefault()
        val rawOffsetHours = tz.rawOffset / 3600000
        val tzTag = when (rawOffsetHours) {
            7 -> "WIB"
            8 -> "WITA"
            9 -> "WIT"
            else -> tz.getDisplayName(false, TimeZone.SHORT, locale)
        }
        val online = isNetworkOnline()
        val weather = if (online) cachedWeather else null

        return HeaderStatusSnapshot(
            dateLabel = dateFmt.format(now),
            timeLabel = "${timeFmt.format(now)} $tzTag",
            isOnline = online,
            weatherLabel = weather
        )
    }

    fun refreshTimeAndWeatherAsync(isEnglish: Boolean, onUpdated: () -> Unit) {
        if (!isNetworkOnline()) {
            cachedWeather = null
            return
        }
        val nowMs = System.currentTimeMillis()
        if (cachedWeather != null && (nowMs - lastWeatherFetchMs) < 30 * 60 * 1000L) {
            return
        }
        executor.execute {
            syncClockFromHttpDate()
            fetchRealLocationWeather(isEnglish)
            lastWeatherFetchMs = System.currentTimeMillis()
            onUpdated()
        }
    }

    private fun syncClockFromHttpDate() {
        try {
            val conn = (URL("https://clients3.google.com/generate_204").openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 3500
                readTimeout = 3500
            }
            val serverDate = conn.date
            conn.disconnect()
            if (serverDate > 1700000000000L) {
                timeOffsetMs = serverDate - System.currentTimeMillis()
            }
        } catch (_: Exception) {
        }
    }

    private fun fetchRealLocationWeather(isEnglish: Boolean) {
        try {
            val geoConn = (URL("https://ipwho.is/").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
            }
            val geoJson = geoConn.inputStream.bufferedReader().use { it.readText() }
            geoConn.disconnect()
            val geo = JSONObject(geoJson)
            if (!geo.optBoolean("success", true)) return
            val lat = geo.optDouble("latitude", Double.NaN)
            val lon = geo.optDouble("longitude", Double.NaN)
            val city = geo.optString("city", "").trim()
            if (lat.isNaN() || lon.isNaN()) return

            val wxUrl = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code"
            val wxConn = (URL(wxUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
            }
            val wxJson = wxConn.inputStream.bufferedReader().use { it.readText() }
            wxConn.disconnect()
            val current = JSONObject(wxJson).optJSONObject("current") ?: return
            val temp = current.optDouble("temperature_2m", Double.NaN)
            val code = current.optInt("weather_code", 0)
            if (temp.isNaN()) return

            val cond = weatherCodeText(code, isEnglish)
            val tempRounded = Math.round(temp).toInt()
            cachedWeather = if (city.isNotEmpty()) "$city $cond ${tempRounded}°C" else "$cond ${tempRounded}°C"
        } catch (_: Exception) {
        }
    }

    private fun weatherCodeText(code: Int, isEnglish: Boolean): String {
        return if (isEnglish) {
            when (code) {
                0 -> "Clear"
                1, 2, 3 -> "Cloudy"
                45, 48 -> "Fog"
                in 51..67 -> "Rain"
                in 80..99 -> "Storm"
                else -> "Fair"
            }
        } else {
            when (code) {
                0 -> "Cerah"
                1, 2, 3 -> "Berawan"
                45, 48 -> "Berkabut"
                in 51..67 -> "Hujan"
                in 80..99 -> "Hujan Petir"
                else -> "Cerah"
            }
        }
    }
}
