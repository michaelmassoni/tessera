package io.github.michaelmassoni.tessera.messages.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaTest {
    @Test fun `pictures and videos, newest first, without audio`() {
        val messages =
            listOf(
                Message(
                    "1",
                    "",
                    100,
                    outgoing = false,
                    attachments = listOf(Attachment("p1", "image/jpeg"), Attachment("a1", "audio/amr")),
                ),
                Message("2", "look", 300, outgoing = true, attachments = listOf(Attachment("v1", "video/mp4"))),
                Message("3", "no pictures", 400, outgoing = false),
                Message("4", "", 200, outgoing = false, attachments = listOf(Attachment("p2", "image/png"), Attachment("p3", "image/gif"))),
            )
        val media = conversationMedia(messages)
        assertEquals(listOf("v1", "p2", "p3", "p1"), media.map { it.attachment.uri })
        assertEquals(listOf(true, false, false, false), media.map { it.isVideo })
        assertEquals(300L, media.first().date)
    }
}
