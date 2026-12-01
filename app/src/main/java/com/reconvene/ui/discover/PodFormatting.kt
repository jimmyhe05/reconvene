package com.reconvene.ui.discover

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.reconvene.R
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMode
import com.reconvene.data.model.PodTiming
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val shortTime: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val shortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")

@Composable
fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> stringResource(R.string.day_today)
    today.plusDays(1) -> stringResource(R.string.day_tomorrow)
    else -> shortDay.format(date)
}

// withEnd adds the end time to "Starts in". A card leaves it out, since its time column shows it.
@Composable
fun podTimeText(pod: Pod, now: Instant, zone: ZoneId = ZoneId.systemDefault(), withEnd: Boolean = false): String {
    val untilStart = Duration.between(now, pod.startsAt)
    return when {
        pod.timing(now) == PodTiming.ONGOING ->
            stringResource(R.string.pod_time_ongoing, shortTime.format(pod.endsAt.atZone(zone)))
        // The countdown says how soon, the clock time is what people plan around.
        untilStart < soonWindow -> {
            val minutes = untilStart.toMinutes().coerceAtLeast(1).toInt()
            val start = shortTime.format(pod.startsAt.atZone(zone))
            if (withEnd) {
                val end = shortTime.format(pod.endsAt.atZone(zone))
                pluralStringResource(R.plurals.pod_time_starts_in_until, minutes, minutes, start, end)
            } else {
                pluralStringResource(R.plurals.pod_time_starts_in, minutes, minutes, start)
            }
        }
        else -> stringResource(
            R.string.pod_time_range,
            dayLabel(pod.startsAt.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate()),
            shortTime.format(pod.startsAt.atZone(zone)),
            shortTime.format(pod.endsAt.atZone(zone)),
        )
    }
}

@get:StringRes
val PodMode.labelRes: Int
    get() = when (this) {
        PodMode.QUIET -> R.string.mode_quiet
        PodMode.TALK -> R.string.mode_talk
    }

@get:StringRes
val PodMode.hintRes: Int
    get() = when (this) {
        PodMode.QUIET -> R.string.mode_quiet_hint
        PodMode.TALK -> R.string.mode_talk_hint
    }
