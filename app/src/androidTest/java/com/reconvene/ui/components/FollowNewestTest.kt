package com.reconvene.ui.components

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FollowNewestTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val listState = LazyListState()

    // Oldest first, and far more than fit.
    private var messages by mutableStateOf((1..30).map { "Message $it" })
    private var newestIsMine by mutableStateOf(false)

    private fun showChat() = composeRule.setContent {
        FollowNewest(listState, newestId = messages.last(), isMine = newestIsMine)
        LazyColumn(state = listState, reverseLayout = true, modifier = Modifier.height(200.dp)) {
            items(messages.asReversed(), key = { it }) { Text(it, Modifier.height(40.dp)) }
        }
    }

    private fun arrive(vararg texts: String, mine: Boolean) = composeRule.runOnIdle {
        newestIsMine = mine
        messages = messages + texts
    }

    @Test
    fun severalNewMessagesAtOnceShowWhenAtTheNewest() {
        showChat()
        arrive("Hi", "Anyone here?", "Hello?", mine = false)
        composeRule.onNodeWithText("Hello?").assertIsDisplayed()
    }

    @Test
    fun someoneReadingOlderMessagesIsNotMoved() {
        showChat()
        composeRule.onNode(hasScrollAction()).performScrollToIndex(15)
        arrive("Hi", mine = false)
        composeRule.runOnIdle { assertTrue(listState.firstVisibleItemIndex > 10) }
    }

    @Test
    fun yourOwnMessageShowsEvenWhileReadingOlderOnes() {
        showChat()
        composeRule.onNode(hasScrollAction()).performScrollToIndex(15)
        arrive("On my way", mine = true)
        composeRule.onNodeWithText("On my way").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(0, listState.firstVisibleItemIndex) }
    }
}
