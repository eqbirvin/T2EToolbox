package com.t2e.toolbox.eqbirvin.ui.remoteinput

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.t2e.toolbox.eqbirvin.data.HidHost
import com.t2e.toolbox.eqbirvin.data.HidState
import com.t2e.toolbox.eqbirvin.data.HidStatus
import com.t2e.toolbox.eqbirvin.data.RemoteInputPrefs
import com.t2e.toolbox.eqbirvin.remoteinput.PadFrame

data class RemoteInputActions(
    val onBack: () -> Unit,
    val onGrantPermission: () -> Unit,
    val onOpenAppSettings: () -> Unit,
    val onEnableBluetooth: () -> Unit,
    val onMakeDiscoverable: () -> Unit,
    val onRetry: () -> Unit,
    val onConnect: (String) -> Unit,
    val onDisconnect: () -> Unit,
    val onPadFrame: (PadFrame) -> Unit,
    val onButton: (Int, Boolean) -> Unit,
    val onTapKey: (Int) -> Unit,
    val onTapChar: (Char) -> Unit,
    val onCycleModifier: (com.t2e.toolbox.eqbirvin.remoteinput.Modifier) -> Unit,
    val onSystemKey: (Int) -> Unit,
    val onDismissUnsupported: () -> Unit,
    val onSavePrefs: (RemoteInputPrefs) -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteInputScreen(uiState: RemoteInputUiState, actions: RemoteInputActions) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val isConnected = uiState.hid.status == HidStatus.CONNECTED

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (isConnected) uiState.hid.host?.name.orEmpty() else "Bluetooth Keyboard & Mouse",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (isConnected) TextButton(onClick = actions.onDisconnect) { Text("Disconnect") }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        val content = Modifier.padding(padding).fillMaxSize()
        if (isConnected) {
            RemoteInputControls(uiState, actions, content)
        } else {
            ConnectionSetup(uiState.hid, actions, content)
        }
    }

    if (showSettings) {
        RemoteInputSettingsDialog(uiState.prefs, actions.onSavePrefs) { showSettings = false }
    }
}

@Composable
private fun ConnectionSetup(state: HidState, actions: RemoteInputActions, modifier: Modifier) {
    LazyColumn(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "status") { StatusCard(state, actions) }
        if (state.status == HidStatus.READY || state.status == HidStatus.CONNECTING) {
            item(key = "pair") { PairingCard(actions.onMakeDiscoverable) }
            if (state.pairedHosts.isNotEmpty()) {
                item(key = "paired_header") {
                    Text("Paired devices", style = MaterialTheme.typography.titleMedium)
                }
                items(state.pairedHosts, key = { it.address }) { host -> HostRow(host, actions.onConnect) }
            }
        }
    }
}

@Composable
private fun StatusCard(state: HidState, actions: RemoteInputActions) {
    val text = when (state.status) {
        HidStatus.STOPPED, HidStatus.STARTING -> "Starting…"
        HidStatus.NO_BLUETOOTH -> "This phone has no Bluetooth."
        HidStatus.NEEDS_PERMISSION -> "Allow Nearby devices so this phone can connect as a keyboard and mouse."
        HidStatus.BLUETOOTH_OFF -> "Bluetooth is off."
        HidStatus.UNSUPPORTED ->
            "This phone's firmware doesn't offer the Bluetooth HID Device profile, so it can't act as a keyboard."
        HidStatus.REGISTER_FAILED ->
            "Android didn't allow the keyboard role. Close any other app that turns this phone into a Bluetooth " +
                "keyboard or mouse, then try again."
        HidStatus.READY -> if (state.connectFailed) {
            "Couldn't connect. If the other device was paired before you set up this feature, forget this phone " +
                "in its Bluetooth settings and pair again from here."
        } else {
            "Ready. Pair a device or choose one below."
        }
        HidStatus.CONNECTING -> "Connecting to ${state.host?.name.orEmpty()}…"
        HidStatus.CONNECTED -> "Connected."
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text)
            when (state.status) {
                HidStatus.STARTING, HidStatus.CONNECTING -> CircularProgressIndicator()
                HidStatus.NEEDS_PERMISSION -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = actions.onGrantPermission) { Text("Allow") }
                    OutlinedButton(onClick = actions.onOpenAppSettings) { Text("App settings") }
                }
                HidStatus.BLUETOOTH_OFF -> Button(onClick = actions.onEnableBluetooth) { Text("Turn on Bluetooth") }
                HidStatus.UNSUPPORTED, HidStatus.REGISTER_FAILED ->
                    Button(onClick = actions.onRetry) { Text("Try again") }
                else -> Unit
            }
        }
    }
}

@Composable
private fun PairingCard(onMakeDiscoverable: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Pair a new device", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text("1. If the devices are already paired, forget the pairing on both of them.")
            Text("2. Tap Make visible, and keep this screen open.")
            Text("3. On the other device, open Bluetooth settings, scan, and choose this phone.")
            Spacer(Modifier.height(12.dp))
            Button(onClick = onMakeDiscoverable) { Text("Make visible") }
        }
    }
}

@Composable
private fun HostRow(host: HidHost, onConnect: (String) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(host.name, modifier = Modifier.weight(1f))
            Button(onClick = { onConnect(host.address) }) { Text("Connect") }
        }
    }
}
