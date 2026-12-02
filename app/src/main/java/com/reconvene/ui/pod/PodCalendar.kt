package com.reconvene.ui.pod

import android.content.Intent
import android.provider.CalendarContract
import com.reconvene.data.model.Pod

// Opens the phone's calendar app with the pod filled in. Nothing is saved until the user saves it there.
fun calendarIntent(pod: Pod, place: String): Intent =
    Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, pod.startsAt.toEpochMilli())
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, pod.endsAt.toEpochMilli())
        .putExtra(CalendarContract.Events.TITLE, pod.title)
        .putExtra(CalendarContract.Events.EVENT_LOCATION, place)
