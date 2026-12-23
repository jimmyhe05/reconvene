package com.reconvene.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reconvene.R
import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.MessageStatus
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.ReportReason
import com.reconvene.ui.components.EmptyState
import com.reconvene.ui.components.FollowNewest
import com.reconvene.ui.group.BlockDialog
import com.reconvene.ui.group.Composer
import com.reconvene.ui.group.ConfirmDialog
import com.reconvene.ui.group.MessageRow
import com.reconvene.ui.group.ReportDialog
import com.reconvene.ui.group.SyncFailedBanner
import com.reconvene.ui.theme.ReconveneTheme
import java.time.Duration
import java.time.Instant

@Composable
fun PrivateChatScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PrivateChatViewModel = viewModel(factory = PrivateChatViewModel.Factory),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val closed by viewModel.closed.collectAsStateWithLifecycle()
    LaunchedEffect(closed) {
        if (closed) onBack()
    }
    PrivateChatContent(
        uiState = uiState,
        onBack = onBack,
        onRetrySync = viewModel::retrySync,
        onSend = viewModel::send,
        onRetryMessage = viewModel::retry,
        onReport = viewModel::report,
        onBlock = viewModel::block,
        onEnd = viewModel::end,
        notice = notice,
        onNoticeShown = viewModel::noticeShown,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateChatContent(
    uiState: PrivateChatUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRetrySync: () -> Unit = {},
    onSend: (String) -> Unit = {},
    onRetryMessage: (messageId: String) -> Unit = {},
    onReport: (messageId: String, ReportReason) -> Unit = { _, _ -> },
    onBlock: () -> Unit = {},
    onEnd: () -> Unit = {},
    notice: ChatNotice? = null,
    onNoticeShown: () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val noticeText = if (notice == null) null else stringResource(notice.textRes)
    LaunchedEffect(notice) {
        if (noticeText != null) {
            snackbarHostState.showSnackbar(noticeText)
            onNoticeShown()
        }
    }
    val content = uiState as? PrivateChatUiState.Content
    // Kept here, not in the dialogs' callers, so they survive rotation and the top bar can open them.
    var ending by rememberSaveable { mutableStateOf(false) }
    var blocking by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = content?.other?.name ?: stringResource(R.string.chat_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (content != null) {
                        Text(
                            text = stringResource(R.string.chat_in_group, content.groupName),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ReconveneTheme.colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                }
            },
            actions = {
                if (content != null) {
                    ChatOptions(
                        otherName = content.other.name,
                        enabled = !content.isBusy,
                        onEnd = { ending = true },
                        onBlock = { blocking = true },
                    )
                }
            },
        )
        Box(modifier = Modifier.weight(1f)) {
            when (uiState) {
                PrivateChatUiState.Loading -> Loading()
                PrivateChatUiState.Gone -> CenteredState {
                    EmptyState(
                        icon = R.drawable.ic_users,
                        title = stringResource(R.string.chat_gone_title),
                        body = stringResource(R.string.chat_gone_body),
                        action = { BackToGroup(onBack) },
                    )
                }
                PrivateChatUiState.Error -> CenteredState {
                    EmptyState(
                        icon = R.drawable.ic_alert,
                        title = stringResource(R.string.chat_error_title),
                        body = stringResource(R.string.discover_error_body),
                        action = { BackToGroup(onBack) },
                    )
                }
                is PrivateChatUiState.Content -> Chat(uiState, onRetrySync, onSend, onRetryMessage, onReport, onBlock = { blocking = true })
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp))
        }
    }
    if (content != null && ending) {
        ConfirmDialog(
            title = stringResource(R.string.chat_end_title),
            body = stringResource(R.string.chat_end_body, content.other.name),
            confirm = stringResource(R.string.chat_end),
            onConfirm = {
                ending = false
                onEnd()
            },
            onDismiss = { ending = false },
            destructive = true,
        )
    }
    if (content != null && blocking) {
        BlockDialog(
            authorName = content.other.name,
            onBlock = {
                blocking = false
                onBlock()
            },
            onDismiss = { blocking = false },
        )
    }
}

