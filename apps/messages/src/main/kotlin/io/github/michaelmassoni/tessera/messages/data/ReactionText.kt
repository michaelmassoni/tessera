package io.github.michaelmassoni.tessera.messages.data

import android.content.Context
import io.github.michaelmassoni.tessera.messages.R
import io.github.michaelmassoni.tessera.messages.engine.Reactions

/**
 * An iPhone reaction text as the list and notifications show it: "Reacted ❤️ to “See you at
 * seven!”" instead of "Loved “See you at seven!”". Null for any other text, or when the setting
 * to show reactions as emoji is off (docs/messages.md).
 */
fun Context.reactionText(body: String): String? {
    if (!MessagesPrefs(this).iphoneReactions) return null
    val reaction = Reactions.parse(body) ?: return null
    val target = reaction.quote?.let { getString(R.string.reaction_quote, it) } ?: getString(R.string.reaction_picture)
    return getString(if (reaction.removed) R.string.reaction_removed else R.string.reaction_added, reaction.emoji, target)
}
