package com.reconvene.data.local

import com.reconvene.data.model.PodMode
import com.reconvene.data.model.QuickState
import org.junit.Assert.assertEquals
import org.junit.Test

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
}
