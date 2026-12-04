package com.reconvene.data.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// BU is in Boston, so a semester starts and ends at midnight there wherever the phone is.
val CAMPUS_ZONE: ZoneId = ZoneId.of("America/New_York")

// A semester runs from start until just before end. Each one starts when the last one ends, so every
// moment is in exactly one:
//   spring: Dec 20 to May 15 (winter break counts toward spring)
//   summer: May 16 to Aug 31
//   fall:   Sep 1 to Dec 19
// firebase/firestore.rules works out the same end in semesterEnd().
data class Semester(val start: Instant, val end: Instant)

fun semesterAt(now: Instant): Semester {
    val today = now.atZone(CAMPUS_ZONE).toLocalDate()
    val year = today.year
    val summerStart = LocalDate.of(year, 5, 16)
    val fallStart = LocalDate.of(year, 9, 1)
    val springStart = LocalDate.of(year, 12, 20)
    if (today < summerStart) return semester(LocalDate.of(year - 1, 12, 20), summerStart)
    if (today < fallStart) return semester(summerStart, fallStart)
    if (today < springStart) return semester(fallStart, springStart)
    return semester(springStart, LocalDate.of(year + 1, 5, 16))
}

private fun semester(firstDay: LocalDate, dayAfterLast: LocalDate): Semester =
    Semester(start = midnightOn(firstDay), end = midnightOn(dayAfterLast))

private fun midnightOn(day: LocalDate): Instant = day.atStartOfDay(CAMPUS_ZONE).toInstant()
