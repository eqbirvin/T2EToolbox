package com.t2e.toolbox.eqbirvin.remoteinput

import kotlin.math.abs
import kotlin.math.hypot

/** One finger, in dp. */
data class PadPointer(val id: Long, val x: Float, val y: Float)

/** All fingers currently down on a touch surface; empty when the last one lifts. */
data class PadFrame(val timeMs: Long, val pointers: List<PadPointer>)

/**
 * Laptop-style touchpad: one finger moves, two fingers scroll, tap clicks, two-finger tap right-clicks.
 * Not thread-safe: call from one thread.
 */
class TouchpadGestureEngine(
    private val onMove: (dx: Int, dy: Int) -> Unit,
    private val onScroll: (wheel: Int, pan: Int) -> Unit,
    private val onClick: (button: Int) -> Unit
) {
    var speed: Float = 1f
    var naturalScroll: Boolean = true
    var tapToClick: Boolean = true

    private var active = false
    private var startTime = 0L
    private var maxPointers = 0
    private var travel = 0f
    private var lastIds: Set<Long> = emptySet()
    private var lastX = 0f
    private var lastY = 0f
    private var restX = 0f
    private var restY = 0f
    private var restWheel = 0f
    private var restPan = 0f

    fun onFrame(frame: PadFrame) {
        if (frame.pointers.isEmpty()) {
            finish(frame.timeMs)
            return
        }
        val ids = frame.pointers.mapTo(HashSet()) { it.id }
        val x = frame.pointers.sumOf { it.x.toDouble() }.toFloat() / frame.pointers.size
        val y = frame.pointers.sumOf { it.y.toDouble() }.toFloat() / frame.pointers.size

        if (!active) {
            reset()
            active = true
            startTime = frame.timeMs
        }
        maxPointers = maxOf(maxPointers, ids.size)
        // The centre jumps when a finger lands or lifts, so only compare frames with the same fingers.
        if (ids == lastIds) {
            val dx = x - lastX
            val dy = y - lastY
            travel += hypot(dx, dy)
            if (travel > TAP_SLOP_DP || !tapToClick) {
                if (maxPointers == 1) move(dx, dy) else if (ids.size >= 2) scroll(dx, dy)
            }
        }
        lastIds = ids
        lastX = x
        lastY = y
    }

    /** Drops the gesture in progress without clicking. */
    fun reset() {
        active = false
        maxPointers = 0
        travel = 0f
        lastIds = emptySet()
        restX = 0f
        restY = 0f
        restWheel = 0f
        restPan = 0f
    }

    private fun finish(timeMs: Long) {
        val isTap = active && tapToClick && travel <= TAP_SLOP_DP && timeMs - startTime <= TAP_TIMEOUT_MS
        val fingers = maxPointers
        reset()
        if (!isTap) return
        when (fingers) {
            1 -> onClick(BUTTON_LEFT)
            2 -> onClick(BUTTON_RIGHT)
        }
    }

    private fun move(dx: Float, dy: Float) {
        restX += dx * COUNTS_PER_DP * speed
        restY += dy * COUNTS_PER_DP * speed
        val outX = restX.toInt()
        val outY = restY.toInt()
        if (outX == 0 && outY == 0) return
        restX -= outX
        restY -= outY
        onMove(outX, outY)
    }

    private fun scroll(dx: Float, dy: Float) {
        val direction = if (naturalScroll) 1f else -1f
        // Wheel is positive away from the user, pan is positive to the right.
        if (abs(dy) >= abs(dx)) {
            restWheel += direction * dy / DP_PER_WHEEL_STEP
        } else {
            restPan -= direction * dx / DP_PER_WHEEL_STEP
        }
        val wheel = restWheel.toInt()
        val pan = restPan.toInt()
        if (wheel == 0 && pan == 0) return
        restWheel -= wheel
        restPan -= pan
        onScroll(wheel, pan)
    }

    companion object {
        const val BUTTON_LEFT = 1
        const val BUTTON_RIGHT = 2
        const val TAP_SLOP_DP = 6f
        const val TAP_TIMEOUT_MS = 220L
        const val DP_PER_WHEEL_STEP = 24f
        const val COUNTS_PER_DP = 2f
    }
}
