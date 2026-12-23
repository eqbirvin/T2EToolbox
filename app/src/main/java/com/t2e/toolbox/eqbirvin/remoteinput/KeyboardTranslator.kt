package com.t2e.toolbox.eqbirvin.remoteinput

import android.view.KeyEvent

/** Off, applied to the next key only, or applied until turned off. */
enum class Latch { OFF, ONCE, LOCKED }

/**
 * Modifiers tracked by [KeyboardTranslator].
 * SHIFT, SYMBOL_ALT, SYM and FN pick which character a physical key types on this phone.
 * CTRL, ALT and META are sent to the host as real modifiers.
 */
enum class Modifier(val localMeta: Int = 0, val hostBit: Int = 0) {
    SHIFT(KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON),
    SYMBOL_ALT(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON),
    SYM(KeyEvent.META_SYM_ON),
    FN(KeyEvent.META_FUNCTION_ON),
    CTRL(hostBit = HidKeyMap.MOD_CTRL),
    ALT(hostBit = HidKeyMap.MOD_ALT),
    META(hostBit = HidKeyMap.MOD_META)
}

/**
 * Turns this phone's key events into HID keyboard reports.
 *
 * Characters are resolved with the phone's own key map and then re-expressed as US-layout strokes,
 * so symbols on the Alt layer arrive as printed. Input methods are bypassed on this path, so the
 * tap-once / tap-twice-to-lock behaviour of modifier keys is provided here.
 * Not thread-safe: call from one thread.
 */
class KeyboardTranslator(
    private val emit: (HidReport) -> Unit,
    private val onLatchesChanged: (Map<Modifier, Latch>) -> Unit = {},
    private val onUnsupported: (Char) -> Unit = {}
) {
    private val latches = mutableMapOf<Modifier, Latch>()

    /** Physically held modifiers, mapped to whether another key was used during the hold. */
    private val heldModifiers = mutableMapOf<Modifier, Boolean>()
    private val heldKeys = linkedMapOf<Int, Int>()

    /**
     * @param charFor resolves the character for a meta state (KeyEvent.getUnicodeChar)
     * @return true if the event was used and must not reach the UI
     */
    fun onKeyDown(keyCode: Int, eventMeta: Int, repeat: Boolean, charFor: (Int) -> Int): Boolean {
        val modifier = physicalModifier(keyCode)
        if (modifier != null) {
            if (!repeat) heldModifiers[modifier] = false
            return true
        }
        // The host generates its own key repeat while the usage stays pressed.
        if (repeat) return heldKeys.containsKey(keyCode)

        val shift = isActive(Modifier.SHIFT) || eventMeta and KeyEvent.META_SHIFT_ON != 0
        val special = HidKeyMap.specialUsage(keyCode)
        val stroke = if (special != null) {
            KeyStroke(special, shift)
        } else {
            val char = resolveChar(eventMeta, charFor) ?: return false
            HidKeyMap.strokeFor(char) ?: run {
                consumeModifiers()
                onUnsupported(char)
                return true
            }
        }
        heldKeys.remove(keyCode)
        heldKeys[keyCode] = stroke.usage
        emit(HidReport.Keyboard(modifierByte(stroke.shift), recentUsages()))
        consumeModifiers()
        return true
    }

    fun onKeyUp(keyCode: Int): Boolean {
        val modifier = physicalModifier(keyCode)
        if (modifier != null) {
            val usedInHold = heldModifiers.remove(modifier) ?: return true
            if (!usedInHold) cycle(modifier)
            return true
        }
        heldKeys.remove(keyCode) ?: return false
        emit(HidReport.Keyboard(0, recentUsages()))
        return true
    }

    /** Presses and releases an on-screen key. */
    fun tapUsage(usage: Int) = tap(KeyStroke(usage, isActive(Modifier.SHIFT)))

    /** Types a character from the on-screen symbol row. */
    fun tapChar(char: Char) {
        HidKeyMap.strokeFor(char)?.let(::tap)
    }

    /** Off -> next key only -> locked -> off. */
    fun cycle(modifier: Modifier) {
        val next = when (latches[modifier] ?: Latch.OFF) {
            Latch.OFF -> Latch.ONCE
            Latch.ONCE -> Latch.LOCKED
            Latch.LOCKED -> Latch.OFF
        }
        if (next == Latch.OFF) latches.remove(modifier) else latches[modifier] = next
        onLatchesChanged(latches.toMap())
    }

    fun reset() {
        heldKeys.clear()
        heldModifiers.clear()
        latches.clear()
        onLatchesChanged(emptyMap())
        emit(HidReport.Keyboard.RELEASED)
    }

    private fun tap(stroke: KeyStroke) {
        emit(HidReport.Keyboard(modifierByte(stroke.shift), recentUsages(extra = stroke.usage)))
        emit(HidReport.Keyboard(0, recentUsages()))
        consumeModifiers()
    }

    private fun resolveChar(eventMeta: Int, charFor: (Int) -> Int): Char? {
        var local = eventMeta and HOST_META_MASK.inv()
        for (modifier in Modifier.entries) if (isActive(modifier)) local = local or modifier.localMeta
        val shiftOnly = local and SHIFT_META_MASK
        val raw = charFor(local).takeIf { it != 0 } ?: charFor(shiftOnly).takeIf { it != 0 } ?: return null
        // Dead keys carry a flag in the top bit; the rest is the accent itself.
        val code = raw and COMBINING_ACCENT_MASK
        return if (code in 1..0xFFFF) code.toChar() else null
    }

    private fun modifierByte(shift: Boolean): Int {
        var bits = if (shift) HidKeyMap.MOD_SHIFT else 0
        for (modifier in Modifier.entries) if (isActive(modifier)) bits = bits or modifier.hostBit
        return bits
    }

    private fun isActive(modifier: Modifier): Boolean =
        heldModifiers.containsKey(modifier) || latches.containsKey(modifier)

    private fun recentUsages(extra: Int? = null): List<Int> =
        (heldKeys.values + listOfNotNull(extra)).distinct().takeLast(HidReport.Keyboard.MAX_KEYS)

    private fun consumeModifiers() {
        for (modifier in heldModifiers.keys.toList()) heldModifiers[modifier] = true
        if (latches.values.removeAll { it == Latch.ONCE }) onLatchesChanged(latches.toMap())
    }

    private fun physicalModifier(keyCode: Int): Modifier? = when (keyCode) {
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> Modifier.SHIFT
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> Modifier.SYMBOL_ALT
        KeyEvent.KEYCODE_SYM -> Modifier.SYM
        KeyEvent.KEYCODE_FUNCTION -> Modifier.FN
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> Modifier.CTRL
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> Modifier.META
        else -> null
    }

    private companion object {
        const val COMBINING_ACCENT_MASK = 0x7FFFFFFF
        const val HOST_META_MASK = KeyEvent.META_CTRL_MASK or KeyEvent.META_META_MASK
        const val SHIFT_META_MASK = KeyEvent.META_SHIFT_MASK or KeyEvent.META_CAPS_LOCK_ON
    }
}
