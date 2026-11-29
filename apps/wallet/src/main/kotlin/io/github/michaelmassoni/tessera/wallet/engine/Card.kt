package io.github.michaelmassoni.tessera.wallet.engine

import com.google.zxing.BarcodeFormat
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.text.Normalizer
import java.util.UUID

/** Labels Wallet writes itself (from Google Wallet links and imports), shown in the app's language. */
enum class Field {
    Member,
    Points,
    Balance,
    CardNumber,
    Pin,
    Provider,
    Venue,
    Section,
    Row,
    Seat,
    Gate,
    Holder,
    Passenger,
    Boarding,
    Confirmation,
    From,
    To,
}

/** A line of a pass: a [label] as the pass wrote it, or one of Wallet's own [field]s. */
@Serializable
data class Detail(
    val label: String,
    val value: String,
    val field: Field? = null,
)

/** A loyalty card or pass (docs/wallet.md, Cards). */
@Serializable
data class Card(
    val id: String,
    val name: String,
    /** What the barcode holds. */
    val number: String,
    /** How it's drawn; null for No barcode. */
    @Serializable(with = FormatSerializer::class)
    val format: BarcodeFormat? = BarcodeFormat.CODE_128,
    /** The number printed under the barcode, when it isn't [number]. */
    val shown: String = "",
    /** ARGB, from a pass or import or picked; null follows the theme. */
    val color: Int? = null,
    val note: String = "",
    /** Days since 1970-01-01. */
    val expiry: Long? = null,
    val details: List<Detail> = emptyList(),
    val starred: Boolean = false,
    /** When the card was last opened, epoch millis. */
    val lastUsed: Long = 0,
    val addedAt: Long = 0,
    /** Picture files in the app's card images (data/CardImages): the shop's logo, the card's two sides. */
    val logo: String? = null,
    val front: String? = null,
    val back: String? = null,
) {
    /** What's printed under the barcode. */
    val displayNumber: String get() = shown.ifBlank { number }

    /** The same card added twice (an import run again). */
    fun sameAs(other: Card): Boolean =
        name.trim().equals(other.name.trim(), ignoreCase = true) && number == other.number && format == other.format

    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}

object Cards {
    /** Starred first, then the most recently opened, then by name. */
    fun sorted(cards: List<Card>): List<Card> =
        cards.sortedWith(
            compareByDescending<Card> { it.starred }
                .thenByDescending { it.lastUsed }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )

    /** Cards matching every word of [query] in name, number, note or details, ignoring case and accents. */
    fun search(
        cards: List<Card>,
        query: String,
    ): List<Card> {
        val words = fold(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return cards
        return cards.filter { card ->
            val text =
                fold(
                    buildString {
                        append(card.name)
                            .append(' ')
                            .append(card.number)
                            .append(' ')
                            .append(card.shown)
                            .append(' ')
                            .append(card.note)
                        card.details.forEach { append(' ').append(it.label).append(' ').append(it.value) }
                    },
                )
            words.all { it in text }
        }
    }

    /** [current] plus the [incoming] cards it doesn't have yet. @return the cards and how many were skipped. */
    fun merge(
        current: List<Card>,
        incoming: List<Card>,
    ): Pair<List<Card>, Int> {
        val out = current.toMutableList()
        var skipped = 0
        for (card in incoming) {
            if (out.any { it.sameAs(card) }) skipped++ else out += card
        }
        return out to skipped
    }

    private fun fold(text: String): String =
        Normalizer
            .normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
}

/** Barcode types are stored by ZXing's name ("CODE_128"), as Catima writes them. */
object FormatSerializer : KSerializer<BarcodeFormat> {
    override val descriptor = PrimitiveSerialDescriptor("BarcodeFormat", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: BarcodeFormat,
    ) = encoder.encodeString(value.name)

    override fun deserialize(decoder: Decoder): BarcodeFormat = BarcodeFormat.valueOf(decoder.decodeString())
}

/** "#RRGGBB" or "rgb(r, g, b)" as opaque ARGB; null if neither. */
internal fun parseColor(text: String?): Int? {
    val t = text?.trim() ?: return null
    Regex("^#?([0-9a-fA-F]{6})$").find(t)?.let { return (0xFF000000 or it.groupValues[1].toLong(16)).toInt() }
    Regex("^rgba?\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})").find(t)?.let { m ->
        val (r, g, b) = m.destructured
        return (0xFF shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
    }
    return null
}

/** A new card's pictures as image files (PNG or JPEG), from a pass or an import, not yet saved. */
class Pictures(
    val logo: ByteArray? = null,
    val front: ByteArray? = null,
    val back: ByteArray? = null,
) {
    val isEmpty: Boolean get() = logo == null && front == null && back == null
}
