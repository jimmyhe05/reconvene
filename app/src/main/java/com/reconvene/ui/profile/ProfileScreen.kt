package com.reconvene.ui.profile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reconvene.R
import com.reconvene.data.auth.SignedInUser
import com.reconvene.data.reminders.ReminderNotifications
import com.reconvene.data.settings.Appearance
import com.reconvene.data.settings.REMINDER_LEAD_MINUTES
import com.reconvene.data.settings.ReminderLead
import com.reconvene.data.settings.parseReminderMinutes
import com.reconvene.ui.discover.PodCard
import com.reconvene.ui.theme.ReconveneTheme
import com.reconvene.ui.theme.TimeStyles
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    onOpenPod: (podId: String) -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenSafety: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProfileViewModel = viewModel(factory = ProfileViewModel.Factory),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Turning reminders on asks for permission to notify (Android 13 and up). The choice is saved only
    // if the app can notify; otherwise Profile says where to turn notifications on.
    // The minutes waiting on the answer, kept as a number so it survives rotation.
    var askingFor by rememberSaveable { mutableStateOf<Int?>(null) }
    var remindersBlocked by rememberSaveable { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val minutes = askingFor
        askingFor = null
        if (granted && minutes != null) viewModel.setReminderLead(ReminderLead(minutes)) else remindersBlocked = true
    }
    val onReminderChange: (ReminderLead) -> Unit = { lead ->
        remindersBlocked = false
        when {
            lead == ReminderLead.OFF || ReminderNotifications.canNotify(context) -> viewModel.setReminderLead(lead)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED -> {
                askingFor = lead.minutes
                askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            // Allowed, but notifications for the app are switched off in the phone's settings.
            else -> remindersBlocked = true
        }
    }
    ProfileContent(
        uiState = uiState,
        onSignIn = {
            scope.launch {
                viewModel.signIn { requestBuGoogleIdToken(context, viewModel.googleWebClientId) }
            }
        },
        onSignOut = viewModel::signOut,
        modifier = modifier,
        remindersBlocked = remindersBlocked,
        actions = ProfileActions(
            onOpenPod = onOpenPod,
            onOpenBlocked = onOpenBlocked,
            onOpenSafety = onOpenSafety,
            onAppearanceChange = viewModel::setAppearance,
            onReminderChange = onReminderChange,
            onOpenNotificationSettings = {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            },
        ),
    )
}

class ProfileActions(
    val onOpenPod: (podId: String) -> Unit = {},
    val onOpenBlocked: () -> Unit = {},
    val onOpenSafety: () -> Unit = {},
    val onAppearanceChange: (Appearance) -> Unit = {},
    val onReminderChange: (ReminderLead) -> Unit = {},
    val onOpenNotificationSettings: () -> Unit = {},
)

@Composable
fun ProfileContent(
    uiState: ProfileUiState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    remindersBlocked: Boolean = false,
    actions: ProfileActions = ProfileActions(),
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 24.dp),
    ) {
        Text(
            text = stringResource(R.string.nav_profile),
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier
                .padding(bottom = 18.dp)
                .semantics { heading() },
        )
        val user = uiState.user
        if (user != null) {
            SignedIn(user, uiState, remindersBlocked, onSignOut, actions)
        } else {
            SignedOut(uiState, onSignIn)
        }
    }
}

