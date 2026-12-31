package com.arcadelabs.synapse.core.network

import com.arcadelabs.synapse.core.domain.models.*
import com.arcadelabs.synapse.core.prefs.PreferencesHelper
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

open class SynapseException(message: String, cause: Throwable? = null) : Exception(message, cause)
class ApiKeyNotConfiguredException(message: String) : SynapseException(message)
class SynapseUnauthorizedException(message: String, cause: Throwable? = null) : SynapseException(message, cause)
class SynapseNotFoundException(message: String, cause: Throwable? = null) : SynapseException(message, cause)
class SynapseApiException(message: String, cause: Throwable? = null) : SynapseException(message, cause)
class SynapseTimeoutException(message: String, cause: Throwable? = null) : SynapseException(message, cause)

/**
 * Thread-safe API client interface for Synapse.
 * All functions are non-blocking and safe to be called from any coroutine context (including the Main dispatcher).
 */
interface SynapseApiClient {
    /**
     * Retrieves the current system status and resource usage.
     */
    suspend fun systemStatus(): SystemStatus

    /**
     * Retrieves the running Synapse version information.
     */
    suspend fun systemVersion(): SystemVersion

    /**
     * Retrieves the entire current Synapse configuration.
     */
    suspend fun systemConfig(): EngineConfig

    suspend fun pairedDevices(): List<Device> = systemConfig().devices

    /**
     * Retrieves the raw JSON configuration as a string.
     */
    suspend fun rawSystemConfig(): String

    /**
     * Overwrites the entire JSON configuration with the provided string.
     */
    suspend fun updateRawSystemConfig(configJson: String)

    /**
     * Updates the Synapse configuration with the fields modeled in [EngineConfig].
     * Preserves unmodeled fields from the current server configuration.
     */
    suspend fun saveFolder(folder: Folder) {
        val config = systemConfig()
        updateSystemConfig(config.copy(folders = config.folders.filterNot { it.id == folder.id } + folder))
    }

    suspend fun updateSystemConfig(config: EngineConfig)

    suspend fun saveDevice(device: Device, sharedFolderIds: List<String>): DeviceSaveResult {
        val id = device.deviceID.normalizeDeviceId()
        val config = systemConfig()
        val existing = config.devices.find { it.deviceID.normalizeDeviceId() == id }
        val updated = if (existing == null) device else existing.copy(
            name = device.name,
            addresses = device.addresses,
            paused = device.paused,
            introducer = device.introducer
        )
        val folders = config.folders.map { folder ->
            val ref = folder.devices.firstOrNull { it.deviceID.normalizeDeviceId() == id }
            when {
                folder.id in sharedFolderIds && ref == null ->
                    folder.copy(devices = folder.devices + FolderDeviceReference(updated.deviceID))
                folder.id !in sharedFolderIds && ref != null ->
                    folder.copy(devices = folder.devices.filterNot { it.deviceID.normalizeDeviceId() == id })
                else -> folder
            }
        }
        updateSystemConfig(config.copy(
            folders = folders,
            devices = config.devices.filterNot { it.deviceID.normalizeDeviceId() == id } + updated
        ))
        return DeviceSaveResult.SAVED
    }

    /**
     * Retrieves database status metrics for the specified folder.
     */
    suspend fun dbStatus(folderId: String): FolderDbStatus

    /**
     * Retrieves connection status information for all configured devices.
     */
    suspend fun systemConnections(): ConnectionsResponse

    /**
     * Retrieves the synchronization completion status for a specific device and folder.
     */
    suspend fun dbCompletion(deviceId: String, folderId: String): DeviceCompletion

    /**
     * Retrieves the running log messages from the system.
     */
    suspend fun systemLog(): SystemLog

    /**
     * Pauses communication with the specified device.
     * @return the [HttpResponse] from the server.
     */
    suspend fun pauseDevice(deviceId: String): HttpResponse

    /**
     * Resumes communication with the specified device.
     * @return the [HttpResponse] from the server.
     */
    suspend fun resumeDevice(deviceId: String): HttpResponse

