package com.reconvene.data.remote

import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.model.keepProblem
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Test

class FakePodRemoteDataSourceTest {

    private val clock = Clock.fixed(Instant.parse("2026-11-24T20:00:00Z"), ZoneOffset.UTC)

    // Someone trying the demo is alone, so this is their only way to see a pod become a group.
    @Test
    fun theSamplesHaveARunningPodTheUserCanKeepAsAGroup() = runTest {
        val yours = FakePodRemoteDataSource(clock).fetchPods().single { pod -> pod.hostUid == LOCAL_USER.uid }

        assertNull(yours.keepProblem(LOCAL_USER.uid, "Statistics homework", clock.instant()))
    }
}