@Composable
private fun SignedIn(
    user: SignedInUser,
    uiState: ProfileUiState,
    remindersBlocked: Boolean,
    onSignOut: () -> Unit,
    actions: ProfileActions,
) {
    var choosingAppearance by rememberSaveable { mutableStateOf(false) }
    var choosingReminder by rememberSaveable { mutableStateOf(false) }
    Identity(user)
    Record(uiState.record)
    uiState.nextPod?.let { pod ->
        SectionLabel(R.string.profile_next_up)
        PodCard(pod = pod, now = uiState.now, onOpen = { actions.onOpenPod(pod.id) })
    }
    SectionLabel(R.string.profile_preferences)
    SettingRow(
        label = stringResource(R.string.profile_appearance),
        value = stringResource(uiState.appearance.labelRes),
        onClick = { choosingAppearance = true },
    )
    SettingRow(
        label = stringResource(R.string.profile_reminders),
        value = reminderLeadLabel(uiState.reminderLead),
        onClick = { choosingReminder = true },
    )
    if (remindersBlocked) {
        Text(
            text = stringResource(R.string.profile_reminders_blocked),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier
                .padding(top = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        // Once Android stops showing the permission dialog, Settings is the only way to turn them on.
        TextButton(onClick = actions.onOpenNotificationSettings) {
            Text(stringResource(R.string.nearby_open_settings))
        }
    }
    SectionLabel(R.string.profile_safety)
    SettingRow(
        label = stringResource(R.string.blocked_title),
        value = uiState.blockedCount.takeIf { it > 0 }?.toString(),
        onClick = actions.onOpenBlocked,
    )
    SettingRow(label = stringResource(R.string.safety_title), value = null, onClick = actions.onOpenSafety)
    OutlinedButton(
        onClick = onSignOut,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, ReconveneTheme.colors.ink),
        modifier = Modifier
            .padding(top = 24.dp)
            .heightIn(min = 48.dp),
    ) {
        Text(stringResource(R.string.profile_sign_out))
    }
    if (choosingAppearance) {
        ChoiceDialog(
            title = stringResource(R.string.profile_appearance),
            options = Appearance.entries,
            current = uiState.appearance,
            label = { it.labelRes },
            onChoose = {
                actions.onAppearanceChange(it)
                choosingAppearance = false
            },
            onDismiss = { choosingAppearance = false },
        )
    }
    if (choosingReminder) {
        ReminderDialog(
            current = uiState.reminderLead,
            onChoose = { lead ->
                actions.onReminderChange(lead)
                choosingReminder = false
            },
            onDismiss = { choosingReminder = false },
        )
    }
}

// Initials in an ink square, then name, email and the BU check.
@Composable
private fun Identity(user: SignedInUser) {
    val colors = ReconveneTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(colors.ink, MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initials(user),
                style = MaterialTheme.typography.titleLarge,
                color = colors.canvas,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            user.displayName?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
            Text(user.email, style = MaterialTheme.typography.bodyMedium, color = colors.inkMuted)
            // Shown only for a Google account Firebase reports as verified and @bu.edu.
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.profile_bu_verified).uppercase(LocalConfiguration.current.locales[0]),
                    style = TimeStyles.meta,
                    color = colors.inkMuted,
                )
            }
        }
    }
}

