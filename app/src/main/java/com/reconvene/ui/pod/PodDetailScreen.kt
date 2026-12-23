package com.reconvene.ui.pod

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reconvene.R
import com.reconvene.data.location.mapLink
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.data.remote.samplePods
import com.reconvene.ui.components.EmptyState
import com.reconvene.ui.components.Initials
import com.reconvene.ui.components.Tag
import com.reconvene.ui.discover.PodBadges
import com.reconvene.ui.discover.hintRes
import com.reconvene.ui.discover.labelRes
import com.reconvene.ui.discover.podTimeText
import com.reconvene.ui.group.BlockDialog
import com.reconvene.ui.group.ReportDialog
import com.reconvene.ui.theme.ReconveneTheme
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@Composable
fun PodDetailScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenGroup: (groupId: String) -> Unit = {},
    viewModel: PodDetailViewModel = viewModel(factory = PodDetailViewModel.Factory),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    PodDetailContent(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::retry,
        onJoin = viewModel::join,
        onLeave = viewModel::leave,
        onUndoLeave = viewModel::undoLeave,
        onCancel = viewModel::cancel,
        onKeep = viewModel::keep,
        onSetQuickState = viewModel::setQuickState,
        onSaveNote = viewModel::setHostNote,
        onStartTimer = viewModel::startTimer,
        onStopTimer = viewModel::stopTimer,
        onReport = viewModel::report,
        onBlock = viewModel::block,
        currentTime = viewModel::currentTime,
        onOpenMaps = { pod ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pod.mapLink())))
            } catch (e: ActivityNotFoundException) {
                viewModel.mapUnavailable()
            }
        },
        onAddToCalendar = { pod, place ->
            try {
                context.startActivity(calendarIntent(pod, place))
            } catch (e: ActivityNotFoundException) {
                viewModel.calendarUnavailable()
            }
        },
        message = message,
        onMessageShown = viewModel::messageShown,
        modifier = modifier,
        onOpenGroup = onOpenGroup,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodDetailContent(
    uiState: PodDetailUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    onJoin: () -> Unit = {},
    onLeave: () -> Unit = {},
    onUndoLeave: () -> Unit = {},
    onCancel: () -> Unit = {},
    onKeep: (name: String) -> Unit = {},
    onSetQuickState: (QuickState?) -> Unit = {},
    onSaveNote: (String) -> Unit = {},
    onStartTimer: (TimerKind, Int) -> Unit = { _, _ -> },
    onStopTimer: () -> Unit = {},
    onReport: (ReportReason) -> Unit = {},
    onBlock: (uid: String) -> Unit = {},
    // What the focus timer counts down from; the app passes its clock so tests can fix it.
    currentTime: () -> Instant = { Instant.now() },
    onOpenMaps: (Pod) -> Unit = {},
    onAddToCalendar: (pod: Pod, place: String) -> Unit = { _, _ -> },
    message: PodMessage? = null,
    onMessageShown: () -> Unit = {},
    onOpenGroup: (groupId: String) -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val messageText = message?.let { stringResource(it.textRes) }
    val actionText = message?.actionRes?.let { stringResource(it) }
    LaunchedEffect(message) {
        if (message != null && messageText != null) {
            val result = snackbarHostState.showSnackbar(
                message = messageText,
                actionLabel = actionText,
                withDismissAction = actionText != null,
                duration = message.duration,
            )
            onMessageShown()
            if (result == SnackbarResult.ActionPerformed && message == PodMessage.LEFT) onUndoLeave()
        }
    }
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.pod_detail_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                }
            },
        )
        Box(modifier = Modifier.weight(1f)) {
            when (uiState) {
                PodDetailUiState.Loading -> Loading()
                PodDetailUiState.Error -> CenteredState {
                    EmptyState(
                        icon = R.drawable.ic_alert,
                        title = stringResource(R.string.pod_detail_error_title),
                        body = stringResource(R.string.discover_error_body),
                        action = {
                            FilledTonalButton(shape = MaterialTheme.shapes.small, onClick = onRetry) {
                                Text(stringResource(R.string.action_retry))
                            }
                        },
                    )
                }
                is PodDetailUiState.Gone -> CenteredState {
                    EmptyState(
                        icon = R.drawable.ic_calendar,
                        title = stringResource(
                            if (uiState.canceledByYou) R.string.pod_detail_canceled_title else R.string.pod_detail_gone_title,
                        ),
                        body = stringResource(
                            if (uiState.canceledByYou) R.string.pod_detail_canceled_body else R.string.pod_detail_gone_body,
                        ),
                        action = {
                            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = onBack) {
                                Text(stringResource(R.string.pod_detail_back))
                            }
                        },
                    )
                }
                is PodDetailUiState.Content -> PodDetails(
                    uiState = uiState,
                    onJoin = onJoin,
                    onLeave = onLeave,
                    onCancel = onCancel,
                    onKeep = onKeep,
                    onSetQuickState = onSetQuickState,
                    onSaveNote = onSaveNote,
                    timer = TimerActions(onStartTimer, onStopTimer, currentTime),
                    onReport = onReport,
                    onBlock = onBlock,
                    onOpenGroup = onOpenGroup,
                    onOpenMaps = { onOpenMaps(uiState.pod) },
                    onAddToCalendar = { place -> onAddToCalendar(uiState.pod, place) },
                )
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
        }
    }
}

