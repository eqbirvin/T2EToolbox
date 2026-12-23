package com.t2e.toolbox.eqbirvin.remoteinput

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PointerAndReportTest {
    private val events = mutableListOf<String>()
    private val pad = TouchpadGestureEngine(
        onMove = { dx, dy -> events += "move $dx $dy" },
        onScroll = { wheel, pan -> events += "scroll $wheel $pan" },
        onClick = { events += "click $it" }
    )

    private fun frame(time: Long, vararg points: Pair<Float, Float>) =
        pad.onFrame(PadFrame(time, points.mapIndexed { i, p -> PadPointer(i.toLong(), p.first, p.second) }))

    @Test
    fun oneFingerMovesAndDoesNotClick() {
        frame(0, 0f to 0f)
        frame(10, 10f to 5f)
        frame(20)
        assertEquals(listOf("move 20 10"), events)
    }

    @Test
    fun tapsClick() {
        frame(0, 0f to 0f)
        frame(50)
        frame(100, 0f to 0f)
        frame(110, 0f to 0f, 50f to 0f)
        frame(150, 0f to 0f)
        frame(160)
        assertEquals(listOf("click 1", "click 2"), events)
    }

    @Test
    fun longPressAndDisabledTapDoNotClick() {
        frame(0, 0f to 0f)
        frame(500)
        pad.tapToClick = false
        frame(600, 0f to 0f)
        frame(650)
        assertTrue(events.isEmpty())
    }

    @Test
    fun twoFingersScrollInTheChosenDirection() {
        frame(0, 0f to 0f, 50f to 0f)
        frame(10, 0f to -48f, 50f to -48f)
        pad.naturalScroll = false
        frame(20, 0f to -96f, 50f to -96f)
        // A remaining finger must not move the cursor after a scroll.
        frame(30, 0f to -96f)
        frame(40, 0f to -50f)
        frame(50)
        assertEquals(listOf("scroll -2 0", "scroll 2 0"), events)
    }

    @Test
    fun mouseReportIsLittleEndianAndClamped() {
        assertArrayEquals(byteArrayOf(1, 0x2C, 1, -1, -1, 127, 0), HidReport.Mouse(1, 300, -1, 500).bytes)
    }

    @Test
    fun queueMergesMotionButKeepsButtonAndKeyOrder() {
        val queue = HidReportQueue()
        queue.add(HidReport.Mouse(0, 1, 1))
        queue.add(HidReport.Mouse(0, 2, 3))
        queue.add(HidReport.Mouse(1))
        queue.add(HidReport.Mouse(1, 5, 0))
        queue.add(HidReport.Keyboard.RELEASED)
        queue.add(HidReport.Mouse(1, 5, 0))
        val expected = listOf(
            HidReport.Mouse(0, 3, 4), HidReport.Mouse(1), HidReport.Mouse(1, 5, 0),
            HidReport.Keyboard.RELEASED, HidReport.Mouse(1, 5, 0)
        )
        assertEquals(expected, List(5) { queue.poll() })
        assertNull(queue.poll())
    }

    /** Walks the descriptor and checks that each report's declared size matches what is sent. */
    @Test
    fun descriptorSizesMatchReports() {
        val bits = mutableMapOf<Int, Int>()
        val d = HidDescriptor.BYTES.map { it.toInt() and 0xFF }
        var i = 0
        var id = 0
        var size = 0
        var count = 0
        var depth = 0
        while (i < d.size) {
            val length = (d[i] and 3).let { if (it == 3) 4 else it }
            val value = (0 until length).sumOf { d[i + 1 + it] shl (8 * it) }
            when (d[i] and 0xFC) {
                0x84 -> id = value
                0x74 -> size = value
                0x94 -> count = value
                0x80 -> bits[id] = (bits[id] ?: 0) + size * count
                0xA0 -> depth++
                0xC0 -> depth--
            }
            i += 1 + length
        }
        assertEquals(d.size, i)
        assertEquals(0, depth)
        for (reportId in 1..3) {
            assertEquals(HidDescriptor.releasedReport(reportId)!!.bytes.size * 8, bits[reportId])
        }
    }
}
