package com.reconvene.ui.terms

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reconvene.R
import com.reconvene.ui.profile.NumberedLine
import com.reconvene.ui.profile.ProfileSubScreen
import kotlinx.coroutines.launch

// Over the whole app after signing in, until the user agrees or signs out.
@Composable
fun TermsGate(viewModel: TermsViewModel = viewModel(factory = TermsViewModel.Factory)) {
    val mustAccept by viewModel.mustAccept.collectAsStateWithLifecycle()
    if (mustAccept) TermsDialog(onAccept = viewModel::accept, onDecline = viewModel::decline)
}

@Composable
fun TermsDialog(onAccept: () -> Unit, onDecline: () -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    AlertDialog(
        // Back and a tap outside do nothing: it takes one of the two buttons.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.terms_title)) },
        text = {
            Column(Modifier.verticalScroll(scroll)) { TermsText() }
        },
        confirmButton = {
            // The rules rarely fit on one screen, so the button goes through them before it agrees to them.
            if (scroll.canScrollForward) {
                TextButton(onClick = { scope.launch { scroll.animateScrollBy(scroll.viewportSize * PAGE) } }) {
                    Text(stringResource(R.string.terms_more))
                }
            } else {
                TextButton(onClick = onAccept) { Text(stringResource(R.string.terms_agree)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text(stringResource(R.string.profile_sign_out)) }
        },
    )
}

// The same text to read at any time, from Profile.
@Composable
fun TermsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    ProfileSubScreen(stringResource(R.string.terms_title), onBack, modifier) { TermsText() }
}

@Composable
private fun TermsText() {
    Text(
        text = stringResource(R.string.terms_intro),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    TERMS.forEachIndexed { index, term -> NumberedLine(index + 1, term) }
}

// Less than a full screen, so the last line read stays in view.
private const val PAGE = 0.8f

private val TERMS = listOf(
    R.string.terms_respect,
    R.string.terms_no_spam,
    R.string.terms_academic,
    R.string.terms_honest,
    R.string.terms_yours,
    R.string.terms_removal,
    R.string.terms_as_is,
)
