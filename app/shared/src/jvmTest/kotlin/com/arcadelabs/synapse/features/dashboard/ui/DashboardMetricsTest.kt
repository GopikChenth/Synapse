package com.arcadelabs.synapse.features.dashboard.ui

import com.arcadelabs.synapse.core.domain.models.FolderDbStatus
import com.arcadelabs.synapse.core.network.MockSynapseApiClient
import com.arcadelabs.synapse.core.network.SynapseApiClient
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.test.Test
import kotlin.test.assertEquals

class DashboardMetricsTest {
    @Test
    fun reentryReusesExactTotalsAndChangingFoldersInvalidatesThem() = runBlocking {
        val calls = AtomicInteger()
        val api = object : SynapseApiClient by MockSynapseApiClient() {
            override suspend fun dbStatus(folderId: String): FolderDbStatus {
                calls.incrementAndGet()
                return FolderDbStatus(localBytes = 16777217L, localFiles = 1, localDirectories = 2)
            }
        }
        val metrics = DashboardMetrics(api)
        val ids = listOf("a", "b")
        suspend fun visit(folders: List<String>) {
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                metrics.observe("device", folders, false)
            }
            try {
                withTimeout(5000) { metrics.totals.first { it.files == folders.size.toLong() } }
            } finally { job.cancelAndJoin() }
        }
        visit(ids)
        visit(ids)
        assertEquals(DashboardTotals(2, 4, 33554434), metrics.totals.value)
        assertEquals(2, calls.get())
        visit(listOf("a"))
        assertEquals(3, calls.get())
        visit(emptyList())
        assertEquals(DashboardTotals(), metrics.totals.value)
    }
}
