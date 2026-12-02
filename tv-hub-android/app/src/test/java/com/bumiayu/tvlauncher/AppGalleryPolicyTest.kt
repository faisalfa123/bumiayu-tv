package com.bumiayu.tvlauncher.test

import com.bumiayu.tvlauncher.apps.AppGalleryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGalleryPolicyTest {
    @Test
    fun rebrandsTizenTubeAndAptoideAndProtectsFromUninstall() {
        assertEquals("YouTube", AppGalleryPolicy.displayNameForPackage(AppGalleryPolicy.TIZENTUBE_PKG, "TizenTube Cobalt"))
        assertEquals("Store TV", AppGalleryPolicy.displayNameForPackage(AppGalleryPolicy.APTOIDE_TV_PKG, "Aptoide TV"))
        assertEquals("Netflix", AppGalleryPolicy.displayNameForPackage("com.netflix.ninja", "Netflix"))

        assertFalse(AppGalleryPolicy.canUninstallPackage(AppGalleryPolicy.TIZENTUBE_PKG))
        assertFalse(AppGalleryPolicy.canUninstallPackage(AppGalleryPolicy.APTOIDE_TV_PKG))
        assertTrue(AppGalleryPolicy.canUninstallPackage("com.netflix.ninja"))
    }
}
