package com.reconvene.data.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

class SemesterTest {

    // A time on the clock in Boston.
    private fun boston(text: String): Instant = LocalDateTime.parse(text).atZone(CAMPUS_ZONE).toInstant()

    private val fall2026 = Semester(boston("2026-09-01T00:00"), boston("2026-12-20T00:00"))
    private val spring2027 = Semester(boston("2026-12-20T00:00"), boston("2027-05-16T00:00"))
    private val summer2027 = Semester(boston("2027-05-16T00:00"), boston("2027-09-01T00:00"))

    @Test
    fun fallRunsFromSeptemberFirstThroughDecemberNineteenth() {
        assertEquals(fall2026, semesterAt(boston("2026-09-01T00:00")))
        assertEquals(fall2026, semesterAt(boston("2026-12-04T12:00")))
        assertEquals(fall2026, semesterAt(boston("2026-12-19T23:59:59")))
    }

    @Test
    fun winterBreakCountsTowardSpring() {
        assertEquals(spring2027, semesterAt(boston("2026-12-20T00:00")))
        assertEquals(spring2027, semesterAt(boston("2026-12-31T23:59")))
        assertEquals(spring2027, semesterAt(boston("2027-01-01T00:00")))
        assertEquals(spring2027, semesterAt(boston("2027-05-15T23:59:59")))
    }

    @Test
    fun summerRunsFromMaySixteenthThroughAugust() {
        assertEquals(summer2027, semesterAt(boston("2027-05-16T00:00")))
        assertEquals(summer2027, semesterAt(boston("2027-08-31T23:59:59")))
        assertEquals(Semester(boston("2027-09-01T00:00"), boston("2027-12-20T00:00")), semesterAt(boston("2027-09-01T00:00")))
    }

    @Test
    fun theDayIsBostonsNotTheMoments() {
        // 9 pm on Dec 19 in Boston is already Dec 20 in UTC, and still fall.
        assertEquals(fall2026, semesterAt(Instant.parse("2026-12-20T02:00:00Z")))
        // New Year's Eve in Boston is already next year in UTC, and still the same spring.
        assertEquals(spring2027, semesterAt(Instant.parse("2027-01-01T03:00:00Z")))
    }

    @Test
    fun theEndsMatchTheRules() {
        // firebase/firestore.rules adds 5 hours to Dec 20 and 4 hours to May 16 and Sep 1 in UTC.
        assertEquals(Instant.parse("2026-12-20T05:00:00Z"), fall2026.end)
        assertEquals(Instant.parse("2027-05-16T04:00:00Z"), spring2027.end)
        assertEquals(Instant.parse("2027-09-01T04:00:00Z"), summer2027.end)
    }
}
