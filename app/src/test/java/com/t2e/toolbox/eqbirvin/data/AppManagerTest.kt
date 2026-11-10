package com.t2e.toolbox.eqbirvin.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppManagerTest {

    @Test
    fun presetExcludesPedometerAndCompanyPortal() {
        val pkgs = AppManagerPreset.entries.map { it.packageName }
        assertFalse(pkgs.contains("com.swatch.gps"))
        assertFalse(pkgs.contains("com.microsoft.windowsintune.companyportal"))
        assertEquals(43, pkgs.size)
        assertEquals(pkgs.size, pkgs.toSet().size)
        assertEquals(6, AppManagerPreset.entries.count { it.action == AppAction.DISABLE })
        assertEquals(37, AppManagerPreset.entries.count { it.action == AppAction.UNINSTALL })
    }

    @Test
    fun presetUsesOnlyDisableOrUninstallAndNeverProtectedPackages() {
        for (entry in AppManagerPreset.entries) {
            assertTrue(entry.action == AppAction.DISABLE || entry.action == AppAction.UNINSTALL)
            assertFalse(entry.packageName in AppManagerCommands.ALWAYS_PROTECTED)
        }
    }

    @Test
    fun systemUninstallKeepsApkAndUserUninstallDoesNot() {
        assertEquals(
            "pm uninstall -k --user 0 'com.agui.game'",
            AppManagerCommands.uninstall("com.agui.game", 0, isSystem = true)
        )
        assertEquals(
            "pm uninstall --user 0 'com.example.app'",
            AppManagerCommands.uninstall("com.example.app", 0, isSystem = false)
        )
    }

    @Test
    fun restoreFromUninstalledReinstallsThenEnables() {
        val cmds = AppManagerCommands.commandsFor(
            "com.agui.update", 0, isSystem = true,
            current = AppPackageState.UNINSTALLED, target = AppPackageState.ENABLED
        )
        assertEquals(
            listOf("pm install-existing --user 0 'com.agui.update'", "pm enable --user 0 'com.agui.update'"),
            cmds
        )
    }

    @Test
    fun disableFromUninstalledReinstallsThenDisables() {
        val cmds = AppManagerCommands.commandsFor(
            "com.agui.aod", 0, isSystem = true,
            current = AppPackageState.UNINSTALLED, target = AppPackageState.DISABLED
        )
        assertEquals(
            listOf("pm install-existing --user 0 'com.agui.aod'", "pm disable-user --user 0 'com.agui.aod'"),
            cmds
        )
    }

    @Test
    fun simpleTransitionsAndNoOp() {
        assertEquals(
            listOf("pm disable-user --user 0 'a.b'"),
            AppManagerCommands.commandsFor("a.b", 0, true, AppPackageState.ENABLED, AppPackageState.DISABLED)
        )
        assertEquals(
            listOf("pm enable --user 0 'a.b'"),
            AppManagerCommands.commandsFor("a.b", 0, true, AppPackageState.DISABLED, AppPackageState.ENABLED)
        )
        assertTrue(AppManagerCommands.commandsFor("a.b", 0, true, AppPackageState.ENABLED, AppPackageState.ENABLED).isEmpty())
    }

    @Test
    fun packageNamesAreShellQuoted() {
        assertEquals("pm enable --user 10 'a'\\''b'", AppManagerCommands.enable("a'b", 10))
    }

    @Test
    fun availableActionsPerState() {
        assertEquals(listOf(AppAction.DISABLE, AppAction.UNINSTALL), AppManagerCommands.availableActions(AppPackageState.ENABLED))
        assertEquals(listOf(AppAction.ENABLE, AppAction.UNINSTALL), AppManagerCommands.availableActions(AppPackageState.DISABLED))
        assertEquals(listOf(AppAction.RESTORE), AppManagerCommands.availableActions(AppPackageState.UNINSTALLED))
    }

    @Test
    fun filtersAndQuery() {
        val sys = ManagedApp("com.agui.game", "Game Mode", isSystem = true, state = AppPackageState.UNINSTALLED, isProtected = false)
        val user = ManagedApp("com.example.notes", "Notes", isSystem = false, state = AppPackageState.ENABLED, isProtected = false)
        assertTrue(AppManagerCommands.matchesFilter(sys, AppFilter.SYSTEM))
        assertFalse(AppManagerCommands.matchesFilter(user, AppFilter.SYSTEM))
        assertTrue(AppManagerCommands.matchesFilter(user, AppFilter.USER))
        assertTrue(AppManagerCommands.matchesFilter(sys, AppFilter.CHANGED))
        assertFalse(AppManagerCommands.matchesFilter(user, AppFilter.CHANGED))
        assertTrue(AppManagerCommands.matchesQuery(sys, "game"))
        assertTrue(AppManagerCommands.matchesQuery(sys, "AGUI"))
        assertTrue(AppManagerCommands.matchesQuery(user, "  "))
        assertFalse(AppManagerCommands.matchesQuery(user, "game"))
    }

    @Test
    fun userIdFromUid() {
        assertEquals(0, AppManagerCommands.userIdFromUid(10234))
        assertEquals(10, AppManagerCommands.userIdFromUid(1_010_234))
    }
}
