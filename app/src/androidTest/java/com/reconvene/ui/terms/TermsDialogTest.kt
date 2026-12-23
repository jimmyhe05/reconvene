package com.reconvene.ui.terms

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import com.reconvene.R
import com.reconvene.ui.theme.ReconveneTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TermsDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun string(id: Int) = ApplicationProvider.getApplicationContext<Context>().getString(id)

    @Test
    fun onlyTheButtonsCloseIt() {
        val taps = mutableListOf<String>()
        composeRule.setContent {
            // Large text, so the rules can't all fit at once on any phone.
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                ReconveneTheme { TermsDialog(onAccept = { taps += "agree" }, onDecline = { taps += "sign out" }) }
            }
        }

        // There's no agreeing before the last rule has been on screen.
        composeRule.onNodeWithText(string(R.string.terms_agree)).assertDoesNotExist()
        composeRule.waitUntil(5_000) {
            val more = composeRule.onAllNodesWithText(string(R.string.terms_more))
            if (more.fetchSemanticsNodes().isNotEmpty()) more[0].performClick()
            composeRule.onAllNodesWithText(string(R.string.terms_agree)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(string(R.string.terms_as_is)).assertIsDisplayed()
        Espresso.pressBack()
        assertEquals(emptyList<String>(), taps)

        composeRule.onNodeWithText(string(R.string.terms_agree)).performClick()
        composeRule.onNodeWithText(string(R.string.profile_sign_out)).performClick()
        assertEquals(listOf("agree", "sign out"), taps)
    }
}
