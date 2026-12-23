package com.reconvene.ui.groups

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reconvene.R
import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.auth.UnavailableAuthRepository
import com.reconvene.data.local.ReconveneDatabase
import com.reconvene.data.remote.FakeChatRemoteDataSource
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.remote.FakePodRemoteDataSource
import com.reconvene.data.remote.sampleGroups
import com.reconvene.data.remote.samplePods
import com.reconvene.data.repository.OfflineFirstChatRepository
import com.reconvene.data.repository.OfflineFirstGroupRepository
import com.reconvene.data.repository.OfflineFirstPodRepository
import com.reconvene.ui.theme.ReconveneTheme
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GroupsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    // The screen shows times in the phone's zone, so the test has to use it too.
    private val zone = ZoneId.systemDefault()
    private val clock = Clock.fixed(ZonedDateTime.of(2026, 11, 17, 10, 0, 0, 0, zone).toInstant(), zone)
    private val database = Room.inMemoryDatabaseBuilder(context, ReconveneDatabase::class.java).build()

    @After
    fun closeDatabase() = database.close()

    // Room answers on its own threads, which the test can't see, so it waits for the text instead.
    private fun waitForText(text: String, present: Boolean = true) = composeRule.waitUntil(5_000) {
        composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() == present
    }

    // Without Firebase settings the user is LOCAL_USER, who is in two sample groups and invited to one.
    @Test
    fun acceptingAnInviteMovesItIntoYourGroups() {
        val groupRemote = FakeGroupRemoteDataSource(clock, delayMillis = 0)
        val repository = OfflineFirstGroupRepository(
            groupDao = database.groupDao(),
            messageDao = database.messageDao(),
            podDao = database.podDao(),
            remote = groupRemote,
            clock = clock,
        )
        val chats = OfflineFirstChatRepository(
            chatDao = database.chatDao(),
            groupDao = database.groupDao(),
            remote = FakeChatRemoteDataSource(groupRemote, clock, delayMillis = 0),
            groups = groupRemote,
            clock = clock,
        )
        val pods = OfflineFirstPodRepository(database.podDao(), FakePodRemoteDataSource(clock), clock)
        val viewModel = GroupsViewModel(repository, UnavailableAuthRepository, pods, chats, clock)
        composeRule.setContent {
            ReconveneTheme {
                GroupsScreen(onSignIn = {}, onOpenGroup = {}, viewModel = viewModel)
            }
        }
        val invites = context.getString(R.string.groups_invites)

        waitForText("Signals study group")
        composeRule.onNodeWithText(invites).assertIsDisplayed()
        composeRule.onNodeWithText("Algorithms study group").assertIsDisplayed()

        composeRule.onNodeWithContentDescription(context.getString(R.string.groups_accept_label, "Signals study group"))
            .performClick()

        waitForText(invites, present = false)
        composeRule.onNodeWithText("Signals study group").assertIsDisplayed()
        waitForText(context.getString(R.string.groups_joined))

        // Under Your groups, how to start another one.
        val howToStart = context.getString(R.string.groups_how_to_start)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(howToStart))
        composeRule.onNodeWithText(howToStart).assertIsDisplayed()
    }

    @Test
    fun signedOutPromptGoesToSignIn() {
        var signInTapped = false
        composeRule.setContent {
            ReconveneTheme {
                GroupsContent(uiState = GroupsUiState.SignedOut, onSignIn = { signInTapped = true })
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.groups_signed_out_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_sign_in)).performClick()

        assertTrue(signInTapped)
    }

    // A group's card leads with who's in it and what's next.
    @Test
    fun aGroupCardShowsWhoIsInItAndWhatsNext() {
        val groups = sampleGroups(clock)
        val scheduled = samplePods(clock).first().copy(
            groupId = "g3",
            building = "GSU",
            startsAt = clock.instant().plus(Duration.ofHours(25)),
            endsAt = clock.instant().plus(Duration.ofHours(26)),
        )
        composeRule.setContent {
            ReconveneTheme {
                GroupsContent(
                    GroupsUiState.Content(
                        invites = emptyList(),
                        groups = groups.filter { it.isMember(LOCAL_USER.uid) },
                        viewerUid = LOCAL_USER.uid,
                        now = clock.instant(),
                        sessions = listOf(scheduled),
                    ),
                )
            }
        }

        composeRule.onNodeWithText("You, Maya, Jordan, Sam").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.groups_needs_answer)).assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("You, Noah, Priya"))
        // Android puts a narrow space before AM, so the time is matched in parts.
        composeRule.onNode(hasText("NEXT") and hasText("Tomorrow, 11:00", substring = true) and hasText("· GSU", substring = true))
            .assertIsDisplayed()
    }

    @Test
    fun beingAskedToHostShowsOnlyOnTheAskedMembersCard() {
        val group = sampleGroups(clock).first { it.isMember(LOCAL_USER.uid) && it.hostUid != LOCAL_USER.uid }.copy(proposal = null)
        val you = group.members.first { it.uid == LOCAL_USER.uid }
        val other = group.members.first { it.uid != LOCAL_USER.uid && it.uid != group.hostUid }
        var shown by mutableStateOf(group.withHandoverOffered(you))
        composeRule.setContent {
            ReconveneTheme {
                GroupsContent(
                    GroupsUiState.Content(
                        invites = emptyList(), groups = listOf(shown), viewerUid = LOCAL_USER.uid, now = clock.instant(),
                    ),
                )
            }
        }
        val asked = context.getString(R.string.groups_asked_to_host, group.hostName)

        composeRule.onNodeWithText(asked).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.groups_needs_answer)).assertIsDisplayed()

        shown = group.withHandoverOffered(other)
        composeRule.onNodeWithText(asked).assertDoesNotExist()
    }
}
