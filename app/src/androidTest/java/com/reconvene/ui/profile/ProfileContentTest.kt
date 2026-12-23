package com.reconvene.ui.profile

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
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
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reconvene.R
import com.reconvene.data.auth.SignedInUser
import com.reconvene.data.model.PodMember
import com.reconvene.data.settings.Appearance
import com.reconvene.data.settings.ReminderLead
import com.reconvene.ui.theme.ReconveneTheme
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileContentTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun string(@StringRes id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    private fun plural(@PluralsRes id: Int, count: Int): String =
        ApplicationProvider.getApplicationContext<Context>().resources.getQuantityString(id, count, count)

    @Test
    fun signedOutShowsTheFullEmailHintNextToSignIn() {
        var signInClicked = false
        composeRule.setContent {
            ReconveneTheme {
                ProfileContent(
                    uiState = ProfileUiState(isAvailable = true),
                    onSignIn = { signInClicked = true },
                    onSignOut = {},
                )
            }
        }

        composeRule.onNodeWithText(string(R.string.profile_sign_in_hint)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.profile_sign_in)).performClick()
        assertTrue(signInClicked)
    }

    @Test
    fun noBuAccountErrorSaysToAddOneWithTheFullEmail() {
        composeRule.setContent {
            ReconveneTheme {
                ProfileContent(
                    uiState = ProfileUiState(isAvailable = true, error = SignInError.NO_BU_ACCOUNT),
                    onSignIn = {},
                    onSignOut = {},
                )
            }
        }

        composeRule.onNodeWithText(string(R.string.profile_error_no_bu_account)).assertIsDisplayed()
    }

    private val terrier = SignedInUser(uid = "u1", email = "terrier@bu.edu", displayName = "Terrier Dog")

    @Test
    fun signedInShowsTheRecordAndOpensTheirPages() {
        var opened: String? = null
        var appearance: Appearance? = null
        composeRule.setContent {
            ReconveneTheme {
                ProfileContent(
                    uiState = ProfileUiState(
                        isAvailable = true,
                        user = terrier,
                        record = SemesterRecord(pods = 6, hosted = 3, timeInPods = Duration.ofMinutes(570), groups = 2),
                        blockedCount = 2,
                    ),
                    onSignIn = {},
                    onSignOut = {},
                    actions = ProfileActions(
                        onOpenBlocked = { opened = "blocked" },
                        onAppearanceChange = { appearance = it },
                    ),
                )
            }
        }

        composeRule.onNodeWithContentDescription("This semester: 6 pods, 9.5 hours, 2 groups").assertIsDisplayed()
        val hosted = ApplicationProvider.getApplicationContext<Context>().resources.getQuantityString(R.plurals.profile_hosted, 3, 3)
        composeRule.onNodeWithText(string(R.string.profile_record_explained) + " " + hosted).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.blocked_title)).performScrollTo().performClick()
        assertEquals("blocked", opened)

        composeRule.onNodeWithText(string(R.string.profile_appearance)).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.appearance_dark)).performClick()
        assertEquals(Appearance.DARK, appearance)
    }

    // Google Play wants the policy in the app, and people should be able to read it before they sign in.
    @Test
    fun thePrivacyPolicyOpensSignedInOrOut() {
        var opened = 0
        var user by mutableStateOf<SignedInUser?>(null)
        composeRule.setContent {
            ReconveneTheme {
                ProfileContent(
                    uiState = ProfileUiState(isAvailable = true, user = user),
                    onSignIn = {},
                    onSignOut = {},
                    actions = ProfileActions(onOpenPrivacy = { opened++ }),
                )
            }
        }

        composeRule.onNodeWithText(string(R.string.privacy_policy)).performScrollTo().performClick()
        assertEquals(1, opened)

        user = terrier
        composeRule.onNodeWithText(string(R.string.privacy_policy)).performScrollTo().performClick()
        assertEquals(2, opened)
    }

    @Test
    fun remindersShowTheirLeadAndAskWhenChanged() {
        var chosen: ReminderLead? = null
        var openedSettings = false
        composeRule.setContent {
            ReconveneTheme {
                ProfileContent(
                    uiState = ProfileUiState(isAvailable = true, user = terrier, reminderLead = ReminderLead(10)),
                    onSignIn = {},
                    onSignOut = {},
                    remindersBlocked = true,
                    actions = ProfileActions(onReminderChange = { chosen = it }, onOpenNotificationSettings = { openedSettings = true }),
                )
            }
        }

        composeRule.onNodeWithText(plural(R.plurals.reminder_minutes_before, 10)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.profile_reminders_blocked)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.nearby_open_settings)).performScrollTo().performClick()
        assertTrue(openedSettings)
        composeRule.onNodeWithText(string(R.string.profile_reminders)).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.profile_reminders_explained)).assertIsDisplayed()
        composeRule.onNodeWithText(plural(R.plurals.reminder_hours_before, 1)).performScrollTo().performClick()
        assertEquals(ReminderLead(60), chosen)
    }

    @Test
    fun otherTakesATypedNumberOfMinutes() {
        var chosen: ReminderLead? = null
        composeRule.setContent {
            ReconveneTheme {
                ProfileContent(
                    uiState = ProfileUiState(isAvailable = true, user = terrier, reminderLead = ReminderLead(95)),
                    onSignIn = {},
                    onSignOut = {},
                    actions = ProfileActions(onReminderChange = { chosen = it }),
                )
            }
        }
        val save = string(R.string.action_save)

        // A time typed in earlier reads in hours and minutes.
        composeRule.onNodeWithText(string(R.string.reminder_hours_minutes_before, 1, 35))
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText(string(R.string.reminder_other)).performScrollTo().performClick()
        composeRule.onNodeWithText(save).assertIsNotEnabled()

        composeRule.onNode(hasSetTextAction()).performTextInput("0")
        composeRule.onNodeWithText(string(R.string.reminder_other_invalid, 1, 1440)).assertIsDisplayed()
        composeRule.onNodeWithText(save).assertIsNotEnabled()
        assertEquals(null, chosen)

        composeRule.onNode(hasSetTextAction()).performTextReplacement("45")
        composeRule.onNodeWithText(save).assertIsEnabled().performClick()
        assertEquals(ReminderLead(45), chosen)
    }

    @Test
    fun blockedPeopleCanBeUnblockedByName() {
        var unblocked: String? = null
        composeRule.setContent {
            ReconveneTheme {
                BlockedPeopleContent(
                    uiState = BlockedPeopleUiState(signedIn = true, blocked = listOf(PodMember("ana", "Ana"), PodMember("ben", "Ben"))),
                    onBack = {},
                    onUnblock = { unblocked = it },
                )
            }
        }

        composeRule.onNodeWithText("Ana").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Unblock Ben").performClick()
        assertEquals("ben", unblocked)
    }

    @Test
    fun anOpenChoiceSurvivesRotation() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            ReconveneTheme {
                ProfileContent(uiState = ProfileUiState(isAvailable = true, user = terrier), onSignIn = {}, onSignOut = {})
            }
        }
        composeRule.onNodeWithText(string(R.string.profile_appearance)).performScrollTo().performClick()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText(string(R.string.appearance_dark)).assertIsDisplayed()
    }

    @Test
    fun deletingAnAccountSaysWhatGoesBeforeItHappens() {
        var deletes = 0
        composeRule.setContent {
            ReconveneTheme {
                ProfileContent(
                    uiState = ProfileUiState(isAvailable = true, user = terrier),
                    onSignIn = {},
                    onSignOut = {},
                    actions = ProfileActions(onDeleteAccount = { deletes++ }),
                )
            }
        }

        composeRule.onNodeWithText(string(R.string.delete_account)).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.delete_account_messages)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()
        assertEquals(0, deletes)

        composeRule.onNodeWithText(string(R.string.delete_account)).performClick()
        composeRule.onNode(hasText(string(R.string.delete_account)) and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, deletes)
    }

    @Test
    fun aReviewerSignsInWithEmailAndPassword() {
        var sent: Pair<String, String>? = null
        composeRule.setContent {
            ReconveneTheme {
                ProfileContent(
                    uiState = ProfileUiState(isAvailable = true),
                    onSignIn = {},
                    onSignOut = {},
                    actions = ProfileActions(onReviewerSignIn = { email, password -> sent = email to password }),
                )
            }
        }

        composeRule.onNodeWithText(string(R.string.reviewer_sign_in)).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.action_sign_in)).assertIsNotEnabled()
        composeRule.onNodeWithText(string(R.string.reviewer_email)).performTextInput("review@example.com")
        composeRule.onNodeWithText(string(R.string.reviewer_password)).performTextInput("secret")
        composeRule.onNodeWithText(string(R.string.action_sign_in)).performClick()

        assertEquals("review@example.com" to "secret", sent)
    }
}
