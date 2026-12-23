package com.reconvene.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataStoreSettingsRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.store() = PreferenceDataStoreFactory.create(scope = backgroundScope) {
        File(folder.root, "settings.preferences_pb")
    }

    @Test
    fun appearanceFollowsThePhoneUntilChosen() = runTest(UnconfinedTestDispatcher()) {
        val settings = DataStoreSettingsRepository(store())
        assertEquals(Appearance.SYSTEM, settings.appearance.first())

        settings.setAppearance(Appearance.DARK)
        assertEquals(Appearance.DARK, settings.appearance.first())
    }

    @Test
    fun anUnknownAppearanceFollowsThePhone() = runTest(UnconfinedTestDispatcher()) {
        val store = store()
        store.edit { it[stringPreferencesKey("appearance")] = "SEPIA" }

        assertEquals(Appearance.SYSTEM, DataStoreSettingsRepository(store).appearance.first())
    }

    @Test
    fun remindersAreOffUntilChosen() = runTest(UnconfinedTestDispatcher()) {
        val settings = DataStoreSettingsRepository(store())
        assertEquals(ReminderLead.OFF, settings.reminderLead.first())

        settings.setReminderLead(ReminderLead(25))
        assertEquals(ReminderLead(25), settings.reminderLead.first())
        assertEquals(Appearance.SYSTEM, settings.appearance.first())
    }

    @Test
    fun keepsATypedInLeadTime() = runTest(UnconfinedTestDispatcher()) {
        val settings = DataStoreSettingsRepository(store())

        settings.setReminderLead(ReminderLead(95))

        assertEquals(ReminderLead(95), settings.reminderLead.first())
    }

    @Test
    fun aChoiceSavedByOlderBuildsStillReads() = runTest(UnconfinedTestDispatcher()) {
        val store = store()
        val settings = DataStoreSettingsRepository(store)
        val old = stringPreferencesKey("reminder_lead")

        store.edit { it[old] = "MINUTES_30" }
        assertEquals(ReminderLead(30), settings.reminderLead.first())
        store.edit { it[old] = "HOUR_1" }
        assertEquals(ReminderLead(60), settings.reminderLead.first())
        store.edit { it[old] = "OFF" }
        assertEquals(ReminderLead.OFF, settings.reminderLead.first())

        // A new choice replaces the old one for good.
        store.edit { it[old] = "MINUTES_15" }
        settings.setReminderLead(ReminderLead.OFF)
        assertEquals(ReminderLead.OFF, settings.reminderLead.first())
        assertEquals(null, store.data.first()[old])
    }

    @Test
    fun anOutOfRangeLeadIsOff() = runTest(UnconfinedTestDispatcher()) {
        val store = store()
        store.edit { it[intPreferencesKey("reminder_lead_minutes")] = 5000 }

        assertEquals(ReminderLead.OFF, DataStoreSettingsRepository(store).reminderLead.first())
    }

    @Test
    fun termsAreAcceptedPerAccountAndVersion() = runTest(UnconfinedTestDispatcher()) {
        val store = store()
        val settings = DataStoreSettingsRepository(store)
        assertEquals(false, settings.hasAcceptedTerms("maya").first())

        settings.acceptTerms("maya")
        assertEquals(true, settings.hasAcceptedTerms("maya").first())
        assertEquals(false, settings.hasAcceptedTerms("ana").first())

        store.edit { it[stringPreferencesKey("terms_accepted")] = "0:maya" }
        assertEquals(false, settings.hasAcceptedTerms("maya").first())
    }
}
