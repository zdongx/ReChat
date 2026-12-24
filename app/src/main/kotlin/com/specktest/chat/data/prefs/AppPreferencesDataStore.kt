package com.specktest.chat.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "app_preferences")

interface AppPreferences {
    val lastActiveConversationId: Flow<Long?>
    val webSearchEnabled: Flow<Boolean> get() = flowOf(false)
    suspend fun setLastActiveConversationId(conversationId: Long)
    suspend fun setWebSearchEnabled(enabled: Boolean) = Unit
}

class AppPreferencesDataStore(private val context: Context) : AppPreferences {
    private val lastActiveKey = longPreferencesKey("last_active_conversation_id")
    private val webSearchEnabledKey = booleanPreferencesKey("web_search_enabled")

    override val lastActiveConversationId: Flow<Long?> =
        context.dataStore.data.map { preferences -> preferences[lastActiveKey] }

    override val webSearchEnabled: Flow<Boolean> =
        context.dataStore.data.map { preferences -> preferences[webSearchEnabledKey] ?: false }

    override suspend fun setLastActiveConversationId(conversationId: Long) {
        context.dataStore.edit { preferences ->
            preferences[lastActiveKey] = conversationId
        }
    }

    override suspend fun setWebSearchEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[webSearchEnabledKey] = enabled
        }
    }
}
