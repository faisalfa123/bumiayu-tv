package com.bumiayu.tvlauncher.core

object NativeCore {
    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("bumiayu_core")
            isLoaded = true
        } catch (_: UnsatisfiedLinkError) {
            isLoaded = false
        }
    }

    external fun initCore(cacheDir: String, encryptedCatalogBytes: ByteArray): Boolean
    external fun updateCloudCatalog(encryptedOrJsonBytes: ByteArray): Boolean
    external fun getChannelsJson(category: String, searchQuery: String): String
    external fun getAdultVaultChannelsJson(): String
    external fun importM3uAndPersist(rawM3u: String): String
    external fun parseM3uPlaylist(rawM3u: String): String
    external fun probeBatchJson(channelIdsJson: String, isNetworkOnline: Boolean): String
    external fun startHeaderRelay(targetUrl: String, userAgent: String, referer: String): String
    external fun stopHeaderRelay()
}
