package com.arcadelabs.synapse.ui

import com.arcadelabs.synapse.core.domain.models.formatDeviceId
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.arcadelabs.synapse.core.designsystem.SynapseIcons

/*
 * Material 3 basic dialogs shared by the mobile and desktop shells.
 * Actions are text buttons (dismiss on the left, confirm on the right),
 * the headline uses the AlertDialog default (headlineSmall), and the
 * hero icon follows the M3 "dialog with icon" pattern.
 */

@Composable
fun PairingRequestSentDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(SynapseIcons.Devices, contentDescription = null) },
        title = { Text("Waiting for pairing") },
        text = { Text("Your engine queued the invitation. Keep both apps open and check Settings on the other device within 3 minutes.\n\nNo request? Scan the other device’s QR code on the same Wi-Fi. On Windows, check Settings → Local network access. If direct pairing is blocked, configure the same trusted pairing relay on both devices.") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
    )
}

@Composable
fun PairingRequestDialog(
    deviceName: String,
    deviceId: String,
    address: String,
    onAccept: () -> Unit,
    onConfigure: () -> Unit,
    onDismiss: () -> Unit,
    onReviewInSettings: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = { onReviewInSettings?.invoke() },
        icon = { Icon(SynapseIcons.Devices, contentDescription = null) },
        title = { Text("Pairing request") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("A device wants to pair with this one.")
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    deviceName.ifEmpty { "Unnamed device" },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(deviceId.formatDeviceId(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                if (address.isNotEmpty()) {
                    Text(address, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onAccept) { Text("Accept") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Dismiss") }
                TextButton(onClick = onConfigure) { Text("Configure") }
                if (onReviewInSettings != null) {
                    TextButton(onClick = onReviewInSettings) { Text("Review in Settings") }
                }
            }
        }
    )
}

@Composable
fun FolderOfferDialog(
    folderLabel: String,
    folderId: String,
    offeredByDeviceId: String,
    selectDirectory: ((onPathSelected: (String) -> Unit) -> Unit)?,
    onAccept: suspend (String) -> Unit,
    onDismiss: suspend () -> Unit
) {
    var path by remember(folderId, offeredByDeviceId) { mutableStateOf("") }
    var busy by remember(folderId, offeredByDeviceId) { mutableStateOf(false) }
    var error by remember(folderId, offeredByDeviceId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit(action: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not update the folder invitation."
            } finally {
                busy = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { /* stays open until the user chooses */ },
        icon = { Icon(SynapseIcons.Folder, contentDescription = null) },
        title = { Text("Folder shared with you") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("A device wants to share a folder with this one.")
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    folderLabel.ifEmpty { "Unnamed folder" },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text("Folder ID: $folderId", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                Text(
                    "From: ${offeredByDeviceId.formatDeviceId()}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    singleLine = true,
                    enabled = !busy,
                    label = { Text("Save to folder") },
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = if (selectDirectory != null) {
                        {
                            IconButton(onClick = { selectDirectory { path = it } }) {
                                Icon(SynapseIcons.Folder, contentDescription = "Browse")
                            }
                        }
                    } else null
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && path.isNotBlank(),
                onClick = { submit { onAccept(path.trim()) } }
            ) { Text("Accept") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { submit(onDismiss) }) { Text("Decline") }
        }
    )
}

/** Confirmation dialog. [destructive] colors the confirm action with the error role. */
@Composable
fun ConfirmDialog(
    icon: ImageVector,
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(icon, contentDescription = null) },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                }
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
