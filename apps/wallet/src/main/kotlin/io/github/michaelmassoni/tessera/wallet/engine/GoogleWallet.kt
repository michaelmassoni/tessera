package io.github.michaelmassoni.tessera.wallet.engine

import com.google.zxing.BarcodeFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.Base64

/** What an "Add to Google Wallet" link held. */
sealed interface Linked {
    /** The passes written in the link, and how many it only names (kept on Google's servers). */
    data class Passes(
        val cards: List<Card>,
        val onServer: Int,
    ) : Linked

    /** Not a Google Wallet save link. */
    data object NotALink : Linked

    /** A save link whose token won't decode. */
    data object Unreadable : Linked
}

/**
 * "Add to Google Wallet" links: `https://pay.google.com/gp/v/save/<JWT>`. The JWT's payload holds
 * the passes (objects) and their programmes (classes) when the issuer wrote them into the link
 * (docs/wallet.md). The signature isn't checked: that needs Google's keys over the network.
 */
object GoogleWallet {
    private val json = Json { ignoreUnknownKeys = true }

    /** Kinds of pass, by the payload keys' prefix ("loyaltyObjects", "loyaltyClasses"). */
    private val kinds = listOf("loyalty", "giftCard", "offer", "eventTicket", "flight", "transit", "generic")

    fun isLink(text: String): Boolean = token(text) != null

    fun read(
        text: String,
        now: Long = System.currentTimeMillis(),
    ): Linked {
        val token = token(text) ?: return Linked.NotALink
        val payload =
            runCatching {
                val body = token.split('.').getOrNull(1) ?: return Linked.Unreadable
                val claims = json.parseToJsonElement(String(Base64.getUrlDecoder().decode(body))).jsonObj
                claims?.get("payload").jsonObj
            }.getOrNull() ?: return Linked.Unreadable
        val classes =
            kinds
                .flatMap { kind -> payload["${kind}Classes"].jsonArr.orEmpty().mapNotNull { it.jsonObj } }
                .associateBy { it["id"].str }
        val cards = mutableListOf<Card>()
        var onServer = 0
        for (kind in kinds) {
            for (obj in payload["${kind}Objects"].jsonArr.orEmpty().mapNotNull { it.jsonObj }) {
                val card = card(kind, obj, classes[obj["classId"].str], now)
                if (card == null) onServer++ else cards += card
            }
        }
        if (cards.isEmpty() && onServer == 0) return Linked.Unreadable
        return Linked.Passes(cards, onServer)
    }

    /** The JWT of a save link, or null. */
    private fun token(text: String): String? {
        val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https" || uri.host?.lowercase() != "pay.google.com") return null
        val path = uri.rawPath ?: return null
        val prefix = "/gp/v/save/"
        if (!path.startsWith(prefix)) return null
        return path.removePrefix(prefix).trim('/').takeIf { it.count { c -> c == '.' } >= 1 }
    }

