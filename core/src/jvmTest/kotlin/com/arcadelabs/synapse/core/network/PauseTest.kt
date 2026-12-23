package com.arcadelabs.synapse.core.network

import com.arcadelabs.synapse.core.prefs.PreferencesHelperImpl
import com.russhwolf.settings.PreferencesSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.json
import java.util.UUID
import java.util.prefs.Preferences
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class PauseTest {
    @Test
    fun corePauseUsesResourceRoutesAndPropagatesErrors() = runBlocking {
        val node = Preferences.userRoot().node("synapse-test-" + UUID.randomUUID())
        val prefs = PreferencesHelperImpl(PreferencesSettings(node)).apply { apiKey = "test" }
        val calls = mutableListOf<String>()
        val mock = MockEngine { request ->
            val path = request.url.encodedPath
            if (path == "/rest/system/version") {
                respond("""{"codename":"Synapse-SynapticCore"}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("test", request.headers["X-API-Key"])
                calls.add(path)
                respond("", if (path.contains("missing")) HttpStatusCode.NotFound else HttpStatusCode.OK)
            }
        }
        val client = HttpClient(mock) { install(ContentNegotiation) { json() } }
        try {
            val api = SynapseApiClientImpl(client, EmptyApiKeyProvider(), prefs)
            api.pauseDevice("abc")
            api.resumeDevice("abc")
            api.setFolderPaused("my folder", true)
            api.setFolderPaused("my folder", false)
            assertEquals(listOf("/api/v1/devices/abc/pause", "/api/v1/devices/abc/resume",
                "/api/v1/folders/my%20folder/pause", "/api/v1/folders/my%20folder/resume"), calls)
            assertFailsWith<SynapseApiException> { api.pauseDevice("missing") }
            Unit
        } finally {
            client.close()
            node.removeNode()
        }
    }
}
