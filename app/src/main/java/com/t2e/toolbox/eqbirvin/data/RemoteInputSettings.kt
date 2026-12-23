package com.t2e.toolbox.eqbirvin.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class RemoteInputPrefs(
    val pointerSpeed: Float = 1f,
    val naturalScroll: Boolean = true,
    val tapToClick: Boolean = true,
    val keyboardSurfaceCursor: Boolean = true
)

/** Bluetooth keyboard and mouse preferences. */
class RemoteInputSettings(context: Context) {
    private val store: SharedPreferences = context.getSharedPreferences("t2e_remote_input", Context.MODE_PRIVATE)

    private val _prefs = MutableStateFlow(
        RemoteInputPrefs(
            pointerSpeed = store.getFloat("pointer_speed", 1f),
            naturalScroll = store.getBoolean("natural_scroll", true),
            tapToClick = store.getBoolean("tap_to_click", true),
            keyboardSurfaceCursor = store.getBoolean("keyboard_surface_cursor", true)
        )
    )
    val prefs: StateFlow<RemoteInputPrefs> = _prefs.asStateFlow()

    @Volatile
    var lastHostAddress: String? = store.getString("last_host", null)
        private set

    suspend fun save(prefs: RemoteInputPrefs) {
        _prefs.value = prefs
        withContext(Dispatchers.IO) {
            store.edit()
                .putFloat("pointer_speed", prefs.pointerSpeed)
                .putBoolean("natural_scroll", prefs.naturalScroll)
                .putBoolean("tap_to_click", prefs.tapToClick)
                .putBoolean("keyboard_surface_cursor", prefs.keyboardSurfaceCursor)
                .apply()
        }
    }

    /** Called from the Bluetooth worker thread. */
    fun rememberHost(address: String) {
        lastHostAddress = address
        store.edit().putString("last_host", address).apply()
    }
}
