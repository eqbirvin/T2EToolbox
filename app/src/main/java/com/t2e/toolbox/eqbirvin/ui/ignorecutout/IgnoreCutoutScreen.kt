package com.t2e.toolbox.eqbirvin.ui.ignorecutout

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.t2e.toolbox.eqbirvin.data.CutoutApplyResult
import com.t2e.toolbox.eqbirvin.data.CutoutRule
import com.t2e.toolbox.eqbirvin.data.CutoutSupport
import com.t2e.toolbox.eqbirvin.data.EDGE_TO_EDGE_TARGET_SDK
import com.t2e.toolbox.eqbirvin.data.ShizukuStatus
import com.t2e.toolbox.eqbirvin.ui.perappdpi.AppIcon

data class IgnoreCutoutActions(
    val onToggleGlobal: (Boolean) -> Unit,
    val onSetRule: (String, CutoutRule?) -> Unit,
    val onRestoreAll: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onShowAllAppsChange: (Boolean) -> Unit,
    val onRequestPermission: () -> Unit,
    val onRefresh: () -> Unit,
    val onBack: () -> Unit
)

private const val MAX_FAILURES_SHOWN = 5

/** Segmented options per app: Auto follows the global switch. */
private val RULE_OPTIONS: List<Pair<String, CutoutRule?>> = listOf(
    "Auto" to null,
    "On" to CutoutRule.FORCE_ON,
    "Off" to CutoutRule.EXCLUDE
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IgnoreCutoutScreen(
    uiState: IgnoreCutoutUiState,
    actions: IgnoreCutoutActions
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ignore Hole Punch") },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = actions.onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!uiState.isShizukuReady) {
                item(key = "shizuku") {
                    WarningCard(
                        title = when (uiState.shizukuStatus) {
                            ShizukuStatus.NO_PERMISSION -> "Shizuku Permission Required"
                            ShizukuStatus.NOT_RUNNING -> "Shizuku is Not Running"
                            ShizukuStatus.NOT_INSTALLED -> "Shizuku Not Installed"
                            else -> "Shizuku Unavailable"
                        },
                        body = "Changing how apps handle the camera cutout requires Shizuku to run app-compat commands.",
                        buttonLabel = if (uiState.shizukuStatus == ShizukuStatus.NO_PERMISSION) "Grant Shizuku Permission" else null,
                        onButtonClick = actions.onRequestPermission
                    )
                }
            } else if (uiState.support != CutoutSupport.SUPPORTED && uiState.support != CutoutSupport.UNKNOWN) {
                item(key = "support") {
                    WarningCard(
                        title = "Not Available on This Build",
                        body = when (uiState.support) {
                            CutoutSupport.NOT_PRESENT ->
                                "This Android build doesn't include the cutout override (OVERRIDE_LAYOUT_IN_DISPLAY_CUTOUT_MODE)."
                            CutoutSupport.NOT_OVERRIDABLE ->
                                "This Android build doesn't allow the cutout override to be changed."
                            else -> "Couldn't read the app-compat state. Tap refresh to try again."
                        },
                        buttonLabel = null,
                        onButtonClick = {}
                    )
                }
            }

            item(key = "global") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Apply to All Older Apps",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Covers ${uiState.olderAppCount} apps built for Android 14 or older. " +
                                    "Set an app to Off below to exclude it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.isGlobalEnabled,
                            onCheckedChange = actions.onToggleGlobal,
                            enabled = uiState.canChange && !uiState.isApplying
                        )
                    }
                }
            }

            item(key = "info") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("How it works", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(6.dp))
                        listOf(
                            "Full-screen and landscape apps draw under the camera instead of leaving a black bar.",
                            "Apps built for Android 15 or newer already do this.",
                            "Normal screens don't change: the status bar still surrounds the camera.",
                            "Apps that keep their own content clear of the camera won't look different.",
                            "Changes apply the next time an app starts. Swipe it away in Recents to apply now.",
                            "Turning an app or this feature off restores the app's previous setting."
                        ).forEach { line ->
                            Text(
                                text = "• $line",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item(key = "status") {
                StatusCard(uiState = uiState, onRestoreAll = actions.onRestoreAll)
            }

            item(key = "listHeader") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Apps", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = actions.onSearchQueryChange,
                        placeholder = { Text("Search apps...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { actions.onSearchQueryChange("") }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !uiState.showAllApps,
                            onClick = { actions.onShowAllAppsChange(false) },
                            label = { Text("Older apps") }
                        )
                        FilterChip(
                            selected = uiState.showAllApps,
                            onClick = { actions.onShowAllAppsChange(true) },
                            label = { Text("All apps") }
                        )
                    }
                }
            }

            if (uiState.isLoadingApps && uiState.apps.isEmpty()) {
                item(key = "loading") {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (uiState.apps.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = if (uiState.searchQuery.isEmpty()) "No older apps found. Choose All apps to see everything."
                        else "No matching apps found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
            }

            items(uiState.apps, key = { it.packageName }) { app ->
                CutoutAppRow(
                    app = app,
                    enabled = uiState.canChange && !uiState.isApplying,
                    onSetRule = actions.onSetRule
                )
            }
        }
    }
}

