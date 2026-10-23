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

private const val TAG = "MiniModeSettings"

/** Mini Mode preferences, kept apart from SettingsRepository (which is near the 500-line limit). */
class MiniModeSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("t2e_mini_mode", Context.MODE_PRIVATE)

    private val _isManualOn = MutableStateFlow(prefs.getBoolean("manual_on", false))
    val isManualOn: StateFlow<Boolean> = _isManualOn.asStateFlow()

    private val _isAutoEnabled = MutableStateFlow(prefs.getBoolean("auto_enabled", false))
    val isAutoEnabled: StateFlow<Boolean> = _isAutoEnabled.asStateFlow()

    private val _ratio = MutableStateFlow(
        prefs.getString("ratio", null)?.let {
            try {
                MiniModeRatio.valueOf(it)
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Illegal argument while decoding ratio", e)
                MiniModeRatio.R9_16
            }
        } ?: MiniModeRatio.R9_16
    )
    val ratio: StateFlow<MiniModeRatio> = _ratio.asStateFlow()

    private val _apps = MutableStateFlow(decode<Map<String, MiniModeApp>>("apps") ?: emptyMap())
    val apps: StateFlow<Map<String, MiniModeApp>> = _apps.asStateFlow()

    private val _snapshot = MutableStateFlow(decode<MiniModeSnapshot>("snapshot"))
    val snapshot: StateFlow<MiniModeSnapshot?> = _snapshot.asStateFlow()

    private val _lastResult = MutableStateFlow(decode<MiniModeResult>("last_result"))
    val lastResult: StateFlow<MiniModeResult?> = _lastResult.asStateFlow()

    private inline fun <reified T> decode(key: String): T? {
        val raw = prefs.getString(key, null) ?: return null
        return try {
            Json.decodeFromString<T>(raw)
        } catch (e: SerializationException) {
            Log.e(TAG, "Failed to decode $key JSON", e)
            null
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Illegal argument while decoding $key JSON", e)
            null
        }
    }

    suspend fun setManualOn(on: Boolean) = withContext(Dispatchers.IO) {
        prefs.edit().putBoolean("manual_on", on).apply()
        _isManualOn.value = on
    }

    suspend fun setAutoEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        prefs.edit().putBoolean("auto_enabled", enabled).apply()
        _isAutoEnabled.value = enabled
    }

    suspend fun setRatio(ratio: MiniModeRatio) = withContext(Dispatchers.IO) {
        prefs.edit().putString("ratio", ratio.name).apply()
        _ratio.value = ratio
    }

    suspend fun saveApps(apps: Map<String, MiniModeApp>) = withContext(Dispatchers.IO) {
        prefs.edit().putString("apps", Json.encodeToString(apps)).apply()
        _apps.value = apps
    }

    /**
     * Written with commit() so the prior display state is on disk before `wm size` changes it (rule 31).
     * Returns false if the write failed, in which case the caller must not change the display.
     */
    suspend fun saveSnapshot(snapshot: MiniModeSnapshot?): Boolean = withContext(Dispatchers.IO) {
        val editor = prefs.edit()
        if (snapshot == null) editor.remove("snapshot") else editor.putString("snapshot", Json.encodeToString(snapshot))
        val committed = editor.commit()
        if (committed) _snapshot.value = snapshot
        committed
    }

    suspend fun saveLastResult(result: MiniModeResult) = withContext(Dispatchers.IO) {
        prefs.edit().putString("last_result", Json.encodeToString(result)).apply()
        _lastResult.value = result
    }
}
