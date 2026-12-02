package com.bumiayu.tvlauncher.apps

object AppGalleryPolicy {
    const val TIZENTUBE_PKG = "io.gh.reisxd.tizentube.cobalt"
    const val APTOIDE_TV_PKG = "cm.aptoide.pt.tv"
    const val APTOIDE_TV_PKG_ALT = "cm.aptoidetv.pt"

    fun isStoreTvPackage(packageName: String): Boolean {
        return packageName == APTOIDE_TV_PKG || packageName == APTOIDE_TV_PKG_ALT
    }

    fun displayNameForPackage(packageName: String, originalLabel: String): String {
        return when {
            packageName == TIZENTUBE_PKG -> "YouTube"
            isStoreTvPackage(packageName) -> "Store TV"
            else -> originalLabel
        }
    }

    fun canUninstallPackage(packageName: String): Boolean {
        return packageName != TIZENTUBE_PKG && !isStoreTvPackage(packageName)
    }
}
