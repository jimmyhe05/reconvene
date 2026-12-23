package com.reconvene.ui.pod

import com.reconvene.data.model.DELETED_UID
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodTiming
import com.reconvene.data.model.QuickState
import java.time.Instant

sealed interface PodDetailUiState {
    data object Loading : PodDetailUiState

    // The pod isn't stored and the refresh couldn't reach the server.
    data object Error : PodDetailUiState

    // The pod was canceled, or the server no longer has it. canceledByYou is true when the viewer
    // is the host, which is how they get here right after canceling.
    data class Gone(val canceledByYou: Boolean = false) : PodDetailUiState

    // viewerUid is null when nobody is signed in, which hides the Join, Leave and Cancel buttons.
    data class Content(
        val pod: Pod,
        val now: Instant,
        val viewerUid: String?,
        val isBusy: Boolean = false,
        val keep: KeepOption = KeepOption.HIDDEN,
        val walkMinutes: Int? = null,
        // Set when a group scheduled this pod. name is null when the viewer isn't in that group.
        val fromGroup: FromGroup? = null,
        // Everyone the viewer blocked.
        val blocked: Set<String> = emptySet(),
    ) : PodDetailUiState {
        // Only for someone going, while the pod is still ahead or running.
        val canAddToCalendar: Boolean
            get() = viewerUid != null && pod.hasMember(viewerUid) && isStillOn

        val myState: QuickState?
            get() = viewerUid?.let { pod.stateOf(it) }

        val canSetQuickState: Boolean
            get() = viewerUid != null && pod.hasMember(viewerUid) && pod.quickStatesOpen(now)

        val canEditNote: Boolean
            get() = viewerUid == pod.hostUid && isStillOn

        // The focus timer shows to the people going while the pod is happening.
        val showsTimer: Boolean
            get() = viewerUid != null && pod.hasMember(viewerUid) && pod.timerOpen(now)

        // Only the host starts and stops it.
        val canRunTimer: Boolean
            get() = viewerUid != null && pod.timerProblem(viewerUid, now) == null

        // Anyone else going who isn't blocked yet and still has an account.
        fun canBlock(uid: String): Boolean = viewerUid != null && uid != viewerUid && uid != DELETED_UID && uid !in blocked

        // Anyone signed in but the host.
        val canReport: Boolean
            get() = viewerUid != null && viewerUid != pod.hostUid

        private val isStillOn: Boolean
            get() = pod.timing(now).let { it == PodTiming.UPCOMING || it == PodTiming.ONGOING }
    }
}

data class FromGroup(val id: String, val name: String?)

// Whether the host can keep this pod as a group, and whether that's being sent.
enum class KeepOption { HIDDEN, AVAILABLE, KEEPING }
