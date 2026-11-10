package com.t2e.toolbox.eqbirvin.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "AppManagerRepo"

data class AppTarget(
    val packageName: String,
    val target: AppPackageState
)

data class AppBatchProgress(val done: Int, val total: Int, val currentLabel: String)

/**
 * Disables, enables, uninstalls (for the current user) and restores packages through Shizuku.
 * Every package's original state is committed to disk before it is first changed (rule 31) and
 * every change is verified by reading the package state back from PackageManager.
 */
class AppManagerRepository(
    context: Context,
    private val settings: AppManagerSettings
) {
    private val appContext = context.applicationContext
    private val pm: PackageManager = appContext.packageManager
    private val userId = AppManagerCommands.userIdFromUid(Process.myUid())
    private val mutex = Mutex()

    /** App labels for the process lifetime (rule 20); labels never change for an installed APK. */
    private val labelCache = ConcurrentHashMap<String, String>()

    private val _apps = MutableStateFlow<List<ManagedApp>>(emptyList())
    val apps: StateFlow<List<ManagedApp>> = _apps.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _progress = MutableStateFlow<AppBatchProgress?>(null)
    val progress: StateFlow<AppBatchProgress?> = _progress.asStateFlow()

    val originalStates: StateFlow<Map<String, AppStateRecord>> = settings.originalStates

    private val queryFlags: Int =
        PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS

    suspend fun refresh() = withContext(Dispatchers.IO) {
        _isLoading.value = true
        try {
            reloadApps()
        } finally {
            _isLoading.value = false
        }
    }

    /** Applies one action to one app. */
    suspend fun applyAction(app: ManagedApp, action: AppAction): AppActionOutcome {
        val result = setStates(listOf(AppTarget(app.packageName, action.targetState)))
        return result.outcomes.firstOrNull()
            ?: AppActionOutcome(app.packageName, app.label, success = false, message = "No result")
    }

    /** Moves every app in [targets] to its target state. Snapshot first, verify each, refresh once. */
    suspend fun setStates(targets: List<AppTarget>): AppBatchResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                runBatch(targets)
            } finally {
                _progress.value = null
            }
        }
    }

    /** Puts every package App Manager changed back into the state it had before the first change. */
    suspend fun undoAllChanges(): AppBatchResult {
        val targets = settings.originalStates.value.map { (pkg, record) -> AppTarget(pkg, record.originalState) }
        return setStates(targets)
    }

    private suspend fun runBatch(targets: List<AppTarget>): AppBatchResult {
        if (!ShizukuShell.isReady()) {
            return AppBatchResult(targets.map {
                AppActionOutcome(it.packageName, labelOrPackage(it.packageName), success = false, message = "Shizuku is not ready")
            })
        }
        val protectedPkgs = protectedPackages()
        val outcomes = mutableListOf<AppActionOutcome>()
        val pending = mutableListOf<Pair<AppTarget, ApplicationInfo>>()

        for (target in targets) {
            val info = readInfo(target.packageName)
            val label = info?.let { labelFor(it) } ?: target.packageName
            when {
                info == null ->
                    outcomes += AppActionOutcome(target.packageName, label, success = true, skipped = true, message = "Not on this device")
                target.packageName in protectedPkgs ->
                    outcomes += AppActionOutcome(target.packageName, label, success = true, skipped = true, message = "Protected app")
                stateOf(info) == target.target ->
                    outcomes += AppActionOutcome(target.packageName, label, success = true, skipped = true, message = "Already ${target.target.label.lowercase()}")
                else -> pending += target to info
            }
        }
        if (pending.isEmpty()) {
            reloadApps()
            return AppBatchResult(outcomes)
        }

        // Rule 31: commit every package's original state before anything changes.
        val snapshot = settings.originalStates.value.toMutableMap()
        for ((target, info) in pending) {
            if (target.packageName !in snapshot) {
                snapshot[target.packageName] = AppStateRecord(labelFor(info), stateOf(info))
            }
        }
        if (!settings.saveOriginalStates(snapshot)) {
            Log.e(TAG, "Could not save the restore point; no packages were changed")
            outcomes += pending.map { (target, info) ->
                AppActionOutcome(target.packageName, labelFor(info), success = false, message = "Could not save the restore point")
            }
            return AppBatchResult(outcomes)
        }

        pending.forEachIndexed { index, (target, info) ->
            val label = labelFor(info)
            _progress.value = AppBatchProgress(index, pending.size, label)
            outcomes += changeState(target, info, label)
        }
        _progress.value = AppBatchProgress(pending.size, pending.size, "")

        // Once, after the loop (rule 28): reload the list and drop restore records that are no longer needed.
        reloadApps()
        return AppBatchResult(outcomes)
    }

    private suspend fun changeState(target: AppTarget, info: ApplicationInfo, label: String): AppActionOutcome {
        val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val commands = AppManagerCommands.commandsFor(target.packageName, userId, isSystem, stateOf(info), target.target)
        var lastError: String? = null
        for (command in commands) {
            val result = ShizukuShell.runShell(command)
            if (!result.isSuccess || result.stdout.contains("Exception") || result.stderr.contains("Exception")) {
                lastError = errorLine(result)
                Log.e(TAG, "Command failed: $command -> $lastError")
            }
        }
        val newState = readInfo(target.packageName)?.let { stateOf(it) }
        val reached = when (target.target) {
            // A user app uninstalled for its last user is gone entirely, which also counts as uninstalled.
            AppPackageState.UNINSTALLED -> newState == null || newState == AppPackageState.UNINSTALLED
            else -> newState == target.target
        }
        return if (reached) {
            AppActionOutcome(target.packageName, label, success = true)
        } else {
            AppActionOutcome(
                target.packageName,
                label,
                success = false,
                message = lastError ?: "Still ${newState?.label?.lowercase() ?: "missing"} after the command"
            )
        }
    }

    private fun errorLine(result: ShellResult): String {
        val lines = (result.stderr + "\n" + result.stdout).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val line = lines.firstOrNull { it.contains("Exception") || it.startsWith("Failure") || it.startsWith("Error") }
            ?: lines.lastOrNull()
            ?: "exit code ${result.exitCode}"
        return line.take(160)
    }

    private suspend fun reloadApps() {
        val protectedPkgs = protectedPackages()
        val list = queryInstalled().map { info ->
            ManagedApp(
                packageName = info.packageName,
                label = labelFor(info),
                isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                state = stateOf(info),
                isProtected = info.packageName in protectedPkgs
            )
        }.sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
        _apps.value = list
        pruneSnapshot(list)
    }

    /** Removes restore records for packages that are back in their original state or no longer exist. */
    private suspend fun pruneSnapshot(apps: List<ManagedApp>) {
        val current = settings.originalStates.value
        if (current.isEmpty()) return
        val byPkg = apps.associateBy { it.packageName }
        val pruned = current.filter { (pkg, record) ->
            val app = byPkg[pkg] ?: return@filter false
            app.state != record.originalState
        }
        if (pruned.size != current.size && !settings.saveOriginalStates(pruned)) {
            Log.e(TAG, "Failed to prune restore records")
        }
    }

    private fun queryInstalled(): List<ApplicationInfo> = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(queryFlags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(queryFlags)
        }
    } catch (e: SecurityException) {
        Log.e(TAG, "SecurityException listing installed applications", e)
        emptyList()
    }

    private fun readInfo(pkg: String): ApplicationInfo? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(queryFlags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(pkg, queryFlags)
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun stateOf(info: ApplicationInfo): AppPackageState = when {
        (info.flags and ApplicationInfo.FLAG_INSTALLED) == 0 -> AppPackageState.UNINSTALLED
        !info.enabled -> AppPackageState.DISABLED
        else -> AppPackageState.ENABLED
    }

    private fun labelFor(info: ApplicationInfo): String = labelCache.getOrPut(info.packageName) {
        pm.getApplicationLabel(info).toString().ifBlank { info.packageName }
    }

    private fun labelOrPackage(pkg: String): String = labelCache[pkg] ?: pkg

    private fun protectedPackages(): Set<String> {
        val extra = mutableSetOf(appContext.packageName)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val homePkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(home, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        }?.activityInfo?.packageName
        homePkg?.let { extra += it }
        Settings.Secure.getString(appContext.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
            ?.takeIf { it.isNotBlank() }
            ?.let { extra += it }
        return AppManagerCommands.ALWAYS_PROTECTED + extra
    }
}
