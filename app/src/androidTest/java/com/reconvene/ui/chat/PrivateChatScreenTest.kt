package com.reconvene.ui.chat

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reconvene.R
import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PrivateChat
import com.reconvene.data.remote.sampleGroups
import com.reconvene.data.repository.ListedChat
import com.reconvene.ui.group.GroupContent
import com.reconvene.ui.group.GroupUiState
import com.reconvene.ui.group.MemberActions
import com.reconvene.ui.theme.ReconveneTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class PrivateChatScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = Clock.fixed(Instant.parse("2026-11-17T15:00:00Z"), ZoneId.of("America/New_York"))
    private val now = clock.instant()
    private val maya = PodMember("sample-maya", "Maya")

    private fun string(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun chat(messages: List<GroupMessage>, waiting: Boolean) =
        PrivateChatUiState.Content("Algorithms study group", maya, LOCAL_USER.uid, messages, now, messages.isNotEmpty(), waiting)

    private val first = GroupMessage("m1", "chat", LOCAL_USER.uid, "You", "Want to go over problem 3?", now.minusSeconds(600))

    @Test
    fun aNewChatSaysItIsntKeptAndSendsTheFirstMessage() {
        val sent = mutableListOf<String>()
        composeRule.setContent {
            ReconveneTheme { PrivateChatContent(uiState = chat(emptyList(), waiting = false), onBack = {}, onSend = { text -> sent += text }) }
        }

        composeRule.onNodeWithText("Maya").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.chat_in_group, "Algorithms study group")).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.chat_notice, "Maya")).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.chat_empty, "Maya")).assertIsDisplayed()

        composeRule.onNode(hasSetTextAction()).performTextInput("Want to go over problem 3?")
        composeRule.onNodeWithContentDescription(string(R.string.group_send)).performClick()

        assertEquals(listOf("Want to go over problem 3?"), sent)
    }

    @Test
    fun whileWaitingForAReplyThereIsNoComposer() {
        composeRule.setContent {
            ReconveneTheme { PrivateChatContent(uiState = chat(listOf(first), waiting = true), onBack = {}) }
        }

        composeRule.onNodeWithText(string(R.string.chat_waiting, "Maya")).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithContentDescription(string(R.string.group_send)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun endingAsksFirst() {
        var ended = false
        composeRule.setContent {
            ReconveneTheme { PrivateChatContent(uiState = chat(listOf(first), waiting = true), onBack = {}, onEnd = { ended = true }) }
        }

        composeRule.onNodeWithContentDescription(string(R.string.chat_options)).performClick()
        composeRule.onNodeWithText(string(R.string.chat_end)).performClick()
        composeRule.onNodeWithText(string(R.string.chat_end_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()
        assertEquals(false, ended)

        composeRule.onNodeWithContentDescription(string(R.string.chat_options)).performClick()
        composeRule.onNodeWithText(string(R.string.chat_end)).performClick()
        // The dialog's button, not the menu item, which is closed now.
        composeRule.onNodeWithText(string(R.string.chat_end)).performClick()
        assertTrue(ended)
    }

    @Test
    fun aGoneChatOffersTheWayBack() {
        var wentBack = false
        composeRule.setContent {
            ReconveneTheme { PrivateChatContent(uiState = PrivateChatUiState.Gone, onBack = { wentBack = true }) }
        }

        composeRule.onNodeWithText(string(R.string.chat_gone_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.chat_back)).performClick()
        assertTrue(wentBack)
    }

    // As when the phone rotates: the half-written message and the open dialog come back.
    @Test
    fun aDraftAndTheEndDialogSurviveRotation() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { ReconveneTheme { PrivateChatContent(uiState = chat(emptyList(), waiting = false), onBack = {}) } }
        composeRule.onNode(hasSetTextAction()).performTextInput("Running late")
        composeRule.onNodeWithContentDescription(string(R.string.chat_options)).performClick()
        composeRule.onNodeWithText(string(R.string.chat_end)).performClick()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText(string(R.string.chat_end_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()
        composeRule.onNodeWithText("Running late").assertIsDisplayed()
    }

    // In the group the viewer hosts, with Noah and Priya. Noah wrote to them; Priya hasn't been messaged.
    @Test
    fun theMembersTabOpensChatsAndMarksANewMessage() {
        val group = sampleGroups(clock).first { candidate -> candidate.id == "g3" }
        val noah = group.members.first { member -> member.uid != LOCAL_USER.uid }
        val priya = group.members.last { member -> member.uid != LOCAL_USER.uid }
        val withNoah = PrivateChat(
            id = "g3_chat",
            groupId = group.id,
            people = listOf(noah, PodMember(LOCAL_USER.uid, "You")).sortedBy { person -> person.uid },
            startedBy = noah.uid,
            answered = false,
            expiresAt = group.archivesAt,
            lastMessageAt = now,
            lastMessageBy = noah.uid,
        )
        val opened = mutableListOf<String>()
        composeRule.setContent {
            ReconveneTheme {
                GroupContent(
                    uiState = GroupUiState.Content(
                        group = group,
                        messages = emptyList(),
                        viewerUid = LOCAL_USER.uid,
                        now = now,
                        chats = mapOf(noah.uid to ListedChat(withNoah, isLive = true, unread = true)),
                    ),
                    onBack = {},
                    memberActions = MemberActions(onMessage = { uid -> opened += uid }),
                )
            }
        }

        composeRule.onNodeWithContentDescription(string(R.string.group_tab_members_new_message)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.chat_member_open_unread_label, noah.name)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.chat_message_privately, priya.name)).performClick()

        assertEquals(listOf(noah.uid, priya.uid), opened)
    }
}