    /**
     * Pauses or resumes synchronization for the specified folder.
     * Uses PATCH /rest/config/folders/{id} — the ONLY correct folder endpoint.
     * NOTE: /rest/system/pause and /rest/system/resume are DEVICE-ONLY endpoints;
     * passing a 'folder' param to them is silently ignored by Synapse.
     * @param paused true to pause, false to resume.
     */
    suspend fun setFolderPaused(folderId: String, paused: Boolean): HttpResponse

    /**
     * Restarts the Synapse daemon.
     * @return the [HttpResponse] from the server.
     */
    suspend fun restart(): HttpResponse

    /**
     * Shuts down the Synapse daemon.
     * @return the [HttpResponse] from the server.
     */
    suspend fun shutdown(): HttpResponse

    /**
     * Rescans the specified folder, or every configured folder if null
     * (one POST /rest/db/scan?folder=<id> per folder; the engine rejects a scan without a folder).
     */
    suspend fun scan(folderId: String? = null): HttpResponse

    /**
     * Retrieves recent events from the Synapse daemon.
     */
    suspend fun getEvents(since: Int = 0, limit: Int = 100): List<Event>

    /**
     * Registers a new folder through the engine's create route (POST /rest/system/folders),
     * which also indexes it and starts watching it. Returns false if the engine does not
     * offer that route (legacy engine) or rejects the request.
     */
    suspend fun registerFolder(folderId: String, path: String): Boolean

    /**
     * Removes a single folder from the Synapse configuration by ID.
     * Uses DELETE /rest/config/folders/{id} — no restart required.
     */
    suspend fun deleteFolder(folderId: String)

    /**
     * Removes a single device from the Synapse configuration by ID.
     * Uses DELETE /rest/config/devices/{id} — no restart required.
     */
    suspend fun deleteDevice(deviceId: String)

    /**
     * Retrieves the map of pending remote devices that have requested a connection.
     */
    suspend fun getPendingDevices(): Map<String, PendingDevice>

    /**
     * Dismisses the pending connection request from the specified device.
     */
    suspend fun dismissPendingDevice(deviceId: String): HttpResponse

    /**
     * Directly accepts a pending device pairing request into the cluster.
     */
    suspend fun acceptPendingDevice(deviceId: String): Boolean

    /**
     * Retrieves the map of pending folder shares offered by remote devices.
     */
    suspend fun getPendingFolders(): Map<String, PendingFolderOffer>

    /**
     * Dismisses/rejects the pending folder share request.
     */
    suspend fun dismissPendingFolder(
        folderId: String,
        deviceId: String = "",
        label: String = "",
        time: String = ""
    ): HttpResponse

    /**
     * Directly accepts a pending folder share request into the cluster.
     */
    suspend fun acceptPendingFolder(folderId: String, deviceId: String, localPath: String): Boolean

    /**
     * Retrieves the list of files in virtual quarantine / conflict state.
     */
    suspend fun getDeletionRecoveries(): List<CoreDeletionRecovery> = emptyList()
    suspend fun undoDeletion(id: String): Unit = error("Deletion recovery is unavailable")
    suspend fun conflictPolicies(): Map<String, String> = emptyMap()
    suspend fun setConflictPolicy(folderId: String, policy: String): Unit = error("Update Synaptic Core to set folder defaults.")
    suspend fun resolveFolderConflicts(folderId: String, ids: List<String>, action: CoreResolveAction, deletionGroup: Boolean = false): Int =
        error("Update Synaptic Core to apply a folder action.")
    suspend fun getConflicts(): List<CoreQuarantineConflict>

    /**
     * Computes or fetches the 3-way diff for a quarantined conflict.
     */
    suspend fun getConflictDiff(conflictId: String): CoreDiffResponse

    /**
     * Resolves a quarantined conflict with the chosen action policy.
     */
    suspend fun resolveConflict(conflictId: String, request: CoreResolveRequest): Boolean

