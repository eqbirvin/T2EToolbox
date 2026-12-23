package com.t2e.toolbox.eqbirvin.remoteinput

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardTranslatorTest {
    private val sent = mutableListOf<HidReport>()
    private val unsupported = mutableListOf<Char>()
    private var latches: Map<Modifier, Latch> = emptyMap()
    private val keyboard = KeyboardTranslator(sent::add, { latches = it }, { unsupported += it })

    /** Phone key map: Q types q / Q, and 1 on the Alt layer. */
    private val qKey: (Int) -> Int = { meta ->
        when {
            meta and KeyEvent.META_ALT_ON != 0 -> '1'.code
            meta and KeyEvent.META_SHIFT_ON != 0 -> 'Q'.code
            else -> 'q'.code
        }
    }

    private fun press(code: Int = KeyEvent.KEYCODE_Q, meta: Int = 0, chars: (Int) -> Int = qKey) =
        keyboard.onKeyDown(code, meta, false, chars).also { keyboard.onKeyUp(code) }

    private fun tapModifier(code: Int) {
        keyboard.onKeyDown(code, 0, false) { 0 }
        keyboard.onKeyUp(code)
    }

    private fun key(modifiers: Int, vararg usages: Int) = HidReport.Keyboard(modifiers, usages.toList())

    @Test
    fun plainKeyIsPressedAndReleased() {
        assertTrue(press())
        assertEquals(listOf<HidReport>(key(0, 0x14), key(0)), sent)
    }

    @Test
    fun heldAltTypesTheSymbolLayerWithoutSendingAlt() {
        keyboard.onKeyDown(KeyEvent.KEYCODE_ALT_LEFT, 0, false) { 0 }
        press(meta = KeyEvent.META_ALT_ON)
        keyboard.onKeyUp(KeyEvent.KEYCODE_ALT_LEFT)
        assertEquals(key(0, 0x1E), sent.first())
        assertTrue(latches.isEmpty())
    }

    @Test
    fun tappedShiftAppliesOnceAndDoubleTapLocks() {
        tapModifier(KeyEvent.KEYCODE_SHIFT_LEFT)
        press()
        press()
        assertEquals(key(HidKeyMap.MOD_SHIFT, 0x14), sent[0])
        assertEquals(key(0, 0x14), sent[2])

        sent.clear()
        repeat(2) { tapModifier(KeyEvent.KEYCODE_SHIFT_LEFT) }
        repeat(2) { press() }
        assertEquals(key(HidKeyMap.MOD_SHIFT, 0x14), sent[0])
        assertEquals(key(HidKeyMap.MOD_SHIFT, 0x14), sent[2])
        tapModifier(KeyEvent.KEYCODE_SHIFT_LEFT)
        assertTrue(latches.isEmpty())
    }

    @Test
    fun ctrlIsSentAsAHostModifier() {
        keyboard.cycle(Modifier.CTRL)
        press()
        assertEquals(key(HidKeyMap.MOD_CTRL, 0x14), sent[0])
        assertTrue(latches.isEmpty())
    }

    @Test
    fun overlappingKeysDoNotInheritShift() {
        keyboard.onKeyDown(KeyEvent.KEYCODE_1, 0, false) { '!'.code }
        keyboard.onKeyDown(KeyEvent.KEYCODE_Q, 0, false, qKey)
        assertEquals(key(HidKeyMap.MOD_SHIFT, 0x1E), sent[0])
        assertEquals(key(0, 0x1E, 0x14), sent[1])
        keyboard.onKeyUp(KeyEvent.KEYCODE_1)
        assertEquals(key(0, 0x14), sent[2])
    }

    @Test
    fun repeatsAreLeftToTheHost() {
        keyboard.onKeyDown(KeyEvent.KEYCODE_DEL, 0, false) { 0 }
        assertTrue(keyboard.onKeyDown(KeyEvent.KEYCODE_DEL, 0, true) { 0 })
        assertEquals(listOf<HidReport>(key(0, HidKeyMap.BACKSPACE)), sent)
    }

    @Test
    fun unknownKeysAreLeftToTheSystemAndNonAsciiIsReported() {
        assertFalse(press(KeyEvent.KEYCODE_VOLUME_UP) { 0 })
        assertTrue(press { 'é'.code })
        assertEquals(listOf('é'), unsupported)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun everyPrintableAsciiCharacterHasAStroke() {
        for (code in 0x20..0x7E) assertTrue("missing ${code.toChar()}", HidKeyMap.strokeFor(code.toChar()) != null)
    }
}