@Composable
private fun ChatOptions(otherName: String, enabled: Boolean, onEnd: () -> Unit, onBlock: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.chat_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_end)) },
                onClick = {
                    open = false
                    onEnd()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.group_block_name, otherName)) },
                onClick = {
                    open = false
                    onBlock()
                },
            )
        }
    }
}

@Composable
private fun Chat(
    uiState: PrivateChatUiState.Content,
    onRetrySync: () -> Unit,
    onSend: (String) -> Unit,
    onRetryMessage: (messageId: String) -> Unit,
    onReport: (messageId: String, ReportReason) -> Unit,
    onBlock: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    var reportingId by rememberSaveable { mutableStateOf<String?>(null) }
    val otherName = uiState.other.name
    Column(Modifier.fillMaxSize()) {
        if (uiState.syncFailed) SyncFailedBanner(onRetrySync)
        // Said up front, so neither person thinks the chat is kept.
        Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(
                text = stringResource(R.string.chat_notice, otherName),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (uiState.messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.chat_empty, otherName),
                    style = MaterialTheme.typography.bodyLarge,
                    color = ReconveneTheme.colors.inkMuted,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            // Reversed, so the list starts at the newest message. FollowNewest keeps it there.
            val listState = rememberLazyListState()
            val newest = uiState.messages.last()
            FollowNewest(listState, newestId = newest.id, isMine = newest.authorUid == uiState.viewerUid)
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                reverseLayout = true,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(uiState.messages.asReversed(), key = { message -> message.id }) { message ->
                    MessageRow(
                        message = message,
                        isMine = message.authorUid == uiState.viewerUid,
                        now = uiState.now,
                        onRetry = { onRetryMessage(message.id) },
                        onReport = { reportingId = message.id },
                        onBlock = onBlock,
                    )
                }
            }
        }
        if (uiState.waitingForReply) {
            WaitingBanner(otherName)
        } else {
            Composer(draft, { text -> draft = text }, onSend)
        }
    }
    val reporting = uiState.messages.firstOrNull { message -> message.id == reportingId }
    if (reporting != null) {
        ReportDialog(
            authorName = reporting.authorName,
            onReport = { reason ->
                onReport(reporting.id, reason)
                reportingId = null
            },
            onDismiss = { reportingId = null },
        )
    }
}

@Composable
private fun WaitingBanner(otherName: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(
            text = stringResource(R.string.chat_waiting, otherName),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        )
    }
}

@Composable
private fun Loading() {
    val label = stringResource(R.string.chat_loading)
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

@Composable
private fun BackToGroup(onBack: () -> Unit) {
    OutlinedButton(shape = MaterialTheme.shapes.small, onClick = onBack) {
        Text(stringResource(R.string.chat_back))
    }
}

private class PrivateChatPreviewStates : PreviewParameterProvider<PrivateChatUiState> {
    private val now = Instant.parse("2026-11-17T15:00:00Z")
    private val maya = PodMember("sample-maya", "Maya")
    private fun message(id: String, uid: String, name: String, text: String, minutesAgo: Long) =
        GroupMessage(id, "chat", uid, name, text, now.minus(Duration.ofMinutes(minutesAgo)), MessageStatus.SENT)

    private fun content(messages: List<GroupMessage>, waiting: Boolean) =
        PrivateChatUiState.Content("Algorithms study group", maya, LOCAL_USER.uid, messages, now, messages.isNotEmpty(), waiting)

    override val values = sequenceOf(
        content(
            listOf(
                message("m1", LOCAL_USER.uid, "You", "Want to go over problem 3 before Thursday?", 30),
                message("m2", "sample-maya", "Maya", "Sure, after class works.", 5),
            ),
            waiting = false,
        ),
        content(listOf(message("m1", LOCAL_USER.uid, "You", "Want to go over problem 3 before Thursday?", 3)), waiting = true),
        content(emptyList(), waiting = false),
        PrivateChatUiState.Gone,
    )
}

@Preview(showBackground = true)
@Composable
private fun PrivateChatContentPreview(@PreviewParameter(PrivateChatPreviewStates::class) uiState: PrivateChatUiState) {
    ReconveneTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            PrivateChatContent(uiState = uiState, onBack = {})
        }
    }
}
