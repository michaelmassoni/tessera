package io.github.michaelmassoni.tessera.messages.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionsTest {
    @Test fun `parses each tapback`() {
        assertEquals(Reactions.Parsed("❤️", "See you at seven!"), Reactions.parse("Loved “See you at seven!”"))
        assertEquals(Reactions.Parsed("👍", "ok"), Reactions.parse("Liked “ok”"))
        assertEquals(Reactions.Parsed("👎", "ok"), Reactions.parse("Disliked “ok”"))
        assertEquals(Reactions.Parsed("😂", "ok"), Reactions.parse("Laughed at “ok”"))
        assertEquals(Reactions.Parsed("‼️", "ok"), Reactions.parse("Emphasized “ok”"))
        assertEquals(Reactions.Parsed("‼️", "ok"), Reactions.parse("Emphasised “ok”"))
        assertEquals(Reactions.Parsed("❓", "ok"), Reactions.parse("Questioned “ok”"))
        assertEquals(Reactions.Parsed("❤️", "ok"), Reactions.parse("Loved \"ok\""))
        assertEquals(Reactions.Parsed("❤️", null), Reactions.parse("Loved an image"))
    }

    @Test fun `parses emoji reactions and removals`() {
        assertEquals(Reactions.Parsed("🎉", "We got it"), Reactions.parse("Reacted 🎉 to “We got it”"))
        assertEquals(Reactions.Parsed("👍🏽", null), Reactions.parse("Reacted 👍🏽 to an image"))
        assertEquals(Reactions.Parsed("❤️", "ok", removed = true), Reactions.parse("Removed a heart from “ok”"))
        assertEquals(Reactions.Parsed("❓", "ok", removed = true), Reactions.parse("Removed a question mark from “ok”"))
        assertEquals(Reactions.Parsed("🎉", "ok", removed = true), Reactions.parse("Removed 🎉 from “ok”"))
    }

    @Test fun `ordinary texts are not reactions`() {
        assertNull(Reactions.parse("Loved it"))
        assertNull(Reactions.parse("Loved the movie, “really” good"))
        assertNull(Reactions.parse("Liked “”"))
        assertNull(Reactions.parse("Reacted badly to “that”"))
        assertNull(Reactions.parse("Removed the bins from “the kerb”"))
        assertNull(Reactions.parse("Hello"))
    }

    @Test fun `quotes match exactly or by a cut-short start`() {
        assertTrue(Reactions.matches("See you at seven!", "See you at seven!"))
        assertTrue(Reactions.matches("See you  at seven!", "See you at\nseven!"))
        assertTrue(Reactions.matches("I'll be a few minutes…", "I'll be a few minutes late, the tram's slow"))
        assertFalse(Reactions.matches("See you", "See you at seven!"))
        assertFalse(Reactions.matches("…", "anything"))
    }

    private fun m(
        id: String,
        body: String,
        date: Long,
        outgoing: Boolean = false,
        sender: String? = null,
        attachments: List<Attachment> = emptyList(),
    ) = Message(id, body, date, outgoing, sender = sender, attachments = attachments)

    @Test fun `a reaction folds into the message it quotes`() {
        val folded =
            Reactions.fold(
                listOf(
                    m("1", "See you at seven!", 1, outgoing = true),
                    m("2", "Perfect", 2),
                    m("3", "Loved “See you at seven!”", 3),
                ),
            )
        assertEquals(listOf("1", "2"), folded.map { it.id })
        assertEquals(listOf(Reaction("❤️", null, "3")), folded[0].reactions)
    }

    @Test fun `the newest earlier match wins and later messages are not targets`() {
        val folded =
            Reactions.fold(
                listOf(
                    m("1", "ok", 1, outgoing = true),
                    m("2", "ok", 2, outgoing = true),
                    m("3", "Liked “ok”", 3),
                    m("4", "ok", 4, outgoing = true),
                ),
            )
        assertEquals(listOf("3"), folded.single { it.id == "2" }.reactions.map { it.messageId })
        assertTrue(folded.single { it.id == "1" }.reactions.isEmpty())
    }

    @Test fun `unmatched and outgoing reaction texts stay texts`() {
        val folded =
            Reactions.fold(
                listOf(
                    m("1", "Hi", 1),
                    m("2", "Loved “something deleted”", 2),
                    m("3", "Loved “Hi”", 3, outgoing = true),
                ),
            )
        assertEquals(listOf("1", "2", "3"), folded.map { it.id })
        assertTrue(folded.all { it.reactions.isEmpty() })
    }

    @Test fun `an image reaction goes on the latest picture`() {
        val pic = listOf(Attachment("content://p", "image/jpeg"))
        val folded = Reactions.fold(listOf(m("1", "", 1, outgoing = true, attachments = pic), m("2", "x", 2), m("3", "Loved an image", 3)))
        assertEquals(listOf("❤️"), folded.single { it.id == "1" }.reactions.map { it.emoji })
    }

    @Test fun `a new reaction replaces the sender's last and a removal takes it away`() {
        val replaced =
            Reactions
                .fold(
                    listOf(m("1", "ok", 1, outgoing = true), m("2", "Liked “ok”", 2), m("3", "Loved “ok”", 3)),
                ).single()
        assertEquals(listOf("❤️" to 1), Reactions.summary(replaced.reactions))
        assertEquals(setOf("2", "3"), replaced.reactions.map { it.messageId }.toSet())

        val removed =
            Reactions
                .fold(
                    listOf(m("1", "ok", 1, outgoing = true), m("2", "Loved “ok”", 2), m("3", "Removed a heart from “ok”", 3)),
                ).single()
        assertTrue(Reactions.summary(removed.reactions).isEmpty())
        assertEquals(setOf("2", "3"), removed.reactions.map { it.messageId }.toSet())
    }

    @Test fun `a group's reactions are counted per emoji`() {
        val folded =
            Reactions
                .fold(
                    listOf(
                        m("1", "Pavlova?", 1, outgoing = true),
                        m("2", "Loved “Pavlova?”", 2, sender = "a"),
                        m("3", "Loved “Pavlova?”", 3, sender = "b"),
                        m("4", "Laughed at “Pavlova?”", 4, sender = "c"),
                    ),
                ).single()
        assertEquals(listOf("❤️" to 2, "😂" to 1), Reactions.summary(folded.reactions))
    }
}
