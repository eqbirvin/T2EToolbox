package com.t2e.toolbox.eqbirvin.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val TAG = "AppManagerSettings"
private const val KEY_ORIGINAL_STATES = "original_states"

/**
 * Persists the original state of every package App Manager has changed (rule 31).
 * Bounded by the number of packages on the device; an entry is removed as soon as the
 * package is back in its original state, so this never grows without limit.
 */
class AppManagerSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("t2e_app_manager", Context.MODE_PRIVATE)

    private val _originalStates = MutableStateFlow(decode())
    val originalStates: StateFlow<Map<String, AppStateRecord>> = _originalStates.asStateFlow()

    private fun decode(): Map<String, AppStateRecord> {
        val raw = prefs.getString(KEY_ORIGINAL_STATES, null) ?: return emptyMap()
        return try {
            Json.decodeFromString<Map<String, AppStateRecord>>(raw)
        } catch (e: SerializationException) {
            Log.e(TAG, "Failed to decode original states JSON", e)
            emptyMap()
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Illegal argument while decoding original states JSON", e)
            emptyMap()
        }
    }

    /**
     * Written with commit() so the snapshot is on disk before any package changes.
     * Returns false if the write failed, in which case the caller must not change packages.
     */
    suspend fun saveOriginalStates(states: Map<String, AppStateRecord>): Boolean = withContext(Dispatchers.IO) {
        val editor = prefs.edit()
        if (states.isEmpty()) editor.remove(KEY_ORIGINAL_STATES) else editor.putString(KEY_ORIGINAL_STATES, Json.encodeToString(states))
        val committed = editor.commit()
        if (committed) _originalStates.value = states
        committed
    }
}