@Composable
private fun Loading() {
    val label = stringResource(R.string.pod_detail_loading)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun CenteredState(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

// The details scroll, and the buttons stay pinned below them so Join is always in reach.
@Composable
private fun PodDetails(
    uiState: PodDetailUiState.Content,
    onJoin: () -> Unit,
    onLeave: () -> Unit,
    onCancel: () -> Unit,
    onKeep: (name: String) -> Unit,
    onSetQuickState: (QuickState?) -> Unit,
    onSaveNote: (String) -> Unit,
    timer: TimerActions,
    onReport: (ReportReason) -> Unit,
    onBlock: (uid: String) -> Unit,
    onOpenGroup: (groupId: String) -> Unit,
    onOpenMaps: () -> Unit,
    onAddToCalendar: (place: String) -> Unit,
) {
    val pod = uiState.pod
    val place = stringResource(R.string.pod_place, pod.building, pod.meetingPoint)
    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    pod.course?.let { Tag(it) }
                    PodBadges(pod, uiState.now)
                }
                Text(
                    text = pod.title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Detail(stringResource(R.string.pod_detail_when), podTimeText(pod, uiState.now, withEnd = true))
                    if (uiState.canAddToCalendar) {
                        IconTextButton(R.drawable.ic_calendar, stringResource(R.string.pod_detail_add_calendar)) {
                            onAddToCalendar(place)
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Detail(
                        label = stringResource(R.string.pod_detail_where),
                        value = uiState.walkMinutes?.let { stringResource(R.string.pod_place_walk, place, it) } ?: place,
                    )
                    IconTextButton(R.drawable.ic_pin, stringResource(R.string.pod_detail_open_maps), onOpenMaps)
                }
                Detail(
                    label = stringResource(R.string.pod_detail_vibe),
                    value = stringResource(pod.mode.labelRes),
                    hint = stringResource(pod.mode.hintRes),
                )
                uiState.fromGroup?.let { FromGroupDetail(it, onOpenGroup) }
            }
            HostNoteSection(pod, canEdit = uiState.canEditNote, isBusy = uiState.isBusy, onSave = onSaveNote)
            if (uiState.showsTimer) {
                FocusTimerSection(
                    timer = pod.timer,
                    canRun = uiState.canRunTimer,
                    isBusy = uiState.isBusy,
                    currentTime = timer.currentTime,
                    onStart = timer.onStart,
                    onStop = timer.onStop,
                )
            }
            WhoIsGoing(uiState, onSetQuickState, onBlock)
            if (uiState.keep != KeepOption.HIDDEN) {
                KeepGroupSection(pod, isKeeping = uiState.keep == KeepOption.KEEPING, onKeep = onKeep)
            }
            if (uiState.canReport) ReportPod(pod.hostName, isBusy = uiState.isBusy, onReport = onReport)
        }
        if (uiState.viewerUid != null) {
            HorizontalDivider()
            Box(Modifier.padding(16.dp)) {
                PodActions(pod, uiState.now, uiState.viewerUid, uiState.isBusy, onJoin, onLeave, onCancel)
            }
        }
    }
}

// Last on the page and quiet: it's rarely needed, but always there.
@Composable
private fun ReportPod(hostName: String, isBusy: Boolean, onReport: (ReportReason) -> Unit) {
    var reporting by rememberSaveable { mutableStateOf(false) }
    TextButton(
        onClick = { reporting = true },
        enabled = !isBusy,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(stringResource(R.string.pod_report))
    }
    if (reporting) {
        ReportDialog(
            title = stringResource(R.string.pod_report_title),
            authorName = hostName,
            onReport = { reason ->
                reporting = false
                onReport(reason)
            },
            onDismiss = { reporting = false },
        )
    }
}

