package com.reconvene.data.remote

import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodMode
import com.reconvene.data.model.PodReport
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.testing.testPod
import java.time.Instant
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class FirestorePodMappingTest {

    private val noon = Instant.parse("2026-11-10T17:00:00Z")

    @Test
    fun podSurvivesRoundTrip() {
        val pod = testPod(id = "a1", startsAt = noon, members = 2, canceled = true)

        assertEquals(pod, podFromFirestore("a1", pod.toFirestore()))
    }

    @Test
    fun documentStoresTimesAsDatesAndModeAsName() {
        val data = testPod(id = "a1", startsAt = noon).copy(course = null, mode = PodMode.TALK).toFirestore()

        assertEquals(Date.from(noon), data[PodFields.STARTS_AT])
        assertEquals("TALK", data[PodFields.MODE])
        assertEquals(4L, data[PodFields.CAPACITY])
        // course is written as null rather than left out, so the security rules can always read it
        assertNull(data[PodFields.COURSE])
        assertFalse("id" in data)
    }

    @Test
    fun missingOrMistypedFieldGivesNull() {
        val data = testPod(id = "a1", startsAt = noon).toFirestore()

        assertNull(podFromFirestore("a1", data - PodFields.TITLE))
        assertNull(podFromFirestore("a1", data + (PodFields.STARTS_AT to "tomorrow")))
        assertNull(podFromFirestore("a1", data + (PodFields.MODE to "LOUD")))
    }

    @Test
    fun anOlderOkayToCoordinatePodIsOpenToTalk() {
        val data = testPod(id = "a1", startsAt = noon).toFirestore() + (PodFields.MODE to "COORDINATE")

        assertEquals(PodMode.TALK, podFromFirestore("a1", data)!!.mode)
    }

    @Test
    fun missingCanceledMeansNotCanceled() {
        val data = testPod(id = "a1", startsAt = noon, canceled = true).toFirestore()

        assertFalse(podFromFirestore("a1", data - PodFields.CANCELED)!!.canceled)
    }

    @Test
    fun membersAreAMapFromUidToNameAndComeBackHostFirst() {
        val data = testPod(id = "a1", startsAt = noon).toFirestore() + (
            PodFields.MEMBERS to mapOf("zed" to "Alex", "host" to "Host", "abe" to "Zoe")
        )

        assertEquals(mapOf("host" to "Host"), testPod(id = "a1", startsAt = noon).toFirestore()[PodFields.MEMBERS])
        assertEquals(
            listOf(PodMember("host", "Host"), PodMember("zed", "Alex"), PodMember("abe", "Zoe")),
            podFromFirestore("a1", data)!!.members,
        )
    }

    @Test
    fun documentFromBeforeSignInIsSkipped() {
        val data = testPod(id = "a1", startsAt = noon).toFirestore()
        val legacy = data - PodFields.HOST_UID - PodFields.MEMBERS + ("memberNames" to listOf("You"))

        assertNull(podFromFirestore("a1", legacy))
    }

    @Test
    fun groupIdIsKeptAndMissingOnOlderPods() {
        val scheduled = testPod(id = "a1", startsAt = noon).copy(groupId = "g1")

        assertEquals(scheduled, podFromFirestore("a1", scheduled.toFirestore()))
        assertNull(testPod(id = "a1", startsAt = noon).toFirestore()[PodFields.GROUP_ID])
        assertNull(podFromFirestore("a1", scheduled.toFirestore() - PodFields.GROUP_ID)!!.groupId)
    }

    @Test
    fun statesAndTheNoteAreReadAndUnknownStatesAreSkipped() {
        val data = testPod(id = "a1", startsAt = noon).toFirestore() + mapOf(
            PodFields.STATES to mapOf("host" to "HERE", "zed" to "LATE", "abe" to "ASLEEP"),
            PodFields.HOST_NOTE to "Window table",
        )

        val pod = podFromFirestore("a1", data)!!

        assertEquals(mapOf("host" to QuickState.HERE, "zed" to QuickState.LATE), pod.states)
        assertEquals("Window table", pod.hostNote)
    }

    @Test
    fun aNewPodSendsNoStatesOrNote() {
        val data = testPod(id = "a1", startsAt = noon).withQuickState("host", QuickState.HERE).withHostNote("Hi").toFirestore()

        assertFalse(PodFields.STATES in data)
        assertFalse(PodFields.HOST_NOTE in data)
    }

    @Test
    fun aTimerIsReadAndABrokenOneIsSkipped() {
        val startedAt = noon.plusSeconds(600)
        val timer = mapOf(TimerFields.KIND to "FOCUS", TimerFields.MINUTES to 25L, TimerFields.STARTED_AT to Date.from(startedAt))
        val data = testPod(id = "a1", startsAt = noon).toFirestore()

        assertEquals(PodTimer(TimerKind.FOCUS, 25, startedAt), podFromFirestore("a1", data + (PodFields.TIMER to timer))!!.timer)
        assertNull(podFromFirestore("a1", data)!!.timer)
        assertNull(podFromFirestore("a1", data + (PodFields.TIMER to timer + (TimerFields.KIND to "NAP")))!!.timer)
        assertNull(podFromFirestore("a1", data + (PodFields.TIMER to timer + (TimerFields.MINUTES to 0L)))!!.timer)
        assertNull(podFromFirestore("a1", data + (PodFields.TIMER to timer - TimerFields.STARTED_AT))!!.timer)
    }

    @Test
    fun aNewPodSendsNoTimer() {
        val running = PodTimer(TimerKind.BREAK, 5, noon)

        assertFalse(PodFields.TIMER in testPod(id = "a1", startsAt = noon).withTimer(running).toFirestore())
    }

    @Test
    fun aReportCopiesWhatPeopleWroteOnThePod() {
        val pod = testPod(id = "a1", startsAt = noon).withHostNote("Cash only")
        val report = PodReport(pod, reporterUid = "ana", reason = ReportReason.SPAM)
        val data = report.toNewFirestoreReport()

        assertEquals("pod_a1_ana", report.documentId)
        assertEquals(pod.hostUid, data[ReportFields.TARGET_UID])
        assertEquals(pod.title, data[PodFields.TITLE])
        assertEquals("Cash only", data[PodFields.HOST_NOTE])
        assertEquals("SPAM", data[ReportFields.REASON])
        assertFalse(ReportFields.MESSAGE_ID in data)
    }
}
