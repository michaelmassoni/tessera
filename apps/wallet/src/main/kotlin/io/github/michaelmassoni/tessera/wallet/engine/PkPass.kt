package io.github.michaelmassoni.tessera.wallet.engine

import com.google.zxing.BarcodeFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * Apple Wallet passes (`.pkpass`: a zip with `pass.json`) and bundles of them (`.pkpasses`: a zip of
 * `.pkpass` files). docs/wallet.md, `.pkpass` files. The signature isn't checked.
 */
object PkPass {
    private val json = Json { ignoreUnknownKeys = true }
    private val styles = listOf("storeCard", "coupon", "eventTicket", "boardingPass", "generic")
    private val fieldGroups = listOf("headerFields", "primaryFields", "secondaryFields", "auxiliaryFields", "backFields")

    /** Whether [bytes] look like a zip (both kinds are). */
    fun isZip(bytes: ByteArray): Boolean = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    /** The passes in [bytes]; empty if it isn't a pass or bundle. */
    fun read(
        bytes: ByteArray,
        now: Long = System.currentTimeMillis(),
    ): List<Card> = readWithPictures(bytes, now).cards

    /** The passes in [bytes] with their logos (`logo.png`, else `icon.png`; the sharper `@2x` first). */
    fun readWithPictures(
        bytes: ByteArray,
        now: Long = System.currentTimeMillis(),
    ): Imported.Cards {
        val entries = runCatching { unzip(bytes) }.getOrNull() ?: return Imported.Cards(emptyList())
        entries["pass.json"]?.let { pass ->
            val card = runCatching { card(pass, strings(entries), now) }.getOrNull() ?: return Imported.Cards(emptyList())
            val logo = listOf("logo@2x.png", "logo.png", "icon@2x.png", "icon.png").firstNotNullOfOrNull { entries[it] }
            return Imported.Cards(listOf(card), if (logo == null) emptyMap() else mapOf(card.id to Pictures(logo = logo)))
        }
        val passes =
            entries
                .filterKeys { it.endsWith(".pkpass", ignoreCase = true) }
                .toSortedMap()
                .values
                .map { readWithPictures(it, now) }
        return Imported.Cards(passes.flatMap { it.cards }, passes.fold(emptyMap()) { all, p -> all + p.pictures })
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = mutableMapOf<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val data = zip.readBytes()
                total += data.size
                // A pass is a few hundred KB; refuse a zip bomb rather than fill memory.
                if (total > MAX_BYTES) error("Too big")
                out[entry.name] = data
            }
        }
        return out
    }

    /** The pass's English strings, else its first language's; keys to text. */
    private fun strings(entries: Map<String, ByteArray>): Map<String, String> {
        val files = entries.filterKeys { it.endsWith(".lproj/pass.strings") }
        val chosen = files.entries.firstOrNull { it.key.startsWith("en") } ?: files.entries.minByOrNull { it.key } ?: return emptyMap()
        return parseStrings(decodeStrings(chosen.value))
    }

    /** `.strings` files are UTF-16 (with a byte order mark) or UTF-8. */
    private fun decodeStrings(bytes: ByteArray): String =
        when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        }

    /** `"key" = "value";` lines; comments and anything else ignored. */
    internal fun parseStrings(text: String): Map<String, String> {
        val quoted = "\"((?:[^\"\\\\]|\\\\.)*)\""
        return Regex("$quoted\\s*=\\s*$quoted\\s*;").findAll(text).associate { m ->
            unescape(m.groupValues[1]) to unescape(m.groupValues[2])
        }
    }

    private fun unescape(s: String): String =
        s.replace(Regex("\\\\(.)")) {
            when (val c = it.groupValues[1]) {
                "n" -> "\n"
                "t" -> "\t"
                else -> c
            }
        }

    private fun card(
        passJson: ByteArray,
        strings: Map<String, String>,
        now: Long,
    ): Card? {
        val pass = json.parseToJsonElement(String(passJson, Charsets.UTF_8).removePrefix("\uFEFF")) as? JsonObject ?: return null

        fun local(text: String) = strings[text] ?: text
        val barcode = (pass["barcodes"] as? JsonArray)?.firstOrNull() as? JsonObject ?: pass["barcode"] as? JsonObject
        val message = barcode?.get("message").str
        val style = styles.firstNotNullOfOrNull { pass[it] as? JsonObject }
        val details =
            fieldGroups.flatMap { group ->
                (style?.get(group) as? JsonArray).orEmpty().mapNotNull { f ->
                    val field = f as? JsonObject ?: return@mapNotNull null
                    val value = local(field["value"].str).trim()
                    if (value.isEmpty()) null else Detail(local(field["label"].str).trim(), value)
                }
            }
        val serial = pass["serialNumber"].str
        val number = message.ifEmpty { serial }
        if (number.isEmpty()) return null
        val name =
            local(pass["organizationName"].str)
                .ifBlank { local(pass["logoText"].str) }
                .ifBlank { local(pass["description"].str) }
        return Card(
            id = Card.newId(),
            name = name.trim(),
            number = number,
            format = if (message.isEmpty()) null else format(barcode?.get("format").str),
            shown = local(barcode?.get("altText").str).takeIf { it != number }.orEmpty(),
            color = parseColor(pass["backgroundColor"].str),
            expiry = GoogleWallet.expiry(pass["expirationDate"].str),
            details = details,
            addedAt = now,
        )
    }

    private fun format(name: String): BarcodeFormat? =
        when (name) {
            "PKBarcodeFormatQR" -> BarcodeFormat.QR_CODE
            "PKBarcodeFormatPDF417" -> BarcodeFormat.PDF_417
            "PKBarcodeFormatAztec" -> BarcodeFormat.AZTEC
            "PKBarcodeFormatCode128" -> BarcodeFormat.CODE_128
            else -> null
        }

    private val JsonElement?.str: String get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()

    private const val MAX_BYTES = 20L * 1024 * 1024
}
