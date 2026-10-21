package com.t2e.toolbox.eqbirvin.ui.ignorecutout

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.t2e.toolbox.eqbirvin.data.CutoutApplyResult
import com.t2e.toolbox.eqbirvin.data.CutoutOverridePlanner
import com.t2e.toolbox.eqbirvin.data.CutoutRule
import com.t2e.toolbox.eqbirvin.data.CutoutSupport
import com.t2e.toolbox.eqbirvin.data.DisplayFixRepository
import com.t2e.toolbox.eqbirvin.data.IgnoreCutoutRepository
import com.t2e.toolbox.eqbirvin.data.LaunchableApp
import com.t2e.toolbox.eqbirvin.data.PriorOverrideState
import com.t2e.toolbox.eqbirvin.data.ShizukuStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "IgnoreCutoutViewModel"

enum class CutoutAppStatus {
    /** The override is set on the device. */
    ACTIVE,

    /** Settings want the override but the device doesn't have it (yet). */
    PENDING,

    /** Targets SDK 35+: Android 15 already lets it draw under the camera. */
    ALREADY_EDGE_TO_EDGE,
    DEFAULT
}

data class CutoutAppItem(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val targetSdk: Int,
    val rule: CutoutRule?,
    val status: CutoutAppStatus
)

data class IgnoreCutoutUiState(
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_RUNNING,
    val support: CutoutSupport = CutoutSupport.UNKNOWN,
    val isGlobalEnabled: Boolean = false,
    val isApplying: Boolean = false,
    val lastResult: CutoutApplyResult? = null,
    val apps: List<CutoutAppItem> = emptyList(),
    val olderAppCount: Int = 0,
    val activeCount: Int = 0,
    val hasManagedApps: Boolean = false,
    val isLoadingApps: Boolean = false,
    val searchQuery: String = "",
    val showAllApps: Boolean = false
) {
    val isShizukuReady: Boolean get() = shizukuStatus == ShizukuStatus.READY
    val canChange: Boolean get() = isShizukuReady && support == CutoutSupport.SUPPORTED
}

private data class LoadedApp(val app: LaunchableApp, val icon: Drawable?)

private data class SystemState(
    val shizukuStatus: ShizukuStatus,
    val support: CutoutSupport,
    val isApplying: Boolean,
    val lastResult: CutoutApplyResult?
)

private data class ConfigState(
    val isGlobalEnabled: Boolean,
    val rules: Map<String, CutoutRule>,
    val activeOverrides: Map<String, Boolean>,
    val snapshot: Map<String, PriorOverrideState>
)

private data class ListState(
    val apps: List<LoadedApp>,
    val isLoading: Boolean,
    val searchQuery: String,
    val showAllApps: Boolean
)

