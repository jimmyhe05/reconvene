package com.reconvene.data.reminders

import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.settings.ReminderLead
import com.reconvene.testing.InMemorySettings
import com.reconvene.testing.TestPodRepository
import com.reconvene.testing.testPod
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReminderCoordinatorTest {

    private val me = PodMember("me", "Me")
    private val start = Instant.parse("2026-11-24T20:00:00Z")
    private var now = start
    private val clock = object : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
    }
    private val uid = MutableStateFlow<String?>(me.uid)
    private val pods = TestPodRepository()
    private val settings = InMemorySettings()
    private val log = object : ReminderLog {
        override val shown = MutableStateFlow(emptySet<String>())
        override suspend fun save(keys: Set<String>) { shown.value = keys }
    }
    private val alarm = object : ReminderAlarm {
        var time: Instant? = null
        override fun set(remindAt: Instant?) { time = remindAt }
    }
    private val shown = mutableListOf<String>()
    private val reminders = ReminderCoordinator(uid, pods, settings, log, alarm, clock) { shown += it.podId }

    private fun minutes(count: Long) = start.plus(Duration.ofMinutes(count))

    private fun pod(id: String, startsIn: Long): Pod = testPod(id = id, startsAt = minutes(startsIn)).withMember(me)

    @Test
    fun theAlarmFollowsTheNextReminder() = runTest {
        settings.setReminderLead(ReminderLead(10))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { reminders.keepAlarmSet() }
        assertNull(alarm.time)

        pods.cache(listOf(pod("later", 120), pod("soon", 60)))
        assertEquals(minutes(50), alarm.time)

        pods.cache(listOf(pod("later", 120), pod("soon", 60).copy(canceled = true)))
        assertEquals(minutes(110), alarm.time)

        uid.value = null
        assertNull(alarm.time)
    }

    @Test
    fun anEarlyAlarmShowsItsReminderOnceThenWaitsForTheNext() = runTest {
        settings.setReminderLead(ReminderLead(10))
        pods.cache(listOf(pod("soon", 60), pod("later", 120)))
        now = minutes(43)

        reminders.alarmWentOff(minutes(50))
        reminders.alarmWentOff(minutes(50))

        assertEquals(listOf("soon"), shown)
        assertEquals(minutes(110), alarm.time)
    }

    @Test
    fun aLateAlarmStillShowsUnlessThePodIsOver() = runTest {
        settings.setReminderLead(ReminderLead(10))
        val soon = pod("soon", 60)
        pods.cache(listOf(soon))

        now = soon.endsAt
        reminders.alarmWentOff(minutes(50))
        assertEquals(emptyList<String>(), shown)

        now = minutes(58)
        reminders.alarmWentOff(minutes(50))
        assertEquals(listOf("soon"), shown)
    }

    // The job and the receiver both run after an alarm, so the second has to know what the first showed.
    @Test
    fun aVeryLateAlarmStillShowsOnlyOnce() = runTest {
        settings.setReminderLead(ReminderLead(10))
        pods.cache(listOf(pod("soon", 60)))
        now = minutes(65)

        reminders.alarmWentOff(minutes(50))
        reminders.alarmWentOff(minutes(50), lookUp = false)

        assertEquals(listOf("soon"), shown)
    }

    @Test
    fun aPodCanceledWhileTheAppWasClosedIsNotShown() = runTest {
        settings.setReminderLead(ReminderLead(10))
        pods.cache(listOf(pod("soon", 60)))
        pods.finishRefresh(listOf(pod("soon", 60).copy(canceled = true)))
        now = minutes(50)

        reminders.alarmWentOff(minutes(50))

        assertEquals(emptyList<String>(), shown)
        assertNull(alarm.time)
    }

    // The job already looked, or couldn't start because the phone is offline.
    @Test
    fun withoutLookingUpItGoesByWhatsStoredAndDoesntRepeat() = runTest {
        settings.setReminderLead(ReminderLead(10))
        pods.cache(listOf(pod("soon", 60)))
        pods.finishRefresh(listOf(pod("soon", 60).copy(canceled = true)))
        now = minutes(50)

        reminders.alarmWentOff(minutes(50), lookUp = false)
        reminders.alarmWentOff(minutes(50), lookUp = false)

        assertEquals(listOf("soon"), shown)
    }

    // Joined, or reminders turned on, after its reminder time: another pod's alarm doesn't bring it up.
    @Test
    fun aReminderWhoseTimeHadPassedStaysQuiet() = runTest {
        settings.setReminderLead(ReminderLead(30))
        pods.cache(listOf(pod("joinedLate", 20), pod("next", 60)))
        now = minutes(25)

        reminders.alarmWentOff(minutes(30))

        assertEquals(listOf("next"), shown)
    }
}
