package io.github.michaelmassoni.tessera.wallet.engine

import com.google.zxing.BarcodeFormat
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CardsTest {
    private fun card(
        id: String,
        name: String,
        number: String = "1",
        starred: Boolean = false,
        used: Long = 0,
    ) = Card(id, name, number, starred = starred, lastUsed = used)

    @Test fun `starred first, then last used, then by name`() {
        val cards = listOf(card("a", "Zoo"), card("b", "apple"), card("c", "Mid", used = 5), card("d", "Star", starred = true))
        assertEquals(listOf("d", "c", "b", "a"), Cards.sorted(cards).map { it.id })
    }

    @Test fun `search ignores case and accents and looks in details`() {
        val cards =
            listOf(
                card("a", "Café Rewards", "123"),
                card("b", "Flybuys", "6014").copy(details = listOf(Detail("Level", "Gold"))),
            )
        assertEquals(listOf("a"), Cards.search(cards, "cafe").map { it.id })
        assertEquals(listOf("b"), Cards.search(cards, "GOLD fly").map { it.id })
        assertEquals(2, Cards.search(cards, "  ").size)
    }

    @Test fun `merge skips the same card`() {
        val a = card("a", "Flybuys", "6014")
        val (merged, skipped) = Cards.merge(listOf(a), listOf(a.copy(id = "x", name = " flybuys"), card("y", "Other")))
        assertEquals(listOf("a", "y"), merged.map { it.id })
        assertEquals(1, skipped)
    }

    @Test fun `cards round trip through JSON, no barcode included`() {
        val json = Json { encodeDefaults = true }
        val cards = listOf(card("a", "A"), card("b", "B").copy(format = null, color = 0xFF112233.toInt(), expiry = 20_000))
        assertEquals(cards, json.decodeFromString<List<Card>>(json.encodeToString(cards)))
        assertTrue(json.encodeToString(cards).contains("\"CODE_128\""))
    }

    @Test fun `barcode checks say what's wrong`() {
        assertEquals(Problem.NoNumber, Check.barcode("", BarcodeFormat.CODE_128))
        assertNull(Check.barcode("ABC-123", BarcodeFormat.CODE_128))
        assertEquals(Problem.DigitsOnly, Check.barcode("12A", BarcodeFormat.EAN_13))
        assertEquals(Problem.Length(listOf(12, 13)), Check.barcode("12345", BarcodeFormat.EAN_13))
        assertNull(Check.barcode("931000012345", BarcodeFormat.EAN_13))
        assertEquals(Problem.OddDigits, Check.barcode("123", BarcodeFormat.ITF))
        assertEquals(Problem.CantDraw, Check.barcode("café", BarcodeFormat.CODE_39))
        assertNull(Check.barcode("anything at all", null))
        assertEquals(Problem.NoName, Check.card(card("a", " ")))
    }

    @Test fun `colours read as hex or rgb`() {
        assertEquals(0xFF1A2B3C.toInt(), parseColor("#1a2b3c"))
        assertEquals(0xFFFF8000.toInt(), parseColor("rgb(255, 128, 0)"))
        assertNull(parseColor("blue"))
    }
}

class GoogleWalletTest {
    private fun link(payload: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val header = enc.encodeToString("""{"alg":"RS256","typ":"JWT"}""".toByteArray())
        val body =
            enc.encodeToString(
                """{"iss":"x@y.iam.gserviceaccount.com","aud":"google","typ":"savetowallet","payload":$payload}""".toByteArray(),
            )
        return "https://pay.google.com/gp/v/save/$header.$body.c2lnbmF0dXJl"
    }

    @Test fun `a loyalty card with its class`() {
        val url =
            link(
                """
                {"loyaltyClasses":[{"id":"338.rewards","issuerName":"Shop Ltd","programName":"Shop Rewards","hexBackgroundColor":"#0055AA"}],
                 "loyaltyObjects":[{"id":"338.member-1","classId":"338.rewards","state":"ACTIVE","accountId":"MEM-1","accountName":"Jane Doe",
                   "barcode":{"type":"CODE_128","value":"6014000012345","alternateText":"6014 0000 1234 5"},
                   "loyaltyPoints":{"label":"Points","balance":{"int":1200}},
                   "textModulesData":[{"header":"Level","body":"Gold"}]}]}
                """.trimIndent(),
            )
        val result = GoogleWallet.read(url, now = 7) as Linked.Passes
        val card = result.cards.single()
        assertEquals(0, result.onServer)
        assertEquals("Shop Rewards", card.name)
        assertEquals("6014000012345", card.number)
        assertEquals("6014 0000 1234 5", card.shown)
        assertEquals(BarcodeFormat.CODE_128, card.format)
        assertEquals(0xFF0055AA.toInt(), card.color)
        assertEquals(
            listOf(Detail("", "Jane Doe", Field.Member), Detail("Points", "1200"), Detail("Level", "Gold")),
            card.details,
        )
        assertEquals(7, card.addedAt)
    }

