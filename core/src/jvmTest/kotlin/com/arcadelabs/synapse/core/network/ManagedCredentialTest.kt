package com.arcadelabs.synapse.core.network

import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ManagedCredentialTest {
    @Test
    fun independentInstallationsRetainDifferentCredentials() {
        val root = createTempDirectory().toFile()
        try {
            val first = ManagedCredential.load(root.resolve("first"))
            assertEquals(first, ManagedCredential.load(root.resolve("first")))
            assertNotEquals(first, ManagedCredential.load(root.resolve("second")))
        } finally {
            root.deleteRecursively()
        }
    }
}
