package com.reconvene.ui.pod

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class StudyTimerTest {

    @Test
    fun theClockShowsMinutesAndSecondsAndHoursFromAnHourUp() {
        assertEquals("25:00", clockText(Duration.ofMinutes(25)))
        assertEquals("00:09", clockText(Duration.ofSeconds(9)))
        assertEquals("59:59", clockText(Duration.ofSeconds(3599)))
        assertEquals("1:04:05", clockText(Duration.ofSeconds(3845)))
        assertEquals("2:00:00", clockText(Duration.ofMinutes(120)))
    }

    @Test
    fun partOfASecondLeftShowsAsZero() {
        assertEquals("00:00", clockText(Duration.ofMillis(400)))
    }
}
