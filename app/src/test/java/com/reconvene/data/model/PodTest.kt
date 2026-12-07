package com.reconvene.data.model

import com.reconvene.testing.testPod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class PodTest {

    private val start = Instant.parse("2026-10-23T18:00:00Z")
    private val pod = testPod(startsAt = start, durationMinutes = 60)

    @Test
    fun timingFollowsStartAndEnd() {
        assertEquals(PodTiming.UPCOMING, pod.timing(start.minusSeconds(1)))
        assertEquals(PodTiming.ONGOING, pod.timing(start))
        assertEquals(PodTiming.ENDED, pod.timing(start.plus(Duration.ofMinutes(60))))
    }

    @Test
    fun canceledOverridesTiming() {
        assertEquals(PodTiming.CANCELED, pod.copy(canceled = true).timing(start))
    }

    @Test
    fun spotsLeftNeverGoesNegative() {
        assertEquals(3, testPod(startsAt = start, capacity = 4, members = 1).spotsLeft)

        val overbooked = testPod(startsAt = start, capacity = 2, members = 3)
        assertEquals(0, overbooked.spotsLeft)
        assertTrue(overbooked.isFull)
    }

    @Test
    fun joiningClosesWhenFullCanceledOrTenMinutesBeforeTheEnd() {
        assertNull(pod.joinProblem(start.minusSeconds(60)))
        assertNull(pod.joinProblem(start.plus(Duration.ofMinutes(49))))
        assertEquals(PodActionProblem.CLOSED, pod.joinProblem(start.plus(Duration.ofMinutes(50))))
        assertEquals(PodActionProblem.CLOSED, pod.copy(canceled = true).joinProblem(start))
        assertEquals(PodActionProblem.FULL, testPod(startsAt = start, capacity = 2, members = 2).joinProblem(start))
    }

    @Test
    fun aPodShorterThanTheCutoffCanBeJoinedUntilItStarts() {
        val short = testPod(startsAt = start, durationMinutes = 5)

        assertEquals(start, short.joinClosesAt)
        assertNull(short.joinProblem(start.minusSeconds(1)))
        assertEquals(PodActionProblem.CLOSED, short.joinProblem(start))
    }

    @Test
    fun onlyTheHostCanCancelAndOnlyBeforeTheEnd() {
        assertNull(pod.cancelProblem("host", start.plus(Duration.ofMinutes(59))))
        assertEquals(PodActionProblem.CLOSED, pod.cancelProblem("host", start.plus(Duration.ofMinutes(60))))
        assertEquals(PodActionProblem.NOT_HOST, pod.cancelProblem("member-1", start))
        assertNull(pod.copy(canceled = true).cancelProblem("host", start))
    }

    @Test
    fun addingAMemberTwiceKeepsOneCopy() {
        val alex = PodMember(uid = "alex", name = "Alex")
        val joined = pod.withMember(alex)

        assertEquals(listOf("Host", "Alex"), joined.memberNames)
        assertSame(joined, joined.withMember(alex))
        assertEquals(pod, joined.withoutMember("alex"))
    }

    @Test
    fun quickStatesOpenAnHourBeforeTheStartAndCloseAtTheEnd() {
        assertFalse(pod.quickStatesOpen(start.minus(Duration.ofMinutes(61))))
        assertTrue(pod.quickStatesOpen(start.minus(Duration.ofMinutes(60))))
        assertTrue(pod.quickStatesOpen(start.plus(Duration.ofMinutes(59))))
        assertFalse(pod.quickStatesOpen(start.plus(Duration.ofMinutes(60))))
        assertFalse(pod.copy(canceled = true).quickStatesOpen(start))
    }

    @Test
    fun onlySomeoneGoingHasAStateAndLeavingDropsIt() {
        val twoGoing = testPod(startsAt = start, members = 2).withQuickState("member-1", QuickState.HERE)

        assertEquals(QuickState.HERE, twoGoing.stateOf("member-1"))
        assertNull(twoGoing.withQuickState("member-1", null).stateOf("member-1"))
        assertNull(twoGoing.withoutMember("member-1").states["member-1"])
        assertNull(pod.copy(states = mapOf("stranger" to QuickState.LATE)).stateOf("stranger"))
    }

    @Test
    fun aStateNeedsAMemberAndAPodThatIsStillOn() {
        assertEquals(PodActionProblem.NOT_MEMBER, pod.quickStateProblem("stranger", start))
        assertEquals(PodActionProblem.CLOSED, pod.quickStateProblem("host", start.plus(Duration.ofMinutes(60))))
        assertNull(pod.quickStateProblem("host", start.minus(Duration.ofDays(1))))
    }

    @Test
    fun theNoteIsTheHostsTrimmedAndCappedAndBlankClearsIt() {
        assertEquals(PodActionProblem.NOT_HOST, pod.hostNoteProblem("member-1", start))
        assertEquals(PodActionProblem.CLOSED, pod.copy(canceled = true).hostNoteProblem("host", start))
        assertEquals("Back room", pod.withHostNote("  Back room ").hostNote)
        assertEquals(HOST_NOTE_MAX, pod.withHostNote("x".repeat(200)).hostNote!!.length)
        assertNull(pod.withHostNote("Back room").withHostNote("   ").hostNote)
    }

    @Test
    fun onlyTheHostRunsTheTimerAndOnlyWhileThePodIsOn() {
        assertEquals(PodActionProblem.NOT_HOST, pod.timerProblem("member-1", start))
        assertEquals(PodActionProblem.CLOSED, pod.timerProblem("host", start.minusSeconds(1)))
        assertEquals(PodActionProblem.CLOSED, pod.timerProblem("host", start.plus(Duration.ofMinutes(60))))
        assertEquals(PodActionProblem.CLOSED, pod.copy(canceled = true).timerProblem("host", start))
        assertNull(pod.timerProblem("host", start))
    }

    @Test
    fun aTimerCountsDownFromItsStartAndStopsAtZero() {
        val timer = PodTimer(TimerKind.FOCUS, minutes = 25, startedAt = start)

        assertEquals(start.plus(Duration.ofMinutes(25)), timer.endsAt)
        assertEquals(Duration.ofMinutes(15), timer.remaining(start.plus(Duration.ofMinutes(10))))
        assertFalse(timer.isDone(start.plus(Duration.ofMinutes(10))))
        assertEquals(Duration.ZERO, timer.remaining(start.plus(Duration.ofMinutes(30))))
        assertTrue(timer.isDone(start.plus(Duration.ofMinutes(25))))
    }

    @Test
    fun aNewTimerReplacesTheOldAndNullStopsIt() {
        val focus = PodTimer(TimerKind.FOCUS, minutes = 25, startedAt = start)
        val rest = PodTimer(TimerKind.BREAK, minutes = 5, startedAt = start.plus(Duration.ofMinutes(25)))

        assertEquals(rest, pod.withTimer(focus).withTimer(rest).timer)
        assertNull(pod.withTimer(focus).withTimer(null).timer)
        assertEquals(TimerKind.BREAK, TimerKind.fromStored("BREAK"))
        assertNull(TimerKind.fromStored("NAP"))
    }
}
