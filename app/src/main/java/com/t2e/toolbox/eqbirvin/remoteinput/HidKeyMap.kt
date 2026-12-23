package com.t2e.toolbox.eqbirvin.remoteinput

import android.view.KeyEvent

/** A key on a US-layout keyboard: HID usage plus whether Shift is needed. */
data class KeyStroke(val usage: Int, val shift: Boolean = false)

object HidKeyMap {
    const val MOD_CTRL = 0x01
    const val MOD_SHIFT = 0x02
    const val MOD_ALT = 0x04
    const val MOD_META = 0x08

    const val ENTER = 0x28
    const val ESCAPE = 0x29
    const val BACKSPACE = 0x2A
    const val TAB = 0x2B
    const val DELETE = 0x4C
    const val RIGHT = 0x4F
    const val LEFT = 0x50
    const val DOWN = 0x51
    const val UP = 0x52

    const val CONSUMER_HOME = 0x223
    const val CONSUMER_BACK = 0x224
    const val CONSUMER_RECENTS = 0x1A2

    private val characters: Map<Char, KeyStroke> = buildMap {
        for (c in 'a'..'z') {
            put(c, KeyStroke(0x04 + (c - 'a')))
            put(c.uppercaseChar(), KeyStroke(0x04 + (c - 'a'), shift = true))
        }
        "1234567890".forEachIndexed { i, c -> put(c, KeyStroke(0x1E + i)) }
        "!@#$%^&*()".forEachIndexed { i, c -> put(c, KeyStroke(0x1E + i, shift = true)) }
        put('\n', KeyStroke(ENTER))
        put('\t', KeyStroke(TAB))
        put(' ', KeyStroke(0x2C))
        val punctuation = listOf(
            0x2D to "-_", 0x2E to "=+", 0x2F to "[{", 0x30 to "]}", 0x31 to "\\|",
            0x33 to ";:", 0x34 to "'\"", 0x35 to "`~", 0x36 to ",<", 0x37 to ".>", 0x38 to "/?"
        )
        for ((usage, pair) in punctuation) {
            put(pair[0], KeyStroke(usage))
            put(pair[1], KeyStroke(usage, shift = true))
        }
    }

    private val specialKeys: Map<Int, Int> = mapOf(
        KeyEvent.KEYCODE_ENTER to ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER to ENTER,
        KeyEvent.KEYCODE_DPAD_CENTER to ENTER,
        KeyEvent.KEYCODE_ESCAPE to ESCAPE,
        KeyEvent.KEYCODE_DEL to BACKSPACE,
        KeyEvent.KEYCODE_TAB to TAB,
        KeyEvent.KEYCODE_FORWARD_DEL to DELETE,
        KeyEvent.KEYCODE_MOVE_HOME to 0x4A,
        KeyEvent.KEYCODE_PAGE_UP to 0x4B,
        KeyEvent.KEYCODE_MOVE_END to 0x4D,
        KeyEvent.KEYCODE_PAGE_DOWN to 0x4E,
        KeyEvent.KEYCODE_DPAD_RIGHT to RIGHT,
        KeyEvent.KEYCODE_DPAD_LEFT to LEFT,
        KeyEvent.KEYCODE_DPAD_DOWN to DOWN,
        KeyEvent.KEYCODE_DPAD_UP to UP
    )

    fun strokeFor(char: Char): KeyStroke? = characters[char]

    fun specialUsage(keyCode: Int): Int? = specialKeys[keyCode]
}
