package com.reconvene.ui.group

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reconvene.R
import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.auth.UnavailableAuthRepository
import com.reconvene.data.local.ReconveneDatabase
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodMode
import com.reconvene.data.model.SessionProposal
import com.reconvene.data.remote.FakeChatRemoteDataSource
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.remote.FakePodRemoteDataSource
import com.reconvene.data.repository.OfflineFirstChatRepository
import com.reconvene.data.repository.OfflineFirstGroupRepository
import com.reconvene.data.repository.OfflineFirstPodRepository
import com.reconvene.ui.theme.ReconveneTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class GroupScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.of("America/New_York")
    private val clock = Clock.fixed(ZonedDateTime.of(2026, 11, 17, 10, 0, 0, 0, zone).toInstant(), zone)
    private val database = Room.inMemoryDatabaseBuilder(context, ReconveneDatabase::class.java).build()
    private val groupRemote = FakeGroupRemoteDataSource(clock, delayMillis = 0)
    private val repository = OfflineFirstGroupRepository(
        groupDao = database.groupDao(),
        messageDao = database.messageDao(),
        podDao = database.podDao(),
        remote = groupRemote,
        clock = clock,
    )
    private val chats = OfflineFirstChatRepository(
        chatDao = database.chatDao(),
        groupDao = database.groupDao(),
        remote = FakeChatRemoteDataSource(groupRemote, clock, delayMillis = 0),
        groups = groupRemote,
        clock = clock,
    )
    private val pods = OfflineFirstPodRepository(database.podDao(), FakePodRemoteDataSource(clock), clock)
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // In the app the Groups tab keeps groups in Room. Without Firebase settings the user is
    // LOCAL_USER: a member of g1 and the host of g3.
    @Before
    fun syncGroups() {
        syncScope.launch { repository.syncGroups(LOCAL_USER.uid) }
        runBlocking { withTimeout(5_000) { repository.observeGroup("g3").first { it != null } } }
    }

    @After
    fun tearDown() {
        syncScope.cancel()
        database.close()
    }

    private var wentBack = false

    private fun open(groupId: String) {
        val viewModel = GroupViewModel(groupId, repository, pods, chats, UnavailableAuthRepository, clock)
        composeRule.setContent {
            ReconveneTheme {
                GroupScreen(onBack = { wentBack = true }, viewModel = viewModel)
            }
        }
    }

    // Room answers on its own threads, which the test can't see, so it waits for the text instead.
    private fun waitForText(text: String) = composeRule.waitUntil(5_000) {
        composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun string(id: Int) = context.getString(id)

    @Test
    fun sentMessageShowsInTheChat() {
        open("g1")
        waitForText("Start with problems 3 and 4.")

        composeRule.onNode(hasSetTextAction()).performTextInput("See you tomorrow")
        composeRule.onNodeWithContentDescription(string(R.string.group_send)).performClick()

        waitForText("See you tomorrow")
        composeRule.onNodeWithText("See you tomorrow").assertIsDisplayed()
    }

    @Test
    fun aHalfWrittenMessageSurvivesCheckingThePlan() {
        open("g1")
        waitForText("Start with problems 3 and 4.")

        composeRule.onNode(hasSetTextAction()).performTextInput("Running 5 min late")
        composeRule.onNodeWithText(string(R.string.group_tab_plan)).performClick()
        composeRule.onNodeWithText(string(R.string.group_tab_chat)).performClick()

        composeRule.onNodeWithText("Running 5 min late").assertIsDisplayed()
    }

    @Test
    fun answeringYesAddsYouToWhoCanCome() {
        open("g1")
        waitForText(string(R.string.group_tab_plan))
        composeRule.onNodeWithText(string(R.string.group_tab_plan)).performClick()
        composeRule.onNodeWithText("2 can come").assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.group_plan_yes)).performClick()

        waitForText("3 can come")
        composeRule.onNodeWithText("Maya, Jordan, You").assertIsDisplayed()
    }

    @Test
    fun hostSchedulesOnceTwoCanCome() {
        runBlocking {
            repository.propose(
                "g3",
                SessionProposal(
                    id = "next",
                    startsAt = ZonedDateTime.of(2026, 11, 18, 16, 0, 0, 0, zone).toInstant(),
                    endsAt = ZonedDateTime.of(2026, 11, 18, 17, 30, 0, 0, zone).toInstant(),
                    building = "CDS",
                    meetingPoint = "3rd floor commons",
                    mode = PodMode.QUIET,
                    byUid = LOCAL_USER.uid,
                ),
            )
            repository.vote("g3", PodMember("sample-noah", "Noah"), canCome = true)
        }
        open("g3")
        waitForText(string(R.string.group_tab_plan))
        composeRule.onNodeWithText(string(R.string.group_tab_plan)).performClick()
        waitForText("2 can come")

        composeRule.onNodeWithText(string(R.string.group_plan_schedule)).performClick()

        waitForText(string(R.string.group_scheduled))
        waitForText(string(R.string.group_plan_none_title))
        // The scheduled session stays on the group's Plan.
        composeRule.onNodeWithText(string(R.string.group_plan_upcoming).uppercase()).assertExists()
    }

    private fun openMembers(groupId: String) {
        open(groupId)
        waitForText(string(R.string.group_tab_members))
        composeRule.onNodeWithText(string(R.string.group_tab_members)).performClick()
    }

    @Test
    fun membersShowsWhoIsInTheGroupAndLeavingAsksFirst() {
        openMembers("g1")
        composeRule.onNodeWithText("Maya").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.group_member_host)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.group_you)).assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.group_leave)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.group_leave_title, "Algorithms study group")).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.group_leave_confirm)).performClick()

        composeRule.waitUntil(5_000) { wentBack }
    }

    @Test
    fun theHostAsksSomeoneToTakeOverAndCanTakeItBack() {
        openMembers("g3")
        // The host can't just leave.
        composeRule.onNodeWithText(string(R.string.group_leave)).assertDoesNotExist()

        composeRule.onNodeWithText(string(R.string.group_handover)).performClick()
        composeRule.onNode(hasText("Noah") and hasClickAction()).performClick()
        composeRule.onNodeWithText(string(R.string.group_handover_confirm)).performClick()

        waitForText(context.getString(R.string.group_handover_waiting, "Noah"))
        composeRule.onNodeWithText(string(R.string.group_handover)).assertDoesNotExist()

        composeRule.onNodeWithText(string(R.string.group_handover_take_back)).performClick()
        waitForText(string(R.string.group_handover))
    }

    @Test
    fun disbandingAsksFirstThenGoesBack() {
        openMembers("g3")

        composeRule.onNodeWithText(string(R.string.group_disband)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.group_disband_title, "Deep work crew")).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()
        assertFalse(wentBack)

        composeRule.onNodeWithText(string(R.string.group_disband)).performClick()
        composeRule.onNodeWithText(string(R.string.group_disband_confirm)).performClick()

        composeRule.waitUntil(5_000) { wentBack }
    }

    // As when the phone rotates: the screen is rebuilt from saved state, and the view model stays.
    @Test
    fun theTabADraftAndAnOpenDialogSurviveRotation() {
        val viewModel = GroupViewModel("g1", repository, pods, chats, UnavailableAuthRepository, clock)
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { ReconveneTheme { GroupScreen(onBack = {}, viewModel = viewModel) } }
        waitForText("Start with problems 3 and 4.")
        composeRule.onNode(hasSetTextAction()).performTextInput("Running 5 min late")
        composeRule.onNodeWithText(string(R.string.group_tab_members)).performClick()
        composeRule.onNodeWithText(string(R.string.group_leave)).performClick()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText(context.getString(R.string.group_leave_title, "Algorithms study group")).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()
        composeRule.onNodeWithText(string(R.string.group_leave)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.group_tab_chat)).performClick()
        composeRule.onNodeWithText("Running 5 min late").assertIsDisplayed()
    }
}
