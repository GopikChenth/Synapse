package com.arcadelabs.synapse.features.quarantine

import androidx.compose.foundation.background
import com.arcadelabs.synapse.core.designsystem.SynapseIcons
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.arcadelabs.synapse.core.designsystem.SynapseDialogShape
import com.arcadelabs.synapse.core.designsystem.SynapsePillShape
import com.arcadelabs.synapse.core.designsystem.SynapseStatusColors
import com.arcadelabs.synapse.core.domain.models.CoreDiffHunk
import com.arcadelabs.synapse.core.domain.models.CoreDiffResponse
import com.arcadelabs.synapse.core.domain.models.CoreHunkType
import com.arcadelabs.synapse.core.domain.models.CoreQuarantineConflict
import com.arcadelabs.synapse.core.domain.models.CoreResolveAction
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuarantineDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: QuarantineViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val grouped = uiState.index.groups
    val expanded = remember(uiState.index) { mutableStateMapOf<Pair<String, String>, Boolean>() }
    val selections = remember(uiState.index) { uiState.index.folders.mapValues { ReviewSelection() } }
    var showRecovery by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.loadConflicts() }

    Dialog(onDismissRequest = onDismissRequest) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f)
                .widthIn(max = 840.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Quarantine",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            if (grouped.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                com.arcadelabs.synapse.core.designsystem.components.StatusBadge(
                                    text = "${grouped.size} files",
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                        Text(
                            text = "Resolve sync conflicts or restore deleted files.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(enabled = !uiState.isLoading, onClick = { viewModel.loadConflicts() }) {
                            Icon(SynapseIcons.Refresh, contentDescription = "Refresh Quarantine")
                        }
                        IconButton(onClick = onDismissRequest) {
                            Icon(SynapseIcons.Close, contentDescription = "Close")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Feedback Banner
                if (uiState.error != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = uiState.error ?: "",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (uiState.successMessage != null) {
                    Surface(
                        color = SynapseStatusColors.ConnectedContainer,
                        contentColor = SynapseStatusColors.OnConnectedContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = uiState.successMessage ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Main Content
                if (uiState.isLoading) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (grouped.isEmpty() && uiState.recoveries.isEmpty() && uiState.policies.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = androidx.compose.foundation.shape.CircleShape,
                                color = SynapseStatusColors.ConnectedContainer,
                                contentColor = SynapseStatusColors.OnConnectedContainer,
                                modifier = Modifier.size(64.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(SynapseIcons.CheckCircle, contentDescription = null, modifier = Modifier.size(36.dp))
                                }
                            }
                            Text(
                                text = "Nothing in Quarantine",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Pending conflicts and recoverable deletions appear here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (grouped.isEmpty()) {
                            item { Text("No pending conflicts", style = MaterialTheme.typography.titleMedium) }
                        }
                        if (uiState.policies.isEmpty() && grouped.isNotEmpty()) {
                            item { Text("Folder actions require an updated Synaptic Core. Check the engine and refresh.") }
                        }
                        (uiState.index.folders.keys + uiState.policies.keys).forEach { folder ->
                            val review = uiState.index.folders[folder]
                            item(key = "policy:$folder") {
                                FolderConflictOptions(folder, uiState.policies[folder], review,
                                    selections[folder] ?: remember { ReviewSelection() },
                                    onDefault = { viewModel.setDefault(folder, it) }) { deletes, writes, save ->
                                    if (review != null) viewModel.applyReview(folder, review, deletes, writes, save)
                                }
                            }
                            if (review != null) {
                                for ((label, files) in listOf("Deletions" to review.deletions,
                                    "Writes" to review.writes, "Individual review" to review.manual)) {
                                    if (files.isEmpty()) continue
                                    val key = folder to label
                                    val open = expanded[key] ?: false
                                    item(key = "toggle:$label:$folder") {
                                        FileToggle(label, files.size, open) { expanded[key] = it }
                                    }
                                    if (open) items(files, key = { it.first().conflictId }) { versions ->
                                        var index by remember(versions) { mutableStateOf(0) }
                                        val conflict = versions[index]
                                        if (versions.size > 1) {
                                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween) {
                                                TextButton(enabled = index > 0, onClick = { index-- }) { Text("Previous") }
                                                Text("Version ${index + 1} of ${versions.size}")
                                                TextButton(enabled = index < versions.lastIndex, onClick = { index++ }) { Text("Next") }
                                            }
                                        }
                                        ConflictItemCard(
                                            conflict = conflict,
                                            isSelected = uiState.selectedConflictId == conflict.conflictId,
                                            isDiffLoading = uiState.isDiffLoading && uiState.selectedConflictId == conflict.conflictId,
                                            diffResponse = if (uiState.selectedConflictId == conflict.conflictId) uiState.selectedDiff else null,
                                            onInspectDiffClick = { viewModel.inspectDiff(conflict.conflictId) },
                                            onResolve = { action -> viewModel.resolve(conflict.conflictId, action) },
                                            onIgnore = { viewModel.ignore(conflict.conflictId) }
                                        )
                                    }
                                }
                            }
                        }
                        if (uiState.recoveries.isNotEmpty()) {
                            item { FileToggle("Recently deleted", uiState.recoveries.size, showRecovery) { showRecovery = it } }
                            if (showRecovery) items(uiState.recoveries, key = { it.id }) { recovery ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(recovery.relativePath, style = MaterialTheme.typography.titleSmall)
                                            Text(recovery.folderId, style = MaterialTheme.typography.bodySmall)
                                        }
                                        TextButton(
                                            onClick = { viewModel.undoDeletion(recovery.id) },
                                            enabled = !uiState.isLoading
                                        ) { Text("Undo") }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Footer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismissRequest) {
                        Text("Done")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConflictItemCard(
    conflict: CoreQuarantineConflict,
    isSelected: Boolean,
    isDiffLoading: Boolean,
    diffResponse: CoreDiffResponse?,
    onInspectDiffClick: () -> Unit,
    onResolve: (CoreResolveAction) -> Unit,
    onIgnore: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = conflict.relativePath,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Folder: ${conflict.folderId}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                StatusPill(status = conflict.status)
            }

            if (conflict.stateDescription.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = conflict.stateDescription,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            val deletionConflict = conflict.localDeleted || conflict.remoteDeleted
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = when {
                    conflict.localDeleted -> "This device deleted the file. The other device edited it."
                    conflict.remoteDeleted -> "The other device deleted the file. This device edited it."
                    else -> "Keep both leaves this device’s file in place and saves the other version in Quarantine."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Actions wrap onto more lines on narrow windows.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (deletionConflict) {
                    val keep = if (conflict.localDeleted) CoreResolveAction.ACCEPT_REMOTE else CoreResolveAction.ACCEPT_LOCAL
                    val delete = if (conflict.localDeleted) CoreResolveAction.ACCEPT_LOCAL else CoreResolveAction.ACCEPT_REMOTE
                    Button(onClick = { onResolve(keep) }) { Text("Keep file") }
                    FilledTonalButton(onClick = { onResolve(delete) }) { Text("Accept deletion") }
                } else {
                    Button(onClick = { onResolve(CoreResolveAction.KEEP_BOTH) }) {
                        Text("Keep both")
                    }
                    FilledTonalButton(onClick = { onResolve(CoreResolveAction.ACCEPT_LOCAL) }) {
                        Text("Keep this device's")
                    }
                    FilledTonalButton(onClick = { onResolve(CoreResolveAction.ACCEPT_REMOTE) }) {
                        Text("Keep other device's")
                    }
                }
                OutlinedButton(onClick = onInspectDiffClick) {
                    Text(if (isSelected) "Hide changes" else "Compare")
                }
                // The engine lists only pending conflicts, so every card can be ignored.
                TextButton(onClick = onIgnore) { Text("Ignore") }
            }

            // Expanded Diff View
            if (isSelected) {
                Spacer(modifier = Modifier.height(12.dp))
                if (isDiffLoading) {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                } else if (diffResponse != null) {
                    DiffViewer(diffResponse = diffResponse)
                }
            }
        }
    }
}

@Composable
private fun StatusPill(status: String) {
    val (bg, fg) = when (status.uppercase()) {
        "PENDING" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        "RESOLVED" -> SynapseStatusColors.ConnectedContainer to SynapseStatusColors.OnConnectedContainer
        "IGNORED" -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }

    com.arcadelabs.synapse.core.designsystem.components.StatusBadge(
        text = status.lowercase().replaceFirstChar { it.uppercase() },
        containerColor = bg,
        contentColor = fg
    )
}

@Composable
private fun DiffViewer(diffResponse: CoreDiffResponse) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                // Cap the height before scrolling: this sits inside a LazyColumn item, which
                // measures children with an unbounded height and crashes a bare verticalScroll.
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            Text(
                text = diffResponse.relativePath,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (!diffResponse.baseAvailable && diffResponse.isText) {
                Text("Common ancestor unavailable", style = MaterialTheme.typography.bodySmall)
            }
            if (diffResponse.hunks.isEmpty()) {
                Text(
                    text = if (diffResponse.isText) "No changes to display." else "Binary file. Both versions are available for resolution.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                diffResponse.hunks.forEach { hunk ->
                    DiffHunkRow(hunk = hunk)
                }
            }
        }
    }
}

@Composable
private fun DiffHunkRow(hunk: CoreDiffHunk) {
    val (bg, prefix, textLines) = when (hunk.hunkType) {
        CoreHunkType.LOCAL_CHANGE -> Triple(
            SynapseStatusColors.ConnectedContainer,
            "+ [Local]  ",
            hunk.localLines
        )
        CoreHunkType.REMOTE_CHANGE -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            "+ [Remote] ",
            hunk.remoteLines
        )
        CoreHunkType.CONFLICT -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            "! [COLLIDE] ",
            (hunk.localLines.map { "Local: $it" } + hunk.remoteLines.map { "Remote: $it" })
        )
        CoreHunkType.UNCHANGED, CoreHunkType.IDENTICAL_CHANGE -> Triple(
            Color.Transparent,
            "  ",
            hunk.baseLines
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, shape = MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        textLines.forEach { line ->
            Text(
                text = "$prefix$line",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = contentColorFor(bg).takeIf { bg != Color.Transparent } ?: MaterialTheme.colorScheme.onSurface
            )
        }
    }
}


@Composable
private fun FileToggle(label: String, count: Int, open: Boolean, change: (Boolean) -> Unit) {
    Surface(onClick = { change(!open) }, shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$label · $count", style = MaterialTheme.typography.titleSmall)
                Text(if (open) "Hide files" else "Show files", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = open, onCheckedChange = change)
        }
    }
}
