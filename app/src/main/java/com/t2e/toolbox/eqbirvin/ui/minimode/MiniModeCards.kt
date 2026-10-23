package com.t2e.toolbox.eqbirvin.ui.minimode

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.t2e.toolbox.eqbirvin.data.MiniModeRatio
import com.t2e.toolbox.eqbirvin.data.MiniModeResult
import com.t2e.toolbox.eqbirvin.data.ShizukuStatus
import com.t2e.toolbox.eqbirvin.ui.perappdpi.AppIcon

@Composable
fun MiniModeShizukuWarning(status: ShizukuStatus, onRequestPermission: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when (status) {
                        ShizukuStatus.NO_PERMISSION -> "Shizuku Permission Required"
                        ShizukuStatus.NOT_RUNNING -> "Shizuku is Not Running"
                        ShizukuStatus.NOT_INSTALLED -> "Shizuku Not Installed"
                        else -> "Shizuku Unavailable"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Mini Mode changes the screen resolution with a window manager command, which needs Shizuku.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                if (status == ShizukuStatus.NO_PERMISSION) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Grant Shizuku Permission")
                    }
                }
            }
        }
    }
}

@Composable
fun MiniModeStatusCard(uiState: MiniModeUiState, actions: MiniModeActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Mini Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (uiState.isActive) "On (${uiState.ratio.label})" else "Off",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (uiState.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.isActive,
                    onCheckedChange = actions.onSetOn,
                    enabled = uiState.isShizukuReady
                )
            }
            Text(
                text = "Works like the Quick Settings tile. Turned on here or from the tile, it stays on in every app until you turn it off. Turning it off inside an automatic app keeps it off until you leave that app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (uiState.canRequestTile) {
                OutlinedButton(onClick = actions.onRequestAddTile, modifier = Modifier.fillMaxWidth()) {
                    Text("Add Quick Settings Tile")
                }
            }
            uiState.tileMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun MiniModeRatioHeader(densityDpi: Int?) {
    Column(modifier = Modifier.padding(top = 4.dp)) {
        Text("Aspect Ratio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Your display density${densityDpi?.let { " ($it dpi)" }.orEmpty()} is kept, so text and icons stay exactly the same size. Only the usable width changes, with black bars on the sides.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun MiniModeRatioRow(option: MiniModeRatioOption, selected: Boolean, onSelect: (MiniModeRatio) -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(option.ratio) }),
        colors = if (selected) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            CardDefaults.cardColors()
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(option.ratio.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(option.ratio.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (option.size != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text("${option.size.width} × ${option.size.height}", style = MaterialTheme.typography.bodyMedium)
                    option.widthDp?.let {
                        Text("$it dp wide", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun MiniModeAutoCard(uiState: MiniModeUiState, actions: MiniModeActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Automatic per App", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Turns Mini Mode on while a selected app is open and off when you leave it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.isAutoEnabled,
                    onCheckedChange = actions.onSetAutoEnabled,
                    enabled = uiState.isShizukuReady
                )
            }
            if (uiState.isAutoEnabled && !uiState.isServiceConnected) {
                Text(
                    text = "The Unified Pull-Down Service (accessibility) is off, so the app in front can't be detected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                Button(onClick = actions.onOpenAccessibilitySettings, modifier = Modifier.fillMaxWidth()) {
                    Text("Open Accessibility Settings")
                }
            }
            if (uiState.isAutoEnabled) {
                OutlinedButton(onClick = actions.onOpenAppPicker, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Add App")
                }
                if (uiState.apps.isEmpty()) {
                    Text(
                        text = "No apps selected yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun MiniModeAppRowItem(app: MiniModeAppRow, onRemove: (String) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcon(drawable = app.icon, sizeDp = 36)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (app.hasDpiRule) {
                    Text(
                        text = "Its Per-App DPI rule is paused while Mini Mode handles this app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = { onRemove(app.packageName) }) {
                Icon(Icons.Default.Delete, contentDescription = "Remove ${app.label}")
            }
        }
    }
}

@Composable
fun MiniModeLastResultCard(result: MiniModeResult, time: String?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (result.success) {
            CardDefaults.cardColors()
        } else {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        }
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Last Change", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${if (result.success) "Succeeded" else "Failed"} (${result.action})${time?.let { " at $it" }.orEmpty()}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(result.message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun MiniModeInfoCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Good to Know", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = "• Switching Mini Mode on or off makes the app on screen redraw its layout, like rotating a phone.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "• Works together with Display Fix: Mini Mode is built on top of whichever resolution is active.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "• Your previous resolution is saved before every change and restored when Mini Mode turns off. A restart always turns Mini Mode off.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