    private fun card(
        kind: String,
        obj: JsonObject,
        cls: JsonObject?,
        now: Long,
    ): Card? {
        val barcode = obj["barcode"].jsonObj
        val value = barcode?.get("value").str
        val fallbackNumber =
            when (kind) {
                "loyalty" -> obj["accountId"].str
                "giftCard" -> obj["cardNumber"].str
                else -> ""
            }
        val number = value.ifEmpty { fallbackNumber }
        // An object with only its ids: the pass itself is on Google's servers.
        if (number.isEmpty()) return null
        val format = if (value.isEmpty()) null else format(barcode?.get("type").str)
        val details = mutableListOf<Detail>()

        fun add(
            field: Field,
            text: String,
        ) {
            if (text.isNotBlank()) details += Detail("", text.trim(), field)
        }
        val name =
            when (kind) {
                "loyalty" -> {
                    add(Field.Member, obj["accountName"].str)
                    obj["loyaltyPoints"].jsonObj?.let { points ->
                        val balance = balance(points["balance"].jsonObj)
                        val label = points["label"].str.ifEmpty { points["localizedLabel"].local }
                        if (balance.isNotEmpty()) {
                            if (label.isEmpty()) add(Field.Points, balance) else details += Detail(label, balance)
                        }
                    }
                    cls
                        ?.get("programName")
                        .str
                        .ifEmpty { cls?.get("localizedProgramName").local }
                        .ifEmpty { cls?.get("issuerName").str }
                }

                "giftCard" -> {
                    if (value.isNotEmpty()) add(Field.CardNumber, obj["cardNumber"].str)
                    add(Field.Pin, obj["pin"].str)
                    add(Field.Balance, balance(obj["balance"].jsonObj))
                    cls
                        ?.get("merchantName")
                        .str
                        .ifEmpty { cls?.get("localizedMerchantName").local }
                        .ifEmpty { cls?.get("issuerName").str }
                }

                "offer" -> {
                    add(Field.Provider, cls?.get("provider").str.ifEmpty { cls?.get("localizedProvider").local })
                    cls
                        ?.get("title")
                        .str
                        .ifEmpty { cls?.get("localizedTitle").local }
                        .ifEmpty { cls?.get("issuerName").str }
                }

                "eventTicket" -> {
                    add(
                        Field.Venue,
                        cls
                            ?.get("venue")
                            .jsonObj
                            ?.get("name")
                            .local,
                    )
                    obj["seatInfo"].jsonObj?.let { seat ->
                        add(Field.Section, seat["section"].local)
                        add(Field.Row, seat["row"].local)
                        add(Field.Seat, seat["seat"].local)
                        add(Field.Gate, seat["gate"].local)
                    }
                    add(Field.Holder, obj["ticketHolderName"].str)
                    cls?.get("eventName").local.ifEmpty { cls?.get("issuerName").str }
                }

                "flight" -> {
                    val header = cls?.get("flightHeader").jsonObj
                    val carrier =
                        header
                            ?.get("carrier")
                            .jsonObj
                            ?.get("carrierIataCode")
                            .str
                    val flight = carrier + header?.get("flightNumber").str
                    val from =
                        cls
                            ?.get("origin")
                            .jsonObj
                            ?.get("airportIataCode")
                            .str
                    val to =
                        cls
                            ?.get("destination")
                            .jsonObj
                            ?.get("airportIataCode")
                            .str
                    add(Field.Passenger, obj["passengerName"].str)
                    obj["boardingAndSeatingInfo"].jsonObj?.let { seating ->
                        add(Field.Seat, seating["seatNumber"].str)
                        add(Field.Boarding, seating["boardingGroup"].str)
                    }
                    add(Field.Confirmation, obj["reservationInfo"].jsonObj?.get("confirmationCode").str)
                    listOf(flight, listOfNotNull(from, to).filter { it.isNotEmpty() }.joinToString(" → "))
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .ifEmpty { cls?.get("issuerName").str }
                }

                "transit" -> {
                    obj["ticketLeg"].jsonObj?.let { leg ->
                        add(Field.From, leg["originName"].local)
                        add(Field.To, leg["destinationName"].local)
                    }
                    add(Field.Passenger, obj["passengerNames"].str)
                    cls?.get("transitOperatorName").local.ifEmpty { cls?.get("issuerName").str }
                }

                else -> {
                    obj["header"].local.takeIf { it.isNotEmpty() }?.let { details += Detail("", it) }
                    obj["subheader"].local.takeIf { it.isNotEmpty() }?.let { details += Detail("", it) }
                    obj["cardTitle"].local.ifEmpty { cls?.get("issuerName").str }
                }
            }
        for (module in cls?.get("textModulesData").jsonArr.orEmpty() + obj["textModulesData"].jsonArr.orEmpty()) {
            val m = module.jsonObj ?: continue
            val body = m["body"].str.ifEmpty { m["localizedBody"].local }
            if (body.isNotBlank()) details += Detail(m["header"].str.ifEmpty { m["localizedHeader"].local }, body)
        }
        val shown =
            barcode
                ?.get("alternateText")
                .str
                .takeIf { it != number }
                .orEmpty()
        return Card(
            id = Card.newId(),
            name = name.ifBlank { obj["id"].str.substringAfter('.') },
            number = number,
            format = format,
            shown = shown,
            color = parseColor(obj["hexBackgroundColor"].str.ifEmpty { cls?.get("hexBackgroundColor").str }),
            expiry =
                expiry(
                    obj["validTimeInterval"]
                        .jsonObj
                        ?.get("end")
                        .jsonObj
                        ?.get("date")
                        .str,
                ),
            details = details,
            addedAt = now,
        )
    }

    /** Google's barcode type names, new ("PDF_417") and old ("pdf417"), as ZXing's. Text-only: null. */
    internal fun format(type: String): BarcodeFormat? =
        when (type.replace("_", "").lowercase()) {
            "qrcode" -> BarcodeFormat.QR_CODE
            "pdf417" -> BarcodeFormat.PDF_417
            "aztec" -> BarcodeFormat.AZTEC
            "code128" -> BarcodeFormat.CODE_128
            "code39" -> BarcodeFormat.CODE_39
            "ean13" -> BarcodeFormat.EAN_13
            "ean8" -> BarcodeFormat.EAN_8
            "upca" -> BarcodeFormat.UPC_A
            "itf14" -> BarcodeFormat.ITF
            "datamatrix" -> BarcodeFormat.DATA_MATRIX
            "codabar" -> BarcodeFormat.CODABAR
            "" -> BarcodeFormat.QR_CODE
            else -> null
        }

    /** A loyalty balance (`string`, `int`, `double` or `money`) or a gift card's money, as text. */
    private fun balance(b: JsonObject?): String {
        b ?: return ""
        b["string"].str.takeIf { it.isNotEmpty() }?.let { return it }
        b["int"].str.takeIf { it.isNotEmpty() }?.let { return it }
        b["double"].str.takeIf { it.isNotEmpty() }?.let { return it }
        val money = b["money"].jsonObj ?: b.takeIf { it.containsKey("micros") } ?: return ""
        val micros = (money["micros"] as? JsonPrimitive)?.longOrNull ?: money["micros"].str.toLongOrNull() ?: return ""
        val amount =
            java.math.BigDecimal
                .valueOf(micros, 6)
                .setScale(2, java.math.RoundingMode.HALF_UP)
                .toPlainString()
        return listOf(amount, money["currencyCode"].str).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** An ISO 8601 date-time's own date, as days since 1970. */
    internal fun expiry(text: String): Long? =
        text.takeIf { it.isNotBlank() }?.let { t ->
            runCatching { OffsetDateTime.parse(t).toLocalDate().toEpochDay() }
                .recoverCatching { LocalDate.parse(t.take(10)).toEpochDay() }
                .getOrNull()
        }

    private val JsonElement?.jsonObj get() = this as? JsonObject
    private val JsonElement?.jsonArr get() = this as? JsonArray
    private val JsonElement?.str: String get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()

    /** A LocalizedString's default value (or a plain string). */
    private val JsonElement?.local: String
        get() =
            (this as? JsonObject)
                ?.get("defaultValue")
                .jsonObj
                ?.get("value")
                .str
                .takeIf { it.isNotEmpty() }
                ?: str
}
