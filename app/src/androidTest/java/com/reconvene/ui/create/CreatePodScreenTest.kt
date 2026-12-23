package com.reconvene.ui.create

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reconvene.R
import com.reconvene.data.auth.UnavailableAuthRepository
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.data.repository.PodRepository
import com.reconvene.ui.theme.ReconveneTheme
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CreatePodScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("America/New_York")
    private val clock = Clock.fixed(ZonedDateTime.of(2026, 11, 10, 14, 0, 0, 0, zone).toInstant(), zone)
    private val repository = RecordingPodRepository()
    private val viewModel = CreatePodViewModel(SavedStateHandle(), repository, clock, UnavailableAuthRepository)
    private var created = false

    private fun string(@StringRes id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    @Test
    fun blankFormShowsErrorsAndFilledFormCreatesAPod() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = { created = true }, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText(string(R.string.action_create_pod)).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.error_building_missing)).performScrollTo().assertIsDisplayed()
        assertTrue(repository.created.isEmpty())

        composeRule.onNodeWithText(string(R.string.create_topic)).performScrollTo().performTextInput("Algorithms exam review")
        composeRule.onNodeWithText(string(R.string.create_building)).performScrollTo().performClick()
        composeRule.onNodeWithText("Mugar Library").performClick()
        composeRule.onNodeWithText(string(R.string.create_meeting_point)).performScrollTo().performTextInput("2nd floor")
        composeRule.onNodeWithText(string(R.string.action_create_pod)).performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { created }
        val pod = repository.created.single()
        assertEquals("Algorithms exam review", pod.title)
        assertEquals("Mugar Library", pod.building)
        assertEquals("You", pod.hostName)
    }

    // The button is at the bottom of the form, so the problem has to come to the user.
    @Test
    fun aFailedCreateScrollsToTheFirstProblem() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = {}, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText(string(R.string.action_create_pod)).performScrollTo().performClick()

        composeRule.onNodeWithText(string(R.string.error_topic_too_short, TOPIC_MIN)).assertIsDisplayed()
    }

    @Test
    fun backAsksBeforeDiscardingAHalfFilledForm() {
        var wentBack = false
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = { wentBack = true }, onCreated = {}, viewModel = viewModel)
            }
        }
        val back = composeRule.onNodeWithContentDescription(string(R.string.action_back))

        composeRule.onNodeWithText(string(R.string.create_topic)).performScrollTo().performTextInput("Algorithms exam review")
        back.performClick()
        composeRule.onNodeWithText(string(R.string.create_discard_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.create_keep_editing)).performClick()
        assertEquals(false, wentBack)
        assertEquals("Algorithms exam review", viewModel.uiState.value.form.title)

        back.performClick()
        composeRule.onNodeWithText(string(R.string.create_discard)).performClick()
        assertTrue(wentBack)
    }

    // The clock is fixed at 2 PM, so Now starts the pod at 2 PM.
    @Test
    fun nowStartsThePodAtTheCurrentMinute() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = {}, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText(string(R.string.create_start_now)).performScrollTo().performClick()

        assertEquals(LocalTime.of(14, 0), viewModel.uiState.value.form.startTime)
    }

    @Test
    fun backOnAnEmptyFormLeavesWithoutAsking() {
        var wentBack = false
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = { wentBack = true }, onCreated = {}, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithContentDescription(string(R.string.action_back)).performClick()

        assertTrue(wentBack)
        composeRule.onNodeWithText(string(R.string.create_discard_title)).assertDoesNotExist()
    }

    @Test
    fun tappingASuggestedSpotFillsTheMeetingPoint() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = { created = true }, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText(string(R.string.create_topic)).performScrollTo().performTextInput("Data structures review")
        composeRule.onNodeWithText(string(R.string.create_building)).performScrollTo().performClick()
        composeRule.onNodeWithText("GSU").performClick()
        composeRule.onNodeWithText("Food court tables").performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.action_create_pod)).performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { created }
        val pod = repository.created.single()
        assertEquals("GSU", pod.building)
        assertEquals("Food court tables", pod.meetingPoint)
    }

    @Test
    fun pickingAStartSlotAndALengthSetsThePodTimes() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = { created = true }, viewModel = viewModel)
            }
        }
        val threeOClock = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.of(15, 0))

        composeRule.onNodeWithText(string(R.string.create_topic)).performScrollTo().performTextInput("Operating systems lab")
        composeRule.onNodeWithText(string(R.string.create_building)).performScrollTo().performClick()
        composeRule.onNodeWithText("CDS").performClick()
        composeRule.onNodeWithText(string(R.string.create_meeting_point)).performScrollTo().performTextInput("Lobby")
        composeRule.onNodeWithText(threeOClock).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.duration_hours, 2)).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.action_create_pod)).performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { created }
        val pod = repository.created.single()
        assertEquals(ZonedDateTime.of(2026, 11, 10, 15, 0, 0, 0, zone).toInstant(), pod.startsAt)
        assertEquals(ZonedDateTime.of(2026, 11, 10, 17, 0, 0, 0, zone).toInstant(), pod.endsAt)
    }

    // The new form runs 2:30 to 4:00 PM. An end that matches no length chip shows on Ends at.
    @Test
    fun anEndTimeThatIsNoLengthChipShowsOnEndsAt() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = {}, viewModel = viewModel)
            }
        }
        val endsAt = composeRule.onNodeWithText(string(R.string.create_ends_at))
        endsAt.performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.create_end_time)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        composeRule.runOnIdle {
            viewModel.updateForm(viewModel.uiState.value.form.copy(endTime = LocalTime.of(15, 15)))
        }
        val quarterPastThree = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.of(15, 15))

        composeRule.onNodeWithText(string(R.string.create_ends_at_time, quarterPastThree)).performScrollTo().assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(null, viewModel.uiState.value.errors.time) }
    }

    @Test
    fun pickingADateFromTheCalendarSetsThePodDay() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = { created = true }, viewModel = viewModel)
            }
        }
        val friday = LocalDate.of(2026, 11, 13)
        // How the calendar names each of its day cells.
        val calendarDay = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy").format(friday)

        composeRule.onNodeWithText(string(R.string.create_topic)).performScrollTo().performTextInput("Networks problem set")
        composeRule.onNodeWithText(string(R.string.create_building)).performScrollTo().performClick()
        composeRule.onNodeWithText("CDS").performClick()
        composeRule.onNodeWithText(string(R.string.create_meeting_point)).performScrollTo().performTextInput("Lobby")
        composeRule.onNodeWithText(string(R.string.create_pick_date)).performScrollTo().performClick()
        composeRule.onNode(hasText(calendarDay, substring = true) or hasContentDescription(calendarDay, substring = true))
            .performClick()
        composeRule.onNodeWithText(string(R.string.action_ok)).performClick()
        composeRule.onNodeWithText(DateTimeFormatter.ofPattern("EEE, MMM d").format(friday)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_create_pod)).performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { created }
        val pod = repository.created.single()
        assertEquals(ZonedDateTime.of(2026, 11, 13, 14, 30, 0, 0, zone).toInstant(), pod.startsAt)
        assertEquals(ZonedDateTime.of(2026, 11, 13, 16, 0, 0, 0, zone).toInstant(), pod.endsAt)
    }

    @Test
    fun previewCardShowsWhatWasTyped() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = { created = true }, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText(string(R.string.create_preview_topic), substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.create_topic)).performScrollTo().performTextInput("Compilers midterm")
        composeRule.onNodeWithText(string(R.string.create_building)).performScrollTo().performClick()
        composeRule.onNodeWithText("GSU").performClick()
        composeRule.onNodeWithText("Food court tables").performScrollTo().performClick()

        // Once in the topic field and once on the preview card.
        composeRule.onAllNodesWithText("Compilers midterm").assertCountEquals(2)
        composeRule.onNodeWithText(string(R.string.pod_place, "GSU", "Food court tables"), substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun otherBuildingTakesATypedName() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = { created = true }, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText(string(R.string.create_topic)).performScrollTo().performTextInput("Figure drawing practice")
        composeRule.onNodeWithText(string(R.string.create_building)).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.create_building_other)).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.create_building_name)).performScrollTo().performTextInput("College of Fine Arts")
        composeRule.onNodeWithText(string(R.string.create_meeting_point)).performScrollTo().performTextInput("Lobby")
        composeRule.onNodeWithText(string(R.string.action_create_pod)).performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { created }
        assertEquals("College of Fine Arts", repository.created.single().building)
    }

    @Test
    fun groupSizeCanBeTypedSteppedOrSlidUpTo50() {
        composeRule.setContent {
            ReconveneTheme {
                CreatePodScreen(onBack = {}, onCreated = {}, viewModel = viewModel)
            }
        }
        val field = composeRule.onNodeWithContentDescription(string(R.string.create_group_size))
        fun size() = composeRule.runOnIdle { viewModel.uiState.value.form.capacity }

        field.performScrollTo().performTextReplacement("12")
        assertEquals(12, size())

        // Over 50 is refused, so the field keeps 12.
        field.performTextReplacement("75")
        field.assert(hasText("12"))
        assertEquals(12, size())

        field.performTextReplacement("50")
        composeRule.onNodeWithContentDescription(string(R.string.create_more_people)).assertIsNotEnabled()
        composeRule.onNodeWithContentDescription(string(R.string.create_fewer_people)).performClick()
        assertEquals(49, size())
        field.assert(hasText("49"))

        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> setProgress(30f) }
        assertEquals(30, size())
        field.assert(hasText("30"))
    }
}

private class RecordingPodRepository : PodRepository {
    override suspend fun reportPod(podId: String, reporterUid: String, reason: ReportReason) = Unit

    val created = mutableListOf<Pod>()

    override fun observePods(): Flow<List<Pod>> = flowOf(created)

    override suspend fun refresh() = Unit

    override suspend fun createPod(pod: Pod) {
        created += pod
    }

    override suspend fun joinPod(podId: String, member: PodMember) = Unit

    override suspend fun leavePod(podId: String, uid: String) = Unit

    override suspend fun cancelPod(podId: String, uid: String) = Unit

    override suspend fun setQuickState(podId: String, uid: String, state: QuickState?) = Unit

    override suspend fun setHostNote(podId: String, uid: String, note: String?) = Unit

    override suspend fun startTimer(podId: String, uid: String, kind: TimerKind, minutes: Int) = Unit

    override suspend fun stopTimer(podId: String, uid: String) = Unit
}
