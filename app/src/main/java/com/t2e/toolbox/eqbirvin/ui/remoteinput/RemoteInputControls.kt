package com.t2e.toolbox.eqbirvin.ui.remoteinput

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.t2e.toolbox.eqbirvin.data.RemoteInputPrefs
import com.t2e.toolbox.eqbirvin.remoteinput.HidKeyMap
import com.t2e.toolbox.eqbirvin.remoteinput.Latch
import com.t2e.toolbox.eqbirvin.remoteinput.PadFrame
import com.t2e.toolbox.eqbirvin.remoteinput.PadPointer
import com.t2e.toolbox.eqbirvin.remoteinput.TouchpadGestureEngine
import com.t2e.toolbox.eqbirvin.remoteinput.Modifier as KeyModifier

private sealed interface StripKey {
    val label: String

    data class Usage(override val label: String, val usage: Int) : StripKey
    data class System(override val label: String, val usage: Int) : StripKey
    data class Mod(override val label: String, val modifier: KeyModifier) : StripKey
}

private val STRIP_KEYS: List<StripKey> = listOf(
    StripKey.System("Back", HidKeyMap.CONSUMER_BACK),
    StripKey.System("Home", HidKeyMap.CONSUMER_HOME),
    StripKey.System("Recents", HidKeyMap.CONSUMER_RECENTS),
    StripKey.Mod("Ctrl", KeyModifier.CTRL),
    StripKey.Mod("Alt", KeyModifier.ALT),
    StripKey.Mod("Meta", KeyModifier.META),
    StripKey.Mod("Shift", KeyModifier.SHIFT),
    StripKey.Usage("Esc", HidKeyMap.ESCAPE),
    StripKey.Usage("Tab", HidKeyMap.TAB),
    StripKey.Usage("←", HidKeyMap.LEFT),
    StripKey.Usage("↑", HidKeyMap.UP),
    StripKey.Usage("↓", HidKeyMap.DOWN),
    StripKey.Usage("→", HidKeyMap.RIGHT),
    StripKey.Usage("Del", HidKeyMap.DELETE)
)

private val SYMBOLS: List<Char> = "@#&-_+=/\\|()[]{}<>'\"`~^*%$!?:;,.1234567890".toList()

@Composable
fun RemoteInputControls(uiState: RemoteInputUiState, actions: RemoteInputActions, modifier: Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(STRIP_KEYS, key = { it.label }) { key ->
                val latch = if (key is StripKey.Mod) uiState.latches[key.modifier] ?: Latch.OFF else Latch.OFF
                KeyCap(key.label, latch) {
                    when (key) {
                        is StripKey.Usage -> actions.onTapKey(key.usage)
                        is StripKey.System -> actions.onSystemKey(key.usage)
                        is StripKey.Mod -> actions.onCycleModifier(key.modifier)
                    }
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(SYMBOLS, key = { it.code }) { symbol ->
                KeyCap(symbol.toString(), Latch.OFF) { actions.onTapChar(symbol) }
            }
        }
        uiState.unsupportedChar?.let { char ->
            Text(
                text = "Can't send “$char”: a Bluetooth keyboard only carries US-layout characters. Tap to dismiss.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.clickable { actions.onDismissUnsupported() }
            )
        }
        Touchpad(actions, Modifier.fillMaxWidth().weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MouseButton("Left", TouchpadGestureEngine.BUTTON_LEFT, actions, Modifier.weight(1f))
            MouseButton("Right", TouchpadGestureEngine.BUTTON_RIGHT, actions, Modifier.weight(1f))
        }
    }
}

@Composable
private fun KeyCap(label: String, latch: Latch, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background = when (latch) {
        Latch.OFF -> colors.surfaceVariant
        Latch.ONCE -> colors.primaryContainer
        Latch.LOCKED -> colors.primary
    }
    val foreground = when (latch) {
        Latch.OFF -> colors.onSurfaceVariant
        Latch.ONCE -> colors.onPrimaryContainer
        Latch.LOCKED -> colors.onPrimary
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable(onClick = onClick)
            .defaultMinSize(minWidth = 44.dp)
            .height(44.dp)
            .padding(horizontal = 12.dp)
    ) {
        Text(label, color = foreground)
    }
}

@Composable
private fun Touchpad(actions: RemoteInputActions, modifier: Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .systemGestureExclusion()
            // Only fingers that landed on the pad are reported, so a held mouse button isn't a second finger.
            .pointerInput(actions) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pointers = event.changes.filter { it.pressed }.map {
                            PadPointer(it.id.value, it.position.x / density, it.position.y / density)
                        }
                        actions.onPadFrame(PadFrame(event.changes.first().uptimeMillis, pointers))
                        event.changes.forEach { it.consume() }
                    }
                }
            }
    ) {
        Text(
            "Touchpad\nTwo fingers to scroll or right-click",
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun MouseButton(label: String, button: Int, actions: RemoteInputActions, modifier: Modifier) {
    var pressed by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (pressed) colors.primary else colors.secondaryContainer)
            .height(52.dp)
            .pointerInput(actions, button) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        actions.onButton(button, true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            actions.onButton(button, false)
                        }
                    }
                )
            }
    ) {
        Text(label, color = if (pressed) colors.onPrimary else colors.onSecondaryContainer)
    }
}

@Composable
fun RemoteInputSettingsDialog(prefs: RemoteInputPrefs, onSave: (RemoteInputPrefs) -> Unit, onDismiss: () -> Unit) {
    var speed by remember { mutableFloatStateOf(prefs.pointerSpeed) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Touchpad settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Pointer speed")
                Slider(
                    value = speed,
                    onValueChange = { speed = it },
                    onValueChangeFinished = { onSave(prefs.copy(pointerSpeed = speed)) },
                    valueRange = 0.3f..3f
                )
                SettingRow("Move cursor by swiping the keyboard", prefs.keyboardSurfaceCursor) {
                    onSave(prefs.copy(keyboardSurfaceCursor = it))
                }
                SettingRow("Tap touchpad to click", prefs.tapToClick) { onSave(prefs.copy(tapToClick = it)) }
                SettingRow("Natural scrolling", prefs.naturalScroll) { onSave(prefs.copy(naturalScroll = it)) }
            }
        }
    )
}

@Composable
private fun SettingRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
