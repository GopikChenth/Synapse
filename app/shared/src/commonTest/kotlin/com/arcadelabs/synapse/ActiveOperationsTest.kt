package com.arcadelabs.synapse

import kotlin.test.Test
import kotlin.test.assertEquals

class ActiveOperationsTest {
    @Test
    fun snapshotsStayStableAcrossOverlappingOperations() {
        val operations = ActiveOperations<String>()
        operations.put("a", "pause")
        val before = operations.snapshot()
        operations.put("b", "scan")
        operations.put("a", "resume")
        assertEquals(mapOf("a" to "resume", "b" to "scan"), operations.snapshot())
        operations.remove("a")
        assertEquals(mapOf("a" to "pause"), before)
        assertEquals(mapOf("b" to "scan"), operations.snapshot())
    }
}
