package com.t2e.toolbox.eqbirvin.data

import kotlinx.serialization.Serializable

/**
 * AOSP app-compat change `OVERRIDE_LAYOUT_IN_DISPLAY_CUTOUT_MODE` (PhoneWindow, Android 15+).
 * When enabled for a package, its full-screen windows are forced to
 * `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`, so they draw under the punch-hole camera instead of
 * leaving a black bar. The change is `@Overridable`, so the shell uid (Shizuku) may set it on
 * release builds.
 */
const val CUTOUT_OVERRIDE_CHANGE_ID = 332679525L

/** Apps targeting this SDK or newer are already edge-to-edge on Android 15 (cutout mode ALWAYS). */
const val EDGE_TO_EDGE_TARGET_SDK = 35

/** Per-app user choice. Packages without a rule follow the global switch. */
@Serializable
enum class CutoutRule {
    /** Always ignore the hole punch for this app, even when the global switch is off. */
    FORCE_ON,

    /** Never touch this app; any override we applied is restored to its prior state. */
    EXCLUDE
}

/** Override state of a package before T2E Toolbox changed it (rule B31 snapshot). */
@Serializable
enum class PriorOverrideState {
    NONE,
    ENABLED,
    DISABLED;

    fun matches(current: Boolean?): Boolean = when (this) {
        NONE -> current == null
        ENABLED -> current == true
        DISABLED -> current == false
    }

    companion object {
        fun from(current: Boolean?): PriorOverrideState = when (current) {
            null -> NONE
            true -> ENABLED
            false -> DISABLED
        }
    }
}

enum class CutoutSupport {
    UNKNOWN,
    SUPPORTED,
    NOT_PRESENT,
    NOT_OVERRIDABLE,
    ERROR
}

/** Parsed `dumpsys platform_compat` line for [CUTOUT_OVERRIDE_CHANGE_ID]. */
data class CutoutChangeInfo(
    val isOverridable: Boolean,
    val packageOverrides: Map<String, Boolean>
)

data class LaunchableApp(
    val packageName: String,
    val label: String,
    val targetSdk: Int
) {
    val isAlreadyEdgeToEdge: Boolean get() = targetSdk >= EDGE_TO_EDGE_TARGET_SDK
}

enum class CutoutOpType { ENABLE, DISABLE, RESET }

data class CutoutOp(val packageName: String, val type: CutoutOpType)

data class CutoutPlan(
    /** Packages that must be enabled now. */
    val toEnable: List<String>,
    /** Managed packages that must go back to their snapshot state. */
    val toRestore: Map<String, PriorOverrideState>,
    /** Snapshot entries to record before enabling (captured prior state). */
    val newSnapshotEntries: Map<String, PriorOverrideState>,
    /** Snapshot entries that can be dropped without running a command. */
    val toForget: Set<String>
) {
    val isEmpty: Boolean get() = toEnable.isEmpty() && toRestore.isEmpty() && toForget.isEmpty()
}

data class CutoutFailure(val packageName: String, val message: String)

data class CutoutApplyResult(
    val timestampMs: Long,
    val enabledCount: Int,
    val restoredCount: Int,
    val failures: List<CutoutFailure>,
    val message: String? = null
) {
    val isSuccess: Boolean get() = failures.isEmpty() && message == null
}

object CutoutOverridePlanner {
    private const val CHANGE_MARKER = "ChangeId($CUTOUT_OVERRIDE_CHANGE_ID;"
    private val PACKAGE_OVERRIDES_REGEX = Regex("""packageOverrides=\{([^}]*)\}""")
    const val RESULT_PREFIX = "T2E_RESULT|"

    /** Returns null when the change is not listed (ROM lacks it). */
    fun parseChangeInfo(dumpsysOutput: String): CutoutChangeInfo? {
        val line = dumpsysOutput.lineSequence().firstOrNull { it.contains(CHANGE_MARKER) } ?: return null
        val overrides = PACKAGE_OVERRIDES_REGEX.find(line)?.groupValues?.get(1)
            ?.split(",")
            ?.mapNotNull { entry ->
                val parts = entry.trim().split("=")
                if (parts.size != 2 || parts[0].isBlank()) return@mapNotNull null
                when (parts[1].trim()) {
                    "true" -> parts[0] to true
                    "false" -> parts[0] to false
                    else -> null
                }
            }
            ?.toMap()
            .orEmpty()
        return CutoutChangeInfo(isOverridable = line.contains("overridable"), packageOverrides = overrides)
    }

