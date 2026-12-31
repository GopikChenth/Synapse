package com.arcadelabs.synapse

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.arcadelabs.synapse.core.designsystem.components.SettingsContentPadding
import com.arcadelabs.synapse.core.designsystem.components.SettingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

internal fun validRelay(value: String): Boolean = value.isEmpty() || runCatching {
    val url = URI(value)
    url.scheme.equals("https", ignoreCase = true) && !url.host.isNullOrBlank() &&
        url.rawUserInfo == null && url.rawQuery == null && url.rawFragment == null &&
        (url.port == -1 || url.port in 1..65535) && !url.rawAuthority.endsWith(':')
}.getOrDefault(false)

internal fun saveRelay(home: File, value: String, replace: (File, File) -> Unit) {
    require(validRelay(value))
    val file = File(home, "pairing-relay-url")
    val tmp = File.createTempFile("pairing-relay-", ".tmp", home)
    try {
        tmp.writeText(value)
        replace(tmp, file)
    } finally {
        tmp.delete()
    }
}

@Composable
internal fun RelaySettings(home: File, replace: (File, File) -> Unit) {
    val scope = rememberCoroutineScope()
    var saved by remember(home) { mutableStateOf<String?>(null) }
    var input by remember(home) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val managed = remember { !System.getenv("SYNAPSE_PAIRING_RELAY").isNullOrBlank() }
    LaunchedEffect(home) {
        if (managed) return@LaunchedEffect
        val value = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(home, "pairing-relay-url")
                if (file.exists()) file.readText().trim() else ""
            }.getOrNull()
        }
        if (value == null) message = "Couldn’t read the pairing relay configuration."
        else {
            saved = value
            input = value
        }
    }
    val value = input.trim()
    val valid = validRelay(value)
    SettingsGroup(title = "Pairing relay") {
        Column(Modifier.fillMaxWidth().then(SettingsContentPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("If direct pairing fails, Core can send signed invitations through a trusted HTTPS relay. Use the same URL on both devices. The operator can see device IDs and connection metadata.",
                style = MaterialTheme.typography.bodyMedium)
            if (managed) {
                Text("The engine’s environment controls this relay.")
            } else {
                OutlinedTextField(
                    value = input, onValueChange = { input = it; message = null },
                    label = { Text("Relay URL (optional)") },
                    placeholder = { Text("https://relay.example.org") },
                    enabled = saved != null && !busy, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), isError = !valid,
                    supportingText = { Text(if (valid) "Clear the URL and save to disable this relay."
                        else "Use HTTPS without credentials, a query or a fragment.") }
                )
                Button(enabled = saved != null && valid && saved != value && !busy, onClick = {
                    busy = true
                    scope.launch {
                        val success = withContext(Dispatchers.IO) { runCatching { saveRelay(home, value, replace) }.isSuccess }
                        busy = false
                        if (success) {
                            saved = value
                            message = "Saved. Restart the engine on this device before pairing again."
                        } else message = "Couldn’t save the relay. Check the engine folder permissions."
                    }
                }) { Text("Save relay") }
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
