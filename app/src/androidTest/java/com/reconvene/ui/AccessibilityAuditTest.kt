package com.reconvene.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeAccessibilityValidator
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityValidator
import com.reconvene.R
import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.auth.SignedInUser
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PodMember
import com.reconvene.data.remote.sampleGroups
import com.reconvene.data.remote.samplePods
import com.reconvene.ui.chat.PrivateChatContent
import com.reconvene.ui.chat.PrivateChatUiState
import com.reconvene.ui.create.CreatePodContent
import com.reconvene.ui.create.CreatePodUiState
import com.reconvene.ui.create.newPodForm
import com.reconvene.ui.create.startSlots
import com.reconvene.ui.create.toPreviewPod
import com.reconvene.ui.discover.DiscoverContent
import com.reconvene.ui.discover.DiscoverUiState
import com.reconvene.ui.discover.PodListActions
import com.reconvene.ui.discover.groupIntoSections
import com.reconvene.ui.group.GroupContent
import com.reconvene.ui.group.GroupUiState
import com.reconvene.ui.groups.GroupsContent
import com.reconvene.ui.groups.GroupsUiState
import com.reconvene.ui.pod.KeepOption
import com.reconvene.ui.pod.PodDetailContent
import com.reconvene.ui.pod.PodDetailUiState
import com.reconvene.ui.profile.MeetingSafelyScreen
import com.reconvene.ui.profile.ProfileContent
import com.reconvene.ui.profile.ProfileUiState
import com.reconvene.ui.profile.SemesterRecord
import com.reconvene.ui.terms.TermsScreen
import com.reconvene.ui.theme.ReconveneTheme
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Google's accessibility checks (labels, touch targets, contrast) on every screen, in light and dark.
// A check that finds a problem fails the test and names the node.
@RunWith(AndroidJUnit4::class)
class AccessibilityAuditTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = Clock.fixed(Instant.parse("2026-11-17T15:00:00Z"), ZoneId.of("America/New_York"))
    private val now = clock.instant()
    private val pods = samplePods(clock)
    private val groups = sampleGroups(clock)

    // Checks the whole screen from its root view, and fails on errors, not warnings.
    @Before
    fun enableChecks() {
        val validator = AccessibilityValidator().setRunChecksFromRootView(true)
        composeRule.setComposeAccessibilityValidator(
            object : ComposeAccessibilityValidator {
                override fun check(view: View) {
                    validator.check(view)
                }
            },
        )
    }

    private fun audit(afterLight: () -> Unit = {}, content: @Composable () -> Unit) {
        var dark by mutableStateOf(false)
        composeRule.setContent {
            ReconveneTheme(darkTheme = dark) {
                Surface(color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        composeRule.onRoot().tryPerformAccessibilityChecks()
        afterLight()
        dark = true
        composeRule.onRoot().tryPerformAccessibilityChecks()
        afterLight()
    }

    @Test
    fun discover() = audit {
        DiscoverContent(
            uiState = DiscoverUiState.Content(sections = groupIntoSections(pods, now, clock.zone), now = now),
            actions = PodListActions(),
        )
    }

    @Test
    fun discoverEmpty() = audit { DiscoverContent(uiState = DiscoverUiState.Empty, actions = PodListActions()) }

    @Test
    fun podDetail() = audit {
        PodDetailContent(
            uiState = PodDetailUiState.Content(pods.first(), now, viewerUid = "sample-priya", keep = KeepOption.AVAILABLE),
            onBack = {},
        )
    }

    @Test
    fun createPod() = audit {
        val form = newPodForm(now.atZone(clock.zone))
        CreatePodContent(
            uiState = CreatePodUiState(
                form = form,
                today = form.day,
                now = now,
                preview = form.toPreviewPod(clock.zone),
                startSlots = startSlots(form.day, now.atZone(clock.zone)),
            ),
            onFormChange = {},
            onCreate = {},
            onBack = {},
        )
    }

    // With a group that has both new messages and a new private message.
    @Test
    fun groups() = audit {
        GroupsContent(
            uiState = GroupsUiState.Content(
                invites = groups.filter { it.isInvited(LOCAL_USER.uid) },
                groups = groups.filter { it.isMember(LOCAL_USER.uid) },
                viewerUid = LOCAL_USER.uid,
                now = now,
                unreadChatGroupIds = setOf("g1"),
                unreadMessageGroupIds = setOf("g1"),
            ),
        )
    }

    // Each tab of a group the viewer hosts.
    @Test
    fun groupTabs() = audit(afterLight = {
        listOf(R.string.group_tab_plan, R.string.group_tab_members, R.string.group_tab_chat).forEach { tab ->
            composeRule.onNodeWithText(context.getString(tab)).performClick()
            composeRule.onRoot().tryPerformAccessibilityChecks()
        }
    }) {
        GroupContent(
            uiState = GroupUiState.Content(groups.first { it.id == "g3" }, emptyList(), LOCAL_USER.uid, now, unreadMessages = true),
            onBack = {},
        )
    }

    // A private chat with a reply, and one waiting for the first reply.
    @Test
    fun privateChat() = audit { PrivateChatContent(uiState = privateChat(waiting = false), onBack = {}) }

    @Test
    fun privateChatWaiting() = audit { PrivateChatContent(uiState = privateChat(waiting = true), onBack = {}) }

    private fun privateChat(waiting: Boolean): PrivateChatUiState.Content {
        val first = GroupMessage("m1", "chat", LOCAL_USER.uid, "You", "Want to go over problem 3?", now.minusSeconds(600))
        val reply = GroupMessage("m2", "chat", "sample-maya", "Maya", "Sure, after class.", now.minusSeconds(60))
        val messages = if (waiting) listOf(first) else listOf(first, reply)
        return PrivateChatUiState.Content("Algorithms study group", PodMember("sample-maya", "Maya"), LOCAL_USER.uid, messages, now, true, waiting)
    }

    @Test
    fun profile() = audit {
        ProfileContent(
            uiState = ProfileUiState(
                isAvailable = true,
                user = SignedInUser(uid = "u1", email = "terrier@bu.edu", displayName = "Terrier Dog"),
                record = SemesterRecord(pods = 6, hosted = 3, timeInPods = Duration.ofMinutes(570), groups = 2),
            ),
            onSignIn = {},
            onSignOut = {},
        )
    }

    @Test
    fun profileSignedOut() = audit {
        ProfileContent(uiState = ProfileUiState(isAvailable = true), onSignIn = {}, onSignOut = {})
    }

    @Test
    fun meetingSafely() = audit { MeetingSafelyScreen(onBack = {}) }

    @Test
    fun terms() = audit { TermsScreen(onBack = {}) }
}
