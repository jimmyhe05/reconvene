package com.reconvene.ui.pod

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reconvene.R
import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.auth.UnavailableAuthRepository
import com.reconvene.data.local.ReconveneDatabase
import com.reconvene.data.local.toEntity
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodMode
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.data.remote.FakeChatRemoteDataSource
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.repository.OfflineFirstChatRepository
import com.reconvene.data.repository.OfflineFirstGroupRepository
import com.reconvene.data.repository.PodRepository
import com.reconvene.ui.theme.ReconveneTheme
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PodDetailScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("America/New_York")
    private val now = ZonedDateTime.of(2026, 11, 16, 14, 0, 0, 0, zone).toInstant()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val maya = PodMember("maya", "Maya Lin")
    private val clock = Clock.fixed(now, zone)
    private val database = Room.inMemoryDatabaseBuilder(context, ReconveneDatabase::class.java).build()
    private val groupRepository = OfflineFirstGroupRepository(
        groupDao = database.groupDao(),
        messageDao = database.messageDao(),
        podDao = database.podDao(),
        remote = FakeGroupRemoteDataSource(clock, delayMillis = 0),
        clock = clock,
    )

    private val chatRepository = FakeGroupRemoteDataSource(clock, delayMillis = 0).let { groups ->
        OfflineFirstChatRepository(database.chatDao(), database.groupDao(), FakeChatRemoteDataSource(groups, clock), groups, clock)
    }

    @After
    fun closeDatabase() = database.close()

    private val you = PodMember(LOCAL_USER.uid, "You")

    private fun pod(host: PodMember, members: List<PodMember> = listOf(host), startsIn: Duration = Duration.ofMinutes(30)) = Pod(
        id = "algo",
        title = "Algorithms exam review",
        course = "CS 330",
        building = "Mugar Library",
        meetingPoint = "2nd floor",
        startsAt = now.plus(startsIn),
        endsAt = now.plus(startsIn).plus(Duration.ofMinutes(60)),
        capacity = 4,
        hostUid = host.uid,
        hostName = host.name,
        members = members,
        mode = PodMode.QUIET,
    )

    // Started 10 minutes ago, hosted by you, with Maya in it.
    private val running = pod(host = you, members = listOf(you, maya), startsIn = Duration.ofMinutes(-10))

    // Without Firebase settings, the acting user is LOCAL_USER, shown as "You".
    private fun showDetail(pod: Pod) {
        // Keeping a group reads the pod from Room.
        runBlocking { database.podDao().upsertAll(listOf(pod.toEntity())) }
        val viewModel = PodDetailViewModel(pod.id, MemoryPodRepository(pod, clock), groupRepository, chatRepository, UnavailableAuthRepository, clock)
        composeRule.setContent {
            ReconveneTheme {
                PodDetailScreen(onBack = {}, viewModel = viewModel)
            }
        }
        // The screen also waits on Room's groups, which answer on Room's own threads.
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText(pod.title).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun whereShowsTheWalkAndOffersToOpenMaps() {
        composeRule.setContent {
            ReconveneTheme {
                PodDetailContent(uiState = PodDetailUiState.Content(pod(host = maya), now, viewerUid = null, walkMinutes = 4), onBack = {})
            }
        }
        val place = context.getString(R.string.pod_place, "Mugar Library", "2nd floor")

        composeRule.onNodeWithText(context.getString(R.string.pod_place_walk, place, 4), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_detail_open_maps)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_detail_add_calendar)).assertDoesNotExist()
    }

    @Test
    fun someoneGoingCanAddThePodToTheirCalendar() {
        var added: Pair<Pod, String>? = null
        val pod = pod(host = maya, members = listOf(maya, you))
        composeRule.setContent {
            ReconveneTheme {
                PodDetailContent(
                    uiState = PodDetailUiState.Content(pod, now, viewerUid = you.uid),
                    onBack = {},
                    onAddToCalendar = { p, place -> added = p to place },
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.pod_detail_add_calendar)).performClick()

        assertEquals(pod to context.getString(R.string.pod_place, "Mugar Library", "2nd floor"), added)
    }

    @Test
    fun theCalendarGetsTheTitlePlaceAndTimes() {
        val pod = pod(host = maya)
        val intent = calendarIntent(pod, "Mugar Library, 2nd floor")

        assertEquals(Intent.ACTION_INSERT, intent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, intent.data)
        assertEquals("Algorithms exam review", intent.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals("Mugar Library, 2nd floor", intent.getStringExtra(CalendarContract.Events.EVENT_LOCATION))
        assertEquals(pod.startsAt.toEpochMilli(), intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0))
        assertEquals(pod.endsAt.toEpochMilli(), intent.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0))
    }

    @Test
    fun someoneGoingMarksThemselvesHereAndItShowsOnTheirRow() {
        showDetail(running)

        // The focus timer sits above Who's going on a running pod, so scroll down to it.
        composeRule.onNodeWithText(context.getString(R.string.pod_state_set_here)).performScrollTo().performClick()

        composeRule.onNodeWithText(context.getString(R.string.pod_state_here), useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun theHostWritesANoteThatShowsAboveWhoIsGoing() {
        showDetail(running)

        composeRule.onNodeWithText(context.getString(R.string.pod_note_add)).performClick()
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Window table on the left")
        composeRule.onNodeWithText(context.getString(R.string.pod_note_save)).performClick()

        composeRule.onNodeWithText("Window table on the left", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_note_edit)).assertIsDisplayed()
    }

    @Test
    fun theHostStartsAFocusTimerAndStopsIt() {
        showDetail(running)
        val label = context.getString(R.string.pod_timer_running, context.getString(R.string.pod_timer_focus), 25)
        val left = context.resources.getQuantityString(R.plurals.pod_timer_left, 25, 25)

        composeRule.onNodeWithText(context.getString(R.string.pod_timer_none)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_timer_start_focus, 25)).performScrollTo().performClick()

        composeRule.onNodeWithContentDescription("$label, $left").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("25:00", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithText(context.getString(R.string.pod_timer_stop)).performScrollTo().performClick()
        composeRule.onNodeWithText(context.getString(R.string.pod_timer_none)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun someoneGoingSeesTheCountdownAndTimesUpButNoButtons() {
        val mayaHosts = pod(host = maya, members = listOf(maya, you), startsIn = Duration.ofMinutes(-40))
        val focus = PodTimer(TimerKind.FOCUS, 25, now.minus(Duration.ofSeconds(630)))
        var uiState by mutableStateOf(PodDetailUiState.Content(mayaHosts.withTimer(focus), now, viewerUid = you.uid))
        composeRule.setContent {
            ReconveneTheme {
                PodDetailContent(uiState = uiState, onBack = {}, currentTime = { now })
            }
        }

        composeRule.onNodeWithText("14:30", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_timer_guest_hint)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_timer_start_focus, 25)).assertDoesNotExist()

        uiState = uiState.copy(pod = mayaHosts.withTimer(focus.copy(startedAt = now.minus(Duration.ofMinutes(30)))))

        composeRule.onNodeWithText(context.getString(R.string.pod_timer_focus_done)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun whileAChangeIsSendingSaveWaitsWithTheDraftAndTheChipsWait() {
        var uiState by mutableStateOf(PodDetailUiState.Content(running, now, viewerUid = you.uid))
        composeRule.setContent {
            ReconveneTheme {
                PodDetailContent(uiState = uiState, onBack = {})
            }
        }
        val save = hasText(context.getString(R.string.pod_note_save)) and hasAnyAncestor(isDialog())

        composeRule.onNodeWithText(context.getString(R.string.pod_note_add)).performClick()
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Window table")
        uiState = uiState.copy(isBusy = true)

        composeRule.onNode(save).assertIsNotEnabled()
        composeRule.onNodeWithText(context.getString(R.string.pod_state_set_here)).assertIsNotEnabled()

        uiState = uiState.copy(isBusy = false)

        composeRule.onNode(save).assertIsEnabled()
        composeRule.onNode(hasText("Window table") and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun someoneNotGoingSeesNoStateButtonsOrNoteButton() {
        showDetail(pod(host = maya, startsIn = Duration.ofMinutes(-10)))

        composeRule.onNodeWithText(context.getString(R.string.pod_state_set_here)).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.pod_note_add)).assertDoesNotExist()
    }

    @Test
    fun showsWhoIsGoingAndJoiningAddsYou() {
        showDetail(pod(host = maya))

        composeRule.onNodeWithText("Algorithms exam review").assertIsDisplayed()
        composeRule.onNodeWithText("Maya Lin").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_detail_going_count, 1, 4)).assertIsDisplayed()

        composeRule.onNodeWithText(context.getString(R.string.pod_join)).performClick()

        composeRule.onNodeWithText(context.getString(R.string.pod_detail_going_count, 2, 4)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_you_joined)).assertIsDisplayed()
    }

    @Test
    fun leavingOffersUndoThatPutsYouBack() {
        showDetail(pod(host = maya))
        val join = context.getString(R.string.pod_join)
        // The pod and the viewer load on their own, so wait for Join instead of assuming it's there.
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText(join).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText(join).performClick()

        composeRule.onNodeWithText(context.getString(R.string.pod_leave)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.pod_left)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_detail_going_count, 1, 4)).assertIsDisplayed()

        composeRule.onNodeWithText(context.getString(R.string.action_undo)).performClick()

        composeRule.onNodeWithText(context.getString(R.string.pod_detail_going_count, 2, 4)).assertIsDisplayed()
    }

    @Test
    fun cancelingYourPodSaysYouCanceledIt() {
        showDetail(pod(host = PodMember(LOCAL_USER.uid, "You")))
        val cancel = context.getString(R.string.pod_cancel)

        composeRule.onNodeWithText(cancel).performClick()
        composeRule.onNode(hasText(cancel) and hasAnyAncestor(isDialog())).performClick()

        composeRule.onNodeWithText(context.getString(R.string.pod_detail_canceled_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pod_detail_back)).assertIsDisplayed()
    }

    @Test
    fun keepingARunningPodCreatesTheGroupAndInvitesTheOthers() {
        showDetail(running)
        val keepThisGroup = context.getString(R.string.keep_group_action)

        composeRule.onNodeWithText(keepThisGroup).performScrollTo().performClick()
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Algo crew")
        composeRule.onNode(hasText(context.getString(R.string.keep_group_confirm)) and hasAnyAncestor(isDialog()))
            .performClick()

        // The button turns to Keeping group at once, but the save runs on threads the test can't see,
        // so wait for its result: the message, then the section gone.
        val kept = context.getString(R.string.pod_group_kept)
        val keeping = context.getString(R.string.keep_group_keeping)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText(kept).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText(kept).assertIsDisplayed()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(keepThisGroup).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText(keeping).fetchSemanticsNodes().isEmpty()
        }
        val group = runBlocking { groupRepository.observeGroups().first().single() }
        assertEquals("Algo crew", group.name)
        assertEquals(listOf(maya), group.invited)
    }

    @Test
    fun someoneElsesPodCanBeReportedWithAReason() {
        showDetail(pod(host = maya))

        composeRule.onNodeWithText(context.getString(R.string.pod_report)).performScrollTo().performClick()
        composeRule.onNodeWithText(context.getString(R.string.group_reason_spam)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.group_report_confirm)).performClick()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(context.getString(R.string.pod_reported)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun someoneGoingCanBeBlockedFromTheirRow() {
        showDetail(running)
        composeRule.onNodeWithContentDescription(context.getString(R.string.pod_member_options, "You")).assertDoesNotExist()

        composeRule.onNodeWithContentDescription(context.getString(R.string.pod_member_options, maya.name)).performScrollTo().performClick()
        composeRule.onNodeWithText(context.getString(R.string.group_block_name, maya.name)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.group_block_confirm)).performClick()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(context.getString(R.string.pod_blocked)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription(context.getString(R.string.pod_member_options, maya.name)).assertDoesNotExist()
    }

    @Test
    fun yourOwnPodHasNoReportButton() {
        showDetail(running)

        composeRule.onNodeWithText(context.getString(R.string.pod_report)).assertDoesNotExist()
    }

    @Test
    fun aGroupNeedsANameOfAtLeastThreeCharacters() {
        showDetail(running)

        composeRule.onNodeWithText(context.getString(R.string.keep_group_action)).performScrollTo().performClick()
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Al")

        composeRule.onNode(hasText(context.getString(R.string.keep_group_confirm)) and hasAnyAncestor(isDialog()))
            .assertIsNotEnabled()
    }
}

