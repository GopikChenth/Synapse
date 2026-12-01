package com.arcadelabs.synapse.features.devices.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arcadelabs.synapse.core.domain.models.*
import com.arcadelabs.synapse.core.domain.state.AsyncResource
import com.arcadelabs.synapse.core.network.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Immutable
data class DeviceUiModel(
    val id: String,
    val name: String,
    val addresses: List<String>,
    val paused: Boolean,
    val connected: Boolean = false,
    val addressConnected: String = "",
    val clientVersion: String = "",
    val connectionType: String = "",
    val inBytesTotal: Long = 0,
    val outBytesTotal: Long = 0,
    val introducer: Boolean = false,
    val sharedFolders: List<String> = emptyList()
)

class DeviceViewModel(
    private val apiClient: SynapseApiClient
) : ViewModel() {

    // ── Explicit State Machine (Primary Source of Truth) ─────────────────────
    private val _state = MutableStateFlow(DeviceCollectionState(resource = AsyncResource.Loading))
    val state: StateFlow<DeviceCollectionState> = _state.asStateFlow()

    // ── Backwards-Compatible Derived State Flows ─────────────────────────────
    private val _devices = MutableStateFlow<List<DeviceUiModel>>(emptyList())
    val devices: StateFlow<List<DeviceUiModel>> = _devices

    private val _myId = MutableStateFlow("")
    val myId: StateFlow<String> = _myId

    private val _folders = MutableStateFlow<List<Folder>>(emptyList())
    val folders: StateFlow<List<Folder>> = _folders

    private val _pendingDevices = MutableStateFlow<Map<String, PendingDevice>>(emptyMap())
    val pendingDevices: StateFlow<Map<String, PendingDevice>> = _pendingDevices
    private val _pairingRequestSent = MutableStateFlow(false)
    val pairingRequestSent = _pairingRequestSent.asStateFlow()

    fun acknowledgePairingRequestSent() {
        _pairingRequestSent.value = false
    }

    private val _pendingFolders = MutableStateFlow<Map<String, PendingFolderOffer>>(emptyMap())
    val pendingFolders: StateFlow<Map<String, PendingFolderOffer>> = _pendingFolders

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val activeOperationsMap = mutableMapOf<String, DeviceOperation>()

    private fun getActiveOperations(): Map<String, DeviceOperation> = synchronized(activeOperationsMap) {
        activeOperationsMap.toMap()
    }

    private fun putOperation(op: DeviceOperation) = synchronized(activeOperationsMap) {
        activeOperationsMap[op.deviceId] = op
    }

    private fun removeOperation(deviceId: String) = synchronized(activeOperationsMap) {
        activeOperationsMap.remove(deviceId)
    }

    private fun commitState(
        resource: AsyncResource<List<DeviceUiModel>> = _state.value.resource,
        myId: String = _state.value.myId,
        folders: List<Folder> = _state.value.folders,
        pendingDevices: Map<String, PendingDevice> = _state.value.pendingDevices,
        pendingFolders: Map<String, PendingFolderOffer> = _state.value.pendingFolders
    ) {
        val ops = getActiveOperations()
        val newState = DeviceCollectionState(
            resource = resource,
            myId = myId,
            folders = folders,
            pendingDevices = pendingDevices,
            pendingFolders = pendingFolders,
            activeOperations = ops
        )
        _state.value = newState
        _devices.value = newState.devices
        _myId.value = newState.myId
        _folders.value = newState.folders
        _pendingDevices.value = newState.pendingDevices
        _pendingFolders.value = newState.pendingFolders
        _isLoading.value = newState.isLoading
        _error.value = newState.error
    }

    init {
        loadInitial()
        startPolling(::updateDeviceStates)
        startPolling(::refreshPendingDevices)
    }

    private fun mapExceptionToUserMessage(e: Exception, defaultMsg: String): String {
        return when (e) {
            is ApiKeyNotConfiguredException -> "Synapse API key is missing or not configured."
            is SynapseUnauthorizedException -> "Unauthorized: API key is invalid or rejected."
            is SynapseNotFoundException -> "Endpoint not found. Check the base URL."
            is SynapseTimeoutException -> "Connection timed out. Is Synapse running?"
            is SynapseApiException -> "API Error: ${e.message}"
            else -> {
                val msg = e.message ?: ""
                if (
                    msg.contains("connect", ignoreCase = true) ||
                    msg.contains("127.0.0.1") ||
                    msg.contains("refused", ignoreCase = true) ||
                    msg.contains("cert", ignoreCase = true) ||
                    msg.contains("trust", ignoreCase = true)
                ) {
                    "Synapse is not started"
                } else {
                    msg.ifEmpty { defaultMsg }
                }
            }
        }
    }

    fun loadInitial() {
        viewModelScope.launch {
            val previousData = _state.value.devices
            commitState(resource = if (previousData.isEmpty()) AsyncResource.Loading else AsyncResource.Success(previousData, isRefreshing = true))
            try {
                updateDeviceStates()
            } catch (e: Exception) {
                val errMsg = mapExceptionToUserMessage(e, "Failed to load devices")
                commitState(resource = AsyncResource.Error(errMsg, e))
            }
        }
    }

    private fun startPolling(refresh: suspend () -> Unit) {
        viewModelScope.launch {
            while (isActive) {
                try {
                    refresh()
                } catch (e: Exception) {
                    // Ignore background network transient errors
                }
                delay(3000)
            }
        }
    }

    private suspend fun refreshPendingDevices() {
        val localId = _state.value.myId.ifBlank { apiClient.systemStatus().myID }.normalizeDeviceId()
        val configuredIds = _state.value.devices.mapTo(mutableSetOf()) { it.id.normalizeDeviceId() }
        val seen = mutableSetOf<String>()
        val pending = apiClient.getPendingDevices()
            .filterKeys {
                val id = it.normalizeDeviceId()
                id.isNotEmpty() && id != localId && id !in configuredIds && seen.add(id)
            }
        commitState(pendingDevices = pending)
    }

    private suspend fun updateDeviceStates() = coroutineScope {
        val configDeferred = async { apiClient.systemConfig() }
        val connectionsDeferred = async { apiClient.systemConnections() }
        val statusDeferred = async { runCatching { apiClient.systemStatus() }.getOrNull() }
        val pendingFoldersDeferred = async { runCatching { apiClient.getPendingFolders() }.getOrNull() }

        val config = configDeferred.await()
        val connectionsResp = connectionsDeferred.await()
        val status = statusDeferred.await()
        val pendingFolders = pendingFoldersDeferred.await()

        val connections = connectionsResp.connections

        val localId = status?.myID.orEmpty().ifBlank { _state.value.myId }.normalizeDeviceId()
        val uiDevices = config.devices
            .filterNot { it.deviceID.normalizeDeviceId() == localId }
            .distinctBy { it.deviceID.normalizeDeviceId() }
            .map { device ->
                val conn = connections[device.deviceID]
                val deviceNormId = device.deviceID.normalizeDeviceId()
                val sharedFolders = config.folders.filter { folder ->
                    folder.devices.any { it.deviceID.normalizeDeviceId() == deviceNormId }
                }.map { it.label.ifEmpty { it.id } }

                DeviceUiModel(
                    id = device.deviceID,
                    name = device.name,
                    addresses = device.addresses,
                    paused = device.paused,
                    connected = conn?.connected ?: false,
                    addressConnected = conn?.address ?: "",
                    clientVersion = conn?.clientVersion ?: "",
                    connectionType = conn?.type ?: "",
                    inBytesTotal = conn?.inBytesTotal ?: 0,
                    outBytesTotal = conn?.outBytesTotal ?: 0,
                    introducer = device.introducer,
                    sharedFolders = sharedFolders
                )
            }

        val res = if (uiDevices.isEmpty()) AsyncResource.Empty("No devices connected") else AsyncResource.Success(uiDevices)
        commitState(
            resource = res,
            myId = status?.myID ?: _state.value.myId,
            folders = config.folders,
            pendingFolders = pendingFolders ?: emptyMap()
        )
    }

    fun toggleDevicePause(deviceId: String, currentlyPaused: Boolean) {
        putOperation(DeviceOperation.TogglingPause(deviceId, !currentlyPaused))
        commitState()
        viewModelScope.launch {
            try {
                if (currentlyPaused) {
                    apiClient.resumeDevice(deviceId)
                } else {
                    apiClient.pauseDevice(deviceId)
                }
                removeOperation(deviceId)
                updateDeviceStates()
            } catch (e: Exception) {
                removeOperation(deviceId)
                val errMsg = mapExceptionToUserMessage(e, "Failed to update device state")
                commitState(resource = AsyncResource.Error(errMsg, e))
            }
        }
    }

    fun createDevice(
        id: String,
        name: String,
        addresses: List<String>,
        introducer: Boolean,
        paused: Boolean,
        sharedFolders: List<String>,
        onSuccess: () -> Unit
    ) {
        val normalizedId = id.normalizeDeviceId()
        if (normalizedId.isNotEmpty() && normalizedId == _state.value.myId.normalizeDeviceId()) {
            commitState(resource = AsyncResource.Error("This is your own device ID. Enter the other device’s ID."))
            return
        }
        putOperation(DeviceOperation.Creating(normalizedId, name))
        commitState()

        viewModelScope.launch {
            try {
                val result = apiClient.saveDevice(
                    Device(
                        deviceID = id,
                        name = name,
                        addresses = addresses,
                        paused = paused,
                        introducer = introducer
                    ),
                    sharedFolders
                )
                try {
                    refreshPendingDevices()
                } catch (_: Exception) {}
                removeOperation(normalizedId)
                try {
                    updateDeviceStates()
                } catch (_: Exception) {}
                onSuccess()
                _pairingRequestSent.value = result == DeviceSaveResult.REQUEST_SENT
            } catch (e: Exception) {
                removeOperation(normalizedId)
                val errMsg = mapExceptionToUserMessage(e, "Failed to add device")
                commitState(resource = AsyncResource.Error(errMsg, e))
            }
        }
    }

    fun updateDevice(
        id: String,
        name: String,
        addresses: List<String>,
        introducer: Boolean,
        paused: Boolean,
        sharedFolders: List<String>,
        onSuccess: () -> Unit
    ) {
        val normalizedId = id.normalizeDeviceId()
        putOperation(DeviceOperation.Updating(normalizedId))
        commitState()

        viewModelScope.launch {
            try {
                apiClient.saveDevice(
                    Device(
                        deviceID = id,
                        name = name,
                        addresses = addresses,
                        paused = paused,
                        introducer = introducer
                    ),
                    sharedFolders
                )
                try {
                    refreshPendingDevices()
                } catch (_: Exception) {}
                removeOperation(normalizedId)
                try {
                    updateDeviceStates()
                } catch (_: Exception) {}
                onSuccess()
            } catch (e: Exception) {
                removeOperation(normalizedId)
                val errMsg = mapExceptionToUserMessage(e, "Failed to update device")
                commitState(resource = AsyncResource.Error(errMsg, e))
            }
        }
    }

    fun acceptPendingDeviceDirect(deviceId: String, onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            try {
                if (!apiClient.acceptPendingDevice(deviceId)) {
                    throw SynapseApiException("Could not accept the pairing request.")
                }
                refreshPendingDevices()
                updateDeviceStates()
            } catch (e: Exception) {
                val errMsg = mapExceptionToUserMessage(e, "Failed to accept pending device")
                commitState(resource = AsyncResource.Error(errMsg, e))
                onError(errMsg)
            }
        }
    }

    fun dismissPendingDevice(deviceId: String, onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            try {
                apiClient.dismissPendingDevice(deviceId)
                refreshPendingDevices()
            } catch (e: Exception) {
                val errMsg = mapExceptionToUserMessage(e, "Failed to dismiss pending device")
                commitState(resource = AsyncResource.Error(errMsg, e))
                onError(errMsg)
            }
        }
    }

    fun acceptPendingFolderDirect(folderId: String, localPath: String? = null) {
        val currentPending = _pendingFolders.value
        _pendingFolders.value = currentPending.filterKeys { it != folderId }
        viewModelScope.launch {
            try {
                val accepted = apiClient.acceptPendingFolder(folderId, localPath)
                updateDeviceStates() // also restores the invitation in the list if it was not accepted
                if (!accepted) {
                    commitState(resource = AsyncResource.Error(
                        if (localPath.isNullOrBlank()) "Choose a folder path to accept this folder"
                        else "Failed to accept pending folder"
                    ))
                }
            } catch (e: Exception) {
                val errMsg = mapExceptionToUserMessage(e, "Failed to accept pending folder")
                commitState(resource = AsyncResource.Error(errMsg, e))
            }
        }
    }

    fun dismissPendingFolder(folderId: String, deviceId: String, label: String, time: String) {
        viewModelScope.launch {
            try {
                apiClient.dismissPendingFolder(folderId, deviceId, label, time)
                updateDeviceStates()
            } catch (e: Exception) {
                val errMsg = mapExceptionToUserMessage(e, "Failed to dismiss pending folder")
                commitState(resource = AsyncResource.Error(errMsg, e))
            }
        }
    }

    fun deleteDevice(deviceId: String) {
        val normalizedId = deviceId.normalizeDeviceId()
        putOperation(DeviceOperation.Deleting(normalizedId))
        commitState()

        viewModelScope.launch {
            try {
                apiClient.deleteDevice(deviceId)
                removeOperation(normalizedId)
                updateDeviceStates()
                refreshPendingDevices()
            } catch (e: Exception) {
                removeOperation(normalizedId)
                val errMsg = mapExceptionToUserMessage(e, "Failed to delete device")
                commitState(resource = AsyncResource.Error(errMsg, e))
            }
        }
    }
}
