package com.t2e.toolbox.eqbirvin.ui.appmanager

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.t2e.toolbox.eqbirvin.data.AppAction
import com.t2e.toolbox.eqbirvin.data.AppBatchProgress
import com.t2e.toolbox.eqbirvin.data.AppBatchResult
import com.t2e.toolbox.eqbirvin.data.AppFilter
import com.t2e.toolbox.eqbirvin.data.AppManagerCommands
import com.t2e.toolbox.eqbirvin.data.AppManagerPreset
import com.t2e.toolbox.eqbirvin.data.AppManagerRepository
import com.t2e.toolbox.eqbirvin.data.AppPackageState
import com.t2e.toolbox.eqbirvin.data.AppTarget
import com.t2e.toolbox.eqbirvin.data.DisplayFixRepository
import com.t2e.toolbox.eqbirvin.data.ManagedApp
import com.t2e.toolbox.eqbirvin.data.ShizukuStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PresetRow(
    val packageName: String,
    val label: String,
    val action: AppAction,
    val note: String?,
    /** null = not on this device. */
    val currentState: AppPackageState?,
    val isProtected: Boolean
) {
    val isApplied: Boolean get() = currentState == action.targetState
    val isAvailable: Boolean get() = currentState != null && !isProtected
}

data class AppManagerUiState(
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_RUNNING,
    val isLoading: Boolean = false,
    val query: String = "",
    val filter: AppFilter = AppFilter.ALL,
    val rows: List<ManagedApp> = emptyList(),
    val totalCount: Int = 0,
    val toolboxChangedCount: Int = 0,
    val selectedApp: ManagedApp? = null,
    val isPresetOpen: Boolean = false,
    val presetRows: List<PresetRow> = emptyList(),
    val presetSelection: Set<String> = emptySet(),
    val presetAppliedCount: Int = 0,
    val isUndoConfirmOpen: Boolean = false,
    val progress: AppBatchProgress? = null,
    val statusMessage: String? = null,
    val isStatusError: Boolean = false,
    val failureLines: List<String> = emptyList()
) {
    val isShizukuReady: Boolean get() = shizukuStatus == ShizukuStatus.READY
    val isBusy: Boolean get() = progress != null
}

private data class LocalState(
    val query: String = "",
    val filter: AppFilter = AppFilter.ALL,
    val selectedPackage: String? = null,
    val isPresetOpen: Boolean = false,
    val presetSelection: Set<String> = AppManagerPreset.entries.map { it.packageName }.toSet(),
    val isUndoConfirmOpen: Boolean = false,
    val isRunning: Boolean = false,
    val statusMessage: String? = null,
    val isStatusError: Boolean = false,
    val failureLines: List<String> = emptyList()
)

