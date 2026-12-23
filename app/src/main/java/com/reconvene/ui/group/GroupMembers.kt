package com.reconvene.ui.group

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reconvene.R
import com.reconvene.data.model.PodMember
import com.reconvene.data.repository.ListedChat
import com.reconvene.ui.components.Tag
import com.reconvene.ui.theme.ReconveneTheme

class MemberActions(
    val onLeave: () -> Unit = {},
    val onOfferHandover: (toUid: String) -> Unit = {},
    val onWithdrawHandover: () -> Unit = {},
    val onAcceptHandover: () -> Unit = {},
    val onDisband: () -> Unit = {},
    // Opens the private chat with uid, starting it if there's none yet.
    val onMessage: (uid: String) -> Unit = {},
)

@Composable
fun GroupMembers(uiState: GroupUiState.Content, actions: MemberActions, modifier: Modifier = Modifier) {
    val group = uiState.group
    val others = group.members.filterNot { member -> member.uid == uiState.viewerUid }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var choosingHost by rememberSaveable { mutableStateOf(false) }
    var disbanding by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val handover = group.hostHandover
        if (uiState.handoverToYou) {
            Notice(
                text = stringResource(R.string.group_handover_to_you, group.hostName),
                actions = {
                    TextButton(onClick = actions.onWithdrawHandover, enabled = !uiState.isBusy) {
                        Text(stringResource(R.string.group_handover_decline))
                    }
                    Button(onClick = actions.onAcceptHandover, enabled = !uiState.isBusy, shape = MaterialTheme.shapes.small) {
                        Text(stringResource(R.string.group_handover_accept))
                    }
                },
            )
        } else if (uiState.isHost && handover != null && !uiState.isReadOnly) {
            Notice(
                text = stringResource(R.string.group_handover_waiting, handover.name),
                actions = {
                    TextButton(onClick = actions.onWithdrawHandover, enabled = !uiState.isBusy) {
                        Text(stringResource(R.string.group_handover_take_back))
                    }
                },
            )
        }
        MemberList(uiState, actions.onMessage)
        if (!uiState.isReadOnly) {
            if (uiState.isHost) {
                HostActions(
                    canHandOver = others.isNotEmpty(),
                    waiting = handover != null,
                    enabled = !uiState.isBusy,
                    onHandOver = { choosingHost = true },
                    onDisband = { disbanding = true },
                )
            } else {
                OutlinedButton(
                    onClick = { leaving = true },
                    enabled = !uiState.isBusy,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(stringResource(R.string.group_leave))
                }
            }
        }
    }
    if (leaving) {
        ConfirmDialog(
            title = stringResource(R.string.group_leave_title, group.name),
            body = stringResource(R.string.group_leave_body),
            confirm = stringResource(R.string.group_leave_confirm),
            onConfirm = {
                actions.onLeave()
                leaving = false
            },
            onDismiss = { leaving = false },
        )
    }
    if (choosingHost) {
        HandoverDialog(
            members = others,
            onChoose = { uid ->
                actions.onOfferHandover(uid)
                choosingHost = false
            },
            onDismiss = { choosingHost = false },
        )
    }
    if (disbanding) {
        ConfirmDialog(
            title = stringResource(R.string.group_disband_title, group.name),
            body = stringResource(R.string.group_disband_body),
            confirm = stringResource(R.string.group_disband_confirm),
            destructive = true,
            onConfirm = {
                actions.onDisband()
                disbanding = false
            },
            onDismiss = { disbanding = false },
        )
    }
}

@Composable
private fun Notice(text: String, actions: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

@Composable
private fun MemberList(uiState: GroupUiState.Content, onMessage: (uid: String) -> Unit) {
    val group = uiState.group
    Column {
        Text(
            text = stringResource(R.string.group_tab_members).uppercase(LocalConfiguration.current.locales[0]),
            style = MaterialTheme.typography.labelSmall,
            color = ReconveneTheme.colors.inkMuted,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = pluralStringResource(
                if (group.invited.isEmpty()) R.plurals.group_members_count else R.plurals.group_members_count_invited,
                group.size,
                group.size,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = ReconveneTheme.colors.inkMuted,
        )
        group.members.forEach { member ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                MemberRow(
                    member = member,
                    isYou = member.uid == uiState.viewerUid,
                    tag = if (member.uid == group.hostUid) R.string.group_member_host else null,
                    modifier = Modifier.weight(1f),
                )
                if (uiState.canMessage(member.uid)) {
                    MessageButton(member.name, uiState.chatWith(member.uid), onClick = { onMessage(member.uid) })
                }
            }
        }
        group.invited.forEach { person ->
            MemberRow(person, isYou = false, tag = R.string.group_member_invited)
        }
    }
}

// Opens the chat with them, with a dot while it has a message they haven't read. Says who it's for,
// since a screen reader may reach it away from the name.
@Composable
private fun MessageButton(name: String, chat: ListedChat?, onClick: () -> Unit) {
    val label = when {
        chat == null -> stringResource(R.string.chat_message_privately, name)
        chat.unread -> stringResource(R.string.chat_member_open_unread_label, name)
        else -> stringResource(R.string.chat_member_open_label, name)
    }
    TextButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = label }) {
        BadgedBox(badge = { if (chat != null && chat.unread) Badge() }) {
            Text(stringResource(if (chat == null) R.string.chat_member_message else R.string.chat_member_open))
        }
    }
}

// Name and role are read as one item.
@Composable
private fun MemberRow(member: PodMember, isYou: Boolean, tag: Int?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (isYou) stringResource(R.string.group_you) else member.name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (tag != null) Tag(stringResource(tag), accent = tag == R.string.group_member_host)
    }
}

// The host leaves by handing over, or closes the group for everyone.
@Composable
private fun HostActions(
    canHandOver: Boolean,
    waiting: Boolean,
    enabled: Boolean,
    onHandOver: () -> Unit,
    onDisband: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!canHandOver) {
            MutedText(stringResource(R.string.group_handover_alone))
        } else if (!waiting) {
            OutlinedButton(onClick = onHandOver, enabled = enabled, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.group_handover))
            }
            MutedText(stringResource(R.string.group_handover_hint))
        }
        TextButton(
            onClick = onDisband,
            enabled = enabled,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(stringResource(R.string.group_disband))
        }
    }
}

@Composable
private fun MutedText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = ReconveneTheme.colors.inkMuted)
}

@Composable
internal fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                },
            ) {
                Text(confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun HandoverDialog(members: List<PodMember>, onChoose: (uid: String) -> Unit, onDismiss: () -> Unit) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_handover_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.group_handover_body))
                Column(Modifier.selectableGroup()) {
                    members.forEach { member ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(
                                    selected = member.uid == chosen,
                                    onClick = { chosen = member.uid },
                                    role = Role.RadioButton,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = member.uid == chosen, onClick = null)
                            Text(
                                text = member.name,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { chosen?.let(onChoose) }, enabled = chosen != null) {
                Text(stringResource(R.string.group_handover_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
