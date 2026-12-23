package com.reconvene.testing

import com.reconvene.data.settings.Appearance
import com.reconvene.data.settings.ReminderLead
import com.reconvene.data.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class InMemorySettings : SettingsRepository {
    override val appearance = MutableStateFlow(Appearance.SYSTEM)
    override val reminderLead = MutableStateFlow(ReminderLead.OFF)
    private val acceptedBy = MutableStateFlow<String?>(null)

    override suspend fun setAppearance(appearance: Appearance) {
        this.appearance.value = appearance
    }

    override suspend fun setReminderLead(lead: ReminderLead) {
        reminderLead.value = lead
    }

    override fun hasAcceptedTerms(uid: String): Flow<Boolean> = acceptedBy.map { accepted -> accepted == uid }

    override suspend fun acceptTerms(uid: String) {
        acceptedBy.value = uid
    }
}
