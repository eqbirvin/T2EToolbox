package com.t2e.toolbox.eqbirvin.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IgnoreCutoutTest {

    // Captured from the Titan 2 Elite (Android 15) during the v0.12.6 research spike.
    private val deviceLineNoOverrides =
        "ChangeId(332679525; name=OVERRIDE_LAYOUT_IN_DISPLAY_CUTOUT_MODE; disabled; overridable)"
    private val deviceLineTermux =
        "ChangeId(332679525; name=OVERRIDE_LAYOUT_IN_DISPLAY_CUTOUT_MODE; disabled; " +
            "packageOverrides={com.termux=true}; rawOverrides={com.termux=true}; overridable)"

    @Test
    fun parsesDeviceLineWithoutOverrides() {
        val info = CutoutOverridePlanner.parseChangeInfo(deviceLineNoOverrides)!!
        assertTrue(info.isOverridable)
        assertTrue(info.packageOverrides.isEmpty())
    }

    @Test
    fun parsesDeviceLineWithOverride() {
        val info = CutoutOverridePlanner.parseChangeInfo(deviceLineTermux)!!
        assertEquals(mapOf("com.termux" to true), info.packageOverrides)
    }

    @Test
    fun parsesMultipleOverridesAndIgnoresOtherChanges() {
        val output = """
            ChangeId(176926771; name=DOWNSCALE_60; disabled; packageOverrides={com.other=true}; overridable)
            ChangeId(332679525; name=OVERRIDE_LAYOUT_IN_DISPLAY_CUTOUT_MODE; disabled; packageOverrides={a.b=true, c.d=false}; overridable)
        """.trimIndent()
        val info = CutoutOverridePlanner.parseChangeInfo(output)!!
        assertEquals(mapOf("a.b" to true, "c.d" to false), info.packageOverrides)
    }

    @Test
    fun missingChangeReturnsNullAndNonOverridableIsDetected() {
        assertNull(CutoutOverridePlanner.parseChangeInfo("ChangeId(176926771; name=DOWNSCALE_60; disabled)"))
        val info = CutoutOverridePlanner.parseChangeInfo(
            "ChangeId(332679525; name=OVERRIDE_LAYOUT_IN_DISPLAY_CUTOUT_MODE; disabled)"
        )!!
        assertFalse(info.isOverridable)
    }

    @Test
    fun desiredHonoursGlobalForceOnAndExclude() {
        val rules = mapOf("forced" to CutoutRule.FORCE_ON, "excluded" to CutoutRule.EXCLUDE)
        val candidates = setOf("a", "excluded")
        assertEquals(
            setOf("forced", "a"),
            CutoutOverridePlanner.desiredEnabledPackages(true, candidates, rules)
        )
        assertEquals(
            setOf("forced"),
            CutoutOverridePlanner.desiredEnabledPackages(false, candidates, rules)
        )
    }

    @Test
    fun planCapturesPriorStateBeforeEnabling() {
        val plan = CutoutOverridePlanner.plan(
            desired = setOf("new.app", "was.disabled", "already.on"),
            current = mapOf("was.disabled" to false, "already.on" to true),
            snapshot = emptyMap(),
            installed = setOf("new.app", "was.disabled", "already.on")
        )
        assertEquals(listOf("new.app", "was.disabled"), plan.toEnable)
        assertEquals(
            mapOf("new.app" to PriorOverrideState.NONE, "was.disabled" to PriorOverrideState.DISABLED),
            plan.newSnapshotEntries
        )
        // An override someone else set is left alone and not claimed.
        assertFalse(plan.newSnapshotEntries.containsKey("already.on"))
    }

    @Test
    fun planRestoresPriorStateAndForgetsUninstalledApps() {
        val plan = CutoutOverridePlanner.plan(
            desired = emptySet(),
            current = mapOf("managed.none" to true, "managed.disabled" to true, "untouched" to false),
            snapshot = mapOf(
                "managed.none" to PriorOverrideState.NONE,
                "managed.disabled" to PriorOverrideState.DISABLED,
                "untouched" to PriorOverrideState.DISABLED,
                "gone" to PriorOverrideState.NONE
            ),
            installed = setOf("managed.none", "managed.disabled", "untouched")
        )
        assertTrue(plan.toEnable.isEmpty())
        assertEquals(
            mapOf("managed.none" to PriorOverrideState.NONE, "managed.disabled" to PriorOverrideState.DISABLED),
            plan.toRestore
        )
        assertEquals(setOf("untouched", "gone"), plan.toForget)

        val ops = CutoutOverridePlanner.opsFor(plan).associate { it.packageName to it.type }
        assertEquals(CutoutOpType.RESET, ops["managed.none"])
        assertEquals(CutoutOpType.DISABLE, ops["managed.disabled"])
    }

    @Test
    fun steadyStatePlanIsEmpty() {
        val plan = CutoutOverridePlanner.plan(
            desired = setOf("a"),
            current = mapOf("a" to true),
            snapshot = mapOf("a" to PriorOverrideState.NONE),
            installed = setOf("a")
        )
        assertTrue(plan.isEmpty)
    }

    @Test
    fun commandUsesNoKillAndQuotedPackage() {
        val cmd = CutoutOverridePlanner.commandFor(CutoutOp("com.termux", CutoutOpType.RESET))
        assertTrue(cmd.startsWith("o=\$(am compat reset --no-kill 332679525 'com.termux' 2>&1); c=\$?;"))
        assertTrue(cmd.contains("echo \"T2E_RESULT|com.termux|\$c|"))
    }

    @Test
    fun parsesShellResults() {
        val stdout = """
            T2E_RESULT|com.termux|0|Enabled change 332679525 for com.termux.
            T2E_RESULT|bad.app|255|Exception occurred while executing 'compat': java.lang.SecurityException
            T2E_RESULT|odd.app|0|java.lang.IllegalArgumentException: nope
        """.trimIndent()
        val results = CutoutOverridePlanner.parseResults(stdout)
        assertNull(results["com.termux"])
        assertTrue(results["bad.app"]!!.contains("SecurityException"))
        assertTrue(results["odd.app"]!!.contains("IllegalArgumentException"))
    }

    @Test
    fun snapshotAndRulesRoundTripAsJson() {
        val snapshot = mapOf("a" to PriorOverrideState.NONE, "b" to PriorOverrideState.ENABLED)
        val json = Json.encodeToString(snapshot)
        assertEquals(snapshot, Json.decodeFromString<Map<String, PriorOverrideState>>(json))

        val rules = mapOf("a" to CutoutRule.FORCE_ON, "b" to CutoutRule.EXCLUDE)
        assertEquals(rules, Json.decodeFromString<Map<String, CutoutRule>>(Json.encodeToString(rules)))
    }
}
