package com.reconvene.data.remote

import com.google.firebase.firestore.FieldValue
import com.reconvene.data.model.ChatMessageReport
import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.newPrivateChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Date

class FirestoreChatMappingTest {

    private val now = Instant.parse("2026-11-16T15:00:00Z")
    private val fallEnd = Instant.parse("2026-12-20T05:00:00Z")
    private val maya = PodMember("maya", "Maya")
    private val ana = PodMember("ana", "Ana")
    private val ben = PodMember("ben", "Ben")

    private val group = Group(
        id = "g1",
        name = "Algorithms",
        course = null,
        fromPodId = "g1",
        hostUid = maya.uid,
        members = listOf(maya, ben, ana),
        archivesAt = fallEnd,
    )

    // ben started it.
    private val chat = group.newPrivateChat(ben.uid, ana.uid, now)

    // The document as the server keeps it once it has stamped the time.
    private fun stored(data: Map<String, Any?>): Map<String, Any?> = data + (ChatFields.LAST_MESSAGE_AT to Date.from(now))

    @Test
    fun aNewChatHasSortedAccessAndTheServersTime() {
        val data = chat.toNewFirestoreChat()

        assertEquals("g1", data[ChatFields.GROUP_ID])
        assertEquals(mapOf("ana" to "Ana", "ben" to "Ben"), data[ChatFields.PEOPLE])
        assertEquals(listOf("ana", "ben"), data[ChatFields.ACCESS])
        assertEquals("ben", data[ChatFields.STARTED_BY])
        assertEquals(false, data[ChatFields.ANSWERED])
        assertEquals(false, data[ChatFields.ENDED])
        assertEquals(Date.from(fallEnd), data[ChatFields.EXPIRES_AT])
        assertTrue(data[ChatFields.LAST_MESSAGE_AT] is FieldValue)
        assertEquals("ben", data[ChatFields.LAST_MESSAGE_BY])
    }

    @Test
    fun chatSurvivesRoundTrip() {
        assertEquals(chat, chatFromFirestore(chat.id, stored(chat.toNewFirestoreChat())))
        val answered = chat.copy(answered = true, ended = true)
        assertEquals(answered, chatFromFirestore(chat.id, stored(answered.toNewFirestoreChat())))
    }

    @Test
    fun aMalformedChatIsSkipped() {
        val good = stored(chat.toNewFirestoreChat())
        assertNull(chatFromFirestore(chat.id, good - ChatFields.STARTED_BY))
        assertNull(chatFromFirestore(chat.id, good + (ChatFields.ANSWERED to "no")))
        assertNull(chatFromFirestore(chat.id, good + (ChatFields.PEOPLE to mapOf("ana" to "Ana"))))
        // Until the server stamps it, there's no time to read.
        assertNull(chatFromFirestore(chat.id, chat.toNewFirestoreChat()))
    }

    @Test
    fun onlyTheOtherPersonsFirstMessageAnswersTheChat() {
        assertEquals(setOf(ChatFields.LAST_MESSAGE_AT, ChatFields.LAST_MESSAGE_BY), chat.stampFor(ben.uid).keys)
        assertEquals(true, chat.stampFor(ana.uid)[ChatFields.ANSWERED])
        assertEquals("ana", chat.stampFor(ana.uid)[ChatFields.LAST_MESSAGE_BY])
        assertFalse(chat.copy(answered = true).stampFor(ana.uid).containsKey(ChatFields.ANSWERED))
    }

    @Test
    fun aPrivateMessageExpiresWithItsChat() {
        val message = GroupMessage("m1", chat.id, ana.uid, ana.name, "Hi", now)
        val data = message.toNewFirestoreChatMessage(fallEnd)

        assertEquals(Date.from(fallEnd), data[ChatMessageFields.EXPIRES_AT])
        assertEquals("Hi", data[MessageFields.TEXT])
        assertTrue(data[MessageFields.SENT_AT] is FieldValue)
    }

    @Test
    fun aReportKeepsTheMessagesText() {
        val report = ChatMessageReport(chat.id, "m1", ben.uid, ana.uid, "Hi", ReportReason.HARASSMENT)
        val data = report.toNewFirestoreReport()

        assertEquals("m1_ben", report.documentId)
        assertEquals(chat.id, data[ChatReportFields.CHAT_ID])
        assertEquals("Hi", data[ChatReportFields.TEXT])
        assertEquals("ana", data[ReportFields.TARGET_UID])
        assertEquals("HARASSMENT", data[ReportFields.REASON])
        assertTrue(data[ReportFields.CREATED_AT] is FieldValue)
        assertFalse(data.containsKey(ReportFields.GROUP_ID))
    }
}
