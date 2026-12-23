package com.reconvene.ui.discover

import androidx.lifecycle.SavedStateHandle
import com.reconvene.data.location.GeoPoint
import com.reconvene.data.location.LocationRepository
import com.reconvene.data.location.buildingLocations
import com.reconvene.data.model.PodActionException
import com.reconvene.data.model.PodActionProblem
import com.reconvene.data.model.PodMember
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.repository.OfflineFirstGroupRepository
import com.reconvene.testing.FakeGroupDao
import com.reconvene.testing.FakeMessageDao
import com.reconvene.testing.GroupTestPodDao
import com.reconvene.testing.MainDispatcherRule
import com.reconvene.testing.TERRIER
import com.reconvene.testing.TestAuthRepository
import com.reconvene.testing.TestPodRepository
import com.reconvene.testing.testPod
import com.reconvene.ui.pod.PodMessage
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DiscoverViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("America/New_York")
    private val now = ZonedDateTime.of(2026, 10, 23, 14, 0, 0, 0, zone).toInstant()
    private val clock = Clock.fixed(now, zone)
    private val repository = TestPodRepository()
    private val auth = TestAuthRepository()
    private val messageDao = FakeMessageDao()
    private val groups = OfflineFirstGroupRepository(
        FakeGroupDao(messageDao), messageDao, GroupTestPodDao(), FakeGroupRemoteDataSource(clock, delayMillis = 0), clock,
    )

    private fun minutesFromNow(minutes: Long) = now.plus(Duration.ofMinutes(minutes))

    // Left open, the screen recomputes each minute, so "Starts in" counts down and a pod turns Ongoing.
    @Test
    fun eachTickRecomputesTheListAtTheCurrentTime() = runTest {
        var current = now
        val moving = object : Clock() {
            override fun getZone(): ZoneId = this@DiscoverViewModelTest.zone

            override fun withZone(zone: ZoneId): Clock = this

            override fun instant(): Instant = current
        }
        val ticks = MutableSharedFlow<Unit>(replay = 1).apply { tryEmit(Unit) }
        repository.cache(listOf(testPod(startsAt = minutesFromNow(3))))
        val viewModel = DiscoverViewModel(repository, auth, groups, moving, ticks = ticks)
        assertEquals(now, viewModel.content().now)

        current = minutesFromNow(5)
        ticks.emit(Unit)

        assertEquals(minutesFromNow(5), viewModel.content().now)
    }

    @Test
    fun aBlockedHostsPodsHideUntilUnblockedExceptOneYoureGoingTo() = runTest {
        val theirs = testPod(id = "theirs", startsAt = minutesFromNow(30))
        val joined = testPod(id = "joined", startsAt = minutesFromNow(40)).withMember(PodMember(TERRIER.uid, "Terrier"))
        repository.cache(listOf(theirs, joined))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        fun ids() = viewModel.content().sections.flatMap { it.pods }.map { it.id }

        groups.block(TERRIER.uid, PodMember(theirs.hostUid, theirs.hostName))
        assertEquals(listOf("joined"), ids())

        groups.unblock(TERRIER.uid, theirs.hostUid)
        assertEquals(listOf("theirs", "joined"), ids())
    }

    @Test
    fun startsInLoadingUntilRefreshFinishes() {
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        assertEquals(DiscoverUiState.Loading, viewModel.uiState.value)
    }

    @Test
    fun showsCachedPodsWhileRefreshingAndAfterItFails() = runTest {
        repository.cache(listOf(testPod(startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        assertTrue(viewModel.uiState.value is DiscoverUiState.Content)

        repository.failRefresh()
        assertTrue(viewModel.uiState.value is DiscoverUiState.Content)
    }

    @Test
    fun aFailedRefreshMarksCachedPodsOutOfDateUntilARetryWorks() = runTest {
        repository.cache(listOf(testPod(startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        assertEquals(false, viewModel.content().outOfDate)

        repository.failRefresh()
        assertEquals(true, viewModel.content().outOfDate)

        // Trying again keeps the list on screen rather than going back to Loading.
        viewModel.retry()
        assertEquals(false, viewModel.content().outOfDate)
        repository.finishRefresh(listOf(testPod(startsAt = minutesFromNow(30))))
        assertEquals(false, viewModel.content().outOfDate)
    }

    @Test
    fun groupsPodsIntoSectionsInStartOrder() = runTest {
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        repository.finishRefresh(
            listOf(
                testPod(id = "monday", startsAt = ZonedDateTime.of(2026, 10, 26, 9, 0, 0, 0, zone).toInstant()),
                testPod(id = "tonight", startsAt = minutesFromNow(5 * 60)),
                testPod(id = "ongoing", startsAt = minutesFromNow(-30)),
                testPod(id = "tomorrow", startsAt = ZonedDateTime.of(2026, 10, 24, 10, 0, 0, 0, zone).toInstant()),
                testPod(id = "soon", startsAt = minutesFromNow(45)),
            )
        )

        val content = viewModel.uiState.value as DiscoverUiState.Content
        assertEquals(
            listOf(
                SectionHeading.NowAndSoon to listOf("ongoing", "soon"),
                SectionHeading.LaterToday to listOf("tonight"),
                SectionHeading.Tomorrow to listOf("tomorrow"),
                SectionHeading.Day(LocalDate.of(2026, 10, 26)) to listOf("monday"),
            ),
            content.sections.map { section -> section.heading to section.pods.map { it.id } },
        )
    }

    private fun DiscoverViewModel.listedIds() =
        (uiState.value as DiscoverUiState.Content).sections.flatMap { section -> section.pods.map { it.id } }

    @Test
    fun filterNarrowsTheListAndNoMatchesStillShowsContent() = runTest {
        repository.cache(
            listOf(
                testPod(id = "algo", startsAt = minutesFromNow(30)).copy(title = "Algorithms exam review"),
                testPod(id = "chem", startsAt = minutesFromNow(60)).copy(title = "Organic chemistry"),
            )
        )
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        viewModel.updateFilter { PodFilter(query = "algorithms") }
        assertEquals(listOf("algo"), viewModel.listedIds())

        viewModel.updateFilter { PodFilter(query = "physics") }
        val noMatches = viewModel.uiState.value as DiscoverUiState.Content
        assertEquals(0, noMatches.podCount)
        assertEquals("physics", noMatches.filter.query)

        viewModel.clearFilter()
        assertEquals(listOf("algo", "chem"), viewModel.listedIds())
    }

    @Test
    fun eachFilterChangeBuildsOnTheCurrentFilter() = runTest {
        repository.cache(listOf(testPod(startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        viewModel.updateFilter { it.copy(query = "mugar") }
        viewModel.updateFilter { it.copy(today = true) }

        assertEquals(PodFilter(query = "mugar", today = true), (viewModel.uiState.value as DiscoverUiState.Content).filter)
    }

    @Test
    fun myPodsFilterUsesTheSignedInUser() = runTest {
        val joined = testPod(id = "joined", startsAt = minutesFromNow(30))
        repository.cache(
            listOf(
                joined.copy(members = joined.members + PodMember(TERRIER.uid, "Terrier")),
                testPod(id = "other", startsAt = minutesFromNow(60)),
            )
        )
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        viewModel.updateFilter { PodFilter(mine = true) }

        assertEquals(listOf("joined"), viewModel.listedIds())
    }

    @Test
    fun filterComesBackFromSavedStateAfterProcessDeath() = runTest {
        repository.cache(listOf(testPod(startsAt = minutesFromNow(30))))
        val savedState = SavedStateHandle()
        DiscoverViewModel(repository, auth, groups, clock, savedState).updateFilter { PodFilter(query = "mugar", today = true) }

        val restored = DiscoverViewModel(repository, auth, groups, clock, savedState)

        assertEquals(PodFilter(query = "mugar", today = true), (restored.uiState.value as DiscoverUiState.Content).filter)
    }

    @Test
    fun showsEmptyWhenOnlyEndedOrCanceledPods() = runTest {
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        repository.finishRefresh(
            listOf(
                testPod(id = "ended", startsAt = minutesFromNow(-120), durationMinutes = 60),
                testPod(id = "canceled", startsAt = minutesFromNow(60), canceled = true),
            )
        )

        assertEquals(DiscoverUiState.Empty, viewModel.uiState.value)
    }

    // Pulling down reloads from the server while the list stays on screen.
    @Test
    fun pullingToRefreshShowsRefreshingUntilTheNewPodsArrive() = runTest {
        repository.cache(listOf(testPod(id = "first", startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        repository.finishRefresh(listOf(testPod(id = "first", startsAt = minutesFromNow(30))))
        assertEquals(false, viewModel.isRefreshing.value)

        viewModel.refresh()
        assertEquals(true, viewModel.isRefreshing.value)
        assertEquals(1, viewModel.content().podCount)

        repository.finishRefresh(
            listOf(testPod(id = "first", startsAt = minutesFromNow(30)), testPod(id = "new", startsAt = minutesFromNow(60))),
        )
        assertEquals(false, viewModel.isRefreshing.value)
        assertEquals(2, viewModel.content().podCount)
    }

    @Test
    fun aFailedPullStopsRefreshingAndMarksThePodsOutOfDate() = runTest {
        repository.cache(listOf(testPod(startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        repository.finishRefresh(listOf(testPod(startsAt = minutesFromNow(30))))

        viewModel.refresh()
        repository.failRefresh()

        assertEquals(false, viewModel.isRefreshing.value)
        assertEquals(true, viewModel.content().outOfDate)
    }

    // Only a pull shows the spinner; the first load has its own placeholders.
    @Test
    fun theFirstLoadIsNotShownAsAPull() = runTest {
        repository.cache(listOf(testPod(startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        assertEquals(false, viewModel.isRefreshing.value)
    }

    // A pull that replaces the first load, which is still running, keeps spinning until its own reload ends.
    @Test
    fun pullingDuringTheFirstLoadSpinsUntilThePullFinishes() = runTest {
        repository.cache(listOf(testPod(startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        viewModel.refresh()
        assertEquals(true, viewModel.isRefreshing.value)

        repository.finishRefresh(listOf(testPod(startsAt = minutesFromNow(30))))
        assertEquals(false, viewModel.isRefreshing.value)
    }

    @Test
    fun comingBackAfterAMinuteLoadsNewPodsWithoutPulling() = runTest {
        var time = now
        val moving = object : Clock() {
            override fun instant() = time
            override fun getZone(): ZoneId = this@DiscoverViewModelTest.zone
            override fun withZone(zone: ZoneId) = this
        }
        val viewModel = DiscoverViewModel(repository, auth, groups, moving)
        repository.finishRefresh(emptyList())
        assertEquals(DiscoverUiState.Empty, viewModel.uiState.value)
        repository.finishRefresh(listOf(testPod(startsAt = minutesFromNow(30))))

        time = now.plusSeconds(59)
        viewModel.shown()
        assertEquals(DiscoverUiState.Empty, viewModel.uiState.value)

        time = now.plusSeconds(60)
        viewModel.shown()
        assertEquals(1, viewModel.content().podCount)
    }

    @Test
    fun showsErrorWhenRefreshFailsWithNothingCachedAndRecoversOnRetry() = runTest {
        repository.failRefresh()
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        assertEquals(DiscoverUiState.Error, viewModel.uiState.value)

        viewModel.retry()
        assertEquals(DiscoverUiState.Loading, viewModel.uiState.value)

        repository.finishRefresh(listOf(testPod(startsAt = minutesFromNow(30))))
        assertTrue(viewModel.uiState.value is DiscoverUiState.Content)
    }

    @Test
    fun signedOutUserIsAskedToSignInAndPodsLoadAfterSigningIn() = runTest {
        auth.currentUser.value = null
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        assertEquals(DiscoverUiState.SignedOut, viewModel.uiState.value)

        auth.currentUser.value = TERRIER
        assertEquals(DiscoverUiState.Loading, viewModel.uiState.value)

        repository.finishRefresh(listOf(testPod(startsAt = minutesFromNow(30))))
        assertEquals(TERRIER.uid, (viewModel.uiState.value as DiscoverUiState.Content).viewerUid)
    }

    @Test
    fun joinMarksThePodBusyUntilTheServerAnswers() = runTest {
        repository.cache(listOf(testPod(id = "a1", startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        val answer = CompletableDeferred<Unit>()
        repository.joinAnswer = answer

        viewModel.join("a1")
        assertEquals(setOf("a1"), (viewModel.uiState.value as DiscoverUiState.Content).busyPodIds)

        answer.complete(Unit)
        assertEquals(emptySet<String>(), (viewModel.uiState.value as DiscoverUiState.Content).busyPodIds)
        assertEquals(listOf("a1" to PodMember(TERRIER.uid, "Terrier")), repository.joins)
        assertNull(viewModel.message.value)
    }

    @Test
    fun leavingOffersUndoWhichJoinsTheSamePodOnce() = runTest {
        repository.cache(listOf(testPod(id = "a1", startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        viewModel.leave("a1")
        assertEquals(PodMessage.LEFT, viewModel.message.value)

        viewModel.undoLeave()
        viewModel.undoLeave()
        assertEquals(listOf("a1" to PodMember(TERRIER.uid, "Terrier")), repository.joins)
    }

    @Test
    fun refusedOrFailedJoinShowsAMessageOnce() = runTest {
        repository.cache(listOf(testPod(id = "a1", startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)

        repository.joinError = PodActionException(PodActionProblem.FULL)
        viewModel.join("a1")
        assertEquals(PodMessage.FULL, viewModel.message.value)
        viewModel.messageShown()
        assertNull(viewModel.message.value)

        repository.joinError = IOException("Network unavailable")
        viewModel.join("a1")
        assertEquals(PodMessage.FAILED, viewModel.message.value)
    }

    @Test
    fun canceledPodLeavesTheListWithAConfirmation() = runTest {
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        repository.finishRefresh(listOf(testPod(id = "a1", startsAt = minutesFromNow(30))))

        viewModel.cancel("a1")

        assertEquals(PodMessage.CANCELED, viewModel.message.value)
        assertEquals(DiscoverUiState.Empty, viewModel.uiState.value)
    }

    @Test
    fun failedCancelKeepsThePodAndSaysWhy() = runTest {
        repository.cache(listOf(testPod(id = "a1", startsAt = minutesFromNow(30))))
        val viewModel = DiscoverViewModel(repository, auth, groups, clock)
        repository.cancelError = IOException("Network unavailable")

        viewModel.cancel("a1")

        assertEquals(PodMessage.FAILED, viewModel.message.value)
        assertTrue(viewModel.uiState.value is DiscoverUiState.Content)
    }

    // Two pods in the same section: Questrom starts first, but GSU is next door to where we are.
    private suspend fun nearbyViewModel(location: LocationRepository): DiscoverViewModel {
        repository.cache(
            listOf(
                testPod(id = "questrom", startsAt = minutesFromNow(20)).copy(building = "Questrom"),
                testPod(id = "gsu", startsAt = minutesFromNow(40)).copy(building = "GSU"),
                testPod(id = "dorm", startsAt = minutesFromNow(30)).copy(building = "My dorm lounge"),
            )
        )
        return DiscoverViewModel(repository, auth, groups, clock, locationRepository = location)
    }

    private fun DiscoverViewModel.content() = uiState.value as DiscoverUiState.Content

    private fun DiscoverUiState.Content.order() = sections.flatMap { section -> section.pods.map { it.id } }

    @Test
    fun nearestFirstSortsBySectionWalkAndLeavesUnknownBuildingsLast() = runTest {
        val viewModel = nearbyViewModel(FixedLocation(buildingLocations.getValue("Mugar Library")))
        assertEquals(listOf("questrom", "dorm", "gsu"), viewModel.content().order())

        viewModel.findNearby()

        val content = viewModel.content()
        assertEquals(Nearby.ON, content.nearby)
        assertEquals(listOf("gsu", "questrom", "dorm"), content.order())
        assertEquals(setOf("gsu", "questrom"), content.walkMinutes.keys)
        assertTrue(content.walkMinutes.getValue("gsu") < content.walkMinutes.getValue("questrom"))
    }

    @Test
    fun turningNearestFirstOffGoesBackToTimeOrder() = runTest {
        val viewModel = nearbyViewModel(FixedLocation(buildingLocations.getValue("Mugar Library")))
        viewModel.findNearby()

        viewModel.stopNearby()

        assertEquals(Nearby.OFF, viewModel.content().nearby)
        assertEquals(listOf("questrom", "dorm", "gsu"), viewModel.content().order())
        assertEquals(emptyMap<String, Int>(), viewModel.content().walkMinutes)
    }

    @Test
    fun noLocationFixLeavesNearestFirstOffAndSaysWhy() = runTest {
        val viewModel = nearbyViewModel(FixedLocation(null))

        viewModel.findNearby()

        assertEquals(Nearby.OFF, viewModel.content().nearby)
        assertEquals(PodMessage.LOCATION_UNAVAILABLE, viewModel.message.value)
    }

    @Test
    fun tooFarToWalkKeepsTimeOrderAndSaysWhy() = runTest {
        val viewModel = nearbyViewModel(FixedLocation(GeoPoint(37.4220, -122.0841)))

        viewModel.findNearby(precise = false)

        assertEquals(Nearby.OFF, viewModel.content().nearby)
        assertEquals(listOf("questrom", "dorm", "gsu"), viewModel.content().order())
        assertEquals(PodMessage.LOCATION_FAR, viewModel.message.value)
    }

    @Test
    fun aDeniedPermissionKeepsTimeOrderAndSaysWhy() = runTest {
        val viewModel = nearbyViewModel(FixedLocation(buildingLocations.getValue("Mugar Library")))

        viewModel.locationDenied()

        assertEquals(Nearby.OFF, viewModel.content().nearby)
        assertEquals(PodMessage.LOCATION_DENIED, viewModel.message.value)
    }

    @Test
    fun anApproximateLocationStillSortsButWarnsUntilPreciseIsOn() = runTest {
        val viewModel = nearbyViewModel(FixedLocation(buildingLocations.getValue("Mugar Library")))

        viewModel.findNearby(precise = false)

        assertEquals(Nearby.ON, viewModel.content().nearby)
        assertEquals(PodMessage.LOCATION_APPROXIMATE, viewModel.message.value)

        // Still approximate after a trip to Settings: the warning stays.
        viewModel.locationAllowed(precise = false)
        assertEquals(PodMessage.LOCATION_APPROXIMATE, viewModel.message.value)

        viewModel.locationAllowed(precise = true)
        assertEquals(null, viewModel.message.value)
    }

    @Test
    fun turningOnPreciseFindsTheUserAgain() = runTest {
        val location = CountingLocation(buildingLocations.getValue("Mugar Library"))
        val viewModel = nearbyViewModel(location)

        viewModel.findNearby(precise = false)
        assertEquals(1, location.requests)

        // Still approximate: no new request.
        viewModel.locationAllowed(precise = false)
        assertEquals(1, location.requests)

        viewModel.locationAllowed(precise = true)
        assertEquals(2, location.requests)
        assertEquals(Nearby.ON, viewModel.content().nearby)

        // Already precise now, so coming back again doesn't ask a third time.
        viewModel.locationAllowed(precise = true)
        assertEquals(2, location.requests)
    }

    @Test
    fun allowingLocationTakesDownOnlyTheDeniedMessage() = runTest {
        val viewModel = nearbyViewModel(FixedLocation(null))

        viewModel.locationDenied()
        viewModel.locationAllowed()
        assertEquals(null, viewModel.message.value)

        // A different message stays up.
        viewModel.findNearby()
        viewModel.locationAllowed()
        assertEquals(PodMessage.LOCATION_UNAVAILABLE, viewModel.message.value)
    }
}

private class FixedLocation(private val point: GeoPoint?) : LocationRepository {
    override suspend fun currentLocation(): GeoPoint? = point
}

private class CountingLocation(private val point: GeoPoint) : LocationRepository {
    var requests = 0

    override suspend fun currentLocation(): GeoPoint {
        requests++
        return point
    }
}