class AppManagerViewModel(
    private val appRepo: AppManagerRepository,
    private val displayRepo: DisplayFixRepository
) : ViewModel() {

    private val local = MutableStateFlow(LocalState())

    val uiState: StateFlow<AppManagerUiState> = combine(
        appRepo.apps,
        appRepo.isLoading,
        appRepo.progress,
        appRepo.originalStates,
        displayRepo.shizukuStatus
    ) { apps, loading, progress, originals, shizuku ->
        Sources(apps, loading, progress, originals.size, shizuku)
    }.combine(local) { src, loc -> buildState(src, loc) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppManagerUiState())

    private data class Sources(
        val apps: List<ManagedApp>,
        val isLoading: Boolean,
        val progress: AppBatchProgress?,
        val toolboxChangedCount: Int,
        val shizuku: ShizukuStatus
    )

    private fun buildState(src: Sources, loc: LocalState): AppManagerUiState {
        val byPkg = src.apps.associateBy { it.packageName }
        val rows = src.apps.filter {
            AppManagerCommands.matchesFilter(it, loc.filter) && AppManagerCommands.matchesQuery(it, loc.query)
        }
        val presetRows = AppManagerPreset.entries.map { entry ->
            val app = byPkg[entry.packageName]
            PresetRow(
                packageName = entry.packageName,
                label = app?.label ?: entry.packageName,
                action = entry.action,
                note = entry.note,
                currentState = app?.state,
                isProtected = app?.isProtected == true
            )
        }
        return AppManagerUiState(
            shizukuStatus = src.shizuku,
            isLoading = src.isLoading,
            query = loc.query,
            filter = loc.filter,
            rows = rows,
            totalCount = src.apps.size,
            toolboxChangedCount = src.toolboxChangedCount,
            selectedApp = loc.selectedPackage?.let { byPkg[it] },
            isPresetOpen = loc.isPresetOpen,
            presetRows = presetRows,
            presetSelection = loc.presetSelection,
            presetAppliedCount = presetRows.count { it.isApplied },
            isUndoConfirmOpen = loc.isUndoConfirmOpen,
            // Show "working" from the moment a job starts, before the repository reports progress.
            progress = src.progress ?: if (loc.isRunning) AppBatchProgress(0, 0, "") else null,
            statusMessage = loc.statusMessage,
            isStatusError = loc.isStatusError,
            failureLines = loc.failureLines
        )
    }

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            displayRepo.refreshShizukuStatus()
            appRepo.refresh()
        }
    }

    fun requestShizukuPermission() {
        viewModelScope.launch {
            displayRepo.requestShizukuPermission()
            displayRepo.refreshShizukuStatus()
        }
    }

    fun setQuery(query: String) = local.update { it.copy(query = query) }

    fun setFilter(filter: AppFilter) = local.update { it.copy(filter = filter) }

    fun selectApp(packageName: String) = local.update { it.copy(selectedPackage = packageName) }

    fun dismissApp() = local.update { it.copy(selectedPackage = null) }

    fun openPreset() = local.update { it.copy(isPresetOpen = true) }

    fun closePreset() = local.update { it.copy(isPresetOpen = false) }

    fun togglePresetItem(packageName: String) = local.update {
        val sel = it.presetSelection
        it.copy(presetSelection = if (packageName in sel) sel - packageName else sel + packageName)
    }

    fun setAllPresetItems(selected: Boolean) = local.update {
        it.copy(presetSelection = if (selected) AppManagerPreset.entries.map { e -> e.packageName }.toSet() else emptySet())
    }

    fun openUndoConfirm() = local.update { it.copy(isUndoConfirmOpen = true) }

    fun closeUndoConfirm() = local.update { it.copy(isUndoConfirmOpen = false) }

    fun clearStatus() = local.update { it.copy(statusMessage = null, failureLines = emptyList()) }

    fun performAction(app: ManagedApp, action: AppAction) {
        local.update { it.copy(selectedPackage = null) }
        runJob {
            val outcome = appRepo.applyAction(app, action)
            if (outcome.success) {
                val verb = when (action) {
                    AppAction.DISABLE -> "Disabled"
                    AppAction.ENABLE -> "Enabled"
                    AppAction.UNINSTALL -> "Uninstalled"
                    AppAction.RESTORE -> "Restored"
                }
                Triple("$verb ${outcome.label}.", false, emptyList())
            } else {
                Triple("Couldn't ${action.label.lowercase()} ${outcome.label}: ${outcome.message.orEmpty()}", true, emptyList())
            }
        }
    }

    fun applyPreset() {
        val selection = local.value.presetSelection
        val targets = AppManagerPreset.entries
            .filter { it.packageName in selection }
            .map { AppTarget(it.packageName, it.action.targetState) }
        local.update { it.copy(isPresetOpen = false) }
        runJob { summarize("Preset applied", appRepo.setStates(targets)) }
    }

    fun restorePreset() {
        val selection = local.value.presetSelection
        val targets = AppManagerPreset.entries
            .filter { it.packageName in selection }
            .map { AppTarget(it.packageName, AppPackageState.ENABLED) }
        local.update { it.copy(isPresetOpen = false) }
        runJob { summarize("Preset apps restored", appRepo.setStates(targets)) }
    }

    fun undoAllChanges() {
        local.update { it.copy(isUndoConfirmOpen = false) }
        runJob { summarize("Undo finished", appRepo.undoAllChanges()) }
    }

    private fun runJob(block: suspend () -> Triple<String, Boolean, List<String>>) {
        if (local.value.isRunning) return
        local.update { it.copy(isRunning = true, statusMessage = null, failureLines = emptyList()) }
        viewModelScope.launch {
            try {
                val (message, isError, failures) = block()
                local.update { it.copy(statusMessage = message, isStatusError = isError, failureLines = failures) }
            } finally {
                local.update { it.copy(isRunning = false) }
            }
        }
    }

    private fun summarize(title: String, result: AppBatchResult): Triple<String, Boolean, List<String>> {
        val failed = result.failed
        val parts = buildList {
            add("${result.succeeded} changed")
            if (result.skipped > 0) add("${result.skipped} skipped (already done or not on device)")
            add("${failed.size} failed")
        }
        val lines = failed.map { "${it.label}: ${it.message.orEmpty()}" }
        return Triple("$title: ${parts.joinToString(", ")}.", failed.isNotEmpty(), lines)
    }
}
