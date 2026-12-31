package com.arcadelabs.synapse.features.dashboard.ui

import com.arcadelabs.synapse.core.network.SynapseApiClient
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.TimeSource

internal data class DashboardTotals(
    val files: Long = 0,
    val directories: Long = 0,
    val bytes: Long = 0,
    val activity: Int = 0
)

// One cache per status view model. The visible dashboard owns the polling coroutine.
internal class DashboardMetrics(private val api: SynapseApiClient) {
    private val current = MutableStateFlow(DashboardTotals())
    val totals = current.asStateFlow()
    private var identity: Triple<String, List<String>, Boolean>? = null
    private var refreshed: TimeSource.Monotonic.ValueTimeMark? = null

    suspend fun observe(device: String, ids: List<String>, includeActivity: Boolean) {
        val key = Triple(device, ids, includeActivity)
        if (identity != key) {
            identity = key
            refreshed = null
            current.value = DashboardTotals()
        }
        if (ids.isEmpty()) return
        val interval = if (includeActivity) 5000L else 3000L
        while (currentCoroutineContext().isActive) {
            refreshed?.let { delay(interval - it.elapsedNow().inWholeMilliseconds) }
            val previous = current.value
            val next = withContext(Dispatchers.Default) {
                val activity = if (includeActivity) async {
                    try {
                        api.getEvents(since = 0, limit = 100).count { it.type == "ItemFinished" }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) { previous.activity }
                } else null
                val statuses = ids.chunked(4).flatMap { batch ->
                    batch.map { id ->
                        async {
                            try { api.dbStatus(id) }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { null }
                        }
                    }.awaitAll()
                }.filterNotNull()
                // A failed folder request should not make the total appear to shrink.
                val totals = if (statuses.size == ids.size) DashboardTotals(
                    files = statuses.sumOf { it.localFiles.toLong() },
                    directories = statuses.sumOf { it.localDirectories.toLong() },
                    bytes = statuses.sumOf { it.localBytes }
                ) else previous
                totals.copy(activity = activity?.await() ?: 0)
            }
            current.value = next
            refreshed = TimeSource.Monotonic.markNow()
        }
    }
}
