package com.t2e.toolbox.eqbirvin.data

import kotlinx.serialization.Serializable

/** Install/enable state of a package for the current Android user. */
@Serializable
enum class AppPackageState(val label: String) {
    ENABLED("Enabled"),
    DISABLED("Disabled"),
    UNINSTALLED("Uninstalled")
}

data class ManagedApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val state: AppPackageState,
    val isProtected: Boolean
)

enum class AppFilter(val label: String) {
    ALL("All"),
    USER("User"),
    SYSTEM("System"),
    CHANGED("Disabled / Removed")
}

enum class AppAction(val label: String, val targetState: AppPackageState) {
    DISABLE("Disable", AppPackageState.DISABLED),
    ENABLE("Enable", AppPackageState.ENABLED),
    UNINSTALL("Uninstall", AppPackageState.UNINSTALLED),
    RESTORE("Restore", AppPackageState.ENABLED)
}

/** The state a package had before T2E Toolbox first changed it (rule 31 snapshot). */
@Serializable
data class AppStateRecord(
    val label: String,
    val originalState: AppPackageState
)

data class AppActionOutcome(
    val packageName: String,
    val label: String,
    val success: Boolean,
    val skipped: Boolean = false,
    val message: String? = null
)

data class AppBatchResult(val outcomes: List<AppActionOutcome>) {
    val succeeded: Int get() = outcomes.count { it.success && !it.skipped }
    val skipped: Int get() = outcomes.count { it.skipped }
    val failed: List<AppActionOutcome> get() = outcomes.filter { !it.success }
}

data class PresetEntry(
    val packageName: String,
    val action: AppAction,
    val note: String? = null
)

/**
 * The user's own debloat setup as captured from the device on 2026-11-09, minus the
 * Agui pedometer (com.swatch.gps, kept on purpose) and Intune Company Portal (managed by the
 * work profile; the shell cannot change it).
 */
object AppManagerPreset {
    const val NAME = "My debloat setup"

    val entries: List<PresetEntry> = listOf(
        // Previously disabled
        PresetEntry("com.agui.aod", AppAction.DISABLE),
        PresetEntry("com.google.android.apps.nbu.files", AppAction.DISABLE),
        PresetEntry("com.google.android.apps.youtube.music", AppAction.DISABLE),
        PresetEntry("com.google.android.gm", AppAction.DISABLE),
        PresetEntry("com.google.android.marvin.talkback", AppAction.DISABLE),
        PresetEntry("com.tiqiaa.icontrol", AppAction.DISABLE),
        // Previously uninstalled for the user
        PresetEntry("com.agold.autopoweronoff", AppAction.UNINSTALL),
        PresetEntry("com.agold.cyclocomputer", AppAction.UNINSTALL),
        PresetEntry("com.agui.aguigrabageclear", AppAction.UNINSTALL),
        PresetEntry("com.agui.app.apninfocollector", AppAction.UNINSTALL),
        PresetEntry("com.agui.app.imei", AppAction.UNINSTALL),
        PresetEntry("com.agui.app.memtester", AppAction.UNINSTALL),
        PresetEntry("com.agui.appblock", AppAction.UNINSTALL),
        PresetEntry("com.agui.applock", AppAction.UNINSTALL),
        PresetEntry("com.agui.batterystatsdumper", AppAction.UNINSTALL),
        PresetEntry("com.agui.bedtimesetting", AppAction.UNINSTALL),
        PresetEntry("com.agui.calibration", AppAction.UNINSTALL),
        PresetEntry("com.agui.factorytest", AppAction.UNINSTALL),
        PresetEntry("com.agui.frozen", AppAction.UNINSTALL),
        PresetEntry("com.agui.game", AppAction.UNINSTALL),
        PresetEntry("com.agui.nfc", AppAction.UNINSTALL),
        PresetEntry("com.agui.privatespace", AppAction.UNINSTALL),
        PresetEntry("com.agui.rotationcontrol", AppAction.UNINSTALL),
        PresetEntry("com.agui.studentmodel", AppAction.UNINSTALL),
        PresetEntry("com.agui.systemmanager", AppAction.UNINSTALL),
        PresetEntry("com.agui.toolbox", AppAction.UNINSTALL),
        PresetEntry(
            "com.agui.update",
            AppAction.UNINSTALL,
            note = "System updater: OTA updates are not offered while it is removed"
        ),
        PresetEntry("com.android.printspooler", AppAction.UNINSTALL),
        PresetEntry("com.android.soundrecorder", AppAction.UNINSTALL),
        PresetEntry("com.bhpme.AgingTest", AppAction.UNINSTALL),
        PresetEntry("com.debug.loggerui", AppAction.UNINSTALL),
        PresetEntry("com.devices116", AppAction.UNINSTALL),
        PresetEntry("com.example.feedback", AppAction.UNINSTALL),
        PresetEntry("com.google.android.apps.wellbeing", AppAction.UNINSTALL),
        PresetEntry("com.google.android.federatedcompute", AppAction.UNINSTALL),
        PresetEntry("com.google.android.feedback", AppAction.UNINSTALL),
        PresetEntry("com.google.android.gms.supervision", AppAction.UNINSTALL),
        PresetEntry("com.google.android.printservice.recommendation", AppAction.UNINSTALL),
        PresetEntry("com.google.android.projection.gearhead.agui.overlay", AppAction.UNINSTALL),
        PresetEntry("com.mediatek.atmwifimeta", AppAction.UNINSTALL),
        PresetEntry("com.mediatek.entitlement.o2", AppAction.UNINSTALL),
        PresetEntry("com.mediatek.mdmlsample", AppAction.UNINSTALL),
        PresetEntry("com.mediatek.ygps", AppAction.UNINSTALL)
    )
}

