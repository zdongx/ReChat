package com.specktest.chat.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "app_preferences")

interface AppPreferences {
    val lastActiveConversationId: Flow<Long?>
    suspend fun setLastActiveConversationId(conversationId: Long)
}

class AppPreferencesDataStore(private val context: Context) : AppPreferences {
    private val lastActiveKey = longPreferencesKey("last_active_conversation_id")

    override val lastActiveConversationId: Flow<Long?> =
        context.dataStore.data.map { preferences -> preferences[lastActiveKey] }

    override suspend fun setLastActiveConversationId(conversationId: Long) {
        context.dataStore.edit { preferences ->
            preferences[lastActiveKey] = conversationId
        }
    }
}
