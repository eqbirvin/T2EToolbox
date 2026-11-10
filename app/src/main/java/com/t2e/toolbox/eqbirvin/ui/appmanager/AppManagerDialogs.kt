package com.t2e.toolbox.eqbirvin.ui.appmanager

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.t2e.toolbox.eqbirvin.data.AppAction
import com.t2e.toolbox.eqbirvin.data.AppManagerCommands
import com.t2e.toolbox.eqbirvin.data.ManagedApp

/** Choosing an action in this dialog is the confirmation; it states what each action does. */
@Composable
fun AppActionDialog(
    app: ManagedApp,
    enabled: Boolean,
    onAction: (AppAction) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Currently: ", style = MaterialTheme.typography.bodyMedium)
                    AppStateBadge(app.state)
                    Text(
                        text = if (app.isSystem) "  System app" else "  User app",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (app.isProtected) {
                    Text(
                        text = "Protected: changing this app could break the system, Shizuku or T2E Toolbox, so App Manager won't touch it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                        text = actionHelp(app),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    for (action in AppManagerCommands.availableActions(app.state)) {
                        val destructive = action == AppAction.UNINSTALL
                        val label = if (action == AppAction.UNINSTALL && !app.isSystem) "Uninstall (permanent)" else action.label
                        if (destructive) {
                            Button(
                                onClick = { onAction(action) },
                                enabled = enabled,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(label) }
                        } else {
                            OutlinedButton(
                                onClick = { onAction(action) },
                                enabled = enabled,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(label) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun actionHelp(app: ManagedApp): String = buildString {
    append("Disable hides the app and stops it from running; Enable brings it back. ")
    if (app.isSystem) {
        append("Uninstall removes this system app for your user only. The APK stays on the system partition, so Restore brings it back any time, and a factory reset restores it too.")
    } else {
        append("Uninstall fully removes this user app and its data. It can't be restored here; reinstall it from the Play Store.")
    }
}

@Composable
fun PresetDialog(
    rows: List<PresetRow>,
    selection: Set<String>,
    onToggle: (String) -> Unit,
    onSetAll: (Boolean) -> Unit,
    onApply: () -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f),
            shape = MaterialTheme.shapes.large
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("My debloat setup", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Untick anything you want to keep. Apply sets each ticked app to its target state; Restore turns ticked apps back on. Removed system apps can always be restored.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onSetAll(true) }) { Text("Select all") }
                    TextButton(onClick = { onSetAll(false) }) { Text("Select none") }
                }
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(rows, key = { it.packageName }) { row ->
                        PresetRowItem(row, checked = row.packageName in selection, onToggle = onToggle)
                    }
                }
                Spacer(Modifier.height(8.dp))
                val count = selection.size
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onRestore, enabled = count > 0, modifier = Modifier.weight(1f)) {
                        Text("Restore")
                    }
                    Button(onClick = onApply, enabled = count > 0, modifier = Modifier.weight(1f)) {
                        Text("Apply ($count)")
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Close") }
            }
        }
    }
}

@Composable
private fun PresetRowItem(row: PresetRow, checked: Boolean, onToggle: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(row.packageName) }
            .padding(vertical = 4.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle(row.packageName) })
        Column(modifier = Modifier.weight(1f)) {
            Text(row.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = row.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val status = when {
                row.currentState == null -> "Not on this device"
                row.isProtected -> "Protected, skipped"
                row.isApplied -> "${row.action.label}: done"
                else -> "${row.action.label} (now ${row.currentState.label.lowercase()})"
            }
            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            row.note?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun UndoAllConfirmDialog(changedCount: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Undo all changes?") },
        text = {
            Text("Puts $changedCount ${if (changedCount == 1) "app" else "apps"} back into the state they were in before T2E Toolbox first changed them.")
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text("Undo All") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
