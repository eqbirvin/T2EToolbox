package com.t2e.toolbox.eqbirvin.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

class MiniModeCalculatorTest {

    private val physical = DisplaySize(1080, 1200)

    private fun fitScale(size: DisplaySize): Double =
        min(physical.width.toDouble() / size.width, physical.height.toDouble() / size.height)

    @Test
    fun stockResolutionKeepsFullHeight() {
        assertEquals(DisplaySize(675, 1200), MiniModeCalculator.targetSize(physical, physical, MiniModeRatio.R9_16))
        assertEquals(DisplaySize(750, 1200), MiniModeCalculator.targetSize(physical, physical, MiniModeRatio.R10_16))
        assertEquals(DisplaySize(540, 1200), MiniModeCalculator.targetSize(physical, physical, MiniModeRatio.R9_20))
        assertEquals(DisplaySize(900, 1200), MiniModeCalculator.targetSize(physical, physical, MiniModeRatio.R3_4))
    }

    @Test
    fun displayFixResolutionIsRespected() {
        val displayFix = DisplaySize(864, 960)
        assertEquals(DisplaySize(540, 960), MiniModeCalculator.targetSize(physical, displayFix, MiniModeRatio.R9_16))
    }

    @Test
    fun uiIsNeverEnlargedForAnyRatioOrBase() {
        val bases = listOf(physical, DisplaySize(864, 960), DisplaySize(1076, 1200), DisplaySize(1080, 1100))
        for (base in bases) {
            for (ratio in MiniModeRatio.entries) {
                val target = MiniModeCalculator.targetSize(physical, base, ratio)
                assertEquals("$base $ratio", fitScale(base), fitScale(target), 0.002)
                assertTrue("$base $ratio narrower", target.width < base.width)
            }
        }
    }

    @Test
    fun parsesWmSizeWithAndWithoutOverride() {
        val (phys, override) = MiniModeCalculator.parseWmSize("Physical size: 1080x1200\nOverride size: 864x960\n")
        assertEquals(physical, phys)
        assertEquals(DisplaySize(864, 960), override)

        val (phys2, override2) = MiniModeCalculator.parseWmSize("Physical size: 1080x1200\n")
        assertEquals(physical, phys2)
        assertNull(override2)
    }

    @Test
    fun parsesWmDensityPreferringOverride() {
        assertEquals(231, MiniModeCalculator.parseWmDensity("Physical density: 300\nOverride density: 231\n"))
        assertEquals(300, MiniModeCalculator.parseWmDensity("Physical density: 300\n"))
    }

    @Test
    fun widthDpUsesDensity() {
        assertEquals(360, MiniModeCalculator.widthDp(DisplaySize(675, 1200), 300))
    }
}
