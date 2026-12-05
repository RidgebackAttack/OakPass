package io.github.ridgebackattack.oakpass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PkPassTest {
    private val passJson = """
        {
          "formatVersion": 1,
          "passTypeIdentifier": "pass.de.example.train",
          "serialNumber": "ABC123",
          "teamIdentifier": "XYZ",
          "organizationName": "Beispielbahn",
          "description": "train_description",
          "logoText": "Beispielbahn",
          "foregroundColor": "rgb(255, 255, 255)",
          "backgroundColor": "rgb(31,58,46)",
          "labelColor": "#CFE3D3",
          "relevantDate": "2026-12-24T18:30+01:00",
          "expirationDate": "2026-12-25T23:59:00+0100",
          "webServiceURL": "https://example.org/passes",
          "authenticationToken": "0123456789abcdef",
          "locations": [{"latitude": 55.6761, "longitude": 12.5683, "relevantText": "Welcome"}],
          "barcodes": [{"format": "PKBarcodeFormatAztec", "message": "TICKET-123", "messageEncoding": "iso-8859-1", "altText": "123"}],
          "boardingPass": {
            "transitType": "PKTransitTypeTrain",
            "headerFields": [{"key": "platform", "label": "platform_label", "value": "7", "changeMessage": "Gleis jetzt %@"}],
            "primaryFields": [
              {"key": "from", "label": "Von", "value": "Hamburg"},
              {"key": "to", "label": "Nach", "value": "København"}
            ],
            "secondaryFields": [{"key": "dep", "label": "Abfahrt", "value": "2026-12-24T18:30:00+01:00", "dateStyle": "PKDateStyleNone", "timeStyle": "PKDateStyleShort"}],
            "auxiliaryFields": [{"key": "price", "label": "Preis", "value": 49.9, "currencyCode": "EUR"}],
            "backFields": [
              {"key": "info", "label": "Info", "value": "Siehe https://example.org"},
              {"key": "help", "label": "Hilfe", "value": "Panne: <a href=\"tel:+498920204000\">089 20 20 40 00</a><br>Mehr: &lt;a href=&quot;https://example.org/x&quot;&gt;Hier&lt;/a&gt;"}
            ]
          }
        }
    """.trimIndent()

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
        }
        return out.toByteArray()
    }

    private fun utf16(s: String): ByteArray = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE)

    private fun sample(): ByteArray = zip(
        mapOf(
            "pass.json" to passJson.toByteArray(),
            "logo@2x.png" to byteArrayOf(1, 2, 3),
            "logo.png" to byteArrayOf(1),
            "de.lproj/pass.strings" to utf16("/* Kommentar */\n\"train_description\" = \"Zugticket\";\n\"platform_label\" = \"Gleis\";\n"),
            "en.lproj/pass.strings" to "\"train_description\" = \"Train ticket\";\n\"platform_label\" = \"Platform\";".toByteArray(),
        )
    )

    @Test
    fun parsesBoardingPass() {
        val p = PkPass.parse(sample(), Locale.GERMAN, TimeZone.getTimeZone("Europe/Berlin"))
        assertEquals("boardingPass", p.style)
        assertEquals("PKTransitTypeTrain", p.transitType)
        assertEquals("Zugticket", p.description)
        assertEquals("Gleis", p.header.first().label)
        assertEquals("Hamburg", p.primary[0].value)
        assertEquals("København", p.primary[1].value)
        assertEquals("18:30", p.secondary.first().value)
        assertTrue(p.auxiliary.first().value.contains("49,90"))
        assertEquals("AZTEC", p.barcode?.format)
        assertEquals(Barcodes.LATIN1, p.barcode?.encoding)
        assertEquals("123", p.barcode?.altText)
        assertEquals(0xFF1F3A2E.toInt(), p.background)
        assertEquals(0xFFCFE3D3.toInt(), p.labelColor)
        assertNotNull(p.relevantDate)
        assertNotNull(p.expirationDate)
        assertTrue(p.canUpdate)
        assertEquals(1, p.locations.size)
        assertEquals(3, p.images["logo"]?.size)
        assertEquals(Categories.TRAVEL, p.category)
    }

    @Test
    fun keepsLinksFromHtml() {
        val p = PkPass.parse(sample(), Locale.GERMAN)
        val help = p.back.first { it.key == "help" }
        assertEquals("Panne: 089 20 20 40 00\nMehr: Hier", help.value)
        assertTrue(help.html!!.contains("<a href=\"https://example.org/x\">"))
        assertNull(p.back.first { it.key == "info" }.html)
    }

    @Test
    fun fallsBackToEnglish() {
        val p = PkPass.parse(sample(), Locale.FRENCH, TimeZone.getTimeZone("UTC"))
        assertEquals("Train ticket", p.description)
    }

    @Test
    fun splitsBundles() {
        val one = sample()
        val bundle = zip(mapOf("a.pkpass" to one, "b.pkpass" to one, "readme.txt" to "x".toByteArray()))
        assertEquals(2, PkPass.split(bundle).size)
        assertEquals(1, PkPass.split(one).size)
    }

    @Test
    fun detectsChanges() {
        val a = PkPass.parse(sample(), Locale.GERMAN)
        val b = PkPass.parse(zip(mapOf("pass.json" to passJson.replace("\"value\": \"7\"", "\"value\": \"9\"").toByteArray())), Locale.GERMAN)
        assertEquals(listOf("Gleis jetzt 9"), PassUpdater.changes(a, b))
    }

    @Test
    fun parsesDatesAndColors() {
        assertNotNull(PkPass.parseDate("2026-01-02T03:04Z"))
        assertNotNull(PkPass.parseDate("2026-01-02T03:04:05+0200"))
        assertNotNull(PkPass.parseDate("2026-01-02"))
        assertNull(PkPass.parseDate("gestern"))
        assertEquals(0xFF0C2238.toInt(), PkPass.parseColor("#0C2238"))
        assertEquals(0xFF010203.toInt(), PkPass.parseColor("rgba(1,2,3,0.5)"))
        assertNull(PkPass.parseColor("blue"))
    }

    @Test
    fun parsesStringsWithEscapes() {
        val m = PkPass.parseStrings("\"a\" = \"x \\\"y\\\"\\n\";\n// c\n\"b\"=\"z\";".toByteArray())
        assertEquals("x \"y\"\n", m["a"])
        assertEquals("z", m["b"])
    }
}
