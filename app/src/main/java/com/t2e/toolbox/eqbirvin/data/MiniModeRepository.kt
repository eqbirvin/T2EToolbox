package com.t2e.toolbox.eqbirvin.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "MiniModeRepository"
private const val SETTLE_DEBOUNCE_MS = 180L

/**
 * Mini Mode: narrows the logical display to a portrait aspect ratio with `wm size`, keeping the
 * user's density so the UI is not enlarged. Turned on manually (Quick Settings tile / in-app switch)
 * or automatically while a selected app is in the foreground.
 */
class MiniModeRepository(
    private val context: Context,
    val settings: MiniModeSettings
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    val isActive: StateFlow<Boolean> = settings.snapshot
        .map { it != null }
        .stateIn(repoScope, SharingStarted.Eagerly, settings.snapshot.value != null)

    @Volatile
    private var foregroundPackage: String? = null

    @Volatile
    private var foregroundIsHome: Boolean = false

    /** Auto app the user turned Mini Mode off for; stays off until another app comes to the front. */
    @Volatile
    private var suppressedPackage: String? = null

    @Volatile
    private var externalChangeInProgress: Boolean = false

    private var reconcileJob: Job? = null

    /** True if Mini Mode automatically handles this app (Per-App DPI defers to it). */
    fun isAutoApp(packageName: String): Boolean =
        settings.isAutoEnabled.value && settings.apps.value.containsKey(packageName)

    fun onPackageForeground(
        packageName: String,
        isHomeOrRecents: Boolean,
        className: String,
        isApplicationWindow: Boolean?
    ) {
        if (!settings.isAutoEnabled.value) return
        if (packageName.isEmpty() || packageName == "android") return
        // Shade, volume panel, permission prompts etc. float over the real app: never react to them.
        if (TransientOverlayClassifier.isTransientOverlay(packageName, className, isApplicationWindow)) return

        if (packageName != suppressedPackage) suppressedPackage = null
        foregroundPackage = packageName
        foregroundIsHome = isHomeOrRecents

        reconcileJob?.cancel()
        reconcileJob = repoScope.launch {
            delay(SETTLE_DEBOUNCE_MS)
            reconcile("Auto")
        }
    }

    /** Tile / in-app switch. */
    suspend fun setOn(on: Boolean) {
        settings.setManualOn(on)
        if (!on && isAutoMatch()) suppressedPackage = foregroundPackage
        if (on) suppressedPackage = null
        reconcile("Manual")
    }

    suspend fun setAutoEnabled(enabled: Boolean) {
        settings.setAutoEnabled(enabled)
        reconcile("Settings")
    }

    suspend fun setRatio(ratio: MiniModeRatio) {
        settings.setRatio(ratio)
        reconcile("Settings")
    }

    suspend fun addApp(app: MiniModeApp) {
        settings.saveApps(settings.apps.value + (app.packageName to app))
        reconcile("Settings")
    }

    suspend fun removeApp(packageName: String) {
        settings.saveApps(settings.apps.value - packageName)
        reconcile("Settings")
    }

    /**
     * Runs another feature's display-size change (Display Fix) with Mini Mode lifted, so that feature
     * snapshots the user's real size instead of the Mini Mode size. Mini Mode is re-applied afterwards
     * on top of the new size if it is still wanted.
     */
    suspend fun <T> withMiniModeSuspended(block: suspend () -> T): T {
        mutex.withLock {
            externalChangeInProgress = true
            restoreLocked("Display Fix")
        }
        try {
            return block()
        } finally {
            withContext(NonCancellable) {
                externalChangeInProgress = false
                reconcile("Display Fix")
            }
        }
    }

    /** `wm size` overrides survive reboots: lift a Mini Mode left over from before the reboot. */
    suspend fun restoreAfterBoot() {
        settings.setManualOn(false)
        mutex.withLock { restoreLocked("Boot") }
    }

    suspend fun readGeometry(): MiniModeGeometry? = withContext(Dispatchers.IO) {
        if (!ShizukuShell.isReady()) return@withContext null
        val sizeOut = ShizukuShell.runShell("wm size")
        val densityOut = ShizukuShell.runShell("wm density")
        if (!sizeOut.isSuccess || !densityOut.isSuccess) return@withContext null
        val (physical, override) = MiniModeCalculator.parseWmSize(sizeOut.stdout)
        if (physical == null) return@withContext null
        val density = MiniModeCalculator.parseWmDensity(densityOut.stdout) ?: return@withContext null
        val snapshot = settings.snapshot.value
        val base = if (snapshot != null) DisplaySize.parse(snapshot.previousSizeOverride) else override
        MiniModeGeometry(physical, base ?: physical, density)
    }

    private fun isAutoMatch(): Boolean {
        if (!settings.isAutoEnabled.value) return false
        val pkg = foregroundPackage ?: return false
        if (foregroundIsHome || pkg == context.packageName) return false
        return settings.apps.value.containsKey(pkg)
    }

    private fun isWanted(): Boolean {
        if (settings.isManualOn.value) return true
        return isAutoMatch() && foregroundPackage != suppressedPackage
    }

    suspend fun reconcile(action: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (externalChangeInProgress) return@withLock
            if (isWanted()) applyLocked(action) else restoreLocked(action)
        }
    }

    private suspend fun applyLocked(action: String): Boolean {
        if (!ShizukuShell.isReady()) {
            return record(action, false, "Shizuku is not running or permission is missing")
        }
        val sizeOut = ShizukuShell.runShell("wm size")
        if (!sizeOut.isSuccess) return record(action, false, "Could not read display size: ${sizeOut.stderr}")
        val (physical, override) = MiniModeCalculator.parseWmSize(sizeOut.stdout)
        if (physical == null) return record(action, false, "Could not parse display size")

        val previous = settings.snapshot.value
        // If the size was changed elsewhere since Mini Mode applied it, the current size is the new base.
        val baseOverride = if (previous != null && override?.toString() == previous.appliedSize) {
            previous.previousSizeOverride
        } else {
            override?.toString()
        }
        val base = DisplaySize.parse(baseOverride) ?: physical
        val ratio = settings.ratio.value
        val target = MiniModeCalculator.targetSize(physical, base, ratio)
        if (override == target) return true
        if (target.width >= base.width) {
            return record(action, false, "${ratio.label} is not narrower than the current screen")
        }

        if (!settings.saveSnapshot(MiniModeSnapshot(baseOverride, target.toString()))) {
            return record(action, false, "Could not save the current display size, so nothing was changed")
        }
        val result = ShizukuShell.runShell("wm size $target")
        if (!result.isSuccess) {
            settings.saveSnapshot(previous)
            return record(action, false, "wm size failed: ${result.stderr}")
        }
        Log.i(TAG, "Mini Mode applied $target (${ratio.label}) over base $base")
        return record(action, true, "On: $target (${ratio.label})")
    }

    private suspend fun restoreLocked(action: String): Boolean {
        val snapshot = settings.snapshot.value ?: return true
        if (!ShizukuShell.isReady()) {
            return record(action, false, "Shizuku is not running; could not turn Mini Mode off")
        }
        val sizeOut = ShizukuShell.runShell("wm size")
        if (!sizeOut.isSuccess) return record(action, false, "Could not read display size: ${sizeOut.stderr}")
        val (_, override) = MiniModeCalculator.parseWmSize(sizeOut.stdout)
        if (override?.toString() != snapshot.appliedSize) {
            // Someone else changed the size after Mini Mode; don't overwrite their change.
            settings.saveSnapshot(null)
            return record(action, true, "Off: display size was changed elsewhere, left as is")
        }
        val previousSize = snapshot.previousSizeOverride
        val cmd = if (previousSize != null) "wm size ${ShizukuShell.shellQuote(previousSize)}" else "wm size reset"
        val result = ShizukuShell.runShell(cmd)
        if (!result.isSuccess) return record(action, false, "Restore failed: ${result.stderr}")
        settings.saveSnapshot(null)
        Log.i(TAG, "Mini Mode restored (${previousSize ?: "reset"})")
        return record(action, true, "Off: restored ${previousSize ?: "default size"}")
    }

    private suspend fun record(action: String, success: Boolean, message: String): Boolean {
        if (!success) Log.e(TAG, "$action: $message")
        settings.saveLastResult(MiniModeResult(System.currentTimeMillis(), action, success, message))
        return success
    }
}
