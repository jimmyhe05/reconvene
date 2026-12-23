package com.reconvene.data.remote

import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.model.PodMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ReviewSandboxTest {

    private val clock = Clock.fixed(Instant.parse("2026-11-16T15:00:00Z"), ZoneOffset.UTC)
    private val reviewer = PodMember("rev", "App reviewer")

    // Somewhere to be a member, an invite to answer and a group to host, all under their own account.
    @Test
    fun theReviewerTakesThePlaceOfTheSamplesYou() {
        val groups = sampleGroups(clock).map { group -> group.withYouAs(reviewer) }

        assertTrue(groups.any { group -> group.isMember("rev") && group.hostUid != "rev" })
        assertTrue(groups.any { group -> group.isInvited("rev") })
        assertTrue(groups.any { group -> group.hostUid == "rev" && group.hostName == "App reviewer" })
        assertTrue(groups.none { group -> group.isMember(LOCAL_USER.uid) || group.isInvited(LOCAL_USER.uid) })

        val messages = sampleMessages(clock).map { message -> message.withYouAs(reviewer) }
        assertEquals("App reviewer", messages.single { message -> message.authorUid == "rev" }.authorName)
        assertTrue(messages.none { message -> message.authorUid == LOCAL_USER.uid })
    }
}
