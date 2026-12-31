package com.arcadelabs.synapse

import androidx.compose.runtime.Composable

internal fun replaceRelayFile(tmp: java.io.File, target: java.io.File) {
    java.nio.file.Files.move(tmp.toPath(), target.toPath(),
        java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
}

class JVMPlatform: Platform {
    @Composable
    override fun PairingRelaySettings() {
        val base = System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
        RelaySettings(java.io.File(base, "Synapse/syncthing-home"), ::replaceRelayFile)
    }

    override val name: String = "Java ${System.getProperty("java.version")}"
}

actual fun getPlatform(): Platform = JVMPlatform()

@Composable
actual fun SynapseBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // No-op on JVM
}
