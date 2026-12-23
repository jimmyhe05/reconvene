package com.reconvene.ui.discover

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reconvene.R
import com.reconvene.data.model.PodMode
import com.reconvene.data.remote.samplePods
import com.reconvene.ui.components.EmptyState
import com.reconvene.ui.pod.PodMessage
import com.reconvene.ui.theme.ReconveneTheme
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun DiscoverScreen(
    onCreatePod: () -> Unit,
    onSignIn: () -> Unit,
    onOpenPod: (podId: String, walkMinutes: Int?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DiscoverViewModel = viewModel(factory = DiscoverViewModel.Factory),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    // The search field owns its text, so typing never waits on the ViewModel; each change is passed on.
    val search = rememberTextFieldState()
    LaunchedEffect(search) {
        snapshotFlow { search.text.toString() }.collect { query -> viewModel.updateFilter { it.copy(query = query) } }
    }
    // Location is asked for here, the moment someone taps Nearest first, never at startup.
    val context = LocalContext.current
    val askForLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) {
            viewModel.findNearby(precise = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true)
        } else {
            viewModel.locationDenied()
        }
    }
    LifecycleStartEffect(viewModel) {
        viewModel.shown()
        onStopOrDispose {}
    }
    // Coming back from Settings with location, or Precise location, now allowed.
    LifecycleResumeEffect(Unit) {
        if (hasLocationPermission(context)) viewModel.locationAllowed(precise = hasPreciseLocation(context))
        onPauseOrDispose {}
    }
    val nearby = (uiState as? DiscoverUiState.Content)?.nearby ?: Nearby.OFF
    DiscoverContent(
        uiState = uiState,
        actions = PodListActions(
            onRetry = viewModel::retry,
            onRefresh = viewModel::refresh,
            onCreatePod = onCreatePod,
            onSignIn = onSignIn,
            onOpenPod = { podId -> onOpenPod(podId, (uiState as? DiscoverUiState.Content)?.walkMinutes?.get(podId)) },
            onJoin = viewModel::join,
            onLeave = viewModel::leave,
            onUndoLeave = viewModel::undoLeave,
            onCancel = viewModel::cancel,
            onFilterChange = viewModel::updateFilter,
            onClearFilter = viewModel::clearFilter,
            // Once location has been denied twice, Android stops asking, so Settings is the only way back.
            onOpenAppSettings = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            },
            onNearestFirst = {
                when {
                    nearby != Nearby.OFF -> viewModel.stopNearby()
                    hasLocationPermission(context) -> viewModel.findNearby(precise = hasPreciseLocation(context))
                    else -> askForLocation.launch(LOCATION_PERMISSIONS)
                }
            },
        ),
        search = search,
        message = message,
        onMessageShown = viewModel::messageShown,
        isRefreshing = isRefreshing,
        modifier = modifier,
    )
}

data class PodListActions(
    val onRetry: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onCreatePod: () -> Unit = {},
    val onSignIn: () -> Unit = {},
    val onOpenPod: (podId: String) -> Unit = {},
    val onJoin: (podId: String) -> Unit = {},
    val onLeave: (podId: String) -> Unit = {},
    val onUndoLeave: () -> Unit = {},
    val onCancel: (podId: String) -> Unit = {},
    val onFilterChange: (change: (PodFilter) -> PodFilter) -> Unit = {},
    val onClearFilter: () -> Unit = {},
    val onNearestFirst: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
)

// Fine for walking times between buildings; the system dialog still lets people share only an
// approximate location.
private val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private fun hasLocationPermission(context: Context): Boolean = LOCATION_PERMISSIONS.any {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

// Fine means Precise location; with only coarse, Android gives an approximate one.
private fun hasPreciseLocation(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

@Composable
fun DiscoverContent(
    uiState: DiscoverUiState,
    actions: PodListActions,
    modifier: Modifier = Modifier,
    search: TextFieldState = rememberTextFieldState(),
    message: PodMessage? = null,
    onMessageShown: () -> Unit = {},
    isRefreshing: Boolean = false,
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
            if (result == SnackbarResult.ActionPerformed) {
                when (message) {
                    PodMessage.LOCATION_DENIED, PodMessage.LOCATION_APPROXIMATE -> actions.onOpenAppSettings()
                    PodMessage.LOCATION_UNAVAILABLE -> actions.onNearestFirst()
                    PodMessage.LEFT -> actions.onUndoLeave()
                    else -> Unit
                }
            }
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        // Pods are only readable once signed in, so there's nothing to refresh before that.
        if (uiState == DiscoverUiState.SignedOut) {
            PodList(uiState = uiState, actions = actions, search = search, canRefresh = false)
        } else {
            PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = actions.onRefresh) {
                PodList(uiState = uiState, actions = actions, search = search, canRefresh = true)
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp),
        )
    }
}

