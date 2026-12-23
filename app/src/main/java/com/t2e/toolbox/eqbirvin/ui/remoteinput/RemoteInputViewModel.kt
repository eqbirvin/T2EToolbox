package com.t2e.toolbox.eqbirvin.ui.remoteinput

import android.content.Context
import android.hardware.input.InputManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.t2e.toolbox.eqbirvin.data.BluetoothHidRepository
import com.t2e.toolbox.eqbirvin.data.HidState
import com.t2e.toolbox.eqbirvin.data.HidStatus
import com.t2e.toolbox.eqbirvin.data.RemoteInputPrefs
import com.t2e.toolbox.eqbirvin.data.RemoteInputSettings
import com.t2e.toolbox.eqbirvin.data.TypingScrollBlockRepository
import com.t2e.toolbox.eqbirvin.remoteinput.HidReport
import com.t2e.toolbox.eqbirvin.remoteinput.KeyboardTranslator
import com.t2e.toolbox.eqbirvin.remoteinput.Latch
import com.t2e.toolbox.eqbirvin.remoteinput.Modifier
import com.t2e.toolbox.eqbirvin.remoteinput.PadFrame
import com.t2e.toolbox.eqbirvin.remoteinput.PadPointer
import com.t2e.toolbox.eqbirvin.remoteinput.TouchpadGestureEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RemoteInputUiState(
    val hid: HidState = HidState(),
    val prefs: RemoteInputPrefs = RemoteInputPrefs(),
    val latches: Map<Modifier, Latch> = emptyMap(),
    val unsupportedChar: Char? = null
)

/** Input methods are called on the main thread; reports are sent from the repository's worker. */
class RemoteInputViewModel(
    private val context: Context,
    private val hidRepo: BluetoothHidRepository,
    private val settings: RemoteInputSettings,
    private val typingBlockRepo: TypingScrollBlockRepository
) : ViewModel() {

    private val latches = MutableStateFlow<Map<Modifier, Latch>>(emptyMap())
    private val unsupportedChar = MutableStateFlow<Char?>(null)

    val uiState: StateFlow<RemoteInputUiState> = combine(
        hidRepo.state, settings.prefs, latches, unsupportedChar, ::RemoteInputUiState
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RemoteInputUiState())

    private val keyboard = KeyboardTranslator(
        emit = hidRepo::send,
        onLatchesChanged = { latches.value = it },
        onUnsupported = { unsupportedChar.value = it }
    )

    private var buttons = 0
    private val screenPad = newEngine()
    private val keyboardPad = newEngine()

    private var keyboardSurfaceIds: Set<Int> = emptySet()
    private var lastKeyTime = 0L

    private val isConnected: Boolean get() = hidRepo.state.value.status == HidStatus.CONNECTED

    private fun newEngine() = TouchpadGestureEngine(
        onMove = { dx, dy -> hidRepo.send(HidReport.Mouse(buttons, dx = dx, dy = dy)) },
        onScroll = { wheel, pan -> hidRepo.send(HidReport.Mouse(buttons, wheel = wheel, pan = pan)) },
        onClick = { button ->
            hidRepo.send(HidReport.Mouse(buttons or button))
            hidRepo.send(HidReport.Mouse(buttons))
        }
    )

    /** Holds the Bluetooth role for as long as the caller stays active. */
    suspend fun runSession() = coroutineScope {
        keyboardSurfaceIds = findKeyboardSurfaces()
        val prefsJob = launch {
            settings.prefs.collect { prefs ->
                for (engine in listOf(screenPad, keyboardPad)) {
                    engine.speed = prefs.pointerSpeed
                    engine.naturalScroll = prefs.naturalScroll
                }
                screenPad.tapToClick = prefs.tapToClick
                // Every key press also touches the keyboard surface, so taps there can't mean click.
                keyboardPad.tapToClick = false
            }
        }
        val connectionJob = launch {
            hidRepo.state.map { it.status == HidStatus.CONNECTED }.distinctUntilChanged().collect { connected ->
                resetInput()
                typingBlockRepo.setSuspended(connected)
            }
        }
        try {
            hidRepo.runSession()
        } finally {
            prefsJob.cancel()
            connectionJob.cancel()
            resetInput()
            typingBlockRepo.setSuspended(false)
        }
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!isConnected) return false
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                val used = keyboard.onKeyDown(event.keyCode, event.metaState, event.repeatCount > 0) { meta ->
                    event.getUnicodeChar(meta)
                }
                if (used) lastKeyTime = SystemClock.uptimeMillis()
                used
            }
            KeyEvent.ACTION_UP -> keyboard.onKeyUp(event.keyCode)
            else -> false
        }
    }

    /**
     * Handles swipes on the physical keyboard. The Titan firmware may deliver them as touchscreen events,
     * so they are recognised by the device they come from. Returns false for on-screen touches.
     */
    fun onSurfaceMotion(event: MotionEvent, density: Float): Boolean {
        if (!isConnected) return false
        val fromKeyboard = event.isFromSource(InputDevice.SOURCE_TOUCHPAD) || event.deviceId in keyboardSurfaceIds
        if (!fromKeyboard) return false
        val typing = SystemClock.uptimeMillis() - lastKeyTime < TYPING_GUARD_MS
        if (typing || !settings.prefs.value.keyboardSurfaceCursor || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            keyboardPad.reset()
            return true
        }
        val lifted = when (event.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> event.actionIndex
            else -> -1
        }
        val pointers = (0 until event.pointerCount).filter { it != lifted }.map { i ->
            PadPointer(event.getPointerId(i).toLong(), event.getX(i) / density, event.getY(i) / density)
        }
        keyboardPad.onFrame(PadFrame(event.eventTime, pointers))
        return true
    }

    fun onPadFrame(frame: PadFrame) = screenPad.onFrame(frame)

    fun onButton(button: Int, pressed: Boolean) {
        buttons = if (pressed) buttons or button else buttons and button.inv()
        hidRepo.send(HidReport.Mouse(buttons))
    }

    fun onTapKey(usage: Int) = keyboard.tapUsage(usage)

    fun onTapChar(char: Char) = keyboard.tapChar(char)

    fun onCycleModifier(modifier: Modifier) = keyboard.cycle(modifier)

    fun onSystemKey(usage: Int) {
        hidRepo.send(HidReport.Consumer(usage))
        hidRepo.send(HidReport.Consumer.RELEASED)
    }

    fun dismissUnsupported() {
        unsupportedChar.value = null
    }

    fun savePrefs(prefs: RemoteInputPrefs) {
        viewModelScope.launch { settings.save(prefs) }
    }

    fun connect(address: String) {
        viewModelScope.launch { hidRepo.connect(address) }
    }

    fun disconnect() {
        viewModelScope.launch { hidRepo.disconnect() }
    }

    fun retry() = hidRepo.retry()

    /** Key and finger releases go elsewhere once the window loses focus, so let go of everything now. */
    fun onFocusLost() {
        resetInput()
        hidRepo.send(HidReport.Mouse.RELEASED)
    }

    private fun resetInput() {
        buttons = 0
        keyboard.reset()
        screenPad.reset()
        keyboardPad.reset()
        unsupportedChar.value = null
    }

    private suspend fun findKeyboardSurfaces(): Set<Int> = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(InputManager::class.java) ?: return@withContext emptySet()
        manager.inputDeviceIds.toList().mapNotNull(manager::getInputDevice)
            .filter { it.supportsSource(InputDevice.SOURCE_TOUCHPAD) }
            .mapTo(HashSet()) { it.id }
    }

    private companion object {
        const val TYPING_GUARD_MS = 350L
    }
}
