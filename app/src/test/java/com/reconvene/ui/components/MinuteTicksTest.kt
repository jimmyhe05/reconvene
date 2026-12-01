package com.reconvene.ui.components

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class MinuteTicksTest {

    // A clock that moves with the test's virtual time.
    private fun TestScope.clockFrom(start: Instant) = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = this

        override fun instant(): Instant = start.plusMillis(testScheduler.currentTime)
    }

    @Test
    fun ticksAtOnceThenAtTheStartOfEachMinute() = runTest {
        val clock = clockFrom(Instant.parse("2026-12-01T15:00:30Z"))
        val ticks = mutableListOf<Instant>()
        backgroundScope.launch { minuteTicks(clock).collect { ticks += clock.instant() } }

        runCurrent()
        advanceTimeBy(30_000)
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals(
            listOf("15:00:30", "15:01:00", "15:02:00").map { Instant.parse("2026-12-01T${it}Z") },
            ticks,
        )
    }
}
