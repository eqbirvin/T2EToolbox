package com.t2e.toolbox.eqbirvin.ui.appmanager

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.t2e.toolbox.eqbirvin.data.AppBatchProgress
import com.t2e.toolbox.eqbirvin.data.AppManagerPreset
import com.t2e.toolbox.eqbirvin.data.ShizukuStatus

@Composable
fun AppManagerShizukuWarning(status: ShizukuStatus, onRequestPermission: () -> Unit) {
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
                    text = "Disabling, uninstalling and restoring apps runs package manager commands, which need Shizuku. You can still browse the list.",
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
fun AppManagerProgressCard(progress: AppBatchProgress) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            val text = if (progress.total > 0 && progress.done < progress.total) {
                "Working ${progress.done + 1} of ${progress.total}: ${progress.currentLabel}"
            } else {
                "Working…"
            }
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            if (progress.total > 0) {
                LinearProgressIndicator(
                    progress = { progress.done.toFloat() / progress.total },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
fun AppManagerStatusCard(
    message: String,
    isError: Boolean,
    failureLines: List<String>,
    onDismiss: () -> Unit
) {
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val content = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Card(
        colors = CardDefaults.cardColors(containerColor = container),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = content)
            for (line in failureLines) {
                Text("• $line", style = MaterialTheme.typography.bodySmall, color = content)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text("Dismiss")
            }
        }
    }
}

@Composable
fun AppManagerPresetCard(
    appliedCount: Int,
    totalCount: Int,
    enabled: Boolean,
    onOpen: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(AppManagerPreset.NAME, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Disables or removes the $totalCount apps you had turned off before (the pedometer stays). $appliedCount of $totalCount are already in that state.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onOpen, enabled = enabled) {
                Text("Review & Apply")
            }
        }
    }
}

@Composable
fun AppManagerUndoCard(changedCount: Int, enabled: Boolean, onUndo: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Changed by T2E Toolbox", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "$changedCount ${if (changedCount == 1) "app is" else "apps are"} not in the state they were in before T2E Toolbox changed them. Their original state is saved.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onUndo, enabled = enabled) {
                Text("Undo All Changes")
            }
        }
    }
}
