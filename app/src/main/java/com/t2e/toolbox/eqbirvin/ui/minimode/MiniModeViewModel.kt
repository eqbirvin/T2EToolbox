package com.t2e.toolbox.eqbirvin.ui.minimode

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.t2e.toolbox.eqbirvin.R
import com.t2e.toolbox.eqbirvin.data.DisplayFixRepository
import com.t2e.toolbox.eqbirvin.data.DisplaySize
import com.t2e.toolbox.eqbirvin.data.MiniModeApp
import com.t2e.toolbox.eqbirvin.data.MiniModeCalculator
import com.t2e.toolbox.eqbirvin.data.MiniModeGeometry
import com.t2e.toolbox.eqbirvin.data.MiniModeRatio
import com.t2e.toolbox.eqbirvin.data.MiniModeRepository
import com.t2e.toolbox.eqbirvin.data.MiniModeResult
import com.t2e.toolbox.eqbirvin.data.SettingsRepository
import com.t2e.toolbox.eqbirvin.data.ShizukuStatus
import com.t2e.toolbox.eqbirvin.data.UnifiedPullDownRepository
import com.t2e.toolbox.eqbirvin.tile.MiniModeTileService
import com.t2e.toolbox.eqbirvin.ui.perappdpi.AppInfoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val TAG = "MiniModeViewModel"

data class MiniModeRatioOption(
    val ratio: MiniModeRatio,
    val size: DisplaySize?,
    val widthDp: Int?
)

data class MiniModeAppRow(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val hasDpiRule: Boolean
)

data class MiniModeUiState(
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_RUNNING,
    val isServiceConnected: Boolean = false,
    val isActive: Boolean = false,
    val isManualOn: Boolean = false,
    val isAutoEnabled: Boolean = false,
    val ratio: MiniModeRatio = MiniModeRatio.R9_16,
    val ratioOptions: List<MiniModeRatioOption> = emptyList(),
    val geometry: MiniModeGeometry? = null,
    val apps: List<MiniModeAppRow> = emptyList(),
    val lastResult: MiniModeResult? = null,
    val lastResultTime: String? = null,
    val installedApps: List<AppInfoItem> = emptyList(),
    val isLoadingApps: Boolean = false,
    val isAppPickerOpen: Boolean = false,
    val canRequestTile: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    val tileMessage: String? = null
) {
    val isShizukuReady: Boolean get() = shizukuStatus == ShizukuStatus.READY
    val configuredPackages: Set<String> get() = apps.mapTo(HashSet()) { it.packageName }
}

private data class CoreState(
    val shizukuStatus: ShizukuStatus,
    val isServiceConnected: Boolean,
    val isActive: Boolean,
    val isManualOn: Boolean,
    val isAutoEnabled: Boolean
)

private data class PickerState(
    val installedApps: List<AppInfoItem>,
    val isLoadingApps: Boolean,
    val isAppPickerOpen: Boolean,
    val tileMessage: String?
)