    /** Packages that should have the override enabled. */
    fun desiredEnabledPackages(
        globalEnabled: Boolean,
        globalCandidates: Set<String>,
        rules: Map<String, CutoutRule>
    ): Set<String> {
        val forced = rules.filterValues { it == CutoutRule.FORCE_ON }.keys
        val global = if (globalEnabled) {
            globalCandidates.filterTo(mutableSetOf()) { rules[it] != CutoutRule.EXCLUDE }
        } else {
            emptySet()
        }
        return forced + global
    }

    fun plan(
        desired: Set<String>,
        current: Map<String, Boolean>,
        snapshot: Map<String, PriorOverrideState>,
        installed: Set<String>
    ): CutoutPlan {
        val toEnable = mutableListOf<String>()
        val newSnapshot = mutableMapOf<String, PriorOverrideState>()
        for (pkg in desired.sorted()) {
            if (pkg !in installed) continue
            if (current[pkg] == true) continue
            toEnable += pkg
            if (pkg !in snapshot) newSnapshot[pkg] = PriorOverrideState.from(current[pkg])
        }

        val toRestore = mutableMapOf<String, PriorOverrideState>()
        val toForget = mutableSetOf<String>()
        for ((pkg, prior) in snapshot) {
            if (pkg in desired && pkg in installed) continue
            if (pkg !in installed || prior.matches(current[pkg])) {
                toForget += pkg
            } else {
                toRestore[pkg] = prior
            }
        }
        return CutoutPlan(toEnable, toRestore, newSnapshot, toForget)
    }

    fun opsFor(plan: CutoutPlan): List<CutoutOp> =
        plan.toEnable.map { CutoutOp(it, CutoutOpType.ENABLE) } +
            plan.toRestore.map { (pkg, prior) ->
                CutoutOp(
                    pkg,
                    when (prior) {
                        PriorOverrideState.NONE -> CutoutOpType.RESET
                        PriorOverrideState.ENABLED -> CutoutOpType.ENABLE
                        PriorOverrideState.DISABLED -> CutoutOpType.DISABLE
                    }
                )
            }

    /**
     * One shell line per op. `--no-kill` leaves running apps alone; the override applies the next
     * time the app process starts. Each line echoes `T2E_RESULT|pkg|exitCode|output`.
     */
    fun commandFor(op: CutoutOp): String {
        val verb = when (op.type) {
            CutoutOpType.ENABLE -> "enable"
            CutoutOpType.DISABLE -> "disable"
            CutoutOpType.RESET -> "reset"
        }
        val pkg = ShizukuShell.shellQuote(op.packageName)
        return "o=\$(am compat $verb --no-kill $CUTOUT_OVERRIDE_CHANGE_ID $pkg 2>&1); c=\$?; " +
            "echo \"$RESULT_PREFIX${op.packageName}|\$c|\$(printf '%s' \"\$o\" | tr '\\n' ' ')\""
    }

    /** Parses `T2E_RESULT|pkg|code|output` lines into package -> error message (null = success). */
    fun parseResults(stdout: String): Map<String, String?> =
        stdout.lineSequence()
            .filter { it.startsWith(RESULT_PREFIX) }
            .mapNotNull { line ->
                val parts = line.removePrefix(RESULT_PREFIX).split("|", limit = 3)
                if (parts.size < 2) return@mapNotNull null
                val code = parts[1].trim().toIntOrNull()
                val output = parts.getOrNull(2).orEmpty().trim()
                val failed = code != 0 || output.contains("exception", ignoreCase = true)
                parts[0] to if (failed) output.ifEmpty { "exit code ${parts[1].trim()}" } else null
            }
            .toMap()
}
