package com.reconvene.ui.pod

import androidx.compose.material3.SnackbarDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class PodMessageTest {

    @Test
    fun problemsStayLongerThanConfirmationsAndButtonsStayUntilUsed() {
        assertEquals(SnackbarDuration.Short, PodMessage.CREATED.duration)
        assertEquals(SnackbarDuration.Long, PodMessage.FAILED.duration)
        assertEquals(SnackbarDuration.Long, PodMessage.FULL.duration)
        assertEquals(SnackbarDuration.Indefinite, PodMessage.LOCATION_DENIED.duration)
    }
}
