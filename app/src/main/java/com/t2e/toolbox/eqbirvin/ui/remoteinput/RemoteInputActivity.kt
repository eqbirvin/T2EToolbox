package com.t2e.toolbox.eqbirvin.ui.remoteinput

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.t2e.toolbox.eqbirvin.T2EApplication
import kotlinx.coroutines.launch

/**
 * Its own activity so that its window can opt out of the input method: keys would otherwise be
 * offered to the phone's keyboard app before this app sees them.
 */
class RemoteInputActivity : ComponentActivity() {

    private val viewModel: RemoteInputViewModel by viewModels { factory() }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { viewModel.retry() }

    // Bluetooth state changes and new connections are observed by the repository, so no result is needed.
    private val systemDialogLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    private fun factory(): ViewModelProvider.Factory {
        val app = application as T2EApplication
        return viewModelFactory {
            initializer {
                RemoteInputViewModel(
                    app, app.bluetoothHidRepository, app.remoteInputSettings, app.typingScrollBlockRepository
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.runSession() }
        }

        val settingsRepo = (application as T2EApplication).settingsRepository
        setContent {
            val isDarkMode by settingsRepo.isDarkMode.collectAsState()
            val uiState by viewModel.uiState.collectAsState()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !isDarkMode
                    isAppearanceLightNavigationBars = !isDarkMode
                }
            }
            val actions = remember { createActions() }
            MaterialTheme(colorScheme = if (isDarkMode) darkColorScheme() else lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    RemoteInputScreen(uiState, actions)
                }
            }
        }
    }

    private fun createActions() = RemoteInputActions(
        onBack = { finish() },
        onGrantPermission = {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
            )
        },
        onOpenAppSettings = {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        },
        onEnableBluetooth = { systemDialogLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) },
        onMakeDiscoverable = {
            systemDialogLauncher.launch(
                Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DISCOVERABLE_SECONDS)
            )
        },
        onRetry = viewModel::retry,
        onConnect = viewModel::connect,
        onDisconnect = viewModel::disconnect,
        onPadFrame = viewModel::onPadFrame,
        onButton = viewModel::onButton,
        onTapKey = viewModel::onTapKey,
        onTapChar = viewModel::onTapChar,
        onCycleModifier = viewModel::onCycleModifier,
        onSystemKey = viewModel::onSystemKey,
        onDismissUnsupported = viewModel::dismissUnsupported,
        onSavePrefs = viewModel::savePrefs
    )

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        viewModel.onKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        viewModel.onSurfaceMotion(event, resources.displayMetrics.density) || super.dispatchTouchEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        viewModel.onSurfaceMotion(event, resources.displayMetrics.density) || super.dispatchGenericMotionEvent(event)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) viewModel.onFocusLost()
    }

    private companion object {
        const val DISCOVERABLE_SECONDS = 180
    }
}
