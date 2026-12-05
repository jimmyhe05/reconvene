package com.reconvene.data.model

import com.reconvene.testing.TEST_HOST
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class PrivateChatTest {

    private val now = Instant.parse("2026-11-16T15:00:00Z")
    private val fallEnd = Instant.parse("2026-12-20T05:00:00Z")
    private val ana = PodMember("ana", "Ana")
    private val ben = PodMember("ben", "Ben")
    private val cal = PodMember("cal", "Cal")

    private val group = Group(
        id = "g",
        name = "Algorithms study group",
        course = "CS 501",
        fromPodId = "g",
        hostUid = TEST_HOST.uid,
        members = listOf(TEST_HOST, ben, ana),
        invited = listOf(cal),
        archivesAt = fallEnd,
    )

    private val chat = group.newPrivateChat(ben.uid, ana.uid, now)

    @Test
    fun bothPeopleGetTheSameChatId() {
        assertEquals("g_ana_ben", privateChatId("g", "ben", "ana"))
        assertEquals("g_ana_ben", privateChatId("g", "ana", "ben"))
        assertEquals("g_ana_ben", chat.id)
    }

    @Test
    fun aNewChatIsUnansweredAndLastsUntilTheGroupIsReadOnly() {
        assertEquals(listOf(ana, ben), chat.people)
        assertEquals(ben.uid, chat.startedBy)
        assertFalse(chat.answered)
        assertFalse(chat.ended)
        assertEquals(fallEnd, chat.expiresAt)
        assertEquals(ana, chat.other(ben.uid))
        assertEquals(ben, chat.other(ana.uid))
    }

    @Test
    fun onlyTwoMembersOfAnOpenGroupStartOneChat() {
        assertNull(group.startChatProblem(ben.uid, ana.uid, existing = null, now))
        assertEquals(ChatProblem.NOT_IN_CHAT, group.startChatProblem(ben.uid, ben.uid, null, now))
        assertEquals(ChatProblem.GONE, group.startChatProblem(ben.uid, cal.uid, null, now))
        assertEquals(ChatProblem.GONE, group.startChatProblem(cal.uid, ben.uid, null, now))
        assertEquals(ChatProblem.GONE, group.startChatProblem(ben.uid, ana.uid, null, fallEnd))
        assertEquals(ChatProblem.GONE, group.copy(disbanded = true).startChatProblem(ben.uid, ana.uid, null, now))
        assertEquals(ChatProblem.ALREADY_STARTED, group.startChatProblem(ana.uid, ben.uid, chat, now))
        assertEquals(ChatProblem.ENDED, group.startChatProblem(ana.uid, ben.uid, chat.copy(ended = true), now))
    }

    @Test
    fun theStarterWaitsForAReplyThenBothChatFreely() {
        assertEquals(ChatProblem.WAITING_FOR_REPLY, chat.sendProblem(ben.uid, group, now))
        assertNull(chat.sendProblem(ana.uid, group, now))

        val later = now.plus(Duration.ofMinutes(5))
        val answered = chat.withMessage(ana.uid, later)
        assertTrue(answered.answered)
        assertEquals(later, answered.lastMessageAt)
        assertEquals(ana.uid, answered.lastMessageBy)
        assertNull(answered.sendProblem(ben.uid, group, later))

        // The starter writing again doesn't answer it.
        assertFalse(chat.withMessage(ben.uid, later).answered)
    }

    @Test
    fun theChatIsGoneOnceEitherLeavesOrTheGroupCloses() {
        assertTrue(chat.isLive(group, now))
        assertFalse(chat.isLive(group.withoutMember(ana.uid), now))
        assertFalse(chat.isLive(group.copy(disbanded = true), now))
        assertFalse(chat.isLive(group, fallEnd))
        assertFalse(chat.isLive(null, now))
        assertFalse(chat.copy(ended = true).isLive(group, now))
        assertEquals(ChatProblem.GONE, chat.sendProblem(ana.uid, group.withoutMember(ben.uid), now))
        assertEquals(ChatProblem.NOT_IN_CHAT, chat.sendProblem(cal.uid, group, now))
    }

    @Test
    fun unreadOnlyForTheOtherPersonsNewMessages() {
        val fromAna = chat.withMessage(ana.uid, now.plusSeconds(60))

        assertFalse(chat.hasUnread(ben.uid, lastReadAt = null))
        assertTrue(chat.hasUnread(ana.uid, lastReadAt = null))
        assertTrue(fromAna.hasUnread(ben.uid, lastReadAt = now))
        assertFalse(fromAna.hasUnread(ben.uid, lastReadAt = now.plusSeconds(60)))
    }
}
