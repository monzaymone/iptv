package com.streambox.tv.data.repo

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class StreamFormat(val ext: String, val label: String) {
    TS("ts", "MPEG-TS (.ts)"),
    HLS("m3u8", "HLS (.m3u8)"),
}

class SettingsStore(private val context: Context) {
    private val lastProfileKey = stringPreferencesKey("last_profile")
    private val formatKey = stringPreferencesKey("xtream_format")

    val lastProfileId: Flow<String?> = context.dataStore.data.map { it[lastProfileKey] }

    val streamFormat: Flow<StreamFormat> = context.dataStore.data.map { prefs ->
        prefs[formatKey]?.let { runCatching { StreamFormat.valueOf(it) }.getOrNull() } ?: StreamFormat.TS
    }

    suspend fun lastProfileIdNow(): String? = lastProfileId.first()
    suspend fun streamFormatNow(): StreamFormat = streamFormat.first()

    suspend fun setLastProfile(id: String?) {
        context.dataStore.edit { if (id == null) it.remove(lastProfileKey) else it[lastProfileKey] = id }
    }

    suspend fun setStreamFormat(format: StreamFormat) {
        context.dataStore.edit { it[formatKey] = format.name }
    }
}
