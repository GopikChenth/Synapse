package com.arcadelabs.synapse.features.dashboard.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arcadelabs.synapse.features.devices.ui.DeviceViewModel
import com.arcadelabs.synapse.features.folders.ui.FolderViewModel
import com.arcadelabs.synapse.features.status.ui.StatusViewModel
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MobileDashboardScreen(
    active: Boolean,
    onAddFolderClick: () -> Unit,
    onAddDeviceClick: () -> Unit,
    onShowDeviceIdClick: () -> Unit,
    onRecentChangesClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onNavigateToFolders: () -> Unit,
    onNavigateToDevices: () -> Unit,
    onOpenQuarantineClick: () -> Unit = {},
    folderViewModel: FolderViewModel = koinViewModel(),
    deviceViewModel: DeviceViewModel = koinViewModel(),
    statusViewModel: StatusViewModel = koinViewModel()
) {
    val folders by folderViewModel.foldersState.collectAsState()
    val devices by deviceViewModel.devices.collectAsState()
    val statusState by statusViewModel.statusState.collectAsState()
    
    val folderIds = remember(folders) { folders.map { it.id }.sorted() }
    val totals by statusViewModel.dashboard.totals.collectAsState()
    LaunchedEffect(active, statusState.isRunning, statusState.myId, folderIds) {
        if (active && statusState.isRunning) {
            statusViewModel.dashboard.observe(statusState.myId, folderIds, includeActivity = true)
        }
    }
    val syncConflictsCount = (statusState.snapshot?.pendingConflicts ?: 0).toLong()

    val clipboardManager = LocalClipboardManager.current
    var showCopyFeedback by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    // M3 snackbar confirmation for "copy device ID"
    LaunchedEffect(showCopyFeedback) {
        if (showCopyFeedback) {
            snackbarHostState.showSnackbar("Device ID copied")
            showCopyFeedback = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Engine status header card
            HeaderStatusCard(
                isRunning = statusState.isRunning,
                uptime = statusState.uptime
            )
            
            // 2. Summary stats cards (Folders & Devices)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val pausedCount = folders.count { it.paused }
                FolderSummaryCard(
                    foldersCount = folders.size,
                    pausedCount = pausedCount,
                    onNavigateToFolders = onNavigateToFolders,
                    modifier = Modifier.weight(1f)
                )
                
                val onlineDevices = devices.count { it.connected }
                DeviceSummaryCard(
                    devicesCount = devices.size,
                    onlineCount = onlineDevices,
                    onNavigateToDevices = onNavigateToDevices,
                    modifier = Modifier.weight(1f)
                )
            }
            
            // 3. Detailed stats (Sync & System status details)
            Text(
                text = "Sync & System Details",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 8.dp)
            )
            
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SyncedVolumeCard(
                    totalLocalBytes = totals.bytes,
                    modifier = Modifier.fillMaxWidth()
                )
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SyncActivityCard(
                        syncActivityCount = totals.activity,
                        modifier = Modifier.weight(1f)
                    )
                    
                    SyncConflictsCard(
                        conflictCount = syncConflictsCount,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenQuarantineClick
                    )
                }
            }

            // 5. Shared Device ID card
            val myId = statusState.myId
            if (myId.isNotEmpty()) {
                ThisDeviceCard(
                    myId = myId,
                    onShowDeviceIdClick = onShowDeviceIdClick,
                    onCopyClick = {
                        clipboardManager.setText(AnnotatedString(myId))
                        showCopyFeedback = true
                    }
                )
            }

            if (statusState.version.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Synapse Engine ${statusState.version}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            }
        }
        
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}