// Three numbers between hairlines: pods, hours, groups this semester.
@Composable
private fun Record(record: SemesterRecord) {
    val colors = ReconveneTheme.colors
    val hours = record.timeInPods.hoursText()
    val summary = stringResource(
        R.string.profile_record_summary,
        pluralStringResource(R.plurals.profile_record_pods, record.pods, record.pods),
        pluralStringResource(R.plurals.profile_record_hours, if (hours == "1") 1 else 2, hours),
        pluralStringResource(R.plurals.profile_record_groups, record.groups, record.groups),
    )
    Column(Modifier.padding(top = 20.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .height(IntrinsicSize.Min)
                .clearAndSetSemantics { contentDescription = summary },
        ) {
            Stat(record.pods.toString(), R.string.profile_stat_pods, Modifier.weight(1f))
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Stat(hours, R.string.profile_stat_hours, Modifier.weight(1f).padding(start = 14.dp))
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Stat(record.groups.toString(), R.string.profile_stat_groups, Modifier.weight(1f).padding(start = 14.dp))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        // What the numbers count, since "hours" could read as time actually spent there.
        val explained = stringResource(R.string.profile_record_explained)
        Text(
            text = if (record.hosted > 0) {
                explained + " " + pluralStringResource(R.plurals.profile_hosted, record.hosted, record.hosted)
            } else {
                explained
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun Stat(value: String, label: Int, modifier: Modifier) {
    Column(modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = TimeStyles.start.copy(fontSize = MaterialTheme.typography.headlineSmall.fontSize))
        Text(
            text = stringResource(label).uppercase(LocalConfiguration.current.locales[0]),
            style = TimeStyles.meta,
            color = ReconveneTheme.colors.inkMuted,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = TimeStyles.meta.fontSize),
        )
    }
}

@Composable
private fun SectionLabel(text: Int) {
    Text(
        text = stringResource(text).uppercase(LocalConfiguration.current.locales[0]),
        style = MaterialTheme.typography.labelSmall,
        color = ReconveneTheme.colors.inkMuted,
        modifier = Modifier
            .padding(top = 22.dp, bottom = 2.dp)
            .semantics { heading() },
    )
}

// A label, its current value and a chevron; the whole row is the button.
@Composable
private fun SettingRow(label: String, value: String?, onClick: () -> Unit) {
    val colors = ReconveneTheme.colors
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                value?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.inkMuted) }
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

// One choice from a short list, as radio buttons.
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    current: T,
    label: (T) -> Int,
    onChoose: (T) -> Unit,
    onDismiss: () -> Unit,
    message: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                message?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                options.forEach { option ->
                    RadioRow(text = stringResource(label(option)), selected = option == current, onClick = { onChoose(option) })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

// Off, the presets, and the current time too when it was typed in earlier, shortest first. Other
// opens a field for any number of minutes, saved with Save (or Done on the keyboard) once it's valid.
@Composable
private fun ReminderDialog(current: ReminderLead, onChoose: (ReminderLead) -> Unit, onDismiss: () -> Unit) {
    val options = mutableListOf(ReminderLead.OFF)
    options.addAll(ReminderLead.PRESETS)
    if (current !in options) options.add(current)
    options.sortBy { option -> option.minutes }
    var typing by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    val typedMinutes = parseReminderMinutes(typed)
    val saveTyped = {
        if (typedMinutes != null) onChoose(ReminderLead(typedMinutes))
    }
    val field = remember { FocusRequester() }
    LaunchedEffect(typing) {
        if (typing) field.requestFocus()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_reminders)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.profile_reminders_explained),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Column(Modifier.selectableGroup()) {
                    options.forEach { option ->
                        RadioRow(
                            text = reminderLeadLabel(option),
                            selected = !typing && option == current,
                            onClick = { onChoose(option) },
                        )
                    }
                    RadioRow(text = stringResource(R.string.reminder_other), selected = typing, onClick = { typing = true })
                }
                if (typing) {
                    val showError = typed.isNotBlank() && typedMinutes == null
                    val first = REMINDER_LEAD_MINUTES.first
                    val last = REMINDER_LEAD_MINUTES.last
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { text -> typed = text },
                        label = { Text(stringResource(R.string.reminder_other_field)) },
                        supportingText = {
                            if (showError) {
                                Text(stringResource(R.string.reminder_other_invalid, first, last))
                            } else {
                                Text(stringResource(R.string.reminder_other_hint, first, last))
                            }
                        },
                        isError = showError,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { saveTyped() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .focusRequester(field),
                    )
                }
            }
        },
        confirmButton = {
            if (typing) {
                TextButton(onClick = saveTyped, enabled = typedMinutes != null) { Text(stringResource(R.string.action_save)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
        dismissButton = {
            if (typing) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

@Composable
private fun RadioRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text = text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

// "10 min before", "1 hour before", "1 h 30 min before" or "Off".
@Composable
private fun reminderLeadLabel(lead: ReminderLead): String {
    val minutes = lead.minutes
    if (minutes <= 0) return stringResource(R.string.reminder_off)
    if (minutes < 60) return pluralStringResource(R.plurals.reminder_minutes_before, minutes, minutes)
    val hours = minutes / 60
    val rest = minutes % 60
    if (rest == 0) return pluralStringResource(R.plurals.reminder_hours_before, hours, hours)
    return stringResource(R.string.reminder_hours_minutes_before, hours, rest)
}

private val Appearance.labelRes: Int
    get() = when (this) {
        Appearance.SYSTEM -> R.string.appearance_system
        Appearance.LIGHT -> R.string.appearance_light
        Appearance.DARK -> R.string.appearance_dark
    }

// First letters of the first two words of the name, or of the email when there's no name.
private fun initials(user: SignedInUser): String {
    val words = user.displayName?.split(" ")?.filter { it.isNotBlank() }.orEmpty()
    val letters = if (words.isNotEmpty()) words.take(2).map { it.first() } else listOf(user.email.first())
    return letters.joinToString("").uppercase()
}

@Composable
private fun SignedOut(uiState: ProfileUiState, onSignIn: () -> Unit) {
    Text(stringResource(R.string.profile_sign_in_intro), style = MaterialTheme.typography.titleMedium)
    if (!uiState.isAvailable) {
        Text(
            text = stringResource(R.string.profile_sign_in_unavailable),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        return
    }
    Button(
        onClick = onSignIn,
        enabled = !uiState.isSigningIn,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .padding(top = 20.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        if (uiState.isSigningIn) {
            val signingIn = stringResource(R.string.profile_signing_in)
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp).semantics { contentDescription = signingIn },
                strokeWidth = 2.dp,
            )
        } else {
            Text(stringResource(R.string.profile_sign_in))
        }
    }
    // Google's own "add account" screen, which the app can't change, takes "name" as name@gmail.com.
    Text(
        text = stringResource(R.string.profile_sign_in_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp),
    )
    val error = when (uiState.error) {
        SignInError.NOT_BU_ACCOUNT -> stringResource(R.string.profile_error_not_bu)
        SignInError.NO_BU_ACCOUNT -> stringResource(R.string.profile_error_no_bu_account)
        SignInError.FAILED -> stringResource(R.string.profile_error_failed)
        null -> null
    }
    if (error != null) {
        Text(
            text = error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .padding(top = 10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    SectionLabel(R.string.profile_why_bu)
    NumberedLine(1, R.string.profile_why_verified)
    NumberedLine(2, R.string.safety_public)
    NumberedLine(3, R.string.safety_name_only)
}
