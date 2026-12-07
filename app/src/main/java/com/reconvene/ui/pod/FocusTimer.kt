package com.reconvene.ui.pod

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.reconvene.R
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.TimerKind
import com.reconvene.ui.theme.ReconveneTheme
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

// The shared study timer on a pod. Everyone going sees the same countdown, since it counts from the
// time the server stamped; the host also gets buttons to start one or stop it. currentTime is read
// every second while a timer runs, so only this section redraws, not the whole screen.
@Composable
internal fun FocusTimerSection(
    timer: PodTimer?,
    canRun: Boolean,
    isBusy: Boolean,
    currentTime: () -> Instant,
    onStart: (TimerKind, Int) -> Unit,
    onStop: () -> Unit,
) {
    var now by remember { mutableStateOf(currentTime()) }
    LaunchedEffect(timer) {
        now = currentTime()
        if (timer != null) {
            while (!timer.isDone(now)) {
                // Wake on the next whole second, so the digits change together on every phone.
                delay(1000 - now.toEpochMilli() % 1000)
                now = currentTime()
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.pod_timer_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        if (timer == null) {
            Text(stringResource(R.string.pod_timer_none), style = MaterialTheme.typography.bodyLarge)
        } else {
            TimerReading(timer, now)
        }
        Text(
            text = stringResource(if (canRun) R.string.pod_timer_host_hint else R.string.pod_timer_guest_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = ReconveneTheme.colors.inkMuted,
        )
        if (canRun) {
            TimerButtons(timer, enabled = !isBusy, onStart = onStart, onStop = onStop)
        }
    }
}

@Composable
private fun TimerReading(timer: PodTimer, now: Instant) {
    val kind = stringResource(timer.kind.labelRes)
    val label = stringResource(R.string.pod_timer_running, kind, timer.minutes)
    if (timer.isDone(now)) {
        val done = if (timer.kind == TimerKind.FOCUS) R.string.pod_timer_focus_done else R.string.pod_timer_break_done
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = ReconveneTheme.colors.inkMuted)
            Text(
                text = stringResource(done),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        return
    }
    val left = timer.remaining(now)
    // A screen reader hears whole minutes, rounded up, instead of every second.
    val minutesLeft = ((left.seconds + 59) / 60).toInt()
    val spoken = label + ", " + pluralStringResource(R.plurals.pod_timer_left, minutesLeft, minutesLeft)
    Column(
        modifier = Modifier.clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = ReconveneTheme.colors.inkMuted)
        Text(
            text = clockText(left),
            style = MaterialTheme.typography.displaySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

// Focus and break lengths, then Stop while a timer is set. Starting one replaces the last.
@Composable
private fun TimerButtons(timer: PodTimer?, enabled: Boolean, onStart: (TimerKind, Int) -> Unit, onStop: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (minutes in PodTimer.FOCUS_CHOICES) {
            OutlinedButton(
                shape = MaterialTheme.shapes.small,
                onClick = { onStart(TimerKind.FOCUS, minutes) },
                enabled = enabled,
            ) {
                Text(stringResource(R.string.pod_timer_start_focus, minutes))
            }
        }
        for (minutes in PodTimer.BREAK_CHOICES) {
            OutlinedButton(
                shape = MaterialTheme.shapes.small,
                onClick = { onStart(TimerKind.BREAK, minutes) },
                enabled = enabled,
            ) {
                Text(stringResource(R.string.pod_timer_start_break, minutes))
            }
        }
        if (timer != null) {
            TextButton(onClick = onStop, enabled = enabled) {
                Text(stringResource(R.string.pod_timer_stop))
            }
        }
    }
}

private val TimerKind.labelRes: Int
    get() = when (this) {
        TimerKind.FOCUS -> R.string.pod_timer_focus
        TimerKind.BREAK -> R.string.pod_timer_break
    }

// 24:05, or 1:04:05 from an hour up.
internal fun clockText(left: Duration): String {
    val totalSeconds = left.seconds
    val hours = totalSeconds / 3600
    val minutes = totalSeconds % 3600 / 60
    val seconds = totalSeconds % 60
    val minutesAndSeconds = twoDigits(minutes) + ":" + twoDigits(seconds)
    if (hours > 0) return hours.toString() + ":" + minutesAndSeconds
    return minutesAndSeconds
}

private fun twoDigits(value: Long): String = value.toString().padStart(2, '0')
