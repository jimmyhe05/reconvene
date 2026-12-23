package com.reconvene.ui.profile

import androidx.credentials.exceptions.GetCredentialCancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleIdTokenTest {

    @Test
    fun `a sign-in Google refused is not the user closing the picker`() {
        assertTrue(isRefusal(GetCredentialCancellationException("[16] Account reauth failed.")))
    }

    @Test
    fun `closing the picker is not a refusal`() {
        assertFalse(isRefusal(GetCredentialCancellationException("[16] Cancelled by user.")))
        assertFalse(isRefusal(GetCredentialCancellationException("activity is cancelled by the user.")))
        assertFalse(isRefusal(GetCredentialCancellationException()))
    }
}
