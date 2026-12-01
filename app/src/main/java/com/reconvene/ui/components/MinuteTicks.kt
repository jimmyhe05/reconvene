package com.reconvene.ui.components

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Clock

private const val MINUTE_MILLIS = 60_000L

// Once now, then at the start of every minute, so a screen that's left open keeps "Starts in 5 min"
// and "Ongoing" current. Screens only collect it while they're showing.
fun minuteTicks(clock: Clock): Flow<Unit> = flow {
    while (true) {
        emit(Unit)
        delay(MINUTE_MILLIS - clock.millis() % MINUTE_MILLIS)
    }
}
