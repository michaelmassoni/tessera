package io.github.michaelmassoni.tessera.messages.engine

/** An active SIM (or eSIM). [id] is Android's subscription id; [number] is its slot, from 1. */
data class Sim(
    val id: Int,
    val number: Int,
    val name: String,
)

/**
 * The phone's active SIMs and which one sends a message (docs/messages.md, Two SIMs). With fewer
 * than two there's nothing to choose, and Android's own default is used.
 */
data class Sims(
    val active: List<Sim> = emptyList(),
    /** Android's default SIM for messages, or [NONE] if it asks every time. */
    val default: Int = NONE,
) {
    val choice: Boolean get() = active.size > 1

    fun byId(id: Int): Sim? = active.firstOrNull { it.id == id }

    /**
     * The SIM to send with: the one [picked] for this message, else the one the conversation's newest
     * message came in or went out on ([used], newest first), else the default. One that's no longer
     * in the phone is passed over. [NONE] when there's no choice.
     */
    fun pick(
        picked: Int?,
        used: List<Int>,
    ): Int {
        if (!choice) return NONE
        return (listOfNotNull(picked) + used + default).firstOrNull { byId(it) != null } ?: active.first().id
    }

    /** [pick] for a conversation showing [messages], in date order. */
    fun pickFor(
        picked: Int?,
        messages: List<Message>,
    ): Int = if (choice) pick(picked, messages.asReversed().map { it.sim }) else NONE

    companion object {
        /** No particular SIM: Android's default. */
        const val NONE = -1

        /** SIMs from (id, slot from 0, carrier or given name): those with no name, or the same one, get their number. */
        fun named(sims: List<Triple<Int, Int, String>>): List<Sim> {
            val sorted = sims.sortedBy { it.second }
            return sorted.map { (id, slot, name) ->
                val number = slot + 1
                val shared = sorted.count { it.third.trim() == name.trim() } > 1
                Sim(
                    id,
                    number,
                    when {
                        name.isBlank() -> "SIM $number"
                        shared -> "${name.trim()} (SIM $number)"
                        else -> name.trim()
                    },
                )
            }
        }
    }
}
