package com.reconvene.data.reminders

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Which reminders were shown. They can show before their time, so without this the next look at the
// pods would find them still ahead and show them again.
interface ReminderLog {
    val shown: Flow<Set<String>>

    // Replaces the log, so old entries don't pile up.
    suspend fun save(keys: Set<String>)
}

class DataStoreReminderLog(private val store: DataStore<Preferences>) : ReminderLog {

    override val shown: Flow<Set<String>> = store.data.map { preferences -> preferences[SHOWN].orEmpty() }

    override suspend fun save(keys: Set<String>) {
        store.edit { preferences -> preferences[SHOWN] = keys }
    }

    private companion object {
        val SHOWN = stringSetPreferencesKey("reminders_shown")
    }
}
