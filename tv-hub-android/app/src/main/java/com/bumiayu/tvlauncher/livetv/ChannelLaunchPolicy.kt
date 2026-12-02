package com.bumiayu.tvlauncher.livetv

import com.bumiayu.tvlauncher.model.SignalStatus

sealed class LaunchAction {
    object PlayImmediately : LaunchAction()
    data class ShowToast(val message: String) : LaunchAction()
    data class TryPlayWithTimeoutMs(val timeoutMs: Long) : LaunchAction()
}

object ChannelLaunchPolicy {
    const val RED_ZAP_RETRY_TIMEOUT_MS = 5000L

    fun onGridClick(status: SignalStatus): LaunchAction {
        return if (status == SignalStatus.RED) {
            LaunchAction.ShowToast("Siaran Sedang Gangguan")
        } else {
            LaunchAction.PlayImmediately
        }
    }

    fun onFullscreenZap(status: SignalStatus): LaunchAction {
        return if (status == SignalStatus.RED) {
            LaunchAction.TryPlayWithTimeoutMs(RED_ZAP_RETRY_TIMEOUT_MS)
        } else {
            LaunchAction.PlayImmediately
        }
    }
}
