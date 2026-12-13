package com.arcadelabs.synapse.features.status.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arcadelabs.synapse.core.designsystem.SynapseIcons
import com.arcadelabs.synapse.core.prefs.PreferencesHelper
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun engineUptime(seconds: Long): String = when {
    seconds >= 86400 -> "${seconds / 86400}d ${seconds / 3600 % 24}h"
    seconds >= 3600 -> "${seconds / 3600}h ${seconds / 60 % 60}m"
    seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds.coerceAtLeast(0)}s"
}

@Composable
fun StatusScreen(
    isRunning: Boolean,
    onRunningChanged: ((Boolean) -> Unit)?,
    engineMessage: String? = null,
    preferences: PreferencesHelper = org.koin.compose.koinInject(),
    supportsStartOnBoot: Boolean = false,
    viewModel: StatusViewModel = koinViewModel()
) {
    val status by viewModel.statusState.collectAsState()
    val autoStart by preferences.autoStartFlow.collectAsState()
    val data = status.snapshot
    val enabled = if (onRunningChanged == null) status.isRunning else isRunning
    val live = enabled && status.isRunning && engineMessage == null
    val colors = MaterialTheme.colorScheme
    val errors = data?.folderStates?.get("error") ?: 0
    val title = when {
        !enabled -> "Engine stopped"
        !live -> "Engine waiting"
        errors > 0 -> "Check folders"
        data?.syncState.equals("syncing", ignoreCase = true) -> "Syncing"
        else -> "Engine running"
    }
    val detail = engineMessage ?: when {
        onRunningChanged == null -> "Managed by the connected device"
        !enabled -> "Start to sync changes across your devices."
        !live -> "Connecting to the local service…"
        errors > 0 -> "Folders needing attention · $errors"
        data?.numConnected == 0 -> "Ready for devices to connect"
        else -> "Watching for changes"
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .background(colors.surfaceContainerLow, RoundedCornerShape(36.dp))
                .padding(horizontal = 16.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(5.dp))
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            EngineSwitch(enabled, title, onRunningChanged)
        }
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(if (live) "Live activity" else if (data != null) "Last session" else "Engine activity",
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Metric(Modifier.weight(1f), SynapseIcons.History, "Uptime", data?.let { engineUptime(it.uptime) },
                    RoundedCornerShape(26.dp, 8.dp, 8.dp, 8.dp))
                Metric(Modifier.weight(1f), SynapseIcons.Devices, "Connected devices", data?.numConnected?.toString(),
                    RoundedCornerShape(8.dp, 26.dp, 8.dp, 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Metric(Modifier.weight(1f), SynapseIcons.Folder, "Monitored folders", data?.numFolders?.toString(),
                    RoundedCornerShape(8.dp, 8.dp, 8.dp, 26.dp))
                Metric(Modifier.weight(1f), SynapseIcons.Warning, "Open conflicts", data?.pendingConflicts?.toString(),
                    RoundedCornerShape(8.dp, 8.dp, 26.dp, 8.dp), (data?.pendingConflicts ?: 0) > 0)
            }
            if (data == null) {
                Text("Activity appears after the first connection.", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, modifier = Modifier.padding(8.dp))
            }
        }
        if (supportsStartOnBoot) {
            ListItem(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                leadingContent = { Icon(SynapseIcons.Power, null) },
                headlineContent = { Text("Start on boot") },
                supportingContent = { Text("Run the engine after a restart") },
                trailingContent = { Switch(checked = autoStart, onCheckedChange = { preferences.autoStart = it }) }
            )
        }
        if (status.version.isNotBlank()) {
            Text("Synaptic Core · ${status.version}", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun EngineSwitch(enabled: Boolean, title: String, onChange: ((Boolean) -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .91f else 1f, spring(dampingRatio = .48f))
    val depth by animateFloatAsState(if (pressed) 0f else if (enabled) .024f else .06f, spring(dampingRatio = .52f))
    val fill by animateColorAsState(if (enabled) colors.primaryContainer else colors.primary)
    val ink = if (enabled) colors.onPrimaryContainer else colors.onPrimary
    val haptic = LocalHapticFeedback.current
    val action = when {
        onChange == null -> if (enabled) "Online" else "Offline"
        enabled -> "Stop engine"
        else -> "Start engine"
    }
    Box(Modifier.size(192.dp).scale(scale).semantics { stateDescription = title }
        .clickable(interactionSource = interaction, indication = null, enabled = onChange != null,
            role = Role.Button, onClickLabel = action) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onChange?.invoke(!enabled)
        }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val path = Path()
            for (i in 0..360) {
                val angle = i * PI / 180
                val radius = r * (.827f + depth * cos(12 * angle).toFloat())
                val unit = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                val point = center + unit * radius
                if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                if (i < 360 && i % 6 == 0) {
                    drawLine(colors.primary.copy(alpha = if (enabled || i % 30 == 0) .75f else .25f),
                        center + unit * (r * .93f), center + unit * (r * .99f), 2.dp.toPx(), StrokeCap.Round)
                }
            }
            path.close()
            drawPath(path, fill)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(SynapseIcons.Power, contentDescription = null, modifier = Modifier.size(58.dp), tint = ink)
            Text(action, color = ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                modifier = Modifier.widthIn(max = 120.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun Metric(modifier: Modifier, icon: ImageVector, label: String, value: String?,
                   shape: RoundedCornerShape, alert: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.background(if (alert) colors.errorContainer else colors.surfaceContainer, shape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = if (alert) colors.onErrorContainer else colors.primary)
            Text(value ?: "—", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = if (alert) colors.onErrorContainer else colors.onSurfaceVariant)
    }
}
