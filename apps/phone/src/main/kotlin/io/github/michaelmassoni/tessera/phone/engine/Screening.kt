package io.github.michaelmassoni.tessera.phone.engine

/** What call screening does with an incoming call (docs/phone.md, "Call screening"). */
enum class ScreenAction { Ring, Silence, Decline }

/** Why a call was screened, for the notification. */
enum class ScreenReason { Hidden, Spam, Unknown }

/** Settings > Call screening. Everything rings by default. */
data class ScreeningRules(
    val unknown: ScreenAction = ScreenAction.Ring,
    val hidden: ScreenAction = ScreenAction.Ring,
    val spam: ScreenAction = ScreenAction.Ring,
    val repeatCallers: Boolean = true,
) {
    /** Whether any call would be screened at all. */
    val active: Boolean get() = unknown != ScreenAction.Ring || hidden != ScreenAction.Ring || spam != ScreenAction.Ring
}

/** What's known about an incoming caller when Telecom asks. */
data class Caller(
    /** Private or withheld: no number to look up. */
    val hidden: Boolean,
    val inContacts: Boolean = false,
    val reportedSpam: Boolean = false,
    /** Called within the last [Screening.REPEAT_WINDOW_MS]. */
    val calledRecently: Boolean = false,
)

data class Verdict(
    val action: ScreenAction,
    /** Null when the call rings. */
    val reason: ScreenReason? = null,
)

object Screening {
    /** A second call within this long gets through ("Let repeat callers through"). */
    const val REPEAT_WINDOW_MS = 15 * 60 * 1000L

    /** Contacts first, then hidden, reported spam and unknown numbers; then the repeat-caller exception. */
    fun decide(
        rules: ScreeningRules,
        caller: Caller,
    ): Verdict {
        val ring = Verdict(ScreenAction.Ring)
        return when {
            caller.inContacts -> ring
            caller.hidden -> verdict(rules.hidden, ScreenReason.Hidden)
            caller.reportedSpam -> verdict(rules.spam, ScreenReason.Spam)
            rules.repeatCallers && caller.calledRecently -> ring
            else -> verdict(rules.unknown, ScreenReason.Unknown)
        }
    }

    private fun verdict(
        action: ScreenAction,
        reason: ScreenReason,
    ) = if (action == ScreenAction.Ring) Verdict(action) else Verdict(action, reason)
}
