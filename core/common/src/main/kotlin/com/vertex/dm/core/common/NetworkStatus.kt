package com.vertex.dm.core.common

/**
 * Transport of the currently active (default) network.
 */
enum class NetworkType { WIFI, CELLULAR, ETHERNET, BLUETOOTH, VPN, NONE }

/**
 * Snapshot of device connectivity, emitted by the network monitor.
 *
 * @param type transport of the active network.
 * @param isMetered true when the network is metered (usually cellular).
 * @param isRoaming true when the device is roaming on cellular.
 * @param isInternetValidated true when the OS considers the network usable for internet.
 */
data class NetworkStatus(
    val type: NetworkType,
    val isMetered: Boolean,
    val isRoaming: Boolean,
    val isInternetValidated: Boolean,
    val isDataSaverActive: Boolean = false,
) {
    val isOnline: Boolean get() = type != NetworkType.NONE && isInternetValidated

    companion object {
        val OFFLINE = NetworkStatus(
            type = NetworkType.NONE,
            isMetered = false,
            isRoaming = false,
            isInternetValidated = false,
            isDataSaverActive = false,
        )
    }
}

/**
 * Per-download or global network policy.
 */
enum class NetworkPolicy {
    /** Download on any available network. */
    ANY,

    /** Download over unmetered networks only (Wi-Fi / Ethernet). */
    UNMETERED_ONLY,

    /** Download on any network but pause while roaming. */
    ANY_EXCEPT_ROAMING,

    /** Download over cellular networks only. */
    CELLULAR_ONLY,
}
