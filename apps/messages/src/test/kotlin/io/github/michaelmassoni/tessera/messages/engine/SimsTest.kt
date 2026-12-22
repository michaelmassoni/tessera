package io.github.michaelmassoni.tessera.messages.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class SimsTest {
    private val home = Sim(3, 1, "Telstra")
    private val work = Sim(5, 2, "Work")
    private val two = Sims(listOf(home, work), default = 3)

    private fun message(
        date: Long,
        sim: Int,
    ) = Message("s$date", "Hi", date, outgoing = false, sim = sim)

    @Test
    fun `with one SIM or none, Android's default is used whatever was picked`() {
        assertEquals(Sims.NONE, Sims().pick(3, listOf(3)))
        assertEquals(Sims.NONE, Sims(listOf(home), default = 3).pick(3, listOf(3)))
    }

    @Test
    fun `a reply goes out on the SIM of the newest message`() {
        assertEquals(5, two.pickFor(null, listOf(message(1, 3), message(2, 5))))
        assertEquals(3, two.pickFor(null, listOf(message(1, 5), message(2, 3))))
    }

    @Test
    fun `the SIM picked for a message wins`() {
        assertEquals(3, two.pickFor(3, listOf(message(1, 5))))
    }

    @Test
    fun `a message that doesn't say its SIM is passed over`() {
        assertEquals(5, two.pickFor(null, listOf(message(1, 5), message(2, Sims.NONE))))
    }

    @Test
    fun `a SIM that's gone is passed over`() {
        assertEquals(5, two.pick(9, listOf(9, 5)))
        assertEquals(3, two.pick(9, listOf(9)))
    }

    @Test
    fun `a new conversation uses the default, or the first SIM if Android asks every time`() {
        assertEquals(5, two.copy(default = 5).pick(null, emptyList()))
        assertEquals(3, two.copy(default = Sims.NONE).pick(null, emptyList()))
    }

    @Test
    fun `SIMs are in slot order, and told apart when names don't`() {
        assertEquals(
            listOf(Sim(8, 1, "Telstra"), Sim(4, 2, "Work")),
            Sims.named(listOf(Triple(4, 1, "Work"), Triple(8, 0, "Telstra "))),
        )
        assertEquals(
            listOf("Telstra (SIM 1)", "Telstra (SIM 2)"),
            Sims.named(listOf(Triple(1, 0, "Telstra"), Triple(2, 1, "Telstra"))).map { it.name },
        )
        assertEquals(listOf("SIM 1", "SIM 2"), Sims.named(listOf(Triple(1, 0, ""), Triple(2, 1, ""))).map { it.name })
    }
}
