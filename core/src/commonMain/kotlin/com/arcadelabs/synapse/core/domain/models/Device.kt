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
    @SerialName("untrusted") val untrusted: Boolean = false,
    @kotlinx.serialization.Transient val online: Boolean? = null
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

fun deviceQrPayload(deviceId: String, deviceName: String, lanIp: String? = null): String {
    val query = buildList {
        if (deviceName.isNotBlank()) add("name=${deviceName.encodeURLParameter()}")
        if (lanIp != null && lanIp.isPairingLanIp()) add("lan=$lanIp")
    }
    return if (query.isEmpty()) deviceId else "$DEVICE_QR_PREFIX$deviceId?${query.joinToString("&")}"
}

// The hint is only for signed discovery. Never take a port, URL or host name from a QR code.
private fun String.isPairingLanIp(): Boolean {
    val parts = split('.')
    if (parts.size != 4) return false
    val octets = parts.map {
        val n = it.toIntOrNull() ?: return false
        if (n !in 0..255 || it != n.toString()) return false
        n
    }
    return octets.last() in 1..254 && (octets[0] == 10 ||
        (octets[0] == 172 && octets[1] in 16..31) ||
        (octets[0] == 192 && octets[1] == 168))
}

fun String.pairingDiscoveryAddress(): String? {
    if (!trim().startsWith(DEVICE_QR_PREFIX, ignoreCase = true)) return null
    val ip = trim().substringAfter('?', "").split('&')
        .singleOrNull { it.startsWith("lan=") }?.removePrefix("lan=") ?: return null
    return if (ip.isPairingLanIp()) "udp://$ip:21027" else null
}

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

