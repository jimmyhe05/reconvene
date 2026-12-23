package com.reconvene.ui.discover

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reconvene.ReconveneApplication
import com.reconvene.data.auth.AuthRepository
import com.reconvene.data.auth.SignedInUser
import com.reconvene.data.auth.actingUser
import com.reconvene.data.location.GeoPoint
import com.reconvene.data.location.LocationRepository
import com.reconvene.data.location.UnavailableLocationRepository
import com.reconvene.data.location.isWalkableToCampus
import com.reconvene.data.location.walkingMinutesFrom
import com.reconvene.data.model.Pod
import com.reconvene.data.repository.GroupRepository
import com.reconvene.data.repository.PodRepository
import com.reconvene.ui.components.minuteTicks
import com.reconvene.ui.pod.PodActionRunner
import com.reconvene.ui.pod.PodMessage
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class DiscoverViewModel(
    private val podRepository: PodRepository,
    private val authRepository: AuthRepository,
    private val groupRepository: GroupRepository,
    private val clock: Clock,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    private val locationRepository: LocationRepository = UnavailableLocationRepository,
    // Recomputes the screen each minute (minuteTicks in the app), so times stay current while it's open.
    private val ticks: Flow<Unit> = flowOf(Unit),
) : ViewModel() {

    private val _uiState = MutableStateFlow<DiscoverUiState>(DiscoverUiState.Loading)
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    // Kept in saved state, so a search survives the app being closed in the background.
    private val filter: StateFlow<PodFilter> = savedStateHandle.getStateFlow(FILTER_KEY, PodFilter())

    private val actions = PodActionRunner(podRepository, viewModelScope)
    val message: StateFlow<PodMessage?> = actions.message

    private var viewer: SignedInUser? = null
    private var loadJob: Job? = null

    // When the pods were last asked for, or null while signed out.
    private var loadedAt: Instant? = null

    // Only in memory, and only while Nearest first is on. Never saved.
    private val here = MutableStateFlow<Located>(Located.Off)
    private var locateJob: Job? = null

    // True while the list is sorted by a location shared as approximate.
    private var fixIsApproximate = false

    init {
        // Reloads on sign-in and sign-out, since what the user may read depends on who they are.
        viewModelScope.launch {
            authRepository.actingUser()
                .distinctUntilChangedBy { it?.uid }
                .collect { user ->
                    viewer = user
                    loadPods()
                }
        }
    }

    // Keeps the saved pods on screen while it tries again, instead of going back to Loading.
    fun retry() = loadPods(keepList = true)

    // True from a pull to refresh until the server answers. The first load shows placeholders instead.
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // Pulling again while one is running is ignored, so only one reload is ever shown.
    fun refresh() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        loadPods(keepList = true, pulled = true)
    }

    // The screen calls this each time it comes into view, so pods other people just made show up without
    // pulling. At most once a minute, since every load counts toward Firebase's free reads.
    fun shown() {
        val last = loadedAt ?: return
        if (_isRefreshing.value || Duration.between(last, clock.instant()) < RELOAD_AFTER) return
        loadPods(keepList = true)
    }

    // Takes a change to the current filter, not a whole new one, so typing and tapping a chip
    // can't overwrite each other with an out-of-date copy.
    fun updateFilter(change: (PodFilter) -> PodFilter) {
        savedStateHandle[FILTER_KEY] = change(filter.value)
    }

    fun clearFilter() = updateFilter { PodFilter() }

    fun join(podId: String) {
        viewer?.let { actions.join(podId, it) }
    }

    fun leave(podId: String) {
        viewer?.let { actions.leave(podId, it) }
    }

    fun undoLeave() {
        viewer?.let { actions.undoLeave(it) }
    }

    fun cancel(podId: String) {
        viewer?.let { actions.cancel(podId, it) }
    }

    fun messageShown() = actions.messageShown()

    // The screen calls this once the location permission is granted. precise is false when only an
    // approximate location was shared, which Android can place a kilometer or two away: further
    // than most walks between buildings.
    fun findNearby(precise: Boolean = true) {
        clearLocationMessages(precise)
        if (here.value == Located.Finding) return
        here.value = Located.Finding
        locateJob = viewModelScope.launch {
            val point = try {
                locationRepository.currentLocation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val nearPoint = point?.takeIf { it.isWalkableToCampus() }
            here.value = nearPoint?.let { Located.At(it) } ?: Located.Off
            fixIsApproximate = nearPoint != null && !precise
            when {
                point == null -> actions.show(PodMessage.LOCATION_UNAVAILABLE)
                nearPoint == null -> actions.show(PodMessage.LOCATION_FAR)
                !precise -> actions.show(PodMessage.LOCATION_APPROXIMATE)
            }
        }
    }

    fun stopNearby() {
        locateJob?.cancel()
        here.value = Located.Off
    }

    fun locationDenied() = actions.show(PodMessage.LOCATION_DENIED)

    // After a trip to Settings. Once Precise is on, a list sorted by an approximate fix finds the
    // user again, so the walking times come from the precise location.
    fun locationAllowed(precise: Boolean = true) {
        clearLocationMessages(precise)
        if (precise && fixIsApproximate && here.value is Located.At) findNearby(precise = true)
    }

    // Takes down "Location isn't allowed" once it is, and the approximate warning once Precise is on.
    private fun clearLocationMessages(precise: Boolean) {
        val shown = message.value
        if (shown == PodMessage.LOCATION_DENIED || (precise && shown == PodMessage.LOCATION_APPROXIMATE)) {
            actions.messageShown()
        }
    }

    private fun loadPods(keepList: Boolean = false, pulled: Boolean = false) {
        loadJob?.cancel()
        val user = viewer
        if (user == null) {
            loadedAt = null
            _uiState.value = DiscoverUiState.SignedOut
            if (pulled) _isRefreshing.value = false
            return
        }
        loadedAt = clock.instant()
        if (!keepList || _uiState.value !is DiscoverUiState.Content) _uiState.value = DiscoverUiState.Loading
        loadJob = viewModelScope.launch {
            val refresh = MutableStateFlow(RefreshStatus.RUNNING)
            launch {
                refresh.value = try {
                    podRepository.refresh()
                    RefreshStatus.DONE
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    RefreshStatus.FAILED
                } finally {
                    if (pulled) _isRefreshing.value = false
                }
            }
            // If the block list can't be read, every pod shows rather than none.
            val blocked = groupRepository.observeBlocked(user.uid).catch { emit(emptySet()) }
            val pods = combine(podRepository.observePods(), blocked, ticks) { pods, blocked, _ ->
                pods.filterNot { it.isHiddenFrom(user.uid, blocked) }
            }
            combine(pods, refresh, actions.busyPodIds, filter, here) {
                    pods, refreshStatus, busy, filter, here ->
                toUiState(pods, refreshStatus, user.uid, busy, filter, here)
            }
                .catch { emit(DiscoverUiState.Error) }
                .collect { _uiState.value = it }
        }
    }

    private fun toUiState(
        pods: List<Pod>,
        refresh: RefreshStatus,
        viewerUid: String,
        busy: Set<String>,
        filter: PodFilter,
        here: Located,
    ): DiscoverUiState {
        val now = clock.instant()
        val listed = groupIntoSections(pods, now, clock.zone)
        return when {
            // With pods listed, a filter that matches none of them still shows Content, so the
            // search bar stays on screen and the user can change it.
            listed.isNotEmpty() -> {
                val sections = if (filter.isActive) {
                    groupIntoSections(pods.filter { filter.matches(it, viewerUid, now, clock.zone) }, now, clock.zone)
                } else {
                    listed
                }
                val point = (here as? Located.At)?.point
                val walkMinutes = point?.let { walkTimes(pods, it) }.orEmpty()
                DiscoverUiState.Content(
                    sections = if (point == null) sections else sortedByWalk(sections, walkMinutes),
                    now = now,
                    viewerUid = viewerUid,
                    busyPodIds = busy,
                    filter = filter,
                    walkMinutes = walkMinutes,
                    nearby = when (here) {
                        Located.Off -> Nearby.OFF
                        Located.Finding -> Nearby.LOCATING
                        is Located.At -> Nearby.ON
                    },
                    outOfDate = refresh == RefreshStatus.FAILED,
                )
            }
            refresh == RefreshStatus.RUNNING -> DiscoverUiState.Loading
            refresh == RefreshStatus.FAILED -> DiscoverUiState.Error
            else -> DiscoverUiState.Empty
        }
    }

    private fun walkTimes(pods: List<Pod>, here: GeoPoint): Map<String, Int> =
        pods.mapNotNull { pod -> pod.walkingMinutesFrom(here)?.let { pod.id to it } }.toMap()

    // Keeps the time sections, nearest first inside each. Pods with no walking time go last, and
    // sortedBy keeps ties in start order.
    private fun sortedByWalk(sections: List<PodSection>, walkMinutes: Map<String, Int>): List<PodSection> =
        sections.map { section -> section.copy(pods = section.pods.sortedBy { walkMinutes[it.id] ?: Int.MAX_VALUE }) }

    private enum class RefreshStatus { RUNNING, DONE, FAILED }

    private sealed interface Located {
        data object Off : Located
        data object Finding : Located
        data class At(val point: GeoPoint) : Located
    }

    companion object {
        private val RELOAD_AFTER: Duration = Duration.ofMinutes(1)

        private const val FILTER_KEY = "filter"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ReconveneApplication).container
                DiscoverViewModel(
                    podRepository = container.podRepository,
                    authRepository = container.authRepository,
                    groupRepository = container.groupRepository,
                    clock = container.clock,
                    savedStateHandle = createSavedStateHandle(),
                    locationRepository = container.locationRepository,
                    ticks = minuteTicks(container.clock),
                )
            }
        }
    }
}
