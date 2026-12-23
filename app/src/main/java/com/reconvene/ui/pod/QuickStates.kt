package com.reconvene.ui.pod

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.reconvene.R
import com.reconvene.data.model.HOST_NOTE_MAX
import com.reconvene.data.model.Pod
import com.reconvene.data.model.QuickState
import com.reconvene.ui.create.toSingleLine
import com.reconvene.ui.theme.ReconveneTheme

@get:StringRes
val QuickState.labelRes: Int
    get() = when (this) {
        QuickState.HERE -> R.string.pod_state_here
        QuickState.LATE -> R.string.pod_state_late
    }

// The viewer's own state. Tapping the selected one clears it. Disabled while another change to
// the pod is being sent, since that one has to finish first.
@Composable
internal fun QuickStateChips(myState: QuickState?, enabled: Boolean, onSet: (QuickState?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickState.entries.forEach { state ->
                FilterChip(
                    selected = myState == state,
                    onClick = { onSet(if (myState == state) null else state) },
                    enabled = enabled,
                    label = { Text(stringResource(if (state == QuickState.HERE) R.string.pod_state_set_here else state.labelRes)) },
                )
            }
        }
        Text(
            text = stringResource(R.string.pod_state_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = ReconveneTheme.colors.inkMuted,
        )
    }
}

// Everyone sees the note; the host also gets a button to write or change it. While another change
// is being sent, Save waits and the dialog keeps the draft.
@Composable
internal fun HostNoteSection(pod: Pod, canEdit: Boolean, isBusy: Boolean, onSave: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    if (pod.hostNote == null && !canEdit) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        pod.hostNote?.let { note ->
            Column(
                modifier = Modifier.semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.pod_note_label, pod.hostName),
                    style = MaterialTheme.typography.labelLarge,
                    color = ReconveneTheme.colors.inkMuted,
                )
                Text(note, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (canEdit) {
            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { editing = true }, enabled = !isBusy) {
                Text(stringResource(if (pod.hostNote == null) R.string.pod_note_add else R.string.pod_note_edit))
            }
        }
    }
    if (editing) {
        HostNoteDialog(
            note = pod.hostNote.orEmpty(),
            canSave = !isBusy,
            onSave = { note ->
                editing = false
                onSave(note)
            },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun HostNoteDialog(note: String, canSave: Boolean, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        title = { Text(stringResource(R.string.pod_note_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.toSingleLine().take(HOST_NOTE_MAX) },
                    label = { Text(stringResource(R.string.pod_note_field)) },
                    supportingText = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.pod_note_hint), Modifier.weight(1f))
                            Text(stringResource(R.string.create_counter, draft.length, HOST_NOTE_MAX))
                        }
                    },
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }, enabled = canSave) {
                Text(stringResource(R.string.pod_note_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
