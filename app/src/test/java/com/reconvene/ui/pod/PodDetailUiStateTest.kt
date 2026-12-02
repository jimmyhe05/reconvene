package com.reconvene.ui.pod

import com.reconvene.data.model.Pod
import com.reconvene.testing.testPod
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class PodDetailUiStateTest {

    private val now = Instant.parse("2026-12-01T19:00:00Z")
    private val upcoming = testPod(startsAt = now.plus(Duration.ofHours(1)), members = 2)

    private fun content(pod: Pod = upcoming, viewerUid: String? = "member-1") =
        PodDetailUiState.Content(pod, now, viewerUid)

    @Test
    fun someoneGoingCanAddAnUpcomingOrRunningPodToTheirCalendar() {
        assertTrue(content().canAddToCalendar)
        assertTrue(content(viewerUid = "host").canAddToCalendar)
        assertTrue(content(testPod(startsAt = now.minus(Duration.ofMinutes(10)), members = 2)).canAddToCalendar)
    }

    @Test
    fun nobodyElseCanAndNotOnceThePodIsOver() {
        assertFalse(content(viewerUid = "someone-else").canAddToCalendar)
        assertFalse(content(viewerUid = null).canAddToCalendar)
        assertFalse(content(testPod(startsAt = now.minus(Duration.ofHours(2)), members = 2)).canAddToCalendar)
        assertFalse(content(testPod(startsAt = now.plus(Duration.ofHours(1)), members = 2, canceled = true)).canAddToCalendar)
    }
}
