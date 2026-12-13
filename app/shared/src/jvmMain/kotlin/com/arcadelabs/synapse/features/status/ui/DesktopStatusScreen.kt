package com.arcadelabs.synapse.features.status.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.arcadelabs.synapse.core.designsystem.components.DesktopPage

/** Desktop status page: the shared M3 status content in a desktop page layout. */
@Composable
fun DesktopStatusScreen(
    isRunning: Boolean,
    onRunningChanged: (Boolean) -> Unit
) {
    DesktopPage(title = "Engine", maxContentWidth = 840.dp) {
        StatusScreen(isRunning, onRunningChanged)
    }
}
