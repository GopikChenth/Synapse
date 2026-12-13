@file:OptIn(ExperimentalSerializationApi::class)

package com.arcadelabs.synapse.core.domain.models

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

@Serializable
data class ConnectionServiceEntry(
    @SerialName("error") val error: String? = null,
    @SerialName("lanAddresses") val lanAddresses: List<String> = emptyList(),
    @SerialName("wanAddresses") val wanAddresses: List<String> = emptyList()
)

@Serializable
data class SystemStatus(
    @SerialName("alloc") val alloc: Long = 0,
    @SerialName("sys") val sys: Long = 0,
    @SerialName("myID") @JsonNames("device_id") val myID: String = "",
    @SerialName("uptime") @JsonNames("uptime_seconds") val uptime: Long = 0,
    @SerialName("guiAddressUsed") val guiAddressUsed: String = "",
    @SerialName("startTime") val startTime: String = "",
    @SerialName("cpuPercent") val cpuPercent: Double = 0.0,
    @SerialName("numCPU") val numCPU: Int = 0,
    @SerialName("numFolders") @JsonNames("monitored_folders_count") val numFolders: Int = 0,
    @SerialName("numDevices") val numDevices: Int = 0,
    @SerialName("numConnected") @JsonNames("peer_count") val numConnected: Int = 0,
    @SerialName("pending_conflicts_count") val pendingConflicts: Int? = null,
    @SerialName("sync_state") val syncState: String = "",
    @SerialName("folder_states") val folderStates: Map<String, Int> = emptyMap(),
    @SerialName("goroutines") val goroutines: Int = 0,
    @SerialName("discoveryErrors") val discoveryErrors: Map<String, String> = emptyMap(),
    @SerialName("listenAddresses") val listenAddresses: List<String> = emptyList(),
    @SerialName("connectionServiceStatus") val connectionServiceStatus: Map<String, ConnectionServiceEntry> = emptyMap(),
    @SerialName("relaysEnabled") val relaysEnabled: Boolean = false,
    @SerialName("tilde") val tilde: String = "",
    @SerialName("pathSeparator") val pathSeparator: String = ""
)
