package com.reconvene.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Light or dark: follow the phone (and its dark-theme schedule), or always one of them.
enum class Appearance { SYSTEM, LIGHT, DARK }

// How many minutes before a pod starts to remind the user. 0 is off.
@JvmInline
value class ReminderLead(val minutes: Int) {
    companion object {
        val OFF = ReminderLead(0)

        // Offered first; Other takes any number of minutes in REMINDER_LEAD_MINUTES.
        val PRESETS = listOf(ReminderLead(10), ReminderLead(25), ReminderLead(40), ReminderLead(60))
    }
}

// Choices that belong to this phone, not the account, so they stay on the device.
interface SettingsRepository {
    val appearance: Flow<Appearance>

    suspend fun setAppearance(appearance: Appearance)

    // Off until the user turns it on, since it needs permission to notify.
    val reminderLead: Flow<ReminderLead>

    suspend fun setReminderLead(lead: ReminderLead)

    // Whether this account agreed to the current terms on this phone. Another account, or a new version
    // of the terms, asks again.
    fun hasAcceptedTerms(uid: String): Flow<Boolean>

    suspend fun acceptTerms(uid: String)
}

// Raise this when the terms (terms_* in strings.xml) change in a way people should agree to again.
const val TERMS_VERSION = 1

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DataStoreSettingsRepository(private val store: DataStore<Preferences>) : SettingsRepository {

    // An unknown value, say from a newer build, falls back to following the phone.
    override val appearance: Flow<Appearance> = store.data.map { preferences ->
        Appearance.entries.firstOrNull { option -> option.name == preferences[APPEARANCE] } ?: Appearance.SYSTEM
    }

    override suspend fun setAppearance(appearance: Appearance) {
        store.edit { settings -> settings[APPEARANCE] = appearance.name }
    }

    override val reminderLead: Flow<ReminderLead> = store.data.map { preferences -> reminderLeadIn(preferences) }

    // Saving minutes also drops the old named choice, so it can't come back.
    override suspend fun setReminderLead(lead: ReminderLead) {
        store.edit { settings ->
            settings[REMINDER_MINUTES] = lead.minutes
            settings.remove(OLD_REMINDER_LEAD)
        }
    }

    override fun hasAcceptedTerms(uid: String): Flow<Boolean> =
        store.data.map { preferences -> preferences[TERMS_ACCEPTED] == acceptance(uid) }

    override suspend fun acceptTerms(uid: String) {
        store.edit { settings -> settings[TERMS_ACCEPTED] = acceptance(uid) }
    }

    private fun acceptance(uid: String) = "$TERMS_VERSION:$uid"

    // A number out of range, say from a newer build, counts as off. Builds before typed times saved
    // one of three names instead, which still read as the time they meant.
    private fun reminderLeadIn(preferences: Preferences): ReminderLead {
        val minutes = preferences[REMINDER_MINUTES]
        if (minutes != null) {
            if (minutes in REMINDER_LEAD_MINUTES) return ReminderLead(minutes)
            return ReminderLead.OFF
        }
        return when (preferences[OLD_REMINDER_LEAD]) {
            "MINUTES_15" -> ReminderLead(15)
            "MINUTES_30" -> ReminderLead(30)
            "HOUR_1" -> ReminderLead(60)
            else -> ReminderLead.OFF
        }
    }

    private companion object {
        val APPEARANCE = stringPreferencesKey("appearance")
        val REMINDER_MINUTES = intPreferencesKey("reminder_lead_minutes")
        val TERMS_ACCEPTED = stringPreferencesKey("terms_accepted")
        val OLD_REMINDER_LEAD = stringPreferencesKey("reminder_lead")
    }
}
