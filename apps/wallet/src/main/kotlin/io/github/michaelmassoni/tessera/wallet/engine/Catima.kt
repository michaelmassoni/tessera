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
    private val cardsHeader = listOf("_id", "store")

    /** Any file Settings > Import takes: a Catima export, a `.pkpass` or a `.pkpasses` bundle. */
    fun importFile(
        bytes: ByteArray,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Imported {
        if (!PkPass.isZip(bytes)) return read(String(bytes, Charsets.UTF_8), now, zone)
        val csv =
            try {
                findCsv(bytes)
            } catch (_: ZipException) {
                // Java's zip reader refuses encrypted entries.
                return Imported.Encrypted
            }
        if (csv != null) return read(csv, now, zone)
        val passes = PkPass.read(bytes, now)
        return if (passes.isEmpty()) Imported.Unreadable else Imported.Cards(passes)
    }

    private fun findCsv(bytes: ByteArray): String? {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                if (entry.name.substringAfterLast('/') == CSV) {
                    return String(zip.readBytes(), Charsets.UTF_8)
                }
            }
        }
    }

    fun read(
        text: String,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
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
                    )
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
        }
        return out.toByteArray()
    }
}