// Which group scheduled this pod. Its members can open the group; others only learn a group set it up.
@Composable
private fun FromGroupDetail(group: FromGroup, onOpenGroup: (groupId: String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Detail(
            label = stringResource(R.string.pod_detail_group),
            value = group.name?.let { stringResource(R.string.pod_detail_from_group, it) }
                ?: stringResource(R.string.pod_detail_from_a_group),
        )
        if (group.name != null) {
            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { onOpenGroup(group.id) }) {
                Text(stringResource(R.string.pod_detail_open_group))
            }
        }
    }
}

@Composable
private fun IconTextButton(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
    OutlinedButton(shape = MaterialTheme.shapes.small, onClick = onClick) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Text(text = text, modifier = Modifier.padding(start = ButtonDefaults.IconSpacing))
    }
}

@Composable
private fun Detail(label: String, value: String, hint: String? = null) {
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = ReconveneTheme.colors.inkMuted)
        Text(value, style = MaterialTheme.typography.bodyLarge)
        hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = ReconveneTheme.colors.inkMuted) }
    }
}

// Kept together so PodDetails doesn't take three more parameters.
private class TimerActions(
    val onStart: (TimerKind, Int) -> Unit,
    val onStop: () -> Unit,
    val currentTime: () -> Instant,
)

@Composable
private fun WhoIsGoing(
    uiState: PodDetailUiState.Content,
    onSetQuickState: (QuickState?) -> Unit,
    onBlock: (uid: String) -> Unit,
) {
    val pod = uiState.pod
    // Who's being blocked, by id, so the dialog survives rotation.
    var blockingUid by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.pod_detail_going),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Text(
                text = stringResource(R.string.pod_detail_going_count, pod.members.size, pod.capacity),
                style = MaterialTheme.typography.bodyMedium,
                color = ReconveneTheme.colors.inkMuted,
            )
        }
        if (uiState.canSetQuickState) QuickStateChips(uiState.myState, enabled = !uiState.isBusy, onSet = onSetQuickState)
        pod.members.forEach { member ->
            key(member.uid) {
                MemberRow(
                    member = member,
                    state = pod.stateOf(member.uid),
                    isHost = member.uid == pod.hostUid,
                    isYou = member.uid == uiState.viewerUid,
                    isBlocked = member.uid in uiState.blocked,
                    onBlock = if (uiState.canBlock(member.uid)) ({ blockingUid = member.uid }) else null,
                )
            }
        }
    }
    pod.members.firstOrNull { it.uid == blockingUid }?.let { member ->
        BlockDialog(
            authorName = member.name,
            onBlock = {
                blockingUid = null
                onBlock(member.uid)
            },
            onDismiss = { blockingUid = null },
        )
    }
}

@Composable
private fun MemberRow(
    member: PodMember,
    state: QuickState?,
    isHost: Boolean,
    isYou: Boolean,
    isBlocked: Boolean,
    // null hides the menu.
    onBlock: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Initials(member.name)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(member.name, style = MaterialTheme.typography.bodyLarge)
            state?.let { Tag(stringResource(it.labelRes), accent = it == QuickState.HERE) }
        }
        if (isYou) Tag(stringResource(R.string.pod_detail_you))
        if (isBlocked) Tag(stringResource(R.string.pod_detail_blocked))
        if (isHost) Tag(stringResource(R.string.pod_detail_host), accent = true)
        if (onBlock != null) MemberMenu(member.name, onBlock)
    }
}

// The same menu button as on a group message.
@Composable
private fun MemberMenu(name: String, onBlock: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.pod_member_options, name))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.group_block_name, name)) },
                onClick = {
                    open = false
                    onBlock()
                },
            )
        }
    }
}

private val previewClock = Clock.fixed(Instant.parse("2026-11-16T19:00:00Z"), ZoneId.of("America/New_York"))

private class PodDetailPreviewStates : PreviewParameterProvider<PodDetailUiState> {
    override val values = sequenceOf(
        PodDetailUiState.Content(samplePods(previewClock).first(), previewClock.instant(), viewerUid = "sample-maya"),
        PodDetailUiState.Content(
            samplePods(previewClock).first(),
            previewClock.instant(),
            viewerUid = "sample-priya",
            keep = KeepOption.AVAILABLE,
        ),
        PodDetailUiState.Gone(canceledByYou = true),
        PodDetailUiState.Error,
    )
}

@Preview(showBackground = true)
@Composable
private fun PodDetailPreview(@PreviewParameter(PodDetailPreviewStates::class) uiState: PodDetailUiState) {
    ReconveneTheme {
        // A Surface, like the app's Scaffold, so text gets the theme's color in dark mode.
        Surface(color = MaterialTheme.colorScheme.background) {
            PodDetailContent(uiState = uiState, onBack = {})
        }
    }
}
