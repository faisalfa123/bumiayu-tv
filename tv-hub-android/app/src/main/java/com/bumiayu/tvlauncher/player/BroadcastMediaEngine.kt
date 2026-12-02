package com.bumiayu.tvlauncher.player

import android.content.Context
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.bumiayu.tvlauncher.core.NativeCore
import com.bumiayu.tvlauncher.model.StreamSource
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

enum class QualityPreset(val label: String, val maxHeight: Int) {
    AUTO_HD720("Auto HD 720p", 720),
    FORCE_1080P("1080p Full HD", 1080),
    FORCE_720P("720p HD", 720),
    FORCE_480P("480p Hemat", 480)
}

class BroadcastMediaEngine(private val context: Context) {
    private val trackSelector = DefaultTrackSelector(context).apply {
        parameters = buildUponParameters()
            .setMaxVideoSize(1280, 720)
            .setMinVideoBitrate(0)
            .build()
    }

    private val okHttpClient: OkHttpClient by lazy { buildStreamHttpClient() }
    var player: ExoPlayer? = null
        private set

    private var loudnessEnhancer: LoudnessEnhancer? = null
    var isAudioNormalizeEnabled: Boolean = true
    var currentQuality: QualityPreset = QualityPreset.AUTO_HD720

    private fun buildStreamHttpClient(): OkHttpClient {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, trustAll, SecureRandom())
        }
        val bootstrap = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .sslSocketFactory(sslContext.socketFactory, trustAll[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .build()

        val doh = DnsOverHttps.Builder()
            .client(bootstrap)
            .url("https://1.1.1.1/dns-query".toHttpUrl())
            .bootstrapDnsHosts(InetAddress.getByName("1.1.1.1"), InetAddress.getByName("8.8.8.8"))
            .build()

        val fallbackDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return try {
                    Dns.SYSTEM.lookup(hostname)
                } catch (_: Exception) {
                    doh.lookup(hostname)
                }
            }
        }

        return bootstrap.newBuilder().dns(fallbackDns).build()
    }

    fun initPlayer(listener: Player.Listener): ExoPlayer {
        release()
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                1500,  // Fast instant start
                12000, // RAM-safe cap for 1GB Mi TV 4A
                800,
                1500
            )
            .setTargetBufferBytes(24 * 1024 * 1024)
            .build()

        val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent("BumiayuTV/3.0")

        val exo = ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                addListener(listener)
                playWhenReady = true
            }
        player = exo
        return exo
    }

    fun playSource(source: StreamSource) {
        val exo = player ?: return
        NativeCore.stopHeaderRelay()

        val targetUrl = if (source.useLocalRelay && NativeCore.isLoaded) {
            val relayed = NativeCore.startHeaderRelay(
                source.url,
                source.userAgent ?: "BumiayuTV/3.0",
                source.referer ?: ""
            )
            if (relayed.isNotBlank()) relayed else source.url
        } else {
            source.url
        }

        val mime = when {
            source.format.equals("dash", ignoreCase = true) || targetUrl.contains(".mpd", true) ->
                MimeTypes.APPLICATION_MPD
            targetUrl.contains(".m3u8", true) ->
                MimeTypes.APPLICATION_M3U8
            else -> null
        }

        val builder = MediaItem.Builder().setUri(Uri.parse(targetUrl))
        if (mime != null) builder.setMimeType(mime)

        if (!source.clearKeyId.isNullOrBlank() && !source.clearKeyValue.isNullOrBlank()) {
            val drmCfg = MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                .setLicenseUri(buildClearKeyInlineUri(source.clearKeyId, source.clearKeyValue))
                .build()
            builder.setDrmConfiguration(drmCfg)
        }

        applyQualityPreset(currentQuality)
        exo.setMediaItem(builder.build())
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun buildClearKeyInlineUri(kid: String, key: String): Uri {
        val json = """{"keys":[{"kty":"oct","k":"$key","kid":"$kid"}],"type":"temporary"}"""
        return Uri.parse("data:application/json;charset=utf-8," + Uri.encode(json))
    }

    fun applyQualityPreset(preset: QualityPreset) {
        currentQuality = preset
        val builder = trackSelector.buildUponParameters()
        when (preset) {
            QualityPreset.AUTO_HD720 -> builder.setMaxVideoSize(1280, 720).setMinVideoSize(0, 0)
            QualityPreset.FORCE_1080P -> builder.setMaxVideoSize(1920, 1080)
            QualityPreset.FORCE_720P -> builder.setMaxVideoSize(1280, 720)
            QualityPreset.FORCE_480P -> builder.setMaxVideoSize(854, 480)
        }
        trackSelector.parameters = builder.build()
    }

    fun updateAudioNormalizer(audioSessionId: Int) {
        try {
            loudnessEnhancer?.release()
            loudnessEnhancer = null
            if (isAudioNormalizeEnabled && audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                    setTargetGain(250)
                    enabled = true
                }
            }
        } catch (_: Exception) {
        }
    }

    fun release() {
        NativeCore.stopHeaderRelay()
        try {
            loudnessEnhancer?.release()
        } catch (_: Exception) {
        }
        loudnessEnhancer = null
        player?.release()
        player = null
    }
}
