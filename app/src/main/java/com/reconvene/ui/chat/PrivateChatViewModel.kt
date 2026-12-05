package com.reconvene.ui.chat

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
import com.reconvene.data.model.ChatActionException
import com.reconvene.data.model.ChatProblem
import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PrivateChat
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.privateChatId
import com.reconvene.data.model.startChatProblem
import com.reconvene.data.repository.GroupRepository
import com.reconvene.data.repository.PrivateChatRepository
import com.reconvene.ui.components.minuteTicks
import com.reconvene.ui.navigation.PrivateChatRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock

class PrivateChatViewModel(
    private val groupId: String,
    private val otherUid: String,
    private val chatRepository: PrivateChatRepository,
    private val groupRepository: GroupRepository,
    authRepository: AuthRepository,
    private val clock: Clock,
    // Recomputes the screen each minute, so times stay current and a closed group shows as gone.
    private val ticks: Flow<Unit> = flowOf(Unit),
    // How long to wait before reading the messages again after a failed read.
    private val retryDelayMillis: Long = 2_000,
) : ViewModel() {

    private val viewer: StateFlow<SignedInUser?> =
        authRepository.actingUser().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val syncFailed = MutableStateFlow(false)
    private val syncAttempts = MutableStateFlow(0)
    private val busy = MutableStateFlow(false)

    private val _notice = MutableStateFlow<ChatNotice?>(null)
    val notice: StateFlow<ChatNotice?> = _notice.asStateFlow()

    // Set once the viewer ended the chat or blocked the other person, so the screen goes back.
    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<PrivateChatUiState> = authRepository.actingUser()
        .flatMapLatest { user ->
            if (user == null) {
                flowOf(PrivateChatUiState.Gone)
            } else {
                val chatId = privateChatId(groupId, user.uid, otherUid)
                combine(
                    groupRepository.observeGroup(groupId).combine(ticks) { group, _ -> group },
                    chatRepository.observeChat(chatId),
                    chatRepository.observeMessages(chatId),
                    syncFailed,
                    busy,
                ) { group, chat, messages, failed, isBusy ->
                    toUiState(group, chat, messages, user.uid, failed, isBusy)
                }
            }
        }
        .catch { emit(PrivateChatUiState.Error) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrivateChatUiState.Loading)

    init {
        // Keeps the group, the chat and its messages matching the server while the screen is open.
        viewModelScope.launch {
            combine(viewer, syncAttempts) { user, _ -> user }.collectLatest { user ->
                if (user != null) sync(user.uid)
            }
        }
    }

    fun retrySync() = syncAttempts.update { attempts -> attempts + 1 }

    // The first message starts the chat. Either way it shows at once as sending.
    fun send(text: String) {
        val user = viewer.value ?: return
        val chatId = privateChatId(groupId, user.uid, otherUid)
        launchReporting {
            if (chatRepository.observeChat(chatId).first() == null) {
                chatRepository.start(groupId, user.uid, otherUid, text)
            } else {
                chatRepository.send(chatId, user.uid, text)
            }
        }
    }

    fun retry(messageId: String) = launchReporting { chatRepository.retry(messageId) }

    fun report(messageId: String, reason: ReportReason) = runAction(ChatNotice.REPORTED) { user ->
        chatRepository.report(privateChatId(groupId, user.uid, otherUid), messageId, user.uid, reason)
    }

    // Blocks them everywhere, which also deletes every private chat with them.
    fun block() = runAction { user ->
        val other = (uiState.value as? PrivateChatUiState.Content)?.other
            ?: throw ChatActionException(ChatProblem.NOT_FOUND)
        groupRepository.block(user.uid, other)
        chatRepository.endChatsWith(user.uid, otherUid)
        _closed.value = true
    }

    fun end() = runAction { user ->
        chatRepository.end(privateChatId(groupId, user.uid, otherUid))
        _closed.value = true
    }

    fun noticeShown() {
        _notice.value = null
    }

    private suspend fun sync(uid: String) = coroutineScope {
        syncFailed.value = false
        val chatId = privateChatId(groupId, uid, otherUid)
        // The group too, so someone leaving shows here even when the Groups tab isn't running.
        launch { reportingFailure { groupRepository.syncGroups(uid) } }
        launch { reportingFailure { chatRepository.syncChats(uid) } }
        // Everything the other person wrote counts as seen while the chat is open.
        launch {
            chatRepository.observeChat(chatId).filterNotNull().map { chat -> chat.lastMessageAt }.distinctUntilChanged()
                .collect { chatRepository.markRead(chatId) }
        }
        // The server lets the two people read the messages only once the chat exists there, which can
        // be a moment after this phone saved it, so a failed read is tried again before it's shown.
        chatRepository.observeChat(chatId).map { chat -> chat != null }.distinctUntilChanged().collectLatest { exists ->
            if (exists) syncMessages(chatId)
        }
    }

    private suspend fun syncMessages(chatId: String) {
        var failures = 0
        while (true) {
            try {
                chatRepository.syncMessages(chatId)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                if (failures >= SYNC_TRIES) {
                    syncFailed.value = true
                    return
                }
                delay(retryDelayMillis)
            }
        }
    }

    private suspend fun reportingFailure(sync: suspend () -> Unit) {
        try {
            sync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            syncFailed.value = true
        }
    }

    // One action at a time, so a double tap can't report or end twice.
    private fun runAction(done: ChatNotice? = null, action: suspend (SignedInUser) -> Unit) {
        val user = viewer.value ?: return
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                action(user)
                if (done != null) _notice.value = done
            } catch (e: CancellationException) {
                throw e
            } catch (e: ChatActionException) {
                _notice.value = e.problem.toNotice()
            } catch (e: Exception) {
                _notice.value = ChatNotice.FAILED
            } finally {
                busy.value = false
            }
        }
    }

    private fun launchReporting(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ChatActionException) {
                _notice.value = e.problem.toNotice()
            } catch (e: Exception) {
                _notice.value = ChatNotice.FAILED
            }
        }
    }

    private fun toUiState(
        group: Group?,
        chat: PrivateChat?,
        messages: List<GroupMessage>,
        uid: String,
        failed: Boolean,
        isBusy: Boolean,
    ): PrivateChatUiState {
        val now = clock.instant()
        val other = group?.members?.firstOrNull { member -> member.uid == otherUid }
        val open = if (chat == null) {
            group != null && group.startChatProblem(uid, otherUid, null, now) == null
        } else {
            chat.isLive(group, now)
        }
        if (group == null || other == null || !open) return PrivateChatUiState.Gone
        return PrivateChatUiState.Content(
            groupName = group.name,
            other = other,
            viewerUid = uid,
            messages = messages,
            now = now,
            started = chat != null,
            waitingForReply = chat != null && chat.sendProblem(uid, group, now) == ChatProblem.WAITING_FOR_REPLY,
            syncFailed = failed,
            isBusy = isBusy,
        )
    }

    companion object {
        private const val SYNC_TRIES = 3

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ReconveneApplication).container
                val route = createSavedStateHandle().toRoute<PrivateChatRoute>()
                PrivateChatViewModel(
                    groupId = route.groupId,
                    otherUid = route.otherUid,
                    chatRepository = container.chatRepository,
                    groupRepository = container.groupRepository,
                    authRepository = container.authRepository,
                    clock = container.clock,
                    ticks = minuteTicks(container.clock),
                )
            }
        }
    }
}
