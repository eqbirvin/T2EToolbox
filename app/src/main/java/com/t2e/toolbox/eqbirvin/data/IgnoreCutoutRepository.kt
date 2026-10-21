package com.t2e.toolbox.eqbirvin.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.util.Log
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "IgnoreCutoutRepository"
private const val PACKAGE_EVENT_DEBOUNCE_MS = 2000L
private const val OPS_PER_SHELL_BATCH = 20

/**
 * Applies the "Ignore Hole Punch" feature through the AOSP app-compat override
 * [CUTOUT_OVERRIDE_CHANGE_ID] (`am compat` via Shizuku).
 *
 * Every package we change has its prior override state captured and committed first
 * ([IgnoreCutoutSettings.priorSnapshot]); turning a package or the feature off restores exactly
 * that state (rule B31). Overrides persist across reboots, so no foreground switching is needed.
 */
class IgnoreCutoutRepository(private val context: Context) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reconcileMutex = Mutex()
    private val reconcileRequests = Channel<String>(Channel.CONFLATED)

    val settings = IgnoreCutoutSettings(context)

    private val _support = MutableStateFlow(CutoutSupport.UNKNOWN)
    val support: StateFlow<CutoutSupport> = _support.asStateFlow()

    private val _activeOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val activeOverrides: StateFlow<Map<String, Boolean>> = _activeOverrides.asStateFlow()

    private val _isApplying = MutableStateFlow(false)
    val isApplying: StateFlow<Boolean> = _isApplying.asStateFlow()

    private val _lastResult = MutableStateFlow<CutoutApplyResult?>(null)
    val lastResult: StateFlow<CutoutApplyResult?> = _lastResult.asStateFlow()

    @Volatile
    private var cachedApps: List<LaunchableApp>? = null

    @Volatile
    private var isMonitoring = false

    private var packageEventJob: Job? = null

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action != Intent.ACTION_PACKAGE_ADDED && action != Intent.ACTION_PACKAGE_FULLY_REMOVED) return
            cachedApps = null
            // Nothing to keep in sync unless the feature manages something.
            if (!settings.isGlobalEnabled.value && settings.priorSnapshot.value.isEmpty() &&
                settings.rules.value.none { it.value == CutoutRule.FORCE_ON }
            ) {
                return
            }
            // Installs often arrive in bursts (restores, updates): reconcile once after they settle.
            packageEventJob?.cancel()
            packageEventJob = repoScope.launch {
                delay(PACKAGE_EVENT_DEBOUNCE_MS)
                requestReconcile("package change")
            }
        }
    }

    init {
        repoScope.launch {
            for (trigger in reconcileRequests) {
                reconcile(trigger)
            }
        }
    }

    /** Keeps new installs in sync while the app process is alive (the accessibility service keeps it up). */
    fun startMonitoring() {
        if (isMonitoring) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addDataScheme("package")
        }
        try {
            ContextCompat.registerReceiver(context, packageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            isMonitoring = true
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Failed to register package receiver", e)
        }
    }

    fun setGlobalEnabled(enabled: Boolean) {
        repoScope.launch {
            settings.setGlobalEnabled(enabled)
            requestReconcile("global switch")
        }
    }

    /** `rule == null` makes the package follow the global switch again. */
    fun setRule(packageName: String, rule: CutoutRule?) {
        repoScope.launch {
            val rules = settings.rules.value.toMutableMap()
            if (rule == null) rules.remove(packageName) else rules[packageName] = rule
            settings.saveRules(rules)
            requestReconcile("rule change")
        }
    }

    /** Turns everything off and returns every package we changed to its captured prior state. */
    fun restoreAll() {
        repoScope.launch {
            settings.setGlobalEnabled(false)
            settings.saveRules(settings.rules.value.filterValues { it == CutoutRule.EXCLUDE })
            requestReconcile("restore all")
        }
    }

    fun requestRefresh() {
        repoScope.launch { refreshState() }
    }

    private fun requestReconcile(trigger: String) {
        reconcileRequests.trySend(trigger)
    }

    suspend fun refreshState() = withContext(Dispatchers.IO) {
        readChangeInfo()
        Unit
    }

    /** Reads the override line from `dumpsys platform_compat` and publishes support + current overrides. */
    private suspend fun readChangeInfo(): CutoutChangeInfo? {
        if (!ShizukuShell.isReady()) return null
        val result = ShizukuShell.runShell(
            "dumpsys platform_compat | grep -F 'ChangeId($CUTOUT_OVERRIDE_CHANGE_ID;'"
        )
        // grep exits 1 when the change is not listed at all.
        if (result.exitCode == 1 && result.stdout.isBlank()) {
            _support.value = CutoutSupport.NOT_PRESENT
            _activeOverrides.value = emptyMap()
            return null
        }
        if (result.exitCode != 0) {
            Log.e(TAG, "Failed to read platform_compat: ${result.stderr}")
            _support.value = CutoutSupport.ERROR
            return null
        }
        val info = CutoutOverridePlanner.parseChangeInfo(result.stdout)
        if (info == null) {
            _support.value = CutoutSupport.NOT_PRESENT
            _activeOverrides.value = emptyMap()
            return null
        }
        _support.value = if (info.isOverridable) CutoutSupport.SUPPORTED else CutoutSupport.NOT_OVERRIDABLE
        _activeOverrides.value = info.packageOverrides
        return info
    }

    /**
     * Launchable apps that the global switch may cover: excludes this app, SystemUI, launchers and
     * keyboards. Cached for the process lifetime; package events invalidate it.
     */
    suspend fun getLaunchableApps(forceRefresh: Boolean = false): List<LaunchableApp> = withContext(Dispatchers.IO) {
        cachedApps?.takeIf { !forceRefresh }?.let { return@withContext it }
        val pm = context.packageManager
        val excluded = buildSet {
            add(context.packageName)
            add(TransientOverlayClassifier.SYSTEM_UI_PACKAGE)
            addAll(queryActivityPackages(pm, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)))
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.inputMethodList?.forEach { add(it.packageName) }
        }
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = queryActivities(pm, launcherIntent)
            .mapNotNull { it.activityInfo?.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName !in excluded }
            .map { info ->
                LaunchableApp(
                    packageName = info.packageName,
                    label = pm.getApplicationLabel(info).toString(),
                    targetSdk = info.targetSdkVersion
                )
            }
            .sortedBy { it.label.lowercase() }
        cachedApps = apps
        apps
    }

    private fun queryActivities(pm: PackageManager, intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }

    private fun queryActivityPackages(pm: PackageManager, intent: Intent): List<String> =
        queryActivities(pm, intent).mapNotNull { it.activityInfo?.packageName }

    private fun installedPackages(): Set<String> {
        val pm = context.packageManager
        val apps: List<ApplicationInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
        return apps.mapTo(mutableSetOf()) { it.packageName }
    }

    /** Brings the system overrides in line with the settings. Serialized; safe to call from the boot worker. */
    suspend fun reconcile(trigger: String): CutoutApplyResult = withContext(Dispatchers.IO) {
        reconcileMutex.withLock {
            _isApplying.value = true
            try {
                val result = reconcileLocked()
                _lastResult.value = result
                Log.i(TAG, "Reconcile ($trigger): enabled=${result.enabledCount} restored=${result.restoredCount} " +
                    "failures=${result.failures.size} message=${result.message.orEmpty()}")
                result
            } finally {
                _isApplying.value = false
            }
        }
    }

    private suspend fun reconcileLocked(): CutoutApplyResult {
        val now = System.currentTimeMillis()
        if (!ShizukuShell.isReady()) {
            return CutoutApplyResult(now, 0, 0, emptyList(), "Shizuku isn't ready, so nothing was changed.")
        }
        val info = readChangeInfo()
            ?: return CutoutApplyResult(now, 0, 0, emptyList(), supportMessage(_support.value))
        if (!info.isOverridable) {
            return CutoutApplyResult(now, 0, 0, emptyList(), supportMessage(CutoutSupport.NOT_OVERRIDABLE))
        }

        val candidates = getLaunchableApps()
            .filter { !it.isAlreadyEdgeToEdge }
            .mapTo(mutableSetOf()) { it.packageName }
        val desired = CutoutOverridePlanner.desiredEnabledPackages(
            settings.isGlobalEnabled.value, candidates, settings.rules.value
        )
        val snapshot = settings.priorSnapshot.value
        val plan = CutoutOverridePlanner.plan(desired, info.packageOverrides, snapshot, installedPackages())
        if (plan.isEmpty) return CutoutApplyResult(now, 0, 0, emptyList())

        // B31: commit the prior state of every package we are about to change before touching it.
        val workingSnapshot = snapshot + plan.newSnapshotEntries - plan.toForget
        if (!settings.savePriorSnapshot(workingSnapshot)) {
            return CutoutApplyResult(now, 0, 0, emptyList(), "Couldn't save the restore snapshot, so nothing was changed.")
        }

        val opErrors = mutableMapOf<String, String>()
        CutoutOverridePlanner.opsFor(plan).chunked(OPS_PER_SHELL_BATCH).forEach { batch ->
            val result = ShizukuShell.runShell(batch.joinToString("\n") { CutoutOverridePlanner.commandFor(it) })
            val parsed = CutoutOverridePlanner.parseResults(result.stdout)
            batch.forEach { op ->
                if (!parsed.containsKey(op.packageName)) {
                    opErrors[op.packageName] = result.stderr.ifBlank { "No result from am compat" }
                } else {
                    parsed[op.packageName]?.let { opErrors[op.packageName] = it }
                }
            }
        }

        // Verify against the system state instead of trusting exit codes.
        val after = readChangeInfo()?.packageOverrides ?: emptyMap()
        val failures = mutableListOf<CutoutFailure>()
        var enabled = 0
        for (pkg in plan.toEnable) {
            if (after[pkg] == true) {
                enabled++
            } else {
                failures += CutoutFailure(pkg, opErrors[pkg] ?: "Override did not take effect")
            }
        }
        val restored = mutableSetOf<String>()
        for ((pkg, prior) in plan.toRestore) {
            if (prior.matches(after[pkg])) {
                restored += pkg
            } else {
                failures += CutoutFailure(pkg, opErrors[pkg] ?: "Could not restore the previous state")
            }
        }
        if (restored.isNotEmpty()) {
            settings.savePriorSnapshot(workingSnapshot - restored)
        }
        return CutoutApplyResult(System.currentTimeMillis(), enabled, restored.size, failures)
    }

    private fun supportMessage(support: CutoutSupport): String = when (support) {
        CutoutSupport.NOT_PRESENT -> "This Android build doesn't include the cutout override, so nothing was changed."
        CutoutSupport.NOT_OVERRIDABLE -> "This Android build doesn't allow the cutout override to be changed."
        else -> "Couldn't read the app-compat state, so nothing was changed."
    }
}
