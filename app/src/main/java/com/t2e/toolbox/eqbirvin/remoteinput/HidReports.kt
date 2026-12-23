package com.t2e.toolbox.eqbirvin.remoteinput

/** One input report for the host. [bytes] excludes the report ID, as BluetoothHidDevice.sendReport expects. */
sealed interface HidReport {
    val id: Int
    val bytes: ByteArray

    data class Keyboard(val modifiers: Int, val usages: List<Int>) : HidReport {
        override val id: Int get() = HidDescriptor.ID_KEYBOARD
        override val bytes: ByteArray
            get() = ByteArray(8).also { out ->
                out[0] = modifiers.toByte()
                usages.take(MAX_KEYS).forEachIndexed { i, usage -> out[i + 2] = usage.toByte() }
            }

        companion object {
            const val MAX_KEYS = 6
            val RELEASED = Keyboard(0, emptyList())
        }
    }

    data class Mouse(
        val buttons: Int,
        val dx: Int = 0,
        val dy: Int = 0,
        val wheel: Int = 0,
        val pan: Int = 0
    ) : HidReport {
        val hasMotion: Boolean get() = dx != 0 || dy != 0 || wheel != 0 || pan != 0

        override val id: Int get() = HidDescriptor.ID_MOUSE
        override val bytes: ByteArray
            get() {
                val x = dx.coerceIn(-32767, 32767)
                val y = dy.coerceIn(-32767, 32767)
                return byteArrayOf(
                    buttons.toByte(),
                    x.toByte(), (x shr 8).toByte(),
                    y.toByte(), (y shr 8).toByte(),
                    wheel.coerceIn(-127, 127).toByte(),
                    pan.coerceIn(-127, 127).toByte()
                )
            }

        companion object {
            val RELEASED = Mouse(0)
        }
    }

    data class Consumer(val usage: Int) : HidReport {
        override val id: Int get() = HidDescriptor.ID_CONSUMER
        override val bytes: ByteArray get() = byteArrayOf(usage.toByte(), (usage shr 8).toByte())

        companion object {
            val RELEASED = Consumer(0)
        }
    }
}

object HidDescriptor {
    const val ID_KEYBOARD = 1
    const val ID_MOUSE = 2
    const val ID_CONSUMER = 3

    /** Report descriptor for a combined keyboard, relative mouse and consumer-control device. */
    val BYTES: ByteArray = intArrayOf(
        // Keyboard
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, // Generic Desktop, Keyboard, Collection(Application)
        0x85, ID_KEYBOARD,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, // Keyboard page, modifiers E0..E7
        0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02, // 8 x 1 bit
        0x75, 0x08, 0x95, 0x01, 0x81, 0x01, // reserved byte
        0x05, 0x08, 0x19, 0x01, 0x29, 0x05, // LEDs 1..5
        0x75, 0x01, 0x95, 0x05, 0x91, 0x02, // 5 x 1 bit output
        0x75, 0x03, 0x95, 0x01, 0x91, 0x01, // output padding
        0x05, 0x07, 0x19, 0x00, 0x29, 0x73, // keys 00..73
        0x15, 0x00, 0x25, 0x73, 0x75, 0x08, 0x95, 0x06, 0x81, 0x00, // 6 key slots
        0xC0,
        // Mouse
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, // Generic Desktop, Mouse, Collection(Application)
        0x85, ID_MOUSE,
        0x09, 0x01, 0xA1, 0x00, // Pointer, Collection(Physical)
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, // buttons 1..3
        0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x03, 0x81, 0x02,
        0x75, 0x05, 0x95, 0x01, 0x81, 0x01, // padding
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, // X, Y
        0x16, 0x01, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x06, // 2 x int16 relative
        0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06, // wheel
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x95, 0x01, 0x81, 0x06, // AC Pan
        0xC0, 0xC0,
        // Consumer control
        0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01,
        0x85, ID_CONSUMER,
        0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03,
        0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
        0xC0
    ).map { it.toByte() }.toByteArray()

    fun releasedReport(id: Int): HidReport? = when (id) {
        ID_KEYBOARD -> HidReport.Keyboard.RELEASED
        ID_MOUSE -> HidReport.Mouse.RELEASED
        ID_CONSUMER -> HidReport.Consumer.RELEASED
        else -> null
    }
}

/**
 * Ordered report queue. Consecutive pure-motion reports are merged so that a slow link drops
 * latency instead of building a backlog; key and button changes are never merged or reordered.
 */
class HidReportQueue {
    private val items = ArrayDeque<HidReport>()

    @Synchronized
    fun add(report: HidReport) {
        val last = items.lastOrNull()
        if (report is HidReport.Mouse && last is HidReport.Mouse &&
            report.hasMotion && last.hasMotion && report.buttons == last.buttons
        ) {
            items[items.lastIndex] = HidReport.Mouse(
                buttons = report.buttons,
                dx = last.dx + report.dx,
                dy = last.dy + report.dy,
                wheel = last.wheel + report.wheel,
                pan = last.pan + report.pan
            )
        } else {
            items.addLast(report)
        }
    }

    @Synchronized
    fun poll(): HidReport? = items.removeFirstOrNull()

    @Synchronized
    fun clear() = items.clear()
}
