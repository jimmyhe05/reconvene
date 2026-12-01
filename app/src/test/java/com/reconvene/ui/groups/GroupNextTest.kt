package com.reconvene.ui.groups

import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodMode
import com.reconvene.data.remote.sampleGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class GroupNextTest {

    private val clock = Clock.fixed(Instant.parse("2026-11-17T15:00:00Z"), ZoneId.of("America/New_York"))
    private val now = clock.instant()
    private val groups = sampleGroups(clock)

    // Maya hosts g1 and proposed a time; LOCAL_USER hasn't answered. LOCAL_USER hosts g3, which has none.
    private val algorithms = groups.first { it.id == "g1" }
    private val deepWork = groups.first { it.id == "g3" }

    private fun session(id: String, groupId: String?, inHours: Long, canceled: Boolean = false) = Pod(
        id = id,
        title = "Session",
        course = null,
        building = "CDS",
        meetingPoint = "3rd floor commons",
        startsAt = now.plus(Duration.ofHours(inHours)),
        endsAt = now.plus(Duration.ofHours(inHours + 1)),
        capacity = 4,
        hostUid = "sample-maya",
        hostName = "Maya",
        members = listOf(PodMember("sample-maya", "Maya")),
        mode = PodMode.QUIET,
        canceled = canceled,
        groupId = groupId,
    )

    @Test
    fun theSoonestSessionThisGroupScheduledIsNext() {
        val sessions = listOf(
            session("later", "g3", inHours = 30),
            session("soon", "g3", inHours = 3),
            session("other group", "g1", inHours = 1),
            session("canceled", "g3", inHours = 2, canceled = true),
            session("over", "g3", inHours = -5),
        )

        assertEquals("soon", deepWork.next(sessions, LOCAL_USER.uid, now).scheduled?.id)
    }

    @Test
    fun anOpenProposalCountsWhoCanComeAndAsksYouIfYouHaventAnswered() {
        val next = algorithms.next(emptyList(), LOCAL_USER.uid, now)

        assertNull(next.scheduled)
        assertEquals(algorithms.proposal, next.proposal)
        assertEquals(algorithms.proposal!!.goingWith(algorithms.members.first()).size, next.canCome)
        assertTrue(next.needsYourAnswer)

        val answered = algorithms.withVote(algorithms.members.first { it.uid == LOCAL_USER.uid }, canCome = true)
        assertFalse(answered.next(emptyList(), LOCAL_USER.uid, now).needsYourAnswer)
    }

    @Test
    fun theHostIsNeverAskedAndAPastProposalIsntShown() {
        assertFalse(algorithms.next(emptyList(), algorithms.hostUid, now).needsYourAnswer)

        val past = algorithms.next(emptyList(), LOCAL_USER.uid, now.plus(Duration.ofDays(30)))
        assertNull(past.proposal)
        assertFalse(past.needsYourAnswer)
    }

    @Test
    fun aGroupWithNothingPlannedHasNoNext() {
        val next = deepWork.next(emptyList(), LOCAL_USER.uid, now)

        assertNull(next.scheduled)
        assertNull(next.proposal)
    }
}
