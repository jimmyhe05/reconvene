package com.reconvene.data.local

import com.reconvene.data.model.PodMode
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.TimerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class ConvertersTest {

    private val converters = Converters()

    @Test
    fun vibesAreStoredByName() {
        PodMode.entries.forEach { mode ->
            assertEquals(mode, converters.nameToMode(converters.modeToName(mode)))
        }
    }

    @Test
    fun anOlderCoordinateRowIsOpenToTalkAndAnUnknownOneIsQuiet() {
        assertEquals(PodMode.TALK, converters.nameToMode("COORDINATE"))
        assertEquals(PodMode.QUIET, converters.nameToMode("LOUD"))
    }

    @Test
    fun quickStatesSurviveTheRoundTripAndAnUnknownOneIsDropped() {
        val states = mapOf("maya" to QuickState.HERE, "noah" to QuickState.LATE)

        assertEquals(states, converters.jsonToStates(converters.statesToJson(states)))
        assertEquals(mapOf("maya" to QuickState.HERE), converters.jsonToStates("""{"maya":"HERE","noah":"ASLEEP"}"""))
    }

    @Test
    fun aTimerSurvivesTheRoundTripAndAnUnknownKindIsDropped() {
        val timer = PodTimer(TimerKind.FOCUS, 50, Instant.parse("2026-12-04T18:00:00Z"))

        assertEquals(timer, converters.jsonToTimer(converters.timerToJson(timer)))
        assertNull(converters.timerToJson(null))
        assertNull(converters.jsonToTimer(null))
        assertNull(converters.jsonToTimer("""{"kind":"NAP","minutes":5,"startedAt":0}"""))
    }
}
