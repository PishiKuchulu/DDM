package com.vertex.dm.core.common.domain

import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.common.NetworkType

/**
 * Pure decision logic: may a download run on the current network given the
 * effective policy (global setting AND per-download flags)?
 */
object NetworkPolicyEvaluator {

    sealed interface Decision {
        data object Allowed : Decision
        data class Blocked(val waitingStatus: DownloadStatus) : Decision
    }

    fun evaluate(
        globalPolicy: NetworkPolicy,
        perDownloadRequiresUnmetered: Boolean,
        network: NetworkStatus,
        honorDataSaver: Boolean = true,
    ): Decision {
        if (!network.isOnline) {
            return Decision.Blocked(DownloadStatus.WAITING_FOR_NETWORK)
        }

        if (honorDataSaver && network.isDataSaverActive && network.isMetered) {
            return Decision.Blocked(DownloadStatus.WAITING_FOR_WIFI)
        }

        if (globalPolicy == NetworkPolicy.CELLULAR_ONLY && network.type != NetworkType.CELLULAR) {
            return Decision.Blocked(DownloadStatus.WAITING_FOR_NETWORK)
        }

        val unmeteredRequired = perDownloadRequiresUnmetered ||
            globalPolicy == NetworkPolicy.UNMETERED_ONLY

        if (unmeteredRequired && network.isMetered) {
            return Decision.Blocked(DownloadStatus.WAITING_FOR_WIFI)
        }

        if (globalPolicy == NetworkPolicy.ANY_EXCEPT_ROAMING && network.isRoaming) {
            return Decision.Blocked(DownloadStatus.WAITING_FOR_NETWORK)
        }

        return Decision.Allowed
    }
}