// Applies join, leave and cancel straight away, the way the server would accept them.
private class MemoryPodRepository(pod: Pod, private val clock: Clock) : PodRepository {
    override suspend fun reportPod(podId: String, reporterUid: String, reason: ReportReason) = Unit

    private val pods = MutableStateFlow(listOf(pod))

    override fun observePods(): Flow<List<Pod>> = pods

    override suspend fun refresh() = Unit

    override suspend fun createPod(pod: Pod) = pods.update { it + pod }

    override suspend fun joinPod(podId: String, member: PodMember) = change(podId) { it.withMember(member) }

    override suspend fun leavePod(podId: String, uid: String) = change(podId) { it.withoutMember(uid) }

    override suspend fun cancelPod(podId: String, uid: String) = change(podId) { it.copy(canceled = true) }

    override suspend fun setQuickState(podId: String, uid: String, state: QuickState?) =
        change(podId) { it.withQuickState(uid, state) }

    override suspend fun setHostNote(podId: String, uid: String, note: String?) = change(podId) { it.withHostNote(note) }

    override suspend fun startTimer(podId: String, uid: String, kind: TimerKind, minutes: Int) =
        change(podId) { it.withTimer(PodTimer(kind, minutes, clock.instant())) }

    override suspend fun stopTimer(podId: String, uid: String) = change(podId) { it.withTimer(null) }

    private fun change(podId: String, edit: (Pod) -> Pod) =
        pods.update { list -> list.map { if (it.id == podId) edit(it) else it } }
}
