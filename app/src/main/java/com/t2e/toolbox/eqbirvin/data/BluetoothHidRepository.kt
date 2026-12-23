package com.t2e.toolbox.eqbirvin.data

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.t2e.toolbox.eqbirvin.remoteinput.HidDescriptor
import com.t2e.toolbox.eqbirvin.remoteinput.HidReport
import com.t2e.toolbox.eqbirvin.remoteinput.HidReportQueue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "BluetoothHidRepo"

enum class HidStatus {
    STOPPED, NO_BLUETOOTH, NEEDS_PERMISSION, BLUETOOTH_OFF, STARTING,
    UNSUPPORTED, REGISTER_FAILED, READY, CONNECTING, CONNECTED
}

data class HidHost(val address: String, val name: String)

data class HidState(
    val status: HidStatus = HidStatus.STOPPED,
    val host: HidHost? = null,
    val pairedHosts: List<HidHost> = emptyList(),
    val connectFailed: Boolean = false
)

/**
 * Presents this phone to another device as a Bluetooth keyboard and mouse (HID Device profile).
 * Android only lets a visible app hold this role, so it exists only while [runSession] is running.
 */
@SuppressLint("MissingPermission") // Checked in runSession; SecurityException is handled at each call.
@OptIn(ExperimentalCoroutinesApi::class)
class BluetoothHidRepository(
    private val context: Context,
    private val settings: RemoteInputSettings
) {
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val queue = HidReportQueue()
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)
    private val retries = MutableStateFlow(0)

    private val _state = MutableStateFlow(HidState())
    val state: StateFlow<HidState> = _state.asStateFlow()

    @Volatile
    private var profile: BluetoothHidDevice? = null

    @Volatile
    private var connected: BluetoothDevice? = null

    /** Queues a report for the connected host. Never blocks; dropped when nothing is connected. */
    fun send(report: HidReport) {
        if (connected == null) return
        queue.add(report)
        wakeUp.trySend(Unit)
    }

    /** Re-checks permission and registration, e.g. after a permission dialog. */
    fun retry() = retries.update { it + 1 }

    /** Runs until cancelled. Unregisters and disconnects on the way out. */
    suspend fun runSession() = withContext(worker) {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) {
            _state.value = HidState(HidStatus.NO_BLUETOOTH)
            return@withContext
        }
        try {
            coroutineScope {
                launch {
                    broadcasts(BluetoothDevice.ACTION_BOND_STATE_CHANGED).collect {
                        if (profile != null) _state.update { it.copy(pairedHosts = pairedHosts(adapter)) }
                    }
                }
                combine(bluetoothEnabled(adapter), retries) { on, retry -> on to retry }.collectLatest { (on, _) ->
                    when {
                        !hasPermission() -> _state.value = HidState(HidStatus.NEEDS_PERMISSION)
                        !on -> _state.value = HidState(HidStatus.BLUETOOTH_OFF)
                        else -> serve(adapter)
                    }
                }
            }
        } finally {
            _state.value = HidState()
        }
    }

    suspend fun connect(address: String) = withContext(worker) {
        val hid = profile ?: return@withContext
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return@withContext
        requestConnection(hid, adapter, address)
    }

    suspend fun disconnect() = withContext(worker) {
        val hid = profile ?: return@withContext
        val device = connected ?: return@withContext
        try {
            releaseAll(hid, device)
            hid.disconnect(device)
        } catch (e: SecurityException) {
            Log.e(TAG, "Not allowed to disconnect", e)
        }
        Unit
    }

    private suspend fun serve(adapter: BluetoothAdapter) {
        _state.value = HidState(HidStatus.STARTING)
        val proxy = CompletableDeferred<BluetoothHidDevice>()
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profileId: Int, service: BluetoothProfile) {
                proxy.complete(service as BluetoothHidDevice)
            }

            override fun onServiceDisconnected(profileId: Int) {
                Log.w(TAG, "HID device service disconnected")
            }
        }
        var callback: HostCallback? = null
        try {
            val requested = adapter.getProfileProxy(context, listener, BluetoothProfile.HID_DEVICE)
            val hid = if (requested) withTimeoutOrNull(PROXY_TIMEOUT_MS) { proxy.await() } else null
            if (hid == null) {
                Log.w(TAG, "HID device profile unavailable, requested=$requested")
                _state.value = HidState(HidStatus.UNSUPPORTED)
                return
            }
            profile = hid
            callback = HostCallback(hid, adapter)
            val sdp = BluetoothHidDeviceAppSdpSettings(
                "T2E Keyboard", "Keyboard and touchpad", "T2E Toolbox",
                BluetoothHidDevice.SUBCLASS1_COMBO, HidDescriptor.BYTES
            )
            // A previous registration can take a moment to clear, so a first refusal isn't final.
            var accepted = hid.registerApp(sdp, null, null, worker.asExecutor(), callback)
            repeat(REGISTER_RETRIES) {
                if (!accepted) {
                    delay(REGISTER_RETRY_DELAY_MS)
                    accepted = hid.registerApp(sdp, null, null, worker.asExecutor(), callback)
                }
            }
            if (!accepted) {
                Log.w(TAG, "registerApp was rejected")
                _state.value = HidState(HidStatus.REGISTER_FAILED)
                return
            }
            pump(hid)
        } catch (e: SecurityException) {
            Log.e(TAG, "Bluetooth permission missing", e)
            _state.value = HidState(HidStatus.NEEDS_PERMISSION)
        } finally {
            withContext(NonCancellable) { tearDown(adapter, proxy, callback) }
        }
    }

    private suspend fun tearDown(
        adapter: BluetoothAdapter,
        proxy: CompletableDeferred<BluetoothHidDevice>,
        callback: HostCallback?
    ) {
        callback?.closed = true
        val device = connected
        connected = null
        profile = null
        queue.clear()
        if (!proxy.isCompleted) {
            proxy.cancel()
            return
        }
        val hid = proxy.await()
        try {
            if (device != null) {
                releaseAll(hid, device)
                // Give the release reports time to leave before the link closes.
                delay(RELEASE_GRACE_MS)
            }
            if (callback != null) hid.unregisterApp()
        } catch (e: SecurityException) {
            Log.e(TAG, "Not allowed to unregister", e)
        }
        adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
    }

    private suspend fun pump(hid: BluetoothHidDevice): Nothing {
        for (signal in wakeUp) {
            while (true) {
                val report = queue.poll() ?: break
                val device = connected ?: break
                deliver(hid, device, report)
            }
        }
        awaitCancellation()
    }

    private suspend fun deliver(hid: BluetoothHidDevice, device: BluetoothDevice, report: HidReport) {
        val isMotion = report is HidReport.Mouse && report.hasMotion
        // Losing a movement is harmless; losing a key or button release leaves it stuck on the host.
        val attempts = if (isMotion) 1 else KEY_ATTEMPTS
        for (attempt in 1..attempts) {
            if (hid.sendReport(device, report.id, report.bytes)) break
            if (attempt == attempts) Log.w(TAG, "Dropped report ${report.id}") else delay(RETRY_DELAY_MS)
        }
        if (isMotion) delay(MOTION_INTERVAL_MS)
    }

    private fun releaseAll(hid: BluetoothHidDevice, device: BluetoothDevice) {
        for (report in listOf(HidReport.Keyboard.RELEASED, HidReport.Mouse.RELEASED, HidReport.Consumer.RELEASED)) {
            hid.sendReport(device, report.id, report.bytes)
        }
    }

    private fun requestConnection(hid: BluetoothHidDevice, adapter: BluetoothAdapter, address: String) {
        try {
            val device = adapter.bondedDevices.orEmpty().firstOrNull { it.address == address } ?: return
            val started = hid.connect(device)
            _state.update {
                if (started) {
                    it.copy(status = HidStatus.CONNECTING, host = device.toHost(), connectFailed = false)
                } else {
                    it.copy(connectFailed = true)
                }
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Not allowed to connect", e)
            _state.update { it.copy(connectFailed = true) }
        }
    }

    private fun pairedHosts(adapter: BluetoothAdapter): List<HidHost> = try {
        adapter.bondedDevices.orEmpty()
            .filter { it.bluetoothClass?.majorDeviceClass in HOST_CLASSES }
            .map { it.toHost() }
            .sortedBy { it.name.lowercase() }
    } catch (e: SecurityException) {
        Log.e(TAG, "Not allowed to read paired devices", e)
        emptyList()
    }

    private fun BluetoothDevice.toHost() = HidHost(address, name ?: address)

    private fun hasPermission() = ContextCompat.checkSelfPermission(
        context, Manifest.permission.BLUETOOTH_CONNECT
    ) == PackageManager.PERMISSION_GRANTED

    private fun bluetoothEnabled(adapter: BluetoothAdapter): Flow<Boolean> =
        broadcasts(BluetoothAdapter.ACTION_STATE_CHANGED)
            .map { it.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_ON }
            .onStart { emit(adapter.isEnabled) }
            .distinctUntilChanged()

    private fun broadcasts(action: String): Flow<Intent> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == action) trySend(intent)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }

    /** Runs on [worker]. */
    private inner class HostCallback(
        private val hid: BluetoothHidDevice,
        private val adapter: BluetoothAdapter
    ) : BluetoothHidDevice.Callback() {
        @Volatile
        var closed = false

        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            Log.d(TAG, "onAppStatusChanged registered=$registered")
            if (closed) return
            if (!registered) {
                connected = null
                _state.value = HidState(HidStatus.REGISTER_FAILED)
                return
            }
            _state.value = HidState(HidStatus.READY, pairedHosts = pairedHosts(adapter))
            settings.lastHostAddress?.let { requestConnection(hid, adapter, it) }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            Log.d(TAG, "onConnectionStateChanged state=$state")
            if (closed) return
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    queue.clear()
                    connected = device
                    settings.rememberHost(device.address)
                    _state.update {
                        it.copy(status = HidStatus.CONNECTED, host = device.toHost(), connectFailed = false)
                    }
                }
                BluetoothProfile.STATE_CONNECTING -> _state.update {
                    it.copy(status = HidStatus.CONNECTING, host = device.toHost())
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val current = connected
                    if (current != null && current != device) return
                    connected = null
                    _state.update {
                        HidState(
                            status = HidStatus.READY,
                            pairedHosts = pairedHosts(adapter),
                            connectFailed = it.status == HidStatus.CONNECTING
                        )
                    }
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val report = HidDescriptor.releasedReport(id.toInt())
            try {
                if (report != null) {
                    hid.replyReport(device, type, id, report.bytes)
                } else {
                    hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
                }
            } catch (e: SecurityException) {
                Log.e(TAG, "Not allowed to answer the host", e)
            }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            // Only keyboard LEDs arrive here, and there are none to light.
            try {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            } catch (e: SecurityException) {
                Log.e(TAG, "Not allowed to answer the host", e)
            }
        }
    }

    private companion object {
        const val PROXY_TIMEOUT_MS = 5000L
        const val REGISTER_RETRIES = 2
        const val REGISTER_RETRY_DELAY_MS = 500L
        const val RELEASE_GRACE_MS = 60L
        const val RETRY_DELAY_MS = 10L
        const val MOTION_INTERVAL_MS = 7L
        const val KEY_ATTEMPTS = 5
        val HOST_CLASSES = setOf(
            BluetoothClass.Device.Major.PHONE,
            BluetoothClass.Device.Major.COMPUTER
        )
    }
}
