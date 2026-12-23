package com.arcadelabs.synapse.features.devices.ui

import com.arcadelabs.synapse.core.domain.models.Device
import com.arcadelabs.synapse.core.domain.models.DeviceConnection
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DevicePresenceTest {
    @Test
    fun missingMetricsUseCurrentPresenceButNeverOverridePauseOrDisconnect() {
        val peer = Device("pc", online = true)
        assertTrue(peer.isConnected(null))
        assertFalse(peer.isConnected(DeviceConnection(connected = false)))
        assertFalse(peer.copy(paused = true).isConnected(DeviceConnection(connected = true)))
        assertFalse(peer.copy(online = false).isConnected(null))
        assertFalse(Device("unknown").isConnected(null))
    }
}
