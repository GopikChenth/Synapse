package com.arcadelabs.synapse.core.network

import com.arcadelabs.synapse.core.domain.models.*
import kotlin.test.*

class PairingQrTest {
    private val id = "ab".repeat(32)

    @Test
    fun desktopQrProvidesDirectDiscoveryWithoutChangingIdentity() {
        val qr = deviceQrPayload(id, "Desk & Work", "192.168.1.4")
        assertEquals(id.uppercase() to "Desk & Work", qr.parseDeviceQrDetails())
        assertEquals("udp://192.168.1.4:21027", qr.pairingDiscoveryAddress())
        assertEquals("udp://10.0.0.2:21027", deviceQrPayload(id, "", "10.0.0.2").pairingDiscoveryAddress())
        assertNull(deviceQrPayload(id, "Desk").pairingDiscoveryAddress())
        assertEquals(id, deviceQrPayload(id, ""))
    }

    @Test
    fun ignoreNonLanAndAmbiguousHints() {
        for (hint in listOf("127.0.0.1", "8.8.8.8", "172.32.0.1", "192.168.1.255",
            "192.168.1.4:9190", "10.0.0.2&lan=10.0.0.3", "example.org", "10.0.0.999")) {
            assertNull("syncthing://$id?lan=$hint".pairingDiscoveryAddress())
        }
    }
}
