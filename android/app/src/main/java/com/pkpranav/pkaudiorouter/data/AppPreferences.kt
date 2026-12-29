package com.pkpranav.pkaudiorouter.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pkpranav.pkaudiorouter.audio.AppMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "pk_audio_router_prefs")

class AppPreferences(private val context: Context) {
    val selectedMode: Flow<AppMode> = context.dataStore.data.map { prefs ->
        AppMode.fromKey(prefs[KEY_SELECTED_MODE])
    }

    val lastSelectedKeys: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[KEY_SELECTED_DEVICES] ?: emptySet()
    }

    val linkNoticeAcknowledged: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_LINK_NOTICE_ACK] ?: false
    }

    suspend fun saveMode(mode: AppMode) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SELECTED_MODE] = mode.key
        }
    }

    suspend fun saveSelectedKeys(keys: Set<String>) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SELECTED_DEVICES] = keys
        }
    }

    suspend fun acknowledgeLinkNotice() {
        context.dataStore.edit { prefs ->
            prefs[KEY_LINK_NOTICE_ACK] = true
        }
    }

    companion object {
        private val KEY_SELECTED_MODE = stringPreferencesKey("selected_mode")
        private val KEY_SELECTED_DEVICES = stringSetPreferencesKey("last_selected_devices")
        private val KEY_LINK_NOTICE_ACK = booleanPreferencesKey("link_notice_ack")
    }
}
