package com.arcadelabs.synapse.features.quarantine

import com.arcadelabs.synapse.core.domain.models.CoreQuarantineConflict
import com.arcadelabs.synapse.core.domain.models.CoreResolveAction
import kotlin.test.Test
import kotlin.test.assertEquals

class FolderActionsTest {
    @Test
    fun bulkResolutionIsScopedAndSkipsAmbiguousAndDeletedVersions() {
        val one = CoreQuarantineConflict("a", "notes", "one.md", localRevision = "l",
            remoteRevision = "r", stagedPayloadPath = "quarantine/a", detectedAt = 1)
        val entries = listOf(one, one.copy(conflictId = "b", folderId = "other"),
            one.copy(conflictId = "c", relativePath = "two.md", localDeleted = true),
            one.copy(conflictId = "d", relativePath = "three.md", remoteDeleted = true),
            one.copy(conflictId = "e", relativePath = "four.md"),
            one.copy(conflictId = "f", relativePath = "four.md", remoteRevision = "r2"),
            one.copy(conflictId = "g", relativePath = "five.md", isTerminal = true))
        val index = ConflictIndex(entries)
        assertEquals(5, index.groups.size)
        assertEquals(2, index.groups.single { it.first().relativePath == "four.md" }.size)
        val notes = index.folders.getValue("notes")
        assertEquals(listOf("a"), notes.writes.map { it.single().conflictId })
        assertEquals(listOf("b"), index.folders.getValue("other").writes.map { it.single().conflictId })
        assertEquals(1, notes.manual.size)
        assertEquals(listOf("c"), notes.deletionActions(true)[CoreResolveAction.ACCEPT_LOCAL].orEmpty())
        assertEquals(listOf("d"), notes.deletionActions(true)[CoreResolveAction.ACCEPT_REMOTE].orEmpty())
        assertEquals(listOf("d"), notes.deletionActions(false)[CoreResolveAction.ACCEPT_LOCAL].orEmpty())
        assertEquals(listOf("c"), notes.deletionActions(false)[CoreResolveAction.ACCEPT_REMOTE].orEmpty())
    }
}