// The title, with Create pod beside it once the user can make one. On a narrow phone with large
// text the button goes under the title instead of squeezing it.
@Composable
private fun TitleRow(showCreate: Boolean, onCreatePod: () -> Unit, onRefresh: (() -> Unit)?) {
    val refreshLabel = stringResource(R.string.discover_refresh)
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.discover_title),
            style = MaterialTheme.typography.displaySmall,
            // Pull to refresh is a gesture, so screen readers and switches get it as an action here.
            modifier = Modifier.semantics {
                heading()
                if (onRefresh != null) {
                    customActions = listOf(CustomAccessibilityAction(refreshLabel) { onRefresh(); true })
                }
            },
        )
        if (showCreate) {
            Button(shape = MaterialTheme.shapes.small, onClick = onCreatePod, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ic_plus), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_create_pod))
            }
        }
    }
}

@Composable
private fun PodList(uiState: DiscoverUiState, actions: PodListActions, search: TextFieldState, canRefresh: Boolean) {
    val loadingLabel = stringResource(R.string.discover_loading)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 24.dp),
    ) {
        item(key = "title") {
            TitleRow(
                showCreate = uiState != DiscoverUiState.SignedOut,
                onCreatePod = actions.onCreatePod,
                onRefresh = actions.onRefresh.takeIf { canRefresh },
            )
        }
        when (uiState) {
            DiscoverUiState.Loading -> item(key = "loading") {
                Column(
                    modifier = Modifier.clearAndSetSemantics { contentDescription = loadingLabel },
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PodCardPlaceholder()
                    PodCardPlaceholder()
                }
            }
            DiscoverUiState.Empty -> item(key = "empty") {
                EmptyState(
                    icon = R.drawable.ic_compass,
                    title = stringResource(R.string.discover_empty_title),
                    body = stringResource(R.string.discover_empty_body),
                    action = {
                        Button(shape = MaterialTheme.shapes.small, onClick = actions.onCreatePod) {
                            Text(stringResource(R.string.action_create_pod))
                        }
                    },
                )
            }
            DiscoverUiState.Error -> item(key = "error") {
                EmptyState(
                    icon = R.drawable.ic_alert,
                    title = stringResource(R.string.discover_error_title),
                    body = stringResource(R.string.discover_error_body),
                    action = {
                        FilledTonalButton(shape = MaterialTheme.shapes.small, onClick = actions.onRetry) {
                            Text(stringResource(R.string.action_retry))
                        }
                    },
                )
            }
            DiscoverUiState.SignedOut -> item(key = "signed-out") {
                EmptyState(
                    icon = R.drawable.ic_user,
                    title = stringResource(R.string.discover_signed_out_title),
                    body = stringResource(R.string.discover_signed_out_body),
                    action = {
                        Button(shape = MaterialTheme.shapes.small, onClick = actions.onSignIn) {
                            Text(stringResource(R.string.action_sign_in))
                        }
                    },
                )
            }
            is DiscoverUiState.Content -> {
                if (uiState.outOfDate) {
                    item(key = "out-of-date") { OutOfDateNotice(actions.onRetry) }
                }
                item(key = "search") { SearchField(search) }
                item(key = "filters") {
                    Box(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                        FilterChips(uiState.filter, actions.onFilterChange, uiState.nearby, actions.onNearestFirst)
                    }
                }
                if (uiState.filter.isActive && uiState.podCount > 0) {
                    item(key = "match-count") { MatchCount(uiState.podCount) }
                }
                if (uiState.podCount == 0) {
                    // With only My pods on, nothing matching means they haven't joined any yet.
                    val onlyMine = uiState.filter == PodFilter(mine = true)
                    item(key = "no-matches") {
                        EmptyState(
                            icon = R.drawable.ic_search,
                            title = stringResource(if (onlyMine) R.string.discover_no_mine_title else R.string.discover_no_matches_title),
                            body = stringResource(if (onlyMine) R.string.discover_no_mine_body else R.string.discover_no_matches_body),
                            action = {
                                OutlinedButton(
                                    shape = MaterialTheme.shapes.small,
                                    onClick = {
                                        search.clearText()
                                        actions.onClearFilter()
                                    },
                                ) {
                                    Text(stringResource(if (onlyMine) R.string.action_show_all_pods else R.string.action_clear_filters))
                                }
                            },
                        )
                    }
                }
                val today = uiState.now.atZone(ZoneId.systemDefault()).toLocalDate()
                uiState.sections.forEach { section ->
                    item(key = "section-${section.heading}") { SectionHeader(section, today) }
                    items(section.pods, key = { it.id }) { pod ->
                        PodCard(
                            pod = pod,
                            now = uiState.now,
                            viewerUid = uiState.viewerUid,
                            isBusy = pod.id in uiState.busyPodIds,
                            onJoin = { actions.onJoin(pod.id) },
                            onLeave = { actions.onLeave(pod.id) },
                            onCancel = { actions.onCancel(pod.id) },
                            onOpen = { actions.onOpenPod(pod.id) },
                            walkMinutes = uiState.walkMinutes[pod.id],
                        )
                    }
                }
            }
        }
    }
}

