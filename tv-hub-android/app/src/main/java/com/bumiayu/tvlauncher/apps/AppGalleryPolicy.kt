package com.bumiayu.tvlauncher.apps

object AppGalleryPolicy {
    const val TIZENTUBE_PKG = "io.gh.reisxd.tizentube.cobalt"
    const val APTOIDE_TV_PKG = "cm.aptoide.pt.tv"

    fun displayNameForPackage(packageName: String, originalLabel: String): String {
        return when (packageName) {
            TIZENTUBE_PKG -> "YouTube"
            APTOIDE_TV_PKG -> "Store TV"
            else -> originalLabel
        }
    }

    fun canUninstallPackage(packageName: String): Boolean {
        return packageName != TIZENTUBE_PKG && packageName != APTOIDE_TV_PKG
    }
}
