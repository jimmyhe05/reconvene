package com.reconvene.data.reminders

import com.reconvene.data.repository.PodRepository
import com.reconvene.data.settings.SettingsRepository
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

// Keeps one alarm set for the next reminder, and shows what's due when it goes off.
class ReminderCoordinator(
    private val uid: Flow<String?>,
    private val podRepository: PodRepository,
    private val settings: SettingsRepository,
    private val log: ReminderLog,
    private val alarm: ReminderAlarm,
    private val clock: Clock,
    private val show: (PodReminder) -> Unit,
) {
    // Two alarms close together take turns, so the second sees what the first already showed.
    private val showing = Mutex()

    private val nextTime: Flow<Instant?> =
        combine(uid, podRepository.observePods(), settings.reminderLead, log.shown) { uid, pods, lead, shown ->
            remindersFor(pods, uid, lead, clock.instant(), shown).firstOrNull()?.remindAt
        }

    // Runs as long as the app: joining, leaving, a cancellation, signing out or a new setting moves the alarm.
    suspend fun keepAlarmSet() = nextTime.distinctUntilChanged().collect { time -> alarm.set(time) }

    // Once, after a restart or an update, when Android may have dropped the alarm.
    suspend fun setAlarm() = alarm.set(nextTime.first())

    // lookUp asks the server first, since someone may have canceled the pod while the app was closed.
    // Without it, offline or slow, it goes by what's stored on the phone.
    suspend fun alarmWentOff(alarmTime: Instant, lookUp: Boolean = true) = showing.withLock {
        if (lookUp) withTimeoutOrNull(LOOK_UP_MILLIS) {
            try {
                podRepository.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offline.
            }
        }
        val now = clock.instant()
        val shown = log.shown.first()
        val due = dueReminders(podRepository.observePods().first(), uid.first(), settings.reminderLead.first(), alarmTime, now, shown)
        due.forEach(show)
        // Only what could still come up again is kept, with some room for an alarm already on its way.
        val upcoming = remindersFor(
            podRepository.observePods().first(), uid.first(), settings.reminderLead.first(), now.minus(EARLIEST_BEFORE),
        ).map { reminder -> reminder.key }
        log.save((shown + due.map { reminder -> reminder.key }).intersect(upcoming.toSet()))
        setAlarm()
    }

    private companion object {
        const val LOOK_UP_MILLIS = 8_000L
    }
}
