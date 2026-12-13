package com.arcadelabs.synapse.features.status.ui

import com.arcadelabs.synapse.core.domain.models.SystemStatus
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class EngineMetricsTest {
    @Test
    fun readsNativeEngineMetrics() {
        val status = Json.decodeFromString<SystemStatus>(
            """{"uptime_seconds":7260,"peer_count":3,"monitored_folders_count":4,"pending_conflicts_count":2}"""
        )
        assertEquals("2h 1m", engineUptime(status.uptime))
        assertEquals(3, status.numConnected)
        assertEquals(4, status.numFolders)
        assertEquals(2, status.pendingConflicts)
        assertEquals("1d 0h", engineUptime(86400))
    }
}