class MiniModeViewModel(
    private val context: Context,
    private val settingsRepo: SettingsRepository,
    private val miniModeRepo: MiniModeRepository,
    private val displayRepo: DisplayFixRepository,
    private val pullDownRepo: UnifiedPullDownRepository
) : ViewModel() {

    private val settings = miniModeRepo.settings
    private val timeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault())

    private val _geometry = MutableStateFlow<MiniModeGeometry?>(null)
    private val _installedApps = MutableStateFlow<List<AppInfoItem>>(emptyList())
    private val _isLoadingApps = MutableStateFlow(false)
    private val _isAppPickerOpen = MutableStateFlow(false)
    private val _tileMessage = MutableStateFlow<String?>(null)

    private val coreState = combine(
        displayRepo.shizukuStatus,
        pullDownRepo.serviceConnected,
        miniModeRepo.isActive,
        settings.isManualOn,
        settings.isAutoEnabled
    ) { shizuku, connected, active, manual, auto ->
        CoreState(shizuku, connected, active, manual, auto)
    }

    private val pickerState = combine(
        _installedApps,
        _isLoadingApps,
        _isAppPickerOpen,
        _tileMessage
    ) { apps, loading, open, tileMsg ->
        PickerState(apps, loading, open, tileMsg)
    }

    private val configState = combine(
        settings.ratio,
        settings.apps,
        settingsRepo.perAppDpiRules,
        _geometry,
        settings.lastResult
    ) { ratio, apps, dpiRules, geometry, last ->
        MiniModeUiState(
            ratio = ratio,
            ratioOptions = MiniModeRatio.entries.map { option ->
                val size = geometry?.let { MiniModeCalculator.targetSize(it.physical, it.base, option) }
                MiniModeRatioOption(option, size, size?.let { MiniModeCalculator.widthDp(it, geometry.densityDpi) })
            },
            geometry = geometry,
            apps = apps.values.sortedBy { it.appName.lowercase() }.map {
                MiniModeAppRow(it.packageName, it.appName, null, dpiRules.containsKey(it.packageName))
            },
            lastResult = last,
            lastResultTime = last?.let { timeFormatter.format(Instant.ofEpochMilli(it.timestamp)) }
        )
    }

    val uiState: StateFlow<MiniModeUiState> = combine(coreState, configState, pickerState) { core, config, picker ->
        val icons = picker.installedApps.associate { it.packageName to it.icon }
        config.copy(
            shizukuStatus = core.shizukuStatus,
            isServiceConnected = core.isServiceConnected,
            isActive = core.isActive,
            isManualOn = core.isManualOn,
            isAutoEnabled = core.isAutoEnabled,
            apps = config.apps.map { it.copy(icon = icons[it.packageName]) },
            installedApps = picker.installedApps,
            isLoadingApps = picker.isLoadingApps,
            isAppPickerOpen = picker.isAppPickerOpen,
            tileMessage = picker.tileMessage
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MiniModeUiState())

    init {
        refreshState()
        loadInstalledApps()
        viewModelScope.launch {
            // Re-read the display after Mini Mode turns on/off so the size previews stay accurate.
            miniModeRepo.isActive.collect { refreshGeometry() }
        }
    }

    fun refreshState() {
        viewModelScope.launch {
            displayRepo.refreshShizukuStatus()
            refreshGeometry()
        }
    }

    private suspend fun refreshGeometry() {
        _geometry.value = miniModeRepo.readGeometry()
    }

    fun setOn(on: Boolean) {
        viewModelScope.launch { miniModeRepo.setOn(on) }
    }

    fun setAutoEnabled(enabled: Boolean) {
        viewModelScope.launch { miniModeRepo.setAutoEnabled(enabled) }
    }

    fun setRatio(ratio: MiniModeRatio) {
        viewModelScope.launch { miniModeRepo.setRatio(ratio) }
    }

    fun addApp(app: AppInfoItem) {
        _isAppPickerOpen.value = false
        viewModelScope.launch { miniModeRepo.addApp(MiniModeApp(app.packageName, app.label)) }
    }

    fun removeApp(packageName: String) {
        viewModelScope.launch { miniModeRepo.removeApp(packageName) }
    }

    fun openAppPicker() {
        _isAppPickerOpen.value = true
        if (_installedApps.value.isEmpty()) loadInstalledApps()
    }

    fun closeAppPicker() {
        _isAppPickerOpen.value = false
    }

    fun onRequestPermission() {
        viewModelScope.launch { displayRepo.requestShizukuPermission() }
    }

    fun requestAddTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val statusBarManager = context.getSystemService(StatusBarManager::class.java) ?: return
        // Binder call: keep it off the main thread (rule 6).
        viewModelScope.launch(Dispatchers.IO) {
            statusBarManager.requestAddTileService(
                ComponentName(context, MiniModeTileService::class.java),
                context.getString(R.string.mini_mode_tile_label),
                Icon.createWithResource(context, R.drawable.ic_tile_mini_mode),
                context.mainExecutor
            ) { result ->
                _tileMessage.value = when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Tile added to Quick Settings."
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "The tile is already in Quick Settings."
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "Tile not added."
                    else -> "Could not add the tile automatically. Edit Quick Settings and drag Mini Mode in."
                }
            }
        }
    }

    private fun loadInstalledApps() {
        if (_isLoadingApps.value) return
        viewModelScope.launch {
            _isLoadingApps.value = true
            _installedApps.value = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, 0)
                }
                resolveInfos
                    .mapNotNull { ri ->
                        val info = ri.activityInfo ?: return@mapNotNull null
                        if (info.packageName == context.packageName) return@mapNotNull null
                        val icon = try {
                            ri.loadIcon(pm)
                        } catch (e: Resources.NotFoundException) {
                            Log.e(TAG, "Icon not found for ${info.packageName}", e)
                            null
                        }
                        AppInfoItem(info.packageName, ri.loadLabel(pm).toString(), icon)
                    }
                    .distinctBy { it.packageName }
                    .sortedBy { it.label.lowercase() }
            }
            _isLoadingApps.value = false
        }
    }
}
