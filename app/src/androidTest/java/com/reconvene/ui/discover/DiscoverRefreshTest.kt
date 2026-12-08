package com.reconvene.ui.discover

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reconvene.R
import com.reconvene.ui.theme.ReconveneTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class DiscoverRefreshTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val content = DiscoverUiState.Content(sections = emptyList(), now = Instant.parse("2026-12-08T23:00:00Z"))
    private var refreshes = 0

    private fun show(uiState: DiscoverUiState) {
        composeRule.setContent {
            ReconveneTheme {
                DiscoverContent(uiState = uiState, actions = PodListActions(onRefresh = { refreshes++ }))
            }
        }
    }

    @Test
    fun pullingDownTheListRefreshesIt() {
        show(content)

        composeRule.onNode(hasScrollToIndexAction()).performTouchInput { swipeDown() }

        composeRule.waitForIdle()
        assertEquals(1, refreshes)
    }

    // Pull to refresh is a gesture, so TalkBack and Switch Access get the same thing as an action on the title.
    @Test
    fun theTitleOffersRefreshAsAnAccessibilityAction() {
        show(content)

        val title = composeRule.onNodeWithText(context.getString(R.string.discover_title)).fetchSemanticsNode()
        val refresh = title.config[SemanticsActions.CustomActions].single {
            it.label == context.getString(R.string.discover_refresh)
        }
        composeRule.runOnIdle { refresh.action() }

        assertEquals(1, refreshes)
    }

    @Test
    fun anEmptyListCanBeRefreshedToo() {
        show(DiscoverUiState.Empty)

        composeRule.onNode(hasScrollToIndexAction()).performTouchInput { swipeDown() }

        composeRule.waitForIdle()
        assertEquals(1, refreshes)
    }

    // Pods are only readable once signed in, so there is nothing to refresh.
    @Test
    fun signedOutCantRefresh() {
        show(DiscoverUiState.SignedOut)

        composeRule.onNode(hasScrollToIndexAction()).performTouchInput { swipeDown() }
        val title = composeRule.onNodeWithText(context.getString(R.string.discover_title))

        composeRule.waitForIdle()
        assertEquals(0, refreshes)
        title.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
    }
}
