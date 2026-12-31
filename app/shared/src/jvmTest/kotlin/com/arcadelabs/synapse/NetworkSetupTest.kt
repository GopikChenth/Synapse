package com.arcadelabs.synapse

import com.arcadelabs.synapse.features.settings.ui.NetworkAccess
import com.arcadelabs.synapse.features.settings.ui.checkWindowsAccess
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class NetworkSetupTest {
    @Test
    fun relayMustUseTrustedTransportAndNoCredentials() {
        assertTrue(validRelay("https://relay.example.org:8443/pairing/"))
        for (url in listOf("http://relay.example.org", "https:///missing", "https://u:p@host",
            "https://example.org/path?key=abc", "https://host/#id", "https://host:65536", "https://host:")) {
            assertFalse(validRelay(url), url)
        }
    }

    @Test
    fun relayChangesAreAtomicAndCanBeDisabled() {
        val home = createTempDirectory().toFile()
        try {
            val file = home.resolve("pairing-relay-url")
            val url = "https://relay.example.org"
            saveRelay(home, url, ::replaceRelayFile)
            assertFails { saveRelay(home, "https://new.example.org") { _, _ -> error("Access denied") } }
            assertEquals(url, file.readText())
            saveRelay(home, "", ::replaceRelayFile)
            assertEquals("", file.readText())
            assertEquals(listOf(file), home.listFiles()?.toList())
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun missingEngineCannotRequestElevation() {
        assertNotNull(NetworkAccess::class.java.getResource("/synapse-network.ps1"))
        if (System.getProperty("os.name").startsWith("Windows")) {
            val home = createTempDirectory().toFile()
            try {
                assertEquals(NetworkAccess.UNKNOWN, checkWindowsAccess(home.resolve("synapse-core.exe")))
            } finally {
                home.delete()
            }
        }
    }
}
