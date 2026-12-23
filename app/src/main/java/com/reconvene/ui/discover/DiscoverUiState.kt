package com.reconvene.ui.discover

import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodTiming
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

sealed interface DiscoverUiState {
    data object Loading : DiscoverUiState
    data object Empty : DiscoverUiState
    data object Error : DiscoverUiState

    // Firebase is set up but nobody is signed in. Pods are only readable by signed-in BU users.
    data object SignedOut : DiscoverUiState

    // sections is empty when there are pods but the filter matches none of them.
    data class Content(
        val sections: List<PodSection>,
        val now: Instant,
        val viewerUid: String? = null,
        // Pods with a join or leave waiting for the server.
        val busyPodIds: Set<String> = emptySet(),
        val filter: PodFilter = PodFilter(),
        // Walking minutes by pod id, once the user turned on Nearest first. Pods in a building we
        // don't know the location of have no entry.
        val walkMinutes: Map<String, Int> = emptyMap(),
        val nearby: Nearby = Nearby.OFF,
        // The server couldn't be reached, so these are the pods saved on the phone.
        val outOfDate: Boolean = false,
    ) : DiscoverUiState {
        val podCount: Int
            get() = sections.sumOf { it.pods.size }
    }
}

enum class Nearby { OFF, LOCATING, ON }

data class PodSection(val heading: SectionHeading, val pods: List<Pod>)

sealed interface SectionHeading {
    data object NowAndSoon : SectionHeading
    data object LaterToday : SectionHeading
    data object Tomorrow : SectionHeading
    data class Day(val date: LocalDate) : SectionHeading
}

// Pods hosted by someone the viewer blocked, except one they're already going to, so they can still leave it.
internal fun Pod.isHiddenFrom(viewerUid: String, blocked: Set<String>): Boolean = hostUid in blocked && !hasMember(viewerUid)

private val listedTimings = setOf(PodTiming.UPCOMING, PodTiming.ONGOING)
internal val soonWindow: Duration = Duration.ofHours(2)

fun groupIntoSections(pods: List<Pod>, now: Instant, zone: ZoneId): List<PodSection> {
    val today = now.atZone(zone).toLocalDate()
    return pods
        .filter { it.timing(now) in listedTimings }
        .sortedBy { it.startsAt }
        .groupBy { pod ->
            val day = pod.startsAt.atZone(zone).toLocalDate()
            when {
                pod.startsAt < now.plus(soonWindow) -> SectionHeading.NowAndSoon
                day == today -> SectionHeading.LaterToday
                day == today.plusDays(1) -> SectionHeading.Tomorrow
                else -> SectionHeading.Day(day)
            }
        }
        .map { (heading, podsInSection) -> PodSection(heading, podsInSection) }
}
