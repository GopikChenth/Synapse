package com.arcadelabs.synapse.core.domain.models

import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Device(
    @SerialName("deviceID") val deviceID: String,
    @SerialName("name") val name: String = "",
    @SerialName("addresses") val addresses: List<String> = emptyList(),
    @SerialName("paused") val paused: Boolean = false,
    @SerialName("introducer") val introducer: Boolean = false,
    @SerialName("autoAcceptFolders") val autoAcceptFolders: Boolean = false,
    @SerialName("untrusted") val untrusted: Boolean = false
)

fun String.normalizeDeviceId(): String {
    return this.replace("-", "").replace(" ", "").uppercase()
}

/**
 * Formats a device ID for display in the canonical grouped form (`XXXXXXX-XXXXXXX-…`).
 * Normalizes first, so an ID that already contains dashes is not grouped twice.
 * Users compare these visually when pairing, so every screen must show the same form.
 */
fun String.formatDeviceId(): String = normalizeDeviceId().chunked(7).joinToString("-")

private const val DEVICE_QR_PREFIX = "syncthing://"

fun deviceQrPayload(deviceId: String, deviceName: String): String =
    if (deviceName.isBlank()) deviceId
    else "$DEVICE_QR_PREFIX$deviceId?name=${deviceName.encodeURLParameter()}"

fun String.parseDeviceQr(): String = parseDeviceQrDetails().first

fun String.parseDeviceQrDetails(): Pair<String, String> {
    val cleaned = this.trim()
    if (cleaned.startsWith(DEVICE_QR_PREFIX, ignoreCase = true)) {
        val uriPart = cleaned.substring(DEVICE_QR_PREFIX.length)
        val deviceId = uriPart.substringBefore("?").substringBefore("/").normalizeDeviceId()
        
        val query = uriPart.substringAfter("?", "")
        val nameParam = if (query.isNotEmpty()) {
            query.split("&")
                .firstOrNull { it.startsWith("name=", ignoreCase = true) || it.startsWith("device=", ignoreCase = true) }
                ?.substringAfter("=")
                ?: ""
        } else {
            ""
        }
        
        val decodedName = runCatching { nameParam.decodeURLQueryComponent(plusIsSpace = true) }
            .getOrDefault(nameParam)
        
        return Pair(deviceId, decodedName)
    }
    return Pair(cleaned.normalizeDeviceId(), "")
}