    @Test fun `every kind of pass, and ones kept on Google's servers`() {
        val url =
            link(
                """
                {"genericObjects":[{"id":"1.g","cardTitle":{"defaultValue":{"language":"en","value":"Gym"}},
                   "header":{"defaultValue":{"language":"en","value":"Member"}},"barcode":{"type":"QR_CODE","value":"GYM-1"},
                   "validTimeInterval":{"end":{"date":"2027-01-31T23:59:00+11:00"}}}],
                 "giftCardClasses":[{"id":"1.gc","merchantName":"Books"}],
                 "giftCardObjects":[{"id":"1.gc1","classId":"1.gc","cardNumber":"999","pin":"12","balance":{"micros":25500000,"currencyCode":"AUD"}}],
                 "eventTicketClasses":[{"id":"1.e","eventName":{"defaultValue":{"language":"en","value":"Concert"}},
                   "venue":{"name":{"defaultValue":{"language":"en","value":"Arena"}}}}],
                 "eventTicketObjects":[{"id":"1.e1","classId":"1.e","seatInfo":{"row":{"defaultValue":{"language":"en","value":"C"}},
                   "seat":{"defaultValue":{"language":"en","value":"12"}}},"barcode":{"type":"textOnly","value":"TICKET-9"}}],
                 "flightClasses":[{"id":"1.f","flightHeader":{"carrier":{"carrierIataCode":"QF"},"flightNumber":"1"},
                   "origin":{"airportIataCode":"SYD"},"destination":{"airportIataCode":"LHR"}}],
                 "flightObjects":[{"id":"1.f1","classId":"1.f","passengerName":"DOE/JANE","barcode":{"type":"AZTEC","value":"M1DOE"}}],
                 "offerObjects":[{"id":"1.o","classId":"1.oc"}]}
                """.trimIndent(),
            )
        val result = GoogleWallet.read(url) as Linked.Passes
        assertEquals(1, result.onServer)
        val byName = result.cards.associateBy { it.name }
        assertEquals(setOf("Gym", "Books", "Concert", "QF1 SYD → LHR"), byName.keys)
        assertEquals(LocalDate.of(2027, 1, 31).toEpochDay(), byName.getValue("Gym").expiry)
        assertEquals(BarcodeFormat.QR_CODE, byName.getValue("Gym").format)
        val gift = byName.getValue("Books")
        assertEquals("999", gift.number)
        assertNull(gift.format)
        assertEquals(listOf(Detail("", "12", Field.Pin), Detail("", "25.50 AUD", Field.Balance)), gift.details)
        val ticket = byName.getValue("Concert")
        assertNull(ticket.format)
        assertEquals(listOf(Field.Venue, Field.Row, Field.Seat), ticket.details.map { it.field })
        assertEquals(BarcodeFormat.AZTEC, byName.getValue("QF1 SYD → LHR").format)
    }

    @Test fun `links that aren't save links, or don't decode`() {
        assertEquals(Linked.NotALink, GoogleWallet.read("https://example.org/gp/v/save/a.b.c"))
        assertEquals(Linked.NotALink, GoogleWallet.read("not a link"))
        assertEquals(Linked.Unreadable, GoogleWallet.read("https://pay.google.com/gp/v/save/abc.!!!.def"))
        assertEquals(Linked.Unreadable, GoogleWallet.read(link("{}")))
        assertTrue(GoogleWallet.isLink(link("{}")))
    }
}

