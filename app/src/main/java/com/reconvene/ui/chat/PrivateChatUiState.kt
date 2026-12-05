package com.reconvene.ui.chat

import androidx.annotation.StringRes
import com.reconvene.R
import com.reconvene.data.model.ChatProblem
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PodMember
import java.time.Instant

sealed interface PrivateChatUiState {
    data object Loading : PrivateChatUiState

    // The chat was ended, either person left the group, the group closed, or the viewer signed out.
    data object Gone : PrivateChatUiState

    data object Error : PrivateChatUiState

    // started is false until the first message is sent. waitingForReply is true while whoever started
    // it waits for the other person's first message. syncFailed means new messages couldn't be loaded.
    data class Content(
        val groupName: String,
        val other: PodMember,
        val viewerUid: String,
        val messages: List<GroupMessage>,
        val now: Instant,
        val started: Boolean,
        val waitingForReply: Boolean,
        val syncFailed: Boolean = false,
        val isBusy: Boolean = false,
    ) : PrivateChatUiState
}

// A one-off message for the snackbar: the first confirms, the rest say why something didn't happen.
enum class ChatNotice(@StringRes val textRes: Int) {
    REPORTED(R.string.group_reported),
    GONE(R.string.chat_error_gone),
    ENDED(R.string.chat_error_ended),
    WAITING(R.string.chat_error_waiting),
    BAD_MESSAGE(R.string.group_error_bad_message),
    FAILED(R.string.pod_error_failed),
}

fun ChatProblem.toNotice(): ChatNotice = when (this) {
    ChatProblem.GONE, ChatProblem.NOT_FOUND, ChatProblem.NOT_IN_CHAT -> ChatNotice.GONE
    ChatProblem.ENDED -> ChatNotice.ENDED
    ChatProblem.WAITING_FOR_REPLY -> ChatNotice.WAITING
    ChatProblem.BAD_MESSAGE -> ChatNotice.BAD_MESSAGE
    // The screen sends into the chat it already shows instead of starting a second one.
    ChatProblem.ALREADY_STARTED -> ChatNotice.FAILED
}
