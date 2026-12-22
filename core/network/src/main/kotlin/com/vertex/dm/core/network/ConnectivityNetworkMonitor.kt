package com.vertex.dm.core.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.core.content.ContextCompat
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.common.NetworkType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Emits connectivity snapshots. The engine pauses/resumes downloads based on
 * this stream and the active network policy.
 */
interface NetworkMonitor {
    val status: Flow<NetworkStatus>
}

@Singleton
class ConnectivityNetworkMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
) : NetworkMonitor {

    override val status: Flow<NetworkStatus> = callbackFlow {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager
        if (manager == null) {
            trySend(NetworkStatus.OFFLINE)
            awaitClose { }
            return@callbackFlow
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(currentStatus(manager))
            }

            override fun onLost(network: Network) {
                trySend(currentStatus(manager))
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(currentStatus(manager))
            }
        }

        val dataSaverReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                trySend(currentStatus(manager))
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        manager.registerNetworkCallback(request, callback)
        runCatching {
            ContextCompat.registerReceiver(
                context,
                dataSaverReceiver,
                IntentFilter(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        trySend(currentStatus(manager))

        awaitClose {
            runCatching { manager.unregisterNetworkCallback(callback) }
            runCatching { context.unregisterReceiver(dataSaverReceiver) }
        }
    }.distinctUntilChanged()

    private fun currentStatus(manager: ConnectivityManager): NetworkStatus {
        val network = manager.activeNetwork ?: return NetworkStatus.OFFLINE
        val caps = manager.getNetworkCapabilities(network) ?: return NetworkStatus.OFFLINE

        val type = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> NetworkType.VPN
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkType.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkType.ETHERNET
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> NetworkType.BLUETOOTH
            else -> NetworkType.NONE
        }
        val dataSaver = runCatching {
            manager.isActiveNetworkMetered &&
                manager.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        }.getOrDefault(false)
        return NetworkStatus(
            type = type,
            isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            isRoaming = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
            isInternetValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            isDataSaverActive = dataSaver,
        )
    }
}
