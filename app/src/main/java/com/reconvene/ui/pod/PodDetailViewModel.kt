package com.reconvene.ui.pod

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.toRoute
import com.reconvene.ReconveneApplication
import com.reconvene.data.auth.AuthRepository
import com.reconvene.data.auth.SignedInUser
import com.reconvene.data.auth.actingUser
import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupActionException
import com.reconvene.data.model.Pod
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.data.repository.GroupRepository
import com.reconvene.data.repository.PodRepository
import com.reconvene.data.repository.PrivateChatRepository
import com.reconvene.ui.components.minuteTicks
import com.reconvene.ui.navigation.PodDetailRoute
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PodDetailViewModel(
    private val podId: String,
    private val podRepository: PodRepository,
    private val groupRepository: GroupRepository,
    private val chatRepository: PrivateChatRepository,
    authRepository: AuthRepository,
    private val clock: Clock,
    private val walkMinutes: Int? = null,
    justCreated: Boolean = false,
    // Recomputes the screen each minute (minuteTicks in the app), so times stay current while it's open.
    private val ticks: Flow<Unit> = flowOf(Unit),
) : ViewModel() {

    private val actions = PodActionRunner(podRepository, viewModelScope)
    val message: StateFlow<PodMessage?> = actions.message

    private val viewer: StateFlow<SignedInUser?> =
        authRepository.actingUser().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val refresh = MutableStateFlow(RefreshStatus.RUNNING)

    private val keeping = MutableStateFlow(false)

    // The kept group is saved in Room before keepGroup returns, so once it's there the option hides.
    // The user's groups also name the group that scheduled this pod, when they're in it.
    private val keepStatus: Flow<KeepStatus> = combine(
        groupRepository.observeGroups(),
        keeping,
    ) { groups, isKeeping -> KeepStatus(groups.any { it.fromPodId == podId }, isKeeping, groups) }

    // Everyone the viewer blocked, or nobody while the list can't be read.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val blocked: Flow<Set<String>> = viewer.flatMapLatest { user ->
        if (user == null) flowOf(emptySet()) else groupRepository.observeBlocked(user.uid).catch { emit(emptySet()) }
    }

    val uiState: StateFlow<PodDetailUiState> =
        combine(podRepository.observePod(podId).combine(ticks) { pod, _ -> pod }, viewer, refresh, actions.busyPodIds, keepStatus) {
                pod, user, refresh, busy, keep ->
            toUiState(pod, user, refresh, podId in busy, keep)
        }
            .combine(blocked) { state, blocked -> if (state is PodDetailUiState.Content) state.copy(blocked = blocked) else state }
            .catch { emit(PodDetailUiState.Error) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PodDetailUiState.Loading)

    init {
        refreshPods()
        followPod()
        if (justCreated) actions.show(PodMessage.CREATED)
    }

    fun retry() = refreshPods()

    fun join() {
        viewer.value?.let { actions.join(podId, it) }
    }

    fun leave() {
        viewer.value?.let { actions.leave(podId, it) }
    }

    fun undoLeave() {
        viewer.value?.let { actions.undoLeave(it) }
    }

    fun cancel() {
        viewer.value?.let { actions.cancel(podId, it) }
    }

    // The dialog only allows a valid name. A refusal means the server saw something this screen
    // hadn't yet (the pod ended or already has a group); anything else means it couldn't be reached.
    fun keep(name: String) {
        val user = viewer.value ?: return
        if (keeping.value) return
        keeping.value = true
        viewModelScope.launch {
            try {
                groupRepository.keepGroup(podId, user.uid, name)
                actions.show(PodMessage.GROUP_KEPT)
            } catch (e: CancellationException) {
                throw e
            } catch (e: GroupActionException) {
                actions.show(PodMessage.CANT_KEEP)
            } catch (e: Exception) {
                actions.show(PodMessage.FAILED)
            } finally {
                keeping.value = false
            }
        }
    }

    fun setQuickState(state: QuickState?) {
        viewer.value?.let { actions.setQuickState(podId, it, state) }
    }

    fun setHostNote(note: String) {
        viewer.value?.let { actions.setHostNote(podId, it, note) }
    }

    fun startTimer(kind: TimerKind, minutes: Int) {
        val user = viewer.value ?: return
        actions.startTimer(podId, user, kind, minutes)
    }

    fun stopTimer() {
        val user = viewer.value ?: return
        actions.stopTimer(podId, user)
    }

    fun report(reason: ReportReason) {
        val user = viewer.value ?: return
        actions.report(podId, user, reason)
    }

    // The same block list groups use, saved with their name so Profile can list them. Any private chat
    // with them is deleted too.
    fun block(blockedUid: String) {
        val user = viewer.value ?: return
        val person = (uiState.value as? PodDetailUiState.Content)?.pod?.members?.firstOrNull { it.uid == blockedUid } ?: return
        viewModelScope.launch {
            try {
                groupRepository.block(user.uid, person)
                chatRepository.endChatsWith(user.uid, blockedUid)
                actions.show(PodMessage.BLOCKED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actions.show(PodMessage.FAILED)
            }
        }
    }

    // The focus timer reads this every second while it runs.
    fun currentTime(): Instant = clock.instant()

    fun mapUnavailable() = actions.show(PodMessage.NO_MAPS_APP)

    fun calendarUnavailable() = actions.show(PodMessage.NO_CALENDAR_APP)

    fun messageShown() = actions.messageShown()

    // The stored copy shows at once. The refresh catches changes since Discover last loaded, and
    // tells "not stored yet" apart from "gone".
    private fun refreshPods() {
        refresh.value = RefreshStatus.RUNNING
        viewModelScope.launch {
            refresh.value = try {
                podRepository.refresh()
                RefreshStatus.DONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RefreshStatus.FAILED
            }
        }
    }

    // While the screen is open, so quick states and the note change as people set them. If the
    // listener fails, the screen still has the refresh.
    private fun followPod() {
        viewModelScope.launch {
            try {
                podRepository.syncPod(podId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Unit
            }
        }
    }

    private fun toUiState(
        pod: Pod?,
        user: SignedInUser?,
        refresh: RefreshStatus,
        isBusy: Boolean,
        keep: KeepStatus,
    ) = when {
        pod == null -> when (refresh) {
            RefreshStatus.RUNNING -> PodDetailUiState.Loading
            RefreshStatus.FAILED -> PodDetailUiState.Error
            RefreshStatus.DONE -> PodDetailUiState.Gone()
        }
        pod.canceled -> PodDetailUiState.Gone(canceledByYou = user != null && pod.hostUid == user.uid)
        else -> PodDetailUiState.Content(
            pod = pod,
            now = clock.instant(),
            viewerUid = user?.uid,
            isBusy = isBusy,
            keep = keepOption(pod, user, keep),
            walkMinutes = walkMinutes,
            fromGroup = pod.groupId?.let { id ->
                FromGroup(id, keep.groups.firstOrNull { it.id == id && user != null && it.isMember(user.uid) }?.name)
            },
        )
    }

    // Only the host, while the pod is running, with someone to invite, and once per pod.
    private fun keepOption(pod: Pod, user: SignedInUser?, keep: KeepStatus): KeepOption {
        val now = clock.instant()
        val canKeep = user != null &&
            user.uid == pod.hostUid &&
            now >= pod.startsAt &&
            now < pod.endsAt &&
            pod.members.size >= 2 &&
            !keep.alreadyKept
        return when {
            !canKeep -> KeepOption.HIDDEN
            keep.isKeeping -> KeepOption.KEEPING
            else -> KeepOption.AVAILABLE
        }
    }

    private enum class RefreshStatus { RUNNING, DONE, FAILED }

    private data class KeepStatus(val alreadyKept: Boolean, val isKeeping: Boolean, val groups: List<Group>)

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ReconveneApplication).container
                val route = createSavedStateHandle().toRoute<PodDetailRoute>()
                PodDetailViewModel(
                    podId = route.podId,
                    podRepository = container.podRepository,
                    groupRepository = container.groupRepository,
                    chatRepository = container.chatRepository,
                    authRepository = container.authRepository,
                    clock = container.clock,
                    walkMinutes = route.walkMinutes,
                    justCreated = route.justCreated,
                    ticks = minuteTicks(container.clock),
                )
            }
        }
    }
}
