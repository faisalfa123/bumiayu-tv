package com.bumiayu.tvlauncher.test

import com.bumiayu.tvlauncher.livetv.ChannelLaunchPolicy
import com.bumiayu.tvlauncher.livetv.LaunchAction
import com.bumiayu.tvlauncher.model.SignalStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelLaunchPolicyTest {
    @Test
    fun redChannelGridBlocksWhileZappingRetriesFiveSeconds() {
        assertEquals(
            LaunchAction.ShowToast("Siaran Sedang Gangguan"),
            ChannelLaunchPolicy.onGridClick(SignalStatus.RED)
        )
        assertEquals(
            LaunchAction.TryPlayWithTimeoutMs(5000L),
            ChannelLaunchPolicy.onFullscreenZap(SignalStatus.RED)
        )
        assertEquals(
            LaunchAction.PlayImmediately,
            ChannelLaunchPolicy.onGridClick(SignalStatus.GREEN)
        )
        assertEquals(
            LaunchAction.PlayImmediately,
            ChannelLaunchPolicy.onGridClick(SignalStatus.YELLOW)
        )
    }
}
