package com.t2e.toolbox.eqbirvin.data

import kotlinx.serialization.Serializable
import kotlin.math.min
import kotlin.math.roundToInt

/** Portrait aspect ratios offered for Mini Mode, expressed as width:height. */
@Serializable
enum class MiniModeRatio(val widthPart: Int, val heightPart: Int, val label: String, val hint: String) {
    R9_20(9, 20, "9:20", "Tall modern phone"),
    R9_18(9, 18, "9:18", "2:1 phone"),
    R9_16(9, 16, "9:16", "Reels, TikTok, Shorts"),
    R10_16(10, 16, "10:16", "A little wider than 9:16"),
    R2_3(2, 3, "2:3", "Classic photo"),
    R3_4(3, 4, "3:4", "Compact, least narrowing")
}

@Serializable
data class MiniModeApp(
    val packageName: String,
    val appName: String
)

/**
 * Rule 31 snapshot: the `wm size` override that was in place before Mini Mode changed it
 * (`null` = no override, restore with `wm size reset`) and the size Mini Mode applied.
 */
@Serializable
data class MiniModeSnapshot(
    val previousSizeOverride: String?,
    val appliedSize: String
)

@Serializable
data class MiniModeResult(
    val timestamp: Long,
    val action: String,
    val success: Boolean,
    val message: String
)

data class DisplaySize(val width: Int, val height: Int) {
    override fun toString(): String = "${width}x$height"

    companion object {
        private val SIZE_REGEX = Regex("""(\d+)\s*x\s*(\d+)""")

        fun parse(value: String?): DisplaySize? {
            val match = SIZE_REGEX.find(value ?: return null) ?: return null
            val w = match.groupValues[1].toIntOrNull() ?: return null
            val h = match.groupValues[2].toIntOrNull() ?: return null
            return if (w > 0 && h > 0) DisplaySize(w, h) else null
        }
    }
}

/**
 * Display state needed to compute Mini Mode sizes.
 * @param base the logical size Mini Mode starts from (the user's own override, or physical).
 */
data class MiniModeGeometry(
    val physical: DisplaySize,
    val base: DisplaySize,
    val densityDpi: Int
)

object MiniModeCalculator {

    /** Returns (physical, override) parsed from `wm size` output. */
    fun parseWmSize(stdout: String): Pair<DisplaySize?, DisplaySize?> {
        val lines = stdout.lines()
        val physical = DisplaySize.parse(lines.firstOrNull { it.startsWith("Physical") }?.substringAfter(":"))
        val override = DisplaySize.parse(lines.firstOrNull { it.startsWith("Override") }?.substringAfter(":"))
        return physical to override
    }

    /** Returns the override density if set, otherwise the physical density, from `wm density` output. */
    fun parseWmDensity(stdout: String): Int? {
        val lines = stdout.lines()
        val override = lines.firstOrNull { it.startsWith("Override") }?.substringAfter(":")?.trim()?.toIntOrNull()
        val physical = lines.firstOrNull { it.startsWith("Physical") }?.substringAfter(":")?.trim()?.toIntOrNull()
        return override ?: physical
    }

    /**
     * Computes the Mini Mode logical size without changing how big the UI is drawn.
     *
     * Android fits a forced `wm size` into the panel (scaled, centered, pillarboxed). Mini Mode keeps
     * that fit scale identical to the base size's scale and leaves density untouched, so one dp covers
     * exactly the same physical pixels as before: text and icons keep their size and only the usable
     * width shrinks. Stock 1080x1200 at 9:16 gives 675x1200; Display Fix 864x960 gives 540x960.
     */
    fun targetSize(physical: DisplaySize, base: DisplaySize, ratio: MiniModeRatio): DisplaySize {
        val scale = min(
            physical.width.toDouble() / base.width,
            physical.height.toDouble() / base.height
        )
        val height = (physical.height / scale).roundToInt()
        val width = (height.toDouble() * ratio.widthPart / ratio.heightPart).roundToInt()
        return DisplaySize(width, height)
    }

    fun widthDp(size: DisplaySize, densityDpi: Int): Int {
        if (densityDpi <= 0) return 0
        return (size.width * 160.0 / densityDpi).toInt()
    }
}