    /**
     * Ignores a quarantined conflict.
     */
    suspend fun ignoreConflict(conflictId: String): Boolean

    /**
     * Reopens an ignored conflict back to pending.
     */
    suspend fun reopenConflict(conflictId: String): Boolean

    /**
     * Retrieves the Synapse daemon options configuration.
     */
    suspend fun getConfigOptions(): ConfigOptions

    /**
     * Replaces the Synapse daemon options configuration.
     */
    suspend fun updateConfigOptions(options: ConfigOptions)

    /**
     * Retrieves the Synapse GUI configuration.
     */
    suspend fun getConfigGui(): GuiConfig

    /**
     * Replaces the Synapse GUI configuration.
     */
    suspend fun updateConfigGui(gui: GuiConfig)
}

enum class DeviceSaveResult { SAVED, REQUEST_SENT }

internal class SynapseApiClientImpl(
    private val client: HttpClient,
    private val apiKeyProvider: ApiKeyProvider,
    private val preferencesHelper: PreferencesHelper,
    private val coreClient: SynapseCoreClient = SynapseCoreClientImpl(
        httpClient = client,
        baseUrlProvider = { preferencesHelper.apiBaseUrl },
        tokenProvider = { preferencesHelper.apiKey }
    )
) : SynapseApiClient {
    private val baseUrl: String
        get() {
            val url = preferencesHelper.apiBaseUrl.trim()
            return if (url.endsWith("/")) url.removeSuffix("/") else url
        }
    
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }
    
    private val apiKeyMutex = kotlinx.coroutines.sync.Mutex()

    private suspend fun getOrResolveApiKey(): String = apiKeyMutex.withLock {
        preferencesHelper.apiKey.trim().ifEmpty {
            val key = apiKeyProvider.getApiKey()?.trim().orEmpty()
            if (key.isNotEmpty()) preferencesHelper.apiKey = key
            key
        }
    }

    private fun io.ktor.client.request.HttpRequestBuilder.authHeaders(key: String) {
        if (key.isBlank()) return
        header("X-API-Key", key)
        header("Authorization", "Bearer $key")
    }

    override suspend fun systemStatus(): SystemStatus {
        val key = getOrResolveApiKey()
        return client.get("$baseUrl/rest/system/status") {
            authHeaders(key)
        }.body()
    }

    override suspend fun systemVersion(): SystemVersion {
        val key = getOrResolveApiKey()
        return client.get("$baseUrl/rest/system/version") {
            authHeaders(key)
        }.body()
    }

    override suspend fun pairedDevices(): List<Device> {
        getOrResolveApiKey()
        return coreClient.getDevices().map {
            Device(it.deviceId, it.name, it.addresses, it.isPaused, it.introducer,
                untrusted = !it.isTrusted, online = it.online)
        }
    }

    override suspend fun systemConfig(): EngineConfig {
        val key = getOrResolveApiKey()
        val response = client.get("$baseUrl/rest/system/config") {
            authHeaders(key)
        }
        if (response.status != HttpStatusCode.NotFound) return response.body()

        return coroutineScope {
            val devices = async { pairedDevices() }
            val folders = coreClient.getFolders().map { folder ->
                async {
                    val folderId = folder.folderId.encodeURLPathPart()
                    val refs = client.get("$baseUrl/api/v1/folders/$folderId/devices") {
                        authHeaders(key)
                    }.body<List<String>>()
                    Folder(
                        id = folder.folderId,
                        label = folder.folderId,
                        path = folder.localPath,
                        type = folder.syncMode.lowercase(),
                        paused = folder.isPaused,
                        devices = refs.map { FolderDeviceReference(it) },
                        versioning = FolderVersioning(
                            type = folder.versioningType.lowercase(),
                            params = buildMap {
                                put("cleanoutDays", folder.versioningKeepDays.toString())
                                folder.versioningCommand?.let { put("command", it) }
                            }
                        )
                    )
                }
            }.awaitAll()
            EngineConfig(folders = folders, devices = devices.await())
        }
    }

    override suspend fun rawSystemConfig(): String {
        val key = getOrResolveApiKey()
        return client.get("$baseUrl/rest/system/config") {
            authHeaders(key)
        }.bodyAsText()
    }

    override suspend fun updateRawSystemConfig(configJson: String) {
        val key = getOrResolveApiKey()
        val response = client.post("$baseUrl/rest/system/config") {
            authHeaders(key)
            contentType(ContentType.Application.Json)
            setBody(configJson)
        }
        if (!response.status.isSuccess()) {
            throw SynapseApiException("Failed to update configuration: HTTP ${response.status.value}")
        }
    }

    override suspend fun saveFolder(folder: Folder) {
        if (!systemVersion().isSynapseCore()) {
            super.saveFolder(folder)
            return
        }
        val key = getOrResolveApiKey()
        val peers = coreClient.getDevices().associateBy { it.deviceId.normalizeDeviceId() }
        val shared = folder.devices.map {
            peers[it.deviceID.normalizeDeviceId()]?.deviceId
                ?: throw SynapseApiException("A selected device is no longer paired. Refresh devices and try again.")
        }.distinct()
        val response = client.post("$baseUrl/api/v1/folders") {
            authHeaders(key)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("folder_id", folder.id)
                put("local_path", folder.path)
                put("sync_mode", folder.type)
                put("is_paused", folder.paused)
                put("versioning_type", folder.versioning.type.ifBlank { "none" })
                folder.versioning.params["cleanoutDays"]?.toIntOrNull()?.let {
                    put("versioning_keep_days", it)
                }
                put("shared_devices", JsonArray(shared.map(::JsonPrimitive)))
            })
        }
        if (!response.status.isSuccess()) {
            throw SynapseApiException(response.bodyAsText().ifBlank { "Could not save the folder." })
        }
    }

    override suspend fun updateSystemConfig(config: EngineConfig) {
        val jsonText = json.encodeToString(EngineConfig.serializer(), config)
        updateRawSystemConfig(jsonText)
    }

    override suspend fun saveDevice(device: Device, sharedFolderIds: List<String>): DeviceSaveResult {
        val id = device.deviceID.normalizeDeviceId()
        if (!systemVersion().isSynapseCore()) {
            super.saveDevice(device, sharedFolderIds)
            preferencesHelper.setDeviceRemoved(id, false)
            return DeviceSaveResult.SAVED
        }

        val key = getOrResolveApiKey()
        fun List<CoreDevice>.findPeer() = find { it.deviceId.normalizeDeviceId() == id }
        val existing = coreClient.getDevices().findPeer() ?: run {
            val pending = coreClient.getPendingDevices().find { it.deviceId.normalizeDeviceId() == id }
            if (pending == null) {
                val response = client.post("$baseUrl/api/v1/cluster/pairing/requests") {
                    authHeaders(key)
                    contentType(ContentType.Application.Json)
                    setBody(buildJsonObject {
                        put("device_id", device.deviceID)
                        put("name", device.name)
                        put("addresses", JsonArray(device.addresses.map(::JsonPrimitive)))
                        put("is_paused", device.paused)
                        put("introducer", device.introducer)
                        put("shared_folders", JsonArray(sharedFolderIds.map(::JsonPrimitive)))
                    })
                }
                if (response.status != HttpStatusCode.Accepted) {
                    val message = if (response.status == HttpStatusCode.NotFound) {
                        "Update Synapse on both devices to send pairing requests."
                    } else {
                        response.bodyAsText().ifBlank { "Could not send the pairing request." }
                    }
                    throw SynapseApiException(message)
                }
                preferencesHelper.setDeviceRemoved(id, false)
                return DeviceSaveResult.REQUEST_SENT
            }
            if (!coreClient.acceptPendingDevice(pending.deviceId)) {
                throw SynapseApiException("Could not accept the device pairing request.")
            }
            coreClient.getDevices().findPeer() ?: throw SynapseApiException("The paired device was not found.")
        }
        // UDP discovery hints are for invitations only. Keep the confirmed sync endpoint.
        val syncAddresses = device.addresses.filterNot { it.startsWith("udp://") }
        val updated = existing.copy(
            name = device.name.ifBlank { existing.name },
            addresses = if (syncAddresses.isEmpty() || syncAddresses == listOf("dynamic")) {
                existing.addresses
            } else syncAddresses,
            introducer = device.introducer
        )
        if (updated != existing) {
            val response = client.post("$baseUrl/api/v1/devices") {
                authHeaders(key)
                contentType(ContentType.Application.Json)
                setBody(updated)
            }
            if (!response.status.isSuccess()) throw SynapseApiException("Could not save device settings.")
        }
        if (existing.isPaused != device.paused) {
            changePause(existing.deviceId, device.paused, folder = false)
        }
        for (folder in systemConfig().folders) {
            val shouldShare = folder.id in sharedFolderIds
            val wasShared = folder.devices.any { it.deviceID.normalizeDeviceId() == id }
            if (wasShared == shouldShare) continue
            val url = "$baseUrl/api/v1/folders/${folder.id.encodeURLPathPart()}/devices/${existing.deviceId.encodeURLPathPart()}"
            val response = if (shouldShare) client.post(url) { authHeaders(key) }
                else client.delete(url) { authHeaders(key) }
            if (!response.status.isSuccess()) throw SynapseApiException("Could not update sharing for ${folder.label}.")
        }
        preferencesHelper.setDeviceRemoved(id, false)
        return DeviceSaveResult.SAVED
    }
    
    override suspend fun dbStatus(folderId: String): FolderDbStatus {
        val key = getOrResolveApiKey()
        return client.get("$baseUrl/rest/db/status") {
            authHeaders(key)
            parameter("folder", folderId)
        }.body()
    }

    override suspend fun systemConnections(): ConnectionsResponse {
        val key = getOrResolveApiKey()
        return try {
            val metricsMap = coreClient.getConnections()
            if (metricsMap.isNotEmpty()) {
                var totalIn = 0L
                var totalOut = 0L
                val mapped = mutableMapOf<String, DeviceConnection>()
                for ((k, m) in metricsMap) {
                    totalIn += m.totalInBytes
                    totalOut += m.totalOutBytes
                    val connType = if (m.clientType.contains("bep", ignoreCase = true) || m.clientType.contains("syncthing", ignoreCase = true)) {
                        "BEP v1 (TLS)"
                    } else {
                        "Synapse QUIC (FastCDC)"
                    }
                    mapped[k] = DeviceConnection(
                        address = m.address,
                        clientVersion = m.clientType,
                        connected = m.isConnected,
                        type = connType,
                        inBytesTotal = m.totalInBytes,
                        outBytesTotal = m.totalOutBytes
                    )
                }
                ConnectionsResponse(
                    connections = mapped,
                    total = TotalConnection(
                        inBytesTotal = totalIn,
                        outBytesTotal = totalOut
                    )
                )
            } else {
                client.get("$baseUrl/rest/system/connections") {
                    authHeaders(key)
                }.body()
            }
        } catch (_: Exception) {
            try {
                client.get("$baseUrl/rest/system/connections") {
                    authHeaders(key)
                }.body()
            } catch (_: Exception) {
                ConnectionsResponse()
            }
        }
    }

    override suspend fun dbCompletion(deviceId: String, folderId: String): DeviceCompletion {
        val key = getOrResolveApiKey()
        return try {
            client.get("$baseUrl/rest/db/completion") {
                authHeaders(key)
                parameter("device", deviceId)
                parameter("folder", folderId)
            }.body()
        } catch (_: Exception) {
            DeviceCompletion(
                completion = 100.0,
                device = deviceId,
                folder = folderId
            )
        }
    }

    override suspend fun systemLog(): SystemLog {
        val key = getOrResolveApiKey()
        return try {
            client.get("$baseUrl/rest/system/log") {
                authHeaders(key)
            }.body()
        } catch (_: Exception) {
            SystemLog(
                messages = listOf(
                    LogEntry(
                        timestamp = "Active",
                        message = "Synapse Core engine running natively on $baseUrl"
                    )
                )
            )
        }
    }

    override suspend fun pauseDevice(deviceId: String) = changePause(deviceId, true, folder = false)

    override suspend fun resumeDevice(deviceId: String) = changePause(deviceId, false, folder = false)

    override suspend fun setFolderPaused(folderId: String, paused: Boolean) =
        changePause(folderId, paused, folder = true)

    private suspend fun changePause(id: String, paused: Boolean, folder: Boolean): HttpResponse {
        val key = getOrResolveApiKey()
        val action = if (paused) "pause" else "resume"
        val resource = if (folder) "folders" else "devices"
        val pathId = id.encodeURLPathPart()
        val response = when {
            systemVersion().isSynapseCore() ->
                client.post("$baseUrl/api/v1/$resource/$pathId/$action") { authHeaders(key) }
            folder -> client.patch("$baseUrl/rest/config/folders/$pathId") {
                authHeaders(key)
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("paused", paused) }.toString())
            }
            else -> client.post("$baseUrl/rest/system/$action") {
                authHeaders(key)
                parameter("device", id)
            }
        }
        if (!response.status.isSuccess()) {
            throw SynapseApiException("Could not $action ${resource.dropLast(1)} (HTTP ${response.status.value})")
        }
        return response
    }

    override suspend fun restart(): HttpResponse {
        val key = getOrResolveApiKey()
        return client.post("$baseUrl/rest/system/restart") {
            authHeaders(key)
        }
    }

    override suspend fun shutdown(): HttpResponse {
        val key = getOrResolveApiKey()
        return client.post("$baseUrl/rest/system/shutdown") {
            authHeaders(key)
        }
    }

    override suspend fun scan(folderId: String?): HttpResponse {
        if (folderId != null) return scanFolder(folderId)
        // The engine requires a folder parameter, so "rescan all" scans each configured folder.
        val folderIds = systemConfig().folders.map { it.id }
        if (folderIds.isEmpty()) {
            throw SynapseApiException("Failed to scan: no folders configured")
        }
        var last: HttpResponse? = null
        for (id in folderIds) {
            last = scanFolder(id)
        }
        return last!!
    }

    private suspend fun scanFolder(folderId: String): HttpResponse {
        val key = getOrResolveApiKey()
        val response = client.post("$baseUrl/rest/db/scan") {
            authHeaders(key)
            parameter("folder", folderId)
        }
        if (!response.status.isSuccess()) {
            throw SynapseApiException("Failed to scan: HTTP ${response.status.value}")
        }
        return response
    }

    override suspend fun registerFolder(folderId: String, path: String): Boolean {
        val key = getOrResolveApiKey()
        return try {
            val response = client.post("$baseUrl/rest/system/folders") {
                authHeaders(key)
                contentType(ContentType.Application.Json)
                setBody(CoreRegisterFolderRequest(folderId = folderId, localPath = path))
            }
            response.status.isSuccess()
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun deleteFolder(folderId: String) {
        val key = getOrResolveApiKey()
        val response = client.delete("$baseUrl/rest/config/folders/${folderId.encodeURLPathPart()}") {
            authHeaders(key)
        }
        val removed = when (response.status) {
            HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed -> coreClient.deleteFolder(folderId)
            else -> response.status.isSuccess()
        }
        if (!removed) {
            throw SynapseApiException("Failed to remove folder: HTTP ${response.status.value}")
        }
    }

    override suspend fun deleteDevice(deviceId: String) {
        val key = getOrResolveApiKey()
        val response = client.delete("$baseUrl/rest/config/devices/${deviceId.encodeURLPathPart()}") {
            authHeaders(key)
        }
        val deleted = when (response.status) {
            HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed -> coreClient.deleteDevice(deviceId)
            else -> response.status.isSuccess()
        }
        if (!deleted) {
            throw SynapseApiException("Failed to delete device: HTTP ${response.status.value}")
        }
        // LAN discovery can immediately announce a device that was just removed. Keep the
        // announcement available to the manual Add flow without surfacing another prompt.
        preferencesHelper.setDeviceRemoved(deviceId.normalizeDeviceId(), true)
    }

    override suspend fun getPendingDevices(): Map<String, PendingDevice> {
        val key = getOrResolveApiKey()
        val manualRequests = client.get("$baseUrl/api/v1/cluster/pairing/requests") {
            authHeaders(key)
        }
        if (manualRequests.status.isSuccess()) {
            return manualRequests.body<List<CorePendingDevice>>().associate { request ->
                request.deviceId to PendingDevice(
                    time = request.receivedAt.toString(),
                    name = request.name,
                    address = request.address
                )
            }
        }
        val pending = try {
            coreClient.getPendingDevices().associate { d ->
                d.deviceId to PendingDevice(
                    name = d.name,
                    address = d.address,
                    time = d.receivedAt.toString()
                )
            }
        } catch (_: Exception) {
            try {
                client.get("$baseUrl/rest/cluster/pending/devices") {
                    authHeaders(key)
                }.body<Map<String, PendingDevice>>()
            } catch (_: Exception) {
                emptyMap()
            }
        }
        return pending.filterKeys { !preferencesHelper.isDeviceRemoved(it.normalizeDeviceId()) }
    }

    override suspend fun dismissPendingDevice(deviceId: String): HttpResponse {
        val key = getOrResolveApiKey()
        val legacy = client.delete("$baseUrl/rest/cluster/pending/devices") {
            authHeaders(key)
            parameter("device", deviceId)
        }
        val response = if (legacy.status == HttpStatusCode.MethodNotAllowed || legacy.status == HttpStatusCode.NotFound) {
            client.post("$baseUrl/api/v1/cluster/pending/devices/${deviceId.encodeURLPathPart()}/reject") { authHeaders(key) }
        } else legacy
        if (!response.status.isSuccess()) throw SynapseApiException("Could not dismiss the pairing request.")
        return response
    }

    override suspend fun acceptPendingDevice(deviceId: String): Boolean {
        return coreClient.acceptPendingDevice(deviceId)
    }

    override suspend fun acceptPendingFolder(folderId: String, deviceId: String, localPath: String): Boolean {
        if (systemVersion().isSynapseCore()) {
            return coreClient.acceptPendingFolder(folderId, deviceId, localPath)
        }
        val previous = systemConfig().folders.firstOrNull { it.id == folderId }
        val folder = previous ?: Folder(id = folderId, path = localPath)
        saveFolder(folder.copy(devices = (folder.devices + FolderDeviceReference(deviceId)).distinctBy { it.deviceID }))
        return true
    }

    override suspend fun getDeletionRecoveries(): List<CoreDeletionRecovery> = coreClient.getDeletionRecoveries()
    override suspend fun undoDeletion(id: String) = coreClient.undoDeletion(id)

    override suspend fun conflictPolicies(): Map<String, String> {
        val key = getOrResolveApiKey()
        val response = client.get("$baseUrl/api/v1/conflict-policies") { authHeaders(key) }
        if (response.status == HttpStatusCode.NotFound) return emptyMap()
        if (!response.status.isSuccess()) throw SynapseApiException("Could not read folder defaults.")
        return response.body()
    }

    override suspend fun setConflictPolicy(folderId: String, policy: String) {
        val key = getOrResolveApiKey()
        val response = client.post("$baseUrl/api/v1/conflict-policies") {
            authHeaders(key)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("folder_id", folderId); put("policy", policy) })
        }
        if (!response.status.isSuccess()) throw SynapseApiException("Could not save the folder default.")
    }

    override suspend fun resolveFolderConflicts(folderId: String, ids: List<String>, action: CoreResolveAction, deletionGroup: Boolean): Int {
        val key = getOrResolveApiKey()
        val response = client.post("$baseUrl/api/v1/resolve-folder-conflicts") {
            authHeaders(key)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("folder_id", folderId)
                put("conflict_ids", JsonArray(ids.map(::JsonPrimitive)))
                put("deletion_group", deletionGroup)
                put("action", action.name)
            })
        }
        if (!response.status.isSuccess()) throw SynapseApiException("Could not apply this folder action.")
        return response.bodyAsText().trim().toInt()
    }

    override suspend fun getConflicts(): List<CoreQuarantineConflict> = coreClient.getConflicts()

    override suspend fun getConflictDiff(conflictId: String): CoreDiffResponse = coreClient.getConflictDiff(conflictId)

    override suspend fun resolveConflict(conflictId: String, request: CoreResolveRequest): Boolean = coreClient.resolveConflict(conflictId, request)

    override suspend fun ignoreConflict(conflictId: String): Boolean = coreClient.ignoreConflict(conflictId)

    override suspend fun reopenConflict(conflictId: String): Boolean = coreClient.reopenConflict(conflictId)

    override suspend fun getPendingFolders(): Map<String, PendingFolderOffer> {
        val key = getOrResolveApiKey()
        val corePending = try {
            coreClient.getPendingFolders()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return client.get("$baseUrl/rest/cluster/pending/folders") {
                authHeaders(key)
            }.body()
        }
        return corePending.groupBy { it.folderId }.mapValues { (_, offers) ->
            PendingFolderOffer(offeredBy = offers.associate { offer ->
                offer.deviceId to PendingFolder(label = offer.folderLabel, time = offer.offeredAt.toString())
            })
        }
    }

    override suspend fun dismissPendingFolder(
        folderId: String,
        deviceId: String,
        label: String,
        time: String
    ): HttpResponse {
        val key = getOrResolveApiKey()
        if (systemVersion().isSynapseCore()) {
            val response = client.post("$baseUrl/api/v1/cluster/pending/folders/${folderId.encodeURLPathPart()}/reject") {
                authHeaders(key)
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("device_id", deviceId) })
            }
            if (!response.status.isSuccess()) throw SynapseApiException("Could not dismiss the folder offer.")
            return response
        }
        return client.delete("$baseUrl/rest/cluster/pending/folders") {
            authHeaders(key)
            parameter("folder", folderId)
            if (deviceId.isNotEmpty()) {
                parameter("device", deviceId)
            }
        }
    }

    override suspend fun getEvents(since: Int, limit: Int): List<Event> {
        val key = getOrResolveApiKey()
        return try {
            client.get("$baseUrl/rest/events") {
                authHeaders(key)
                parameter("since", since)
                parameter("limit", limit)
            }.body()
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun getConfigOptions(): ConfigOptions {
        val key = getOrResolveApiKey()
        return try {
            client.get("$baseUrl/rest/config/options") {
                authHeaders(key)
            }.body()
        } catch (_: Exception) {
            ConfigOptions()
        }
    }

    override suspend fun updateConfigOptions(options: ConfigOptions) {
        val key = getOrResolveApiKey()
        try {
            client.put("$baseUrl/rest/config/options") {
                authHeaders(key)
                contentType(ContentType.Application.Json)
                setBody(options)
            }
        } catch (_: Exception) {}
    }

    override suspend fun getConfigGui(): GuiConfig {
        val key = getOrResolveApiKey()
        return try {
            client.get("$baseUrl/rest/config/gui") {
                authHeaders(key)
            }.body()
        } catch (_: Exception) {
            GuiConfig(address = baseUrl)
        }
    }

    override suspend fun updateConfigGui(gui: GuiConfig) {
        val key = getOrResolveApiKey()
        try {
            client.put("$baseUrl/rest/config/gui") {
                authHeaders(key)
                contentType(ContentType.Application.Json)
                setBody(gui)
            }
        } catch (_: Exception) {}
    }
}