@Composable
private fun WarningCard(
    title: String,
    body: String,
    buttonLabel: String?,
    onButtonClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                if (buttonLabel != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onButtonClick,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(buttonLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(uiState: IgnoreCutoutUiState, onRestoreAll: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Active on ${uiState.activeCount} ${if (uiState.activeCount == 1) "app" else "apps"}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            if (uiState.isApplying) {
                Text("Applying changes...", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                uiState.lastResult?.let { ResultSummary(it) }
            }
            OutlinedButton(
                onClick = onRestoreAll,
                enabled = uiState.canChange && !uiState.isApplying && uiState.hasManagedApps
            ) {
                Text("Restore All Apps")
            }
        }
    }
}

@Composable
private fun ResultSummary(result: CutoutApplyResult) {
    val message = result.message
    when {
        message != null -> Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        result.enabledCount == 0 && result.restoredCount == 0 && result.failures.isEmpty() ->
            Text("Up to date. No changes were needed.", style = MaterialTheme.typography.bodySmall)
        else -> Text(
            text = "Turned on for ${result.enabledCount}, restored ${result.restoredCount}" +
                if (result.failures.isEmpty()) "." else ", ${result.failures.size} failed:",
            style = MaterialTheme.typography.bodySmall
        )
    }
    result.failures.take(MAX_FAILURES_SHOWN).forEach { failure ->
        Text(
            text = "${failure.packageName}: ${failure.message}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    if (result.failures.size > MAX_FAILURES_SHOWN) {
        Text(
            text = "...and ${result.failures.size - MAX_FAILURES_SHOWN} more",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CutoutAppRow(
    app: CutoutAppItem,
    enabled: Boolean,
    onSetRule: (String, CutoutRule?) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(drawable = app.icon, sizeDp = 36)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(
                        text = "${app.packageName} · SDK ${app.targetSdk}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    StatusText(app.status)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                RULE_OPTIONS.forEachIndexed { index, (label, rule) ->
                    SegmentedButton(
                        selected = app.rule == rule,
                        onClick = { onSetRule(app.packageName, rule) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = RULE_OPTIONS.size),
                        enabled = enabled
                    ) {
                        Text(label)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusText(status: CutoutAppStatus) {
    val (text, color) = when (status) {
        CutoutAppStatus.ACTIVE -> "Ignoring hole punch" to MaterialTheme.colorScheme.primary
        CutoutAppStatus.PENDING -> "Pending" to MaterialTheme.colorScheme.tertiary
        CutoutAppStatus.ALREADY_EDGE_TO_EDGE ->
            "Already full-screen (targets SDK $EDGE_TO_EDGE_TARGET_SDK+)" to MaterialTheme.colorScheme.onSurfaceVariant
        CutoutAppStatus.DEFAULT -> "Default" to Color.Unspecified
    }
    Text(text = text, style = MaterialTheme.typography.labelMedium, color = color)
}