class IgnoreCutoutViewModel(
    context: Context,
    private val repo: IgnoreCutoutRepository,
    private val displayRepo: DisplayFixRepository
) : ViewModel() {

    private val packageManager: PackageManager = context.applicationContext.packageManager

    private val _apps = MutableStateFlow<List<LoadedApp>>(emptyList())
    private val _isLoadingApps = MutableStateFlow(false)
    private val _searchQuery = MutableStateFlow("")
    private val _showAllApps = MutableStateFlow(false)

    private val systemState = combine(
        displayRepo.shizukuStatus,
        repo.support,
        repo.isApplying,
        repo.lastResult
    ) { shizukuStatus, support, isApplying, lastResult ->
        SystemState(shizukuStatus, support, isApplying, lastResult)
    }

    private val configState = combine(
        repo.settings.isGlobalEnabled,
        repo.settings.rules,
        repo.activeOverrides,
        repo.settings.priorSnapshot
    ) { isGlobalEnabled, rules, activeOverrides, snapshot ->
        ConfigState(isGlobalEnabled, rules, activeOverrides, snapshot)
    }

    private val listState = combine(
        _apps,
        _isLoadingApps,
        _searchQuery,
        _showAllApps
    ) { apps, isLoading, searchQuery, showAllApps ->
        ListState(apps, isLoading, searchQuery, showAllApps)
    }

    val uiState: StateFlow<IgnoreCutoutUiState> = combine(systemState, configState, listState) { system, config, list ->
        buildUiState(system, config, list)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), IgnoreCutoutUiState())

    init {
        viewModelScope.launch {
            displayRepo.refreshShizukuStatus()
        }
        // Probe support / current overrides whenever Shizuku becomes available.
        viewModelScope.launch {
            displayRepo.shizukuStatus.collect { status ->
                if (status == ShizukuStatus.READY) repo.refreshState()
            }
        }
        loadApps(forceRefresh = false)
    }

    private fun buildUiState(system: SystemState, config: ConfigState, list: ListState): IgnoreCutoutUiState {
        val candidates = list.apps
            .filter { !it.app.isAlreadyEdgeToEdge }
            .mapTo(mutableSetOf()) { it.app.packageName }
        val desired = CutoutOverridePlanner.desiredEnabledPackages(config.isGlobalEnabled, candidates, config.rules)
        val query = list.searchQuery.trim().lowercase()

        val items = list.apps
            .filter { loaded ->
                val pkg = loaded.app.packageName
                list.showAllApps || !loaded.app.isAlreadyEdgeToEdge ||
                    config.rules.containsKey(pkg) || config.activeOverrides[pkg] == true
            }
            .filter { loaded ->
                query.isEmpty() ||
                    loaded.app.label.lowercase().contains(query) ||
                    loaded.app.packageName.lowercase().contains(query)
            }
            .map { loaded ->
                val pkg = loaded.app.packageName
                CutoutAppItem(
                    packageName = pkg,
                    label = loaded.app.label,
                    icon = loaded.icon,
                    targetSdk = loaded.app.targetSdk,
                    rule = config.rules[pkg],
                    status = when {
                        config.activeOverrides[pkg] == true -> CutoutAppStatus.ACTIVE
                        pkg in desired -> CutoutAppStatus.PENDING
                        loaded.app.isAlreadyEdgeToEdge -> CutoutAppStatus.ALREADY_EDGE_TO_EDGE
                        else -> CutoutAppStatus.DEFAULT
                    }
                )
            }

        return IgnoreCutoutUiState(
            shizukuStatus = system.shizukuStatus,
            support = system.support,
            isGlobalEnabled = config.isGlobalEnabled,
            isApplying = system.isApplying,
            lastResult = system.lastResult,
            apps = items,
            olderAppCount = candidates.size,
            activeCount = config.activeOverrides.count { it.value },
            hasManagedApps = config.isGlobalEnabled || config.snapshot.isNotEmpty() ||
                config.rules.containsValue(CutoutRule.FORCE_ON),
            isLoadingApps = list.isLoading,
            searchQuery = list.searchQuery,
            showAllApps = list.showAllApps
        )
    }

    fun refresh() {
        viewModelScope.launch {
            displayRepo.refreshShizukuStatus()
            repo.refreshState()
        }
        loadApps(forceRefresh = true)
    }

    fun setGlobalEnabled(enabled: Boolean) = repo.setGlobalEnabled(enabled)

    fun setRule(packageName: String, rule: CutoutRule?) = repo.setRule(packageName, rule)

    fun restoreAll() = repo.restoreAll()

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setShowAllApps(showAll: Boolean) {
        _showAllApps.value = showAll
    }

    fun onRequestPermission() {
        viewModelScope.launch {
            displayRepo.requestShizukuPermission()
        }
    }

    private fun loadApps(forceRefresh: Boolean) {
        if (_isLoadingApps.value) return
        viewModelScope.launch {
            _isLoadingApps.value = true
            val apps = repo.getLaunchableApps(forceRefresh)
            _apps.value = withContext(Dispatchers.IO) {
                apps.map { app ->
                    val icon = try {
                        packageManager.getApplicationIcon(app.packageName)
                    } catch (e: PackageManager.NameNotFoundException) {
                        Log.e(TAG, "Icon lookup failed for ${app.packageName}", e)
                        null
                    }
                    LoadedApp(app, icon)
                }
            }
            _isLoadingApps.value = false
        }
    }
}
