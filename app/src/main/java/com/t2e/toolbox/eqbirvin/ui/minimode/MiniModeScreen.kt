package com.t2e.toolbox.eqbirvin.ui.minimode

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.t2e.toolbox.eqbirvin.data.MiniModeRatio
import com.t2e.toolbox.eqbirvin.ui.perappdpi.AppInfoItem
import com.t2e.toolbox.eqbirvin.ui.perappdpi.AppPickerDialog

data class MiniModeActions(
    val onSetOn: (Boolean) -> Unit,
    val onSetAutoEnabled: (Boolean) -> Unit,
    val onSetRatio: (MiniModeRatio) -> Unit,
    val onAddApp: (AppInfoItem) -> Unit,
    val onRemoveApp: (String) -> Unit,
    val onOpenAppPicker: () -> Unit,
    val onCloseAppPicker: () -> Unit,
    val onRequestPermission: () -> Unit,
    val onRequestAddTile: () -> Unit,
    val onOpenAccessibilitySettings: () -> Unit,
    val onRefresh: () -> Unit,
    val onBack: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniModeScreen(
    uiState: MiniModeUiState,
    actions: MiniModeActions
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mini Mode") },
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
                    MiniModeShizukuWarning(uiState.shizukuStatus, actions.onRequestPermission)
                }
            }
            item(key = "status") {
                MiniModeStatusCard(uiState, actions)
            }
            item(key = "ratio_header") {
                MiniModeRatioHeader(uiState.geometry?.densityDpi)
            }
            items(uiState.ratioOptions, key = { it.ratio.name }) { option ->
                MiniModeRatioRow(
                    option = option,
                    selected = option.ratio == uiState.ratio,
                    onSelect = actions.onSetRatio
                )
            }
            item(key = "auto") {
                MiniModeAutoCard(uiState, actions)
            }
            if (uiState.isAutoEnabled) {
                items(uiState.apps, key = { it.packageName }) { app ->
                    MiniModeAppRowItem(app, actions.onRemoveApp)
                }
            }
            uiState.lastResult?.let { last ->
                item(key = "last_result") {
                    MiniModeLastResultCard(last, uiState.lastResultTime)
                }
            }
            item(key = "info") {
                MiniModeInfoCard()
            }
        }
    }

    if (uiState.isAppPickerOpen) {
        val configured = remember(uiState.apps) { uiState.configuredPackages }
        AppPickerDialog(
            installedApps = uiState.installedApps,
            alreadyConfiguredPackages = configured,
            isLoading = uiState.isLoadingApps,
            onAppSelected = actions.onAddApp,
            onDismiss = actions.onCloseAppPicker,
            title = "Select App for Mini Mode"
        )
    }
}
