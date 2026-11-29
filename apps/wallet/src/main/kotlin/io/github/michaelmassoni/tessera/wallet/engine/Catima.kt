package io.github.michaelmassoni.tessera.wallet.engine

import com.google.zxing.BarcodeFormat
import io.github.michaelmassoni.tessera.core.settings.Csv
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What an import file came to. */
sealed interface Imported {
    data class Cards(
        val cards: List<Card>,
        /** Pictures that came with the cards, by card id. */
        val pictures: Map<String, Pictures> = emptyMap(),
    ) : Imported

    /** A password-protected Catima export (zip AES): not read in v0.1. */
    data object Encrypted : Imported

    /** Neither a Catima export nor a pass. */
    data object Unreadable : Imported
}

/**
 * Catima's export (docs/wallet.md, Imports and exports): a zip holding `catima.csv`, or the CSV
 * alone. Version 2 has a version line, then groups, cards and card-group sections; version 1 just
 * the cards. Sections are found by their header rows, so both read the same way.
 */
object Catima {
    private const val CSV = "catima.csv"
    private const val MAX_BYTES = 100L * 1024 * 1024
    private val cardsHeader = listOf("_id", "store")

    /** Any file Settings > Import takes: a Catima export, a `.pkpass` or a `.pkpasses` bundle. */
    fun importFile(
        bytes: ByteArray,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Imported {
        if (!PkPass.isZip(bytes)) return read(String(bytes, Charsets.UTF_8), now, zone)
        val entries =
            try {
                unzip(bytes)
            } catch (_: ZipException) {
                // Java's zip reader refuses encrypted entries.
                return Imported.Encrypted
            } catch (_: IllegalStateException) {
                return Imported.Unreadable
            }
        val csv = entries[CSV]
        if (csv == null) {
            val passes = PkPass.readWithPictures(bytes, now)
            return if (passes.cards.isEmpty()) Imported.Unreadable else passes
        }
        val ids = mutableMapOf<String, String>()
        val read = read(String(csv, Charsets.UTF_8), now, zone, ids) as? Imported.Cards ?: return Imported.Unreadable
        // card_<id>_front.png, _back.png and _icon.png (the logo), as Catima names them.
        val pictures =
            ids
                .mapNotNull { (catimaId, id) ->
                    fun picture(side: String) = entries["card_${catimaId}_$side.png"]
                    Pictures(logo = picture("icon"), front = picture("front"), back = picture("back"))
                        .takeUnless { it.isEmpty }
                        ?.let { id to it }
                }.toMap()
        return Imported.Cards(read.cards, pictures)
    }

    /** The zip's files by name (folders dropped), refusing one that unpacks past [MAX_BYTES]. */
    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = mutableMapOf<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val data = zip.readBytes()
                total += data.size
                if (total > MAX_BYTES) error("Too big")
                out[entry.name.substringAfterLast('/')] = data
            }
        }
        return out
    }

    fun read(
        text: String,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        // Filled with Catima's card ids and the ids the cards get here, to match their pictures.
        catimaIds: MutableMap<String, String>? = null,
    ): Imported {
        val rows = Csv.parse(text.removePrefix("\uFEFF"))
        val start = rows.indexOfFirst { it.take(2) == cardsHeader }
        if (start < 0) return Imported.Unreadable
        val header = rows[start]
        val col = header.withIndex().associate { (i, name) -> name to i }

        fun List<String>.at(name: String) = col[name]?.let { getOrNull(it) }.orEmpty()
        val cards =
            rows
                .drop(start + 1)
                .takeWhile { row -> row.size >= 2 && row.first() != "cardId" && row.first() != "_id" }
                .mapNotNull { row ->
                    val cardId = row.at("cardid")
                    val barcodeId = row.at("barcodeid")
                    val name = row.at("store")
                    val number = barcodeId.ifEmpty { cardId }
                    if (name.isBlank() || number.isEmpty()) return@mapNotNull null
                    val balance = row.at("balance").toBigDecimalOrNull()
                    Card(
                        id = Card.newId(),
                        name = name,
                        number = number,
                        format =
                            row
                                .at(
                                    "barcodetype",
                                ).takeIf { it.isNotEmpty() }
                                ?.let { runCatching { BarcodeFormat.valueOf(it) }.getOrNull() },
                        shown = if (barcodeId.isNotEmpty() && barcodeId != cardId) cardId else "",
                        color = row.at("headercolor").toIntOrNull(),
                        note = row.at("note"),
                        expiry =
                            row.at("expiry").toLongOrNull()?.let {
                                Instant
                                    .ofEpochMilli(it)
                                    .atZone(zone)
                                    .toLocalDate()
                                    .toEpochDay()
                            },
                        details =
                            if (balance != null && balance.signum() != 0) {
                                listOf(
                                    Detail(
                                        "",
                                        listOf(balance.toPlainString(), row.at("balancetype")).filter { it.isNotEmpty() }.joinToString(" "),
                                        Field.Balance,
                                    ),
                                )
                            } else {
                                emptyList()
                            },
                        starred = row.at("starstatus") == "1",
                        lastUsed = row.at("lastused").toLongOrNull()?.times(1000) ?: 0,
                        addedAt = now,
                    ).also { catimaIds?.put(row.at("_id"), it.id) }
                }
        return Imported.Cards(cards)
    }

    /**
     * [cards] as a Catima version 2 export (a zip with `catima.csv`). Details have no Catima
     * column, so they're added to the note as "label: value" lines.
     */
    fun write(
        cards: List<Card>,
        zone: ZoneId = ZoneId.systemDefault(),
        detailLabel: (Detail) -> String = { it.label },
        // Each card's pictures, written as Catima names them (card_<n>_icon.png and so on). A JPEG photo
        // keeps its bytes under the .png name: Catima reads either.
        pictures: (Card) -> Pictures? = { null },
    ): ByteArray {
        val csv =
            buildString {
                append(Csv.row(listOf("2")))
                append("\r\n")
                append(Csv.row(listOf("_id")))
                append("\r\n")
                append(
                    Csv.row(
                        listOf(
                            "_id",
                            "store",
                            "note",
                            "validfrom",
                            "expiry",
                            "balance",
                            "balancetype",
                            "cardid",
                            "barcodeid",
                            "barcodetype",
                            "barcodeencoding",
                            "headercolor",
                            "starstatus",
                            "lastused",
                            "archive",
                        ),
                    ),
                )
                cards.forEachIndexed { i, card ->
                    val note =
                        (
                            listOf(card.note) +
                                card.details.map { d -> listOf(detailLabel(d), d.value).filter { it.isNotBlank() }.joinToString(": ") }
                        ).filter { it.isNotBlank() }
                            .joinToString("\n")
                    val expiry =
                        card.expiry
                            ?.let {
                                LocalDate
                                    .ofEpochDay(
                                        it,
                                    ).atStartOfDay(zone)
                                    .toInstant()
                                    .toEpochMilli()
                                    .toString()
                            }.orEmpty()
                    append(
                        Csv.row(
                            listOf(
                                "${i + 1}",
                                card.name,
                                note,
                                "",
                                expiry,
                                "0",
                                "",
                                card.displayNumber,
                                if (card.shown.isNotBlank()) card.number else "",
                                card.format?.name.orEmpty(),
                                if (card.format != null) "UTF-8" else "",
                                card.color?.toString().orEmpty(),
                                if (card.starred) "1" else "0",
                                (card.lastUsed / 1000).toString(),
                                "0",
                            ),
                        ),
                    )
                }
                append("\r\n")
                append(Csv.row(listOf("cardId", "groupId")))
            }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(CSV))
            zip.write(csv.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            cards.forEachIndexed { i, card ->
                val p = pictures(card) ?: return@forEachIndexed
                for ((side, data) in listOf("icon" to p.logo, "front" to p.front, "back" to p.back)) {
                    data ?: continue
                    zip.putNextEntry(ZipEntry("card_${i + 1}_$side.png"))
                    zip.write(data)
                    zip.closeEntry()
                }
            }
        }
        return out.toByteArray()
    }
}
