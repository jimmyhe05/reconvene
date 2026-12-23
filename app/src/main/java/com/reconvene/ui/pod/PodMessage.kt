package com.reconvene.ui.pod

import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import com.reconvene.R

// A one-off message after a create, join, leave, cancel, keep or note. CREATED, CANCELED, GROUP_KEPT,
// NOTE_SAVED, REPORTED and BLOCKED confirm, the rest say why something didn't go through. The LOCATION ones explain why Nearest
// first stayed off or may be off. actionRes labels a snackbar button for messages the user can act on.
enum class PodMessage(@StringRes val textRes: Int, @StringRes val actionRes: Int? = null, val isProblem: Boolean = false) {
    CREATED(R.string.pod_created),
    CANCELED(R.string.pod_canceled),
    LEFT(R.string.pod_left, R.string.action_undo),
    GROUP_KEPT(R.string.pod_group_kept),
    NOTE_SAVED(R.string.pod_note_saved),
    REPORTED(R.string.pod_reported),
    BLOCKED(R.string.pod_blocked),
    FULL(R.string.pod_error_full, isProblem = true),
    CLOSED(R.string.pod_error_closed, isProblem = true),
    GONE(R.string.pod_error_gone, isProblem = true),
    CANT_KEEP(R.string.pod_error_cant_keep, isProblem = true),
    FAILED(R.string.pod_error_failed, isProblem = true),
    LOCATION_DENIED(R.string.nearby_denied, R.string.nearby_open_settings),
    LOCATION_UNAVAILABLE(R.string.nearby_unavailable, R.string.action_retry),
    LOCATION_FAR(R.string.nearby_far, isProblem = true),
    LOCATION_APPROXIMATE(R.string.nearby_approximate, R.string.nearby_open_settings),
    NO_MAPS_APP(R.string.pod_detail_no_maps),
    NO_CALENDAR_APP(R.string.pod_detail_no_calendar),
    ;

    // A message with a button stays until it's used or dismissed, except Undo, which is only offered
    // for a while. A problem stays long enough to read why, since a confirmation is quick to take in
    // but a reason isn't.
    val duration: SnackbarDuration
        get() = when {
            this == LEFT -> SnackbarDuration.Long
            actionRes != null -> SnackbarDuration.Indefinite
            isProblem -> SnackbarDuration.Long
            else -> SnackbarDuration.Short
        }
}
