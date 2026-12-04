package com.vertex.dm.core.common.update

import android.os.Build
import javax.inject.Inject

/** Narrow seam for the device ABI list, so unit tests can pin an ABI order. */
fun interface DeviceAbiProvider {
    fun supportedAbis(): List<String>
}

class SystemDeviceAbiProvider @Inject constructor() : DeviceAbiProvider {
    override fun supportedAbis(): List<String> = Build.SUPPORTED_ABIS.toList()
}
