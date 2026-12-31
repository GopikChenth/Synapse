package com.arcadelabs.synapse.features.settings.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.arcadelabs.synapse.core.designsystem.components.SettingsContentPadding
import com.arcadelabs.synapse.core.designsystem.components.SettingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

internal enum class NetworkAccess(val message: String) {
    ALLOWED("Windows has a rule for Synapse on private networks. If pairing still fails, check that both devices use the same Wi-Fi and scan the QR code again."),
    MISSING("No matching private network rule was found. Nearby devices may be unable to send pairing requests."),
    POLICY("Windows blocks incoming exceptions or ignores local rules. Ask your administrator about private network access or use a trusted pairing relay on both devices."),
    BLOCKED("A Windows rule blocks Synapse. Review the rule with your administrator or configure a trusted pairing relay."),
    NO_PRIVATE("No private network detected. Connect to a trusted private network or use a pairing relay."),
    DISABLED("Windows Firewall is off for private networks. Review your Windows Security settings."),
    CANCELLED("Permission was cancelled. Choose Check again to retry."),
    FAILED("Windows did not confirm access. Check again or ask your administrator for help."),
    UNKNOWN("Couldn’t check Windows Firewall. Review private network rules for Synapse Core or use a pairing relay.")
}

internal fun checkWindowsAccess(engine: File, allow: Boolean = false): NetworkAccess {
    val script = checkNotNull(NetworkAccess::class.java.getResourceAsStream("/synapse-network.ps1"))
        .bufferedReader().use { it.readText() }
    val shell = File(System.getenv("SystemRoot"), "System32/WindowsPowerShell/v1.0/powershell.exe")
    val builder = ProcessBuilder(shell.path, "-NoProfile", "-NonInteractive", "-Command", script)
    builder.environment()["SYNAPSE_CHECK_ENGINE"] = engine.absolutePath
    builder.environment()["SYNAPSE_CHECK_ACTION"] = if (allow) "allow" else "check"
    builder.redirectError(ProcessBuilder.Redirect.DISCARD)
    val process = builder.start()
    try {
        if (!process.waitFor(if (allow) 120L else 25L, TimeUnit.SECONDS) || process.exitValue() != 0) {
            return NetworkAccess.UNKNOWN
        }
        val status = process.inputStream.bufferedReader().use { it.readText().trim() }
        return NetworkAccess.entries.find { it.name == status } ?: NetworkAccess.UNKNOWN
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}

@Composable
internal fun WindowsNetworkSettings(firstLaunch: Boolean = false) {
    if (!System.getProperty("os.name").startsWith("Windows")) return
    val resources = System.getProperty("compose.application.resources.dir") ?: return
    val engine = remember { File(resources, "synapse-core.exe") }
    val marker = remember { File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "Synapse/network-setup-v1") }
    var dismissed by remember { mutableStateOf(false) }
    if (dismissed) return
    var access by remember { mutableStateOf<NetworkAccess?>(null) }
    var allow by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        access = null
        val status = withContext(Dispatchers.IO) {
            if (!engine.isFile || (firstLaunch && attempt == 0 && marker.exists())) return@withContext null
            runCatching { checkWindowsAccess(engine, allow) }.getOrDefault(NetworkAccess.UNKNOWN)
        }
        if (status == null) {
            dismissed = true
            return@LaunchedEffect
        }
        access = status
        if (firstLaunch && attempt == 0) {
            confirm = status in setOf(NetworkAccess.MISSING, NetworkAccess.POLICY, NetworkAccess.BLOCKED)
            if (confirm || status == NetworkAccess.ALLOWED) {
                withContext(Dispatchers.IO) { runCatching { marker.createNewFile() } }
            }
        }
        if (firstLaunch && attempt > 0) confirm = true
    }
    val status = access
    if (!firstLaunch) {
        SettingsGroup(title = "Local network access") {
            Column(Modifier.fillMaxWidth().then(SettingsContentPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(status?.message ?: "Checking Windows Firewall…", style = MaterialTheme.typography.bodyMedium)
                if (status == NetworkAccess.MISSING) {
                    Button(onClick = { confirm = true }) { Text("Allow Local Network Access") }
                }
                TextButton(enabled = status != null, onClick = { allow = false; attempt++ }) { Text("Check again") }
            }
        }
    }
    if (confirm && status != null) {
        val canAllow = status == NetworkAccess.MISSING && !allow
        fun close() { confirm = false; dismissed = firstLaunch }
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text("Local network access") },
            text = { Text(if (canAllow)
                "Allow Synapse Core to receive pairing requests and sync on private networks? Windows will ask for administrator approval. Only UDP ports 21027 and 9190 from your local subnet will be allowed for this engine. You can remove the rule in Windows Firewall."
                else status.message) },
            confirmButton = {
                if (canAllow) {
                    Button(onClick = { confirm = false; allow = true; attempt++ }) { Text("Allow Local Network Access") }
                } else TextButton(onClick = { close() }) { Text("OK") }
            },
            dismissButton = {
                if (canAllow) TextButton(onClick = { close() }) { Text("Not now") }
            }
        )
    }
}