// Shown when the server couldn't be reached but pods saved on the phone can still be listed.
@Composable
private fun OutOfDateNotice(onRetry: () -> Unit) {
    val colors = ReconveneTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
            .padding(start = 12.dp, end = 4.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(painterResource(R.drawable.ic_alert), contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(18.dp))
        Text(
            text = stringResource(R.string.discover_out_of_date),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp),
        )
        TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
    }
}

@Composable
private fun SearchField(state: TextFieldState) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        state = state,
        label = { Text(stringResource(R.string.discover_search)) },
        placeholder = { Text(stringResource(R.string.discover_search_placeholder)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = if (state.text.isNotEmpty()) {
            {
                IconButton(onClick = { state.clearText() }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.discover_search_clear))
                }
            }
        } else {
            null
        },
        inputTransformation = InputTransformation.maxLength(SEARCH_MAX),
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // The list already updates as you type, so Search only puts the keyboard away.
        onKeyboardAction = { keyboard?.hide() },
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    )
}

// Each chip flips its own part of the newest filter, so quick taps can't undo each other.
// The chips wrap onto more lines instead of scrolling sideways, so none are hidden off screen.
@Composable
private fun FilterChips(
    filter: PodFilter,
    onFilterChange: ((PodFilter) -> PodFilter) -> Unit,
    nearby: Nearby,
    onNearestFirst: () -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterToggle(stringResource(R.string.discover_filter_open_spots), filter.openSpots) {
            onFilterChange { it.copy(openSpots = !it.openSpots) }
        }
        FilterToggle(stringResource(R.string.day_today), filter.today) {
            onFilterChange { it.copy(today = !it.today) }
        }
        FilterToggle(stringResource(R.string.discover_filter_mine), filter.mine) {
            onFilterChange { it.copy(mine = !it.mine) }
        }
        PodMode.entries.forEach { mode ->
            FilterToggle(stringResource(mode.labelRes), mode in filter.modes) {
                onFilterChange { it.withMode(mode, on = mode !in it.modes) }
            }
        }
        FilterToggle(
            label = stringResource(if (nearby == Nearby.LOCATING) R.string.nearby_locating else R.string.nearby_chip),
            selected = nearby != Nearby.OFF,
            onClick = onNearestFirst,
        )
    }
}

@Composable
private fun FilterToggle(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = ReconveneTheme.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        // Selected chips are filled with ink, like the main buttons. No checkmark: it widened the
        // chip and pushed the chips after it onto another row.
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.ink,
            selectedLabelColor = colors.canvas,
        ),
    )
}

@Composable
private fun MatchCount(count: Int) {
    Text(
        text = pluralStringResource(R.plurals.discover_match_count, count, count),
        style = MaterialTheme.typography.bodySmall,
        color = ReconveneTheme.colors.inkMuted,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

private const val SEARCH_MAX = 60

@Composable
private fun SectionHeader(section: PodSection, today: LocalDate) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 2.dp),
    ) {
        Text(
            text = sectionTitle(section.heading, today).uppercase(LocalConfiguration.current.locales[0]),
            style = MaterialTheme.typography.labelSmall,
            color = ReconveneTheme.colors.inkMuted,
            modifier = Modifier
                .weight(1f)
                .alignByBaseline()
                .semantics { heading() },
        )
        val count = section.pods.size
        Text(
            text = pluralStringResource(R.plurals.section_pod_count, count, count),
            style = MaterialTheme.typography.bodySmall,
            color = ReconveneTheme.colors.inkSubtle,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

@Composable
private fun sectionTitle(heading: SectionHeading, today: LocalDate): String = when (heading) {
    SectionHeading.NowAndSoon -> stringResource(R.string.section_now_and_soon)
    SectionHeading.LaterToday -> stringResource(R.string.section_later_today)
    SectionHeading.Tomorrow -> stringResource(R.string.day_tomorrow)
    is SectionHeading.Day -> dayLabel(heading.date, today)
}

private class DiscoverStateProvider : PreviewParameterProvider<DiscoverUiState> {
    private val clock = Clock.fixed(Instant.parse("2026-10-23T18:00:00Z"), ZoneId.of("America/New_York"))

    override val values = sequenceOf(
        DiscoverUiState.Content(
            sections = groupIntoSections(samplePods(clock), clock.instant(), clock.zone),
            now = clock.instant(),
        ),
        DiscoverUiState.Content(sections = emptyList(), now = clock.instant(), filter = PodFilter(query = "physics")),
        DiscoverUiState.Loading,
        DiscoverUiState.Empty,
        DiscoverUiState.Error,
        DiscoverUiState.SignedOut,
    )
}

@Preview(showBackground = true, heightDp = 1400)
@Composable
private fun DiscoverContentPreview(
    @PreviewParameter(DiscoverStateProvider::class) uiState: DiscoverUiState,
) {
    ReconveneTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            DiscoverContent(uiState = uiState, actions = PodListActions())
        }
    }
}