class PkPassTest {
    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, data) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val passJson =
        """
        {"formatVersion":1,"passTypeIdentifier":"pass.com.example","serialNumber":"S1","organizationName":"Cinema",
         "description":"Ticket","backgroundColor":"rgb(20, 30, 40)","expirationDate":"2026-12-24T20:00:00-05:00",
         "barcodes":[{"format":"PKBarcodeFormatQR","message":"TICKET-42","messageEncoding":"iso-8859-1","altText":"42"}],
         "eventTicket":{"primaryFields":[{"key":"event","label":"event_label","value":"Film"}],
           "secondaryFields":[{"key":"seat","label":"Seat","value":"F7"},{"key":"empty","label":"Nothing","value":""}],
           "backFields":[{"key":"n","label":"Number","value":1234}]}}
        """.trimIndent().toByteArray()

    @Test fun `a pass, with its strings`() {
        val strings =
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
                "/* c */\n\"event_label\" = \"Event \\\"name\\\"\";\n".toByteArray(Charsets.UTF_16LE)
        val card =
            PkPass
                .read(
                    zip("pass.json" to passJson, "en.lproj/pass.strings" to strings, "logo.png" to ByteArray(3)),
                    now = 1,
                ).single()
        assertEquals("Cinema", card.name)
        assertEquals("TICKET-42", card.number)
        assertEquals("42", card.shown)
        assertEquals(BarcodeFormat.QR_CODE, card.format)
        assertEquals(0xFF141E28.toInt(), card.color)
        assertEquals(LocalDate.of(2026, 12, 24).toEpochDay(), card.expiry)
        assertEquals(listOf(Detail("Event \"name\"", "Film"), Detail("Seat", "F7"), Detail("Number", "1234")), card.details)
    }

    @Test fun `a bundle of passes, and things that aren't passes`() {
        val one = zip("pass.json" to passJson)
        val bundle = zip("a.pkpass" to one, "b.pkpass" to one)
        assertEquals(2, PkPass.read(bundle).size)
        assertTrue(PkPass.read(zip("readme.txt" to ByteArray(1))).isEmpty())
        assertTrue(PkPass.read("not a zip".toByteArray()).isEmpty())
    }

    @Test fun `old single barcode passes`() {
        val old = """{"organizationName":"Shop","barcode":{"format":"PKBarcodeFormatPDF417","message":"X1"},"storeCard":{}}""".toByteArray()
        val card = PkPass.read(zip("pass.json" to old)).single()
        assertEquals(BarcodeFormat.PDF_417, card.format)
        assertEquals("", card.shown)
    }
}

class CatimaTest {
    private val utc = ZoneOffset.UTC

    // As Catima 2.x writes it (CatimaExporter: RFC 4180, CRLF, sections split by a blank line).
    private val export =
        "2\r\n\r\n_id\r\nShops\r\n\r\n" +
            "_id,store,note,validfrom,expiry,balance,balancetype,cardid,barcodeid," +
            "barcodetype,barcodeencoding,headercolor,starstatus,lastused,archive\r\n" +
            "1,Flybuys,\"two\r\n\r\nlines, quoted\",,1798675200000,0,,6014 1234,60141234,CODE_128,ISO-8859-1,-16744448,1,1764000000,0\r\n" +
            "2,Library,,,,12.50,AUD,L-77,,,,,0,0,0\r\n" +
            "3,Gym,,,,0,,G1,,QR_CODE,UTF-8,,0,0,1\r\n" +
            "\r\ncardId,groupId\r\n1,Shops\r\n"

    @Test fun `reads a Catima export`() {
        val cards = (Catima.read(export, now = 5, zone = utc) as Imported.Cards).cards
        assertEquals(listOf("Flybuys", "Library", "Gym"), cards.map { it.name })
        val fly = cards[0]
        assertEquals("60141234", fly.number)
        assertEquals("6014 1234", fly.shown)
        assertEquals(BarcodeFormat.CODE_128, fly.format)
        assertEquals("two\r\n\r\nlines, quoted", fly.note)
        assertEquals(LocalDate.of(2026, 12, 31).toEpochDay(), fly.expiry)
        assertEquals(-16744448, fly.color)
        assertTrue(fly.starred)
        assertEquals(1_764_000_000_000, fly.lastUsed)
        val lib = cards[1]
        assertEquals("L-77", lib.number)
        assertNull(lib.format)
        assertEquals(listOf(Detail("", "12.50 AUD", Field.Balance)), lib.details)
        assertEquals(BarcodeFormat.QR_CODE, cards[2].format)
    }

    @Test fun `exports Catima can read, and reads them back`() {
        val cards =
            listOf(
                Card(
                    "a",
                    "Flybuys",
                    "60141234",
                    BarcodeFormat.CODE_128,
                    shown = "6014 1234",
                    color = -16744448,
                    expiry = 20_000,
                    starred = true,
                    lastUsed = 9_000,
                ),
                Card("b", "Pass, \"quoted\"", "X", null, details = listOf(Detail("Seat", "F7"), Detail("", "3", Field.Seat))),
            )
        val zip = Catima.write(cards, utc, detailLabel = { d -> d.field?.name ?: d.label })
        val back = (Catima.importFile(zip, now = 0, zone = utc) as Imported.Cards).cards
        assertEquals(
            cards.map { it.copy(id = "", details = emptyList(), note = "") },
            back.map { it.copy(id = "", note = "", addedAt = 0) },
        )
        assertEquals("Seat: F7\nSeat: 3", back[1].note)
    }

    @Test fun `encrypted exports and other files`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("catima.csv"))
            z.write("x".toByteArray())
            z.closeEntry()
        }
        val bytes = out.toByteArray()
        bytes[6] = (bytes[6].toInt() or 1).toByte() // "encrypted" flag of the first entry
        assertEquals(Imported.Encrypted, Catima.importFile(bytes))
        assertEquals(Imported.Unreadable, Catima.importFile("hello".toByteArray()))
    }
}

