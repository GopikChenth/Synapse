package com.arcadelabs.synapse.features.quarantine

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.arcadelabs.synapse.core.domain.models.CoreResolveAction
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val choices = linkedMapOf(
    "KEEP_BOTH" to "Keep both",
    "ACCEPT_LOCAL" to "Keep this device’s version",
    "ACCEPT_REMOTE" to "Keep the other device’s version",
    "THREE_WAY_AUTO" to "Merge compatible edits and ask about the rest",
    "MANUAL" to "Always ask about different versions"
)

internal class ReviewSelection {
    val deletion = mutableStateOf<Boolean?>(null)
    val write = mutableStateOf<CoreResolveAction?>(null)
    val rememberWrite = mutableStateOf(false)
}

@Composable
internal fun FolderConflictOptions(
    folder: String,
    policy: String?,
    review: FolderReview?,
    selection: ReviewSelection,
    onDefault: (String) -> Unit,
    onApply: (Boolean?, CoreResolveAction?, Boolean) -> Unit
) {
    var defaults by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var deletes by selection.deletion
    var writes by selection.write
    var save by selection.rememberWrite
    val deleteCount = review?.deletions?.size ?: 0
    val writeCount = review?.writes?.size ?: 0
    val total = (if (deletes != null) deleteCount else 0) + (if (writes != null) writeCount else 0)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(folder, style = MaterialTheme.typography.titleMedium)
            if (policy != null) {
                TextButton(onClick = { defaults = true }) {
                    Text("Write default · ${choices[policy] ?: policy}")
                }
            }
            if (deleteCount + writeCount > 0 && policy != null) {
                Text("Current review", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text("Only the files selected here will change. New arrivals wait for the next review.",
                    style = MaterialTheme.typography.bodySmall)
                if (deleteCount > 0) {
                    val here = review!!.deletions.count { it.single().localDeleted }
                    Text("Deletions · $deleteCount", style = MaterialTheme.typography.titleSmall)
                    Text("$here deleted here · ${deleteCount - here} deleted remotely",
                        style = MaterialTheme.typography.bodySmall)
                    Choice("Decide later", deletes == null) { deletes = null }
                    Choice("Keep edited files", deletes == false) { deletes = false }
                    Choice("Accept all deletions", deletes == true) { deletes = true }
                }
                if (writeCount > 0) {
                    Text("Writes · $writeCount", style = MaterialTheme.typography.titleSmall)
                    Choice("Decide later", writes == null) { writes = null }
                    for (action in listOf(CoreResolveAction.KEEP_BOTH, CoreResolveAction.ACCEPT_LOCAL, CoreResolveAction.ACCEPT_REMOTE)) {
                        Choice(choices.getValue(action.name), writes == action) { writes = action }
                    }
                    if (writes != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = save, onCheckedChange = { save = it })
                            Text("Remember this write choice for the folder")
                        }
                    }
                }
                TextButton(onClick = {
                    deletes = if (deleteCount > 0) false else null
                    writes = if (writeCount > 0) CoreResolveAction.KEEP_BOTH else null
                    save = false
                }) { Text("Select all · preserve every copy") }
                Button(enabled = total > 0, onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (total == 0) "Choose an action" else "Review $total files")
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Apply to $total files?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(folder, style = MaterialTheme.typography.titleMedium)
                when (deletes) {
                    true -> Text("Accept $deleteCount deletions. Edited files may be removed here and on paired devices.",
                        color = MaterialTheme.colorScheme.error)
                    false -> Text("Keep $deleteCount edited files and reject their deletions.")
                    null -> Unit
                }
                when (writes) {
                    CoreResolveAction.KEEP_BOTH -> Text("Keep $writeCount local files and save incoming copies in Quarantine.")
                    CoreResolveAction.ACCEPT_LOCAL -> Text("Keep $writeCount local files and reject incoming edits.")
                    CoreResolveAction.ACCEPT_REMOTE -> Text("Replace $writeCount local files with incoming versions.")
                    else -> Unit
                }
                if (save && writes != null) Text("This write choice will become the folder default.")
                Text("Changes can sync to other devices. Changed or ambiguous files are skipped.")
            }
        },
        confirmButton = { Button(onClick = {
            confirm = false
            onApply(deletes, writes, save && writes != null)
        }) { Text(if (deletes == true) "Apply including deletions" else "Apply choices") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
    )
    if (defaults && policy != null) {
        var choice by remember(policy) { mutableStateOf(policy) }
        AlertDialog(
            onDismissRequest = { defaults = false },
            title = { Text("Folder default") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("For future writes in $folder. Deletions still require review.")
                    choices.forEach { (value, label) -> Choice(label, choice == value) { choice = value } }
                }
            },
            confirmButton = { Button(enabled = choice != policy, onClick = {
                defaults = false
                onDefault(choice)
            }) { Text("Save default") } },
            dismissButton = { TextButton(onClick = { defaults = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = choose)
        .heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
