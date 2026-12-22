package com.vertex.dm.core.data.conditions

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.vertex.dm.core.downloader.engine.EngineConditionsSource
import com.vertex.dm.core.downloader.model.EngineConditions
import com.vertex.dm.core.network.NetworkMonitor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/** Battery snapshot emitted by the sticky ACTION_BATTERY_CHANGED receiver. */
private data class BatterySnapshot(val percent: Int, val isCharging: Boolean)

/**
 * Combines network connectivity and battery state into a single
 * [EngineConditions] stream for the download engine.
 */
@Singleton
class DeviceConditionsMonitor @Inject constructor(
    @ApplicationContext context: Context,
    networkMonitor: NetworkMonitor,
) : EngineConditionsSource {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val conditions: StateFlow<EngineConditions> = combine(
        networkMonitor.status,
        batteryFlow(context),
    ) { network, battery ->
        EngineConditions(
            networkType = network.type,
            networkMetered = network.isMetered,
            networkRoaming = network.isRoaming,
            networkValidated = network.isInternetValidated,
            networkDataSaver = network.isDataSaverActive,
            isCharging = battery.isCharging,
            batteryPercent = battery.percent,
        )
    }.stateIn(scope, SharingStarted.Eagerly, EngineConditions())

    private fun batteryFlow(context: Context): Flow<BatterySnapshot> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                intent ?: return
                trySend(readBattery(intent))
            }
        }

        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        // ACTION_BATTERY_CHANGED is sticky: registerReceiver returns the last
        // broadcast, providing an immediate initial value without polling.
        val sticky = context.registerReceiver(receiver, filter)
        sticky?.let { trySend(readBattery(it)) }

        awaitClose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun readBattery(intent: Intent): BatterySnapshot {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else 100
        return BatterySnapshot(percent = percent, isCharging = charging)
    }
}