/** Pure helpers for App Manager: shell commands and state checks (unit tested). */
object AppManagerCommands {
    /** Packages whose removal can break the device or this app; never offered for changes. */
    val ALWAYS_PROTECTED: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.shell",
        "com.android.providers.settings",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.google.android.gms",
        "com.google.android.gsf",
        "moe.shizuku.privileged.api"
    )

    fun disable(pkg: String, userId: Int) =
        "pm disable-user --user $userId ${ShizukuShell.shellQuote(pkg)}"

    fun enable(pkg: String, userId: Int) =
        "pm enable --user $userId ${ShizukuShell.shellQuote(pkg)}"

    /** System apps keep their APK and data (-k), so they can be restored with install-existing. */
    fun uninstall(pkg: String, userId: Int, isSystem: Boolean): String {
        val keep = if (isSystem) "-k " else ""
        return "pm uninstall $keep--user $userId ${ShizukuShell.shellQuote(pkg)}"
    }

    fun installExisting(pkg: String, userId: Int) =
        "pm install-existing --user $userId ${ShizukuShell.shellQuote(pkg)}"

    /** Commands that move a package from [current] to [target], in order. */
    fun commandsFor(
        pkg: String,
        userId: Int,
        isSystem: Boolean,
        current: AppPackageState,
        target: AppPackageState
    ): List<String> {
        if (current == target) return emptyList()
        return when (target) {
            AppPackageState.UNINSTALLED -> listOf(uninstall(pkg, userId, isSystem))
            AppPackageState.ENABLED -> buildList {
                if (current == AppPackageState.UNINSTALLED) add(installExisting(pkg, userId))
                // install-existing brings back the previous enabled flag, so always enable too.
                add(enable(pkg, userId))
            }
            AppPackageState.DISABLED -> buildList {
                if (current == AppPackageState.UNINSTALLED) add(installExisting(pkg, userId))
                add(disable(pkg, userId))
            }
        }
    }

    /** Actions offered for an app in the given state. */
    fun availableActions(state: AppPackageState): List<AppAction> = when (state) {
        AppPackageState.ENABLED -> listOf(AppAction.DISABLE, AppAction.UNINSTALL)
        AppPackageState.DISABLED -> listOf(AppAction.ENABLE, AppAction.UNINSTALL)
        AppPackageState.UNINSTALLED -> listOf(AppAction.RESTORE)
    }

    fun matchesFilter(app: ManagedApp, filter: AppFilter): Boolean = when (filter) {
        AppFilter.ALL -> true
        AppFilter.USER -> !app.isSystem
        AppFilter.SYSTEM -> app.isSystem
        AppFilter.CHANGED -> app.state != AppPackageState.ENABLED
    }

    fun matchesQuery(app: ManagedApp, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return app.label.contains(q, ignoreCase = true) || app.packageName.contains(q, ignoreCase = true)
    }

    /** Android user id from a uid (UserHandle.PER_USER_RANGE = 100000). */
    fun userIdFromUid(uid: Int): Int = uid / 100_000
}
