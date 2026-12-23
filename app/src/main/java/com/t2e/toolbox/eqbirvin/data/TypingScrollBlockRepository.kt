package com.t2e.toolbox.eqbirvin.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TypingScrollBlockRepository(
    private val settingsRepository: SettingsRepository
) {
    private val _isServiceConnected = MutableStateFlow(false)
    val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

    private val _isTypingActive = MutableStateFlow(false)
    val isTypingActive: StateFlow<Boolean> = _isTypingActive.asStateFlow()

    private val _isTextFieldFocused = MutableStateFlow(false)
    val isTextFieldFocused: StateFlow<Boolean> = _isTextFieldFocused.asStateFlow()

    private val _isScrollSuppressed = MutableStateFlow(false)
    val isScrollSuppressed: StateFlow<Boolean> = _isScrollSuppressed.asStateFlow()

    private val _isSuspended = MutableStateFlow(false)

    /** True while another feature needs the keyboard surface, e.g. as a touchpad for a connected device. */
    val isSuspended: StateFlow<Boolean> = _isSuspended.asStateFlow()

    fun setSuspended(suspended: Boolean) {
        _isSuspended.value = suspended
    }

    fun setServiceConnected(connected: Boolean) {
        _isServiceConnected.value = connected
        if (!connected) {
            _isTypingActive.value = false
            _isTextFieldFocused.value = false
            _isScrollSuppressed.value = false
        }
    }

    fun setTypingActive(active: Boolean) {
        _isTypingActive.value = active
    }

    fun setTextFieldFocused(focused: Boolean) {
        _isTextFieldFocused.value = focused
    }

    fun setScrollSuppressed(suppressed: Boolean) {
        _isScrollSuppressed.value = suppressed
    }
}
