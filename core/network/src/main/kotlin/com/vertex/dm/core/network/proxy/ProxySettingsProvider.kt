package com.vertex.dm.core.network.proxy

import com.vertex.dm.core.common.ProxySettings
import kotlinx.coroutines.flow.StateFlow

/**
 * Live provider of the persisted proxy configuration. Implemented in the data
 * layer on top of DataStore; core:network only sees this interface so the
 * HTTP stack stays free of persistence dependencies.
 */
interface ProxySettingsProvider {
    val settings: StateFlow<ProxySettings>
}
