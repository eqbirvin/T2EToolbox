package com.t2e.toolbox.eqbirvin.ui.appmanager

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.t2e.toolbox.eqbirvin.data.AppAction
import com.t2e.toolbox.eqbirvin.data.AppFilter
import com.t2e.toolbox.eqbirvin.data.AppPackageState
import com.t2e.toolbox.eqbirvin.data.ManagedApp

data class AppManagerActions(
    val onQueryChange: (String) -> Unit,
    val onFilterChange: (AppFilter) -> Unit,
    val onSelectApp: (String) -> Unit,
    val onDismissApp: () -> Unit,
    val onPerformAction: (ManagedApp, AppAction) -> Unit,
    val onOpenPreset: () -> Unit,
    val onClosePreset: () -> Unit,
    val onTogglePresetItem: (String) -> Unit,
    val onSetAllPresetItems: (Boolean) -> Unit,
    val onApplyPreset: () -> Unit,
    val onRestorePreset: () -> Unit,
    val onOpenUndoConfirm: () -> Unit,
    val onCloseUndoConfirm: () -> Unit,
    val onUndoAll: () -> Unit,
    val onClearStatus: () -> Unit,
    val onRequestPermission: () -> Unit,
    val onRefresh: () -> Unit,
    val onBack: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppManagerScreen(
    uiState: AppManagerUiState,
    actions: AppManagerActions
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("App Manager") },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = actions.onRefresh, enabled = !uiState.isBusy) {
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
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!uiState.isShizukuReady) {
                item(key = "shizuku") {
                    AppManagerShizukuWarning(uiState.shizukuStatus, actions.onRequestPermission)
                }
            }
            uiState.progress?.let { progress ->
                item(key = "progress") { AppManagerProgressCard(progress) }
            }
            if (uiState.statusMessage != null) {
                item(key = "status") {
                    AppManagerStatusCard(
                        message = uiState.statusMessage,
                        isError = uiState.isStatusError,
                        failureLines = uiState.failureLines,
                        onDismiss = actions.onClearStatus
                    )
                }
            }
            item(key = "preset") {
                AppManagerPresetCard(
                    appliedCount = uiState.presetAppliedCount,
                    totalCount = uiState.presetRows.size,
                    enabled = uiState.isShizukuReady && !uiState.isBusy,
                    onOpen = actions.onOpenPreset
                )
            }
            if (uiState.toolboxChangedCount > 0) {
                item(key = "undo") {
                    AppManagerUndoCard(
                        changedCount = uiState.toolboxChangedCount,
                        enabled = uiState.isShizukuReady && !uiState.isBusy,
                        onUndo = actions.onOpenUndoConfirm
                    )
                }
            }
            item(key = "search") {
                AppSearchField(uiState.query, actions.onQueryChange)
            }
            item(key = "filters") {
                AppFilterRow(uiState.filter, actions.onFilterChange)
            }
            item(key = "count") {
                Text(
                    text = "${uiState.rows.size} of ${uiState.totalCount} apps",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (uiState.isLoading && uiState.totalCount == 0) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
            items(uiState.rows, key = { it.packageName }) { app ->
                AppRowItem(app = app, onClick = actions.onSelectApp)
            }
            item(key = "bottom_space") { Spacer(Modifier.height(16.dp)) }
        }
    }

    uiState.selectedApp?.let { app ->
        AppActionDialog(
            app = app,
            enabled = uiState.isShizukuReady && !uiState.isBusy,
            onAction = { action -> actions.onPerformAction(app, action) },
            onDismiss = actions.onDismissApp
        )
    }
    if (uiState.isPresetOpen) {
        PresetDialog(
            rows = uiState.presetRows,
            selection = uiState.presetSelection,
            onToggle = actions.onTogglePresetItem,
            onSetAll = actions.onSetAllPresetItems,
            onApply = actions.onApplyPreset,
            onRestore = actions.onRestorePreset,
            onDismiss = actions.onClosePreset
        )
    }
    if (uiState.isUndoConfirmOpen) {
        UndoAllConfirmDialog(
            changedCount = uiState.toolboxChangedCount,
            onConfirm = actions.onUndoAll,
            onDismiss = actions.onCloseUndoConfirm
        )
    }
}

@Composable
private fun AppSearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text("Search by name or package") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Default.Clear, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun AppFilterRow(selected: AppFilter, onSelect: (AppFilter) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(AppFilter.entries, key = { it.name }) { filter ->
            FilterChip(
                selected = filter == selected,
                onClick = { onSelect(filter) },
                label = { Text(filter.label) }
            )
        }
    }
}

/** A pure function of its parameters: no lookups, no allocation beyond text (rule 11). */
@Composable
private fun AppRowItem(app: ManagedApp, onClick: (String) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick(app.packageName) }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                AppStateBadge(app.state)
                Text(
                    text = when {
                        app.isProtected -> "Protected"
                        app.isSystem -> "System"
                        else -> "User"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AppStateBadge(state: AppPackageState) {
    val (container, content) = when (state) {
        AppPackageState.ENABLED -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        AppPackageState.DISABLED -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        AppPackageState.UNINSTALLED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(shape = MaterialTheme.shapes.small, color = container) {
        Text(
            text = state.label,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