class CheckDigitTest {
    @Test fun `EAN and UPC numbers typed without their check digit get it`() {
        assertEquals("9310000123458", Check.complete("931000012345", BarcodeFormat.EAN_13))
        assertEquals("96385074", Check.complete("9638507", BarcodeFormat.EAN_8))
        assertEquals("036000291452", Check.complete("03600029145", BarcodeFormat.UPC_A))
        assertEquals("01234565", Check.complete("0123456", BarcodeFormat.UPC_E))
        assertEquals("9310000123458", Check.complete("9310000123458", BarcodeFormat.EAN_13))
        assertEquals("12345", Check.complete("12345", BarcodeFormat.CODE_128))
    }
}

class PicturesTest {
    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, data) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val pass =
        """{"organizationName":"Shop","barcode":{"format":"PKBarcodeFormatQR","message":"X1"},"storeCard":{}}"""
            .toByteArray()

    @Test fun `a pass brings its sharpest logo, else its icon`() {
        val big = byteArrayOf(2)
        val withLogo =
            PkPass.readWithPictures(
                zip(
                    "pass.json" to pass,
                    "logo.png" to byteArrayOf(1),
                    "logo@2x.png" to big,
                    "icon.png" to byteArrayOf(3),
                ),
            )
        assertArrayEquals(big, withLogo.pictures.getValue(withLogo.cards.single().id).logo)
        val iconOnly = PkPass.readWithPictures(zip("pass.json" to pass, "icon.png" to byteArrayOf(3)))
        assertArrayEquals(byteArrayOf(3), iconOnly.pictures.getValue(iconOnly.cards.single().id).logo)
        assertTrue(PkPass.readWithPictures(zip("pass.json" to pass)).pictures.isEmpty())
    }

    @Test fun `Catima exports carry pictures both ways`() {
        val card = Card("a", "Library", "L-1", BarcodeFormat.CODE_39)
        val zip = Catima.write(listOf(card), ZoneOffset.UTC, pictures = { Pictures(logo = byteArrayOf(1), front = byteArrayOf(2)) })
        val read = Catima.importFile(zip, zone = ZoneOffset.UTC) as Imported.Cards
        val p = read.pictures.getValue(read.cards.single().id)
        assertArrayEquals(byteArrayOf(1), p.logo)
        assertArrayEquals(byteArrayOf(2), p.front)
        assertNull(p.back)
    }
}

class WikidataTest {
    @Test fun `search hits, logos by rank, brands with logos only`() {
        val search =
            """{"search":[{"id":"Q1","label":"Woolworths Group","description":"Australian retail company"},
               {"id":"Q2","label":"Woolworths","description":"former chain"},{"id":"Q3","label":"No logo"}]}"""
        val entities =
            """{"entities":{
                 "Q1":{"claims":{"P154":[
                   {"rank":"deprecated","mainsnak":{"datavalue":{"value":"Old.svg"}}},
                   {"rank":"normal","mainsnak":{"datavalue":{"value":"Normal.svg"}}},
                   {"rank":"preferred","mainsnak":{"datavalue":{"value":"Current.svg"}}}]}},
                 "Q2":{"claims":{"P154":[{"rank":"normal","mainsnak":{"datavalue":{"value":"Wordmark.svg"}}}],
                                 "P8972":[{"rank":"normal","mainsnak":{"datavalue":{"value":"Icon.png"}}}]}},
                 "Q3":{"claims":{}}}}"""
        val hits = Wikidata.parseSearch(search)
        assertEquals(listOf("Q1", "Q2", "Q3"), hits.map { it.first })
        val logos = Wikidata.parseLogos(entities)
        assertEquals(mapOf("Q1" to "Current.svg", "Q2" to "Icon.png"), logos)
        assertEquals(
            listOf(
                Brand("Q1", "Woolworths Group", "Australian retail company", "Current.svg"),
                Brand("Q2", "Woolworths", "former chain", "Icon.png"),
            ),
            Wikidata.brands(hits, logos),
        )
    }

    @Test fun `urls are encoded`() {
        assertEquals(
            "https://commons.wikimedia.org/wiki/Special:FilePath/Myer_Logo.svg?width=256",
            Wikidata.imageUrl("Myer Logo.svg", 256),
        )
        assertTrue(Wikidata.searchUrl("Coles & Co", "en").endsWith("search=Coles%20%26%20Co"))
        assertTrue(Wikidata.entitiesUrl(listOf("Q1", "Q2")).endsWith("ids=Q1%7CQ2"))
    }
}
