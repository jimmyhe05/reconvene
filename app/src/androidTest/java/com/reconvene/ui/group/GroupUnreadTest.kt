package com.reconvene.ui.group

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reconvene.R
import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.remote.sampleGroups
import com.reconvene.ui.groups.GroupsContent
import com.reconvene.ui.groups.GroupsUiState
import com.reconvene.ui.theme.ReconveneTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class GroupUnreadTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = Clock.fixed(Instant.parse("2026-11-17T15:00:00Z"), ZoneId.of("America/New_York"))
    private val groups = sampleGroups(clock)

    @Test
    fun aGroupsCardSaysItsChatHasNewMessages() {
        composeRule.setContent {
            ReconveneTheme {
                GroupsContent(
                    uiState = GroupsUiState.Content(
                        invites = emptyList(),
                        groups = groups.filter { group -> group.isMember(LOCAL_USER.uid) },
                        viewerUid = LOCAL_USER.uid,
                        now = clock.instant(),
                        unreadMessageGroupIds = setOf("g1"),
                    ),
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.groups_new_messages)).assertIsDisplayed()
    }

    // It opens on the chat, which counts as seeing it. Coming back to Chat from Plan counts again.
    @Test
    fun theChatTabShowsTheDotAndReportsWhenItsSeen() {
        var shown = 0
        composeRule.setContent {
            ReconveneTheme {
                GroupContent(
                    uiState = GroupUiState.Content(
                        group = groups.first { group -> group.id == "g1" },
                        messages = emptyList(),
                        viewerUid = LOCAL_USER.uid,
                        now = clock.instant(),
                        unreadMessages = true,
                    ),
                    onBack = {},
                    onChatShown = { shown++ },
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(1, shown)

        composeRule.onNodeWithText(context.getString(R.string.group_tab_plan)).performClick()
        composeRule.onNodeWithContentDescription(context.getString(R.string.group_tab_chat_new_messages)).performClick()
        composeRule.waitForIdle()

        assertEquals(2, shown)
    }
}
