package com.reconvene.data.reminders

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.reconvene.ReconveneApplication
import com.reconvene.data.auth.actingUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// Posts one pod's reminder when its time comes, if the user is still going. The pod may have been
// canceled, or left on another phone, while this app was closed, so it asks the server first and
// falls back to the saved copy when offline.
class PodReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val podId = inputData.getString(POD_ID) ?: return Result.failure()
        val container = (applicationContext as ReconveneApplication).container
        try {
            withTimeoutOrNull(REFRESH_TIMEOUT_MS) { container.podRepository.refresh() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline: the saved copy decides.
        }
        val uid = container.authRepository.actingUser().first()?.uid
        val pod = container.podRepository.observePod(podId).first()
        if (pod == null || !reminderStillWanted(pod, uid, container.clock.instant())) return Result.success()
        ReminderNotifications.show(
            context = applicationContext,
            podId = pod.id,
            title = pod.title,
            building = pod.building,
            meetingPoint = pod.meetingPoint,
            startsAt = pod.startsAt,
        )
        return Result.success()
    }

    companion object {
        const val POD_ID = "podId"
        const val TITLE = "title"
        const val BUILDING = "building"
        const val MEETING_POINT = "meetingPoint"
        const val STARTS_AT = "startsAt"

        private const val REFRESH_TIMEOUT_MS = 10_000L
    }
}
