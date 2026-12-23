package com.reconvene.ui.pod

import com.reconvene.data.auth.SignedInUser
import com.reconvene.data.auth.asMember
import com.reconvene.data.model.PodActionException
import com.reconvene.data.model.PodActionProblem
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.data.repository.PodRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Runs join, leave, cancel, quick states and the host note for a screen's ViewModel. Each pod takes one action at a time, and a
// refusal or a failed request becomes a message for the screen to show.
class PodActionRunner(
    private val podRepository: PodRepository,
    private val scope: CoroutineScope,
) {
    private val _busyPodIds = MutableStateFlow(emptySet<String>())
    val busyPodIds: StateFlow<Set<String>> = _busyPodIds.asStateFlow()

    private val _message = MutableStateFlow<PodMessage?>(null)
    val message: StateFlow<PodMessage?> = _message.asStateFlow()

    fun join(podId: String, user: SignedInUser) = start(podId) {
        podRepository.joinPod(podId, user.asMember())
    }

    // Leave takes one tap, so the message offers Undo, which joins the same pod again.
    private var lastLeftPodId: String? = null

    fun leave(podId: String, user: SignedInUser) = start(podId) {
        podRepository.leavePod(podId, user.uid)
        lastLeftPodId = podId
        _message.value = PodMessage.LEFT
    }

    fun undoLeave(user: SignedInUser) {
        val podId = lastLeftPodId ?: return
        lastLeftPodId = null
        join(podId, user)
    }

    // The buttons ask the host to confirm first. A canceled pod drops out of Discover, so the
    // message confirms where it went.
    fun cancel(podId: String, user: SignedInUser) = start(podId) {
        podRepository.cancelPod(podId, user.uid)
        _message.value = PodMessage.CANCELED
    }

    // The chips show the change, so a state doesn't need a message unless it fails.
    fun setQuickState(podId: String, user: SignedInUser, state: QuickState?) = start(podId) {
        podRepository.setQuickState(podId, user.uid, state)
    }

    // Like a quick state, the timer itself shows the change.
    fun startTimer(podId: String, user: SignedInUser, kind: TimerKind, minutes: Int) = start(podId) {
        podRepository.startTimer(podId, user.uid, kind, minutes)
    }

    fun stopTimer(podId: String, user: SignedInUser) = start(podId) {
        podRepository.stopTimer(podId, user.uid)
    }

    fun setHostNote(podId: String, user: SignedInUser, note: String) = start(podId) {
        podRepository.setHostNote(podId, user.uid, note)
        _message.value = PodMessage.NOTE_SAVED
    }

    fun report(podId: String, user: SignedInUser, reason: ReportReason) = start(podId) {
        podRepository.reportPod(podId, user.uid, reason)
        _message.value = PodMessage.REPORTED
    }

    // For a screen's own actions, so every message goes through one snackbar.
    fun show(message: PodMessage) {
        _message.value = message
    }

    fun messageShown() {
        _message.value = null
    }

    private fun start(podId: String, action: suspend () -> Unit) {
        if (podId in _busyPodIds.value) return
        _busyPodIds.update { it + podId }
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: PodActionException) {
                _message.value = e.problem.toMessage()
            } catch (e: Exception) {
                _message.value = PodMessage.FAILED
            } finally {
                _busyPodIds.update { it - podId }
            }
        }
    }

    private fun PodActionProblem.toMessage(): PodMessage = when (this) {
        PodActionProblem.FULL -> PodMessage.FULL
        PodActionProblem.CLOSED -> PodMessage.CLOSED
        PodActionProblem.NOT_FOUND -> PodMessage.GONE
        // Leave and the quick states show only to members, and Cancel, the note and the timer only to the host,
        // so these mean the cached pod is out of date.
        PodActionProblem.HOST_CANNOT_LEAVE, PodActionProblem.NOT_HOST, PodActionProblem.NOT_MEMBER -> PodMessage.FAILED
    }
}
