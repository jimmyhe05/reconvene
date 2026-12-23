package com.reconvene.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

// Keeps a chat on its newest message. The list is reversed, so that's item 0. When a message is added
// there, a keyed list holds the old one in place and the new one lands out of sight. This scrolls to it
// if the user wrote it, or if they were already at the newest one. Someone reading older messages
// isn't moved by other people's.
@Composable
fun FollowNewest(listState: LazyListState, newestId: String?, isMine: Boolean) {
    var atNewest by remember { mutableStateOf(listState.firstVisibleItemIndex == 0) }
    LaunchedEffect(listState) {
        // Only scrolling changes this, not a new message pushing the old ones up.
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) atNewest = listState.firstVisibleItemIndex == 0
        }
    }
    // Saved, so rotating the phone doesn't count the same message as new.
    var lastId by rememberSaveable { mutableStateOf(newestId) }
    LaunchedEffect(newestId) {
        if (newestId == null || newestId == lastId) return@LaunchedEffect
        lastId = newestId
        if (isMine || atNewest) {
            listState.scrollToItem(0)
            atNewest = true
        }
    }
}
