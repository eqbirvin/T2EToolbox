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

private const val TAG = "IgnoreCutoutSettings"
private const val KEY_GLOBAL_ENABLED = "ignore_cutout_global_enabled"
private const val KEY_RULES = "ignore_cutout_rules"
private const val KEY_PRIOR_SNAPSHOT = "ignore_cutout_prior_snapshot"

/**
 * Persisted settings for the Ignore Hole Punch feature. Kept out of [SettingsRepository] so that
 * file stays under the 500-line limit; shares the same `t2e_settings` preferences file.
 */
class IgnoreCutoutSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("t2e_settings", Context.MODE_PRIVATE)

    private val _isGlobalEnabled = MutableStateFlow(prefs.getBoolean(KEY_GLOBAL_ENABLED, false))
    val isGlobalEnabled: StateFlow<Boolean> = _isGlobalEnabled.asStateFlow()

    private val _rules = MutableStateFlow(decodeMap<CutoutRule>(KEY_RULES))
    val rules: StateFlow<Map<String, CutoutRule>> = _rules.asStateFlow()

    private val _priorSnapshot = MutableStateFlow(decodeMap<PriorOverrideState>(KEY_PRIOR_SNAPSHOT))
    val priorSnapshot: StateFlow<Map<String, PriorOverrideState>> = _priorSnapshot.asStateFlow()

    private inline fun <reified T> decodeMap(key: String): Map<String, T> =
        prefs.getString(key, null)?.let {
            try {
                Json.decodeFromString<Map<String, T>>(it)
            } catch (e: SerializationException) {
                Log.e(TAG, "Failed to decode $key JSON", e)
                emptyMap()
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Illegal argument while decoding $key JSON", e)
                emptyMap()
            }
        } ?: emptyMap()

    suspend fun setGlobalEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        prefs.edit().putBoolean(KEY_GLOBAL_ENABLED, enabled).apply()
        _isGlobalEnabled.value = enabled
    }

    suspend fun saveRules(rules: Map<String, CutoutRule>) = withContext(Dispatchers.IO) {
        prefs.edit().putString(KEY_RULES, Json.encodeToString(rules)).apply()
        _rules.value = rules
    }

    /**
     * Committed synchronously: the prior state must be on disk before the system change it
     * protects is made (rule B31).
     */
    suspend fun savePriorSnapshot(snapshot: Map<String, PriorOverrideState>): Boolean = withContext(Dispatchers.IO) {
        val saved = prefs.edit().putString(KEY_PRIOR_SNAPSHOT, Json.encodeToString(snapshot)).commit()
        if (saved) _priorSnapshot.value = snapshot
        saved
    }
}
