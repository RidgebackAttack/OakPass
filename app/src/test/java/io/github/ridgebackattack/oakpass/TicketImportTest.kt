package io.github.ridgebackattack.oakpass

import com.google.zxing.common.BitMatrix
import org.junit.Assert.assertEquals
import org.junit.Test

class TicketImportTest {
    private fun f(text: String, format: String, y: Float) = Barcodes.Found(Barcodes.Scan(text, format, ""), y)

    private fun scan(text: String, format: String) = Barcodes.Scan(text, format, "")

    @Test
    fun eventimPageGivesOneTicketWithBothFormsAndTheSideCode() {
        // Eventim TICKETDIRECT: Nummer als Data Matrix und Strichcode, dazu Abriss-Nummer und Fehltreffer im Hintergrundmuster
        val found = listOf(
            f("156116405601", "CODE_128", 1088f),
            f("37473315953", "CODE_128", 2159f),
            f("34447932", "EAN_8", 776f),
            f("37473315953", "DATA_MATRIX", 370f),
            f("37473315953", "DATA_MATRIX", 2163f),
        )
        val tickets = Barcodes.pickTickets(found)
        assertEquals(1, tickets.size)
        assertEquals(scan("37473315953", "DATA_MATRIX"), tickets[0].main)
        assertEquals(listOf(scan("37473315953", "CODE_128"), scan("156116405601", "CODE_128")), tickets[0].alts)
    }

    @Test
    fun withoutTwoDCodesRetailHitsAreDropped() {
        val found = listOf(f("12177703", "UPC_E", 900f), f("ABC123", "CODE_128", 400f))
        assertEquals(listOf("ABC123"), Barcodes.pickTickets(found).map { it.main.text })
        // Nur ein EAN (z. B. Kundenkarte fotografiert) bleibt erhalten
        assertEquals(listOf("4006381333931"), Barcodes.pickTickets(listOf(f("4006381333931", "EAN_13", 10f))).map { it.main.text })
    }

    @Test
    fun twoTicketsOnOnePageTopToBottomAndLinksOnlyAsLastResort() {
        val found = listOf(
            f("TICKET-B", "QR_CODE", 900f),
            f("https://example.org/app", "QR_CODE", 50f),
            f("TICKET-A", "QR_CODE", 200f),
            f("ORDER-1", "CODE_128", 20f),
        )
        val tickets = Barcodes.pickTickets(found)
        assertEquals(listOf("TICKET-A", "TICKET-B"), tickets.map { it.main.text })
        // Bei mehreren Tickets auf einer Seite ist unklar, wozu Nebencodes gehören – sie bleiben weg
        assertEquals(listOf(emptyList<Barcodes.Scan>(), emptyList()), tickets.map { it.alts })
        assertEquals(listOf("https://x.de/t/1"), Barcodes.pickTickets(listOf(f("https://x.de/t/1", "QR_CODE", 0f))).map { it.main.text })
    }

    @Test
    fun findsSmallDataMatrixOnAWholePage() {
        val w = 1240
        val h = 1754
        val px = IntArray(w * h) { -1 }
        fun draw(m: BitMatrix, x0: Int, y0: Int, scale: Int, barH: Int = 0) {
            val linear = m.height == 1
            val hh = if (linear) barH else m.height * scale
            for (y in 0 until hh) for (x in 0 until m.width * scale) {
                if (m[x / scale, if (linear) 0 else y / scale]) px[(y0 + y) * w + x0 + x] = 0xFF000000.toInt()
            }
        }
        draw(Barcodes.matrix("37473315953", "DATA_MATRIX"), 1000, 150, 8)
        draw(Barcodes.matrix("156116405601", "CODE_128"), 500, 800, 3, 60)
        draw(Barcodes.matrix("37473315953", "CODE_128"), 120, 1550, 3, 80)
        draw(Barcodes.matrix("37473315953", "DATA_MATRIX"), 700, 1530, 8)
        val tickets = Barcodes.decodePixels(px, w, h)
        assertEquals(listOf(scan("37473315953", "DATA_MATRIX")), tickets.map { it.main })
        assertEquals(setOf("37473315953", "156116405601"), tickets[0].alts.map { it.text }.toSet())
    }

    @Test
    fun seatFromStackedHeadings() {
        // So liegt der Text auf der Eventim-Seite: Überschriften nebeneinander, Werte darunter
        val text = "WEIHNACHTEN MIT BIBI & TINA\nDas Musical\nParkett links\nReihe Platz\n17 14\nPrice 2\nFull Price"
        assertEquals(listOf(TicketText.Kind.ROW to "17", TicketText.Kind.SEAT to "14"), TicketText.seat(text))
    }

    @Test
    fun seatInline() {
        assertEquals(listOf(TicketText.Kind.ROW to "17", TicketText.Kind.SEAT to "14"), TicketText.seat("Reihe\n17\nPlatz\n14"))
        assertEquals(
            listOf(TicketText.Kind.GATE to "3", TicketText.Kind.BLOCK to "C", TicketText.Kind.ROW to "5", TicketText.Kind.SEAT to "21"),
            TicketText.seat("Eingang: 3 Block: C Reihe: 5 Sitz: 21"),
        )
        // Fließtext ohne Werte ergibt nichts
        assertEquals(emptyList<Pair<TicketText.Kind, String>>(), TicketText.seat("Bitte nehmen Sie Platz nehmen rechtzeitig"))
    }

    // Text einer Eventim-Seite, wie Androids PDF-Engine (pdfium) ihn liefert – Name weggelassen
    private val eventimText = listOf(
        "Dieses Ticket ist nur gültig als kompletter DIN A4-Ausdruck.", "BUCHUNGSDATEN", "1 von 5", "1 von 5", "841220633",
        "10.11.2026 18:26", "PayPal", "Seite:", "Ticketnummer:", "Auftragsnummer:", "Buchung:", "Zahlweise:", "TICKETDIRECT-Code:",
        " Faltmarke 1", " Faltmarke 2", "NUTZUNGS- UND ANWENDUNGSHINWEISE",
        "Damit sich der Einlass für dich reibungslos vollzieht, beachte bitte folgende", "€ 59,49", "10357", "FALTANLEITUNG",
        "1. FALTE DAS TICKET MITTIG", "2. FALTE DAS TICKET ERNEUT", "3. FERTIG!",
        "Kaufe TICKETDIRECT nur über autorisierte Online-Plattformen und Vertriebspartner", "37473315953",
        "37473315953WEIHNACHTEN MIT BIBI & TINA", "Das Musical", "Parkett links", "Price 2", "Full Price", "Dienstag", "29.Dez.26",
        "15:30 ", "Reihe", "17", "Platz", "14", "Stage Theater des Westens", "Kantstraße 12", "10623 Berlin",
        "Peter Plate & Ulf Leo Sommer präsentieren", "101126 1826 DL12198", "0632795490 0632795490", "156116405601",
    ).joinToString("\r\n")

    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) =
        java.util.Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, min, 0) }.timeInMillis

    @Test
    fun titleFromEventimPage() {
        assertEquals("Weihnachten mit Bibi & Tina", TicketText.title(eventimText))
        assertEquals(listOf(TicketText.Kind.ROW to "17", TicketText.Kind.SEAT to "14"), TicketText.seat(eventimText))
        assertEquals(null, TicketText.title("Kundenkarte\nNummer 12345"))
        assertEquals("Abba 50 Jahre", TicketText.title("E-TICKET\nABBA 50 JAHRE 2026"))
    }

    @Test
    fun eventTimeSkipsBookingDate() {
        // Import direkt nach dem Kauf: Buchungszeit liegt knapp zurück, der Termin vorn
        assertEquals(at(2026, 12, 29, 15, 30), TicketText.eventTime(eventimText, at(2026, 11, 10, 18, 40)))
        assertEquals(at(2026, 12, 29, 15, 30), TicketText.eventTime(eventimText, at(2026, 12, 5, 12, 0)))
        // Nach der Vorstellung gibt es keinen kommenden Termin mehr
        assertEquals(null, TicketText.eventTime(eventimText, at(2026, 12, 30)))
    }

    @Test
    fun eventTimeVariants() {
        val now = at(2026, 12, 1)
        assertEquals(at(2027, 3, 14, 20, 0), TicketText.eventTime("Samstag, 14. März 2027, Beginn 20:00 Uhr", now))
        assertEquals(at(2027, 1, 9, 19, 30), TicketText.eventTime("Einlass 19.30 Uhr am 09.01.2027", now))
        assertEquals(at(2027, 2, 2), TicketText.eventTime("Gültig am 02.02.27", now))
    }

    @Test
    fun venueFromTicketText() {
        assertEquals("Stage Theater des Westens" to "Kantstraße 12, 10623 Berlin", TicketText.venue(eventimText))
        // Nur die Anschrift des Veranstalters (Firma) ist kein Veranstaltungsort
        assertEquals(null, TicketText.venue("Stage Entertainment Produktionsges. mbH\nKehrwieder 6\n20457 Hamburg\nVeranstalter:"))
        assertEquals(
            "Tivoli Koncertsal" to "Vesterbrogade 3, 1620 København V",
            TicketText.venue("Tivoli Koncertsal\nVesterbrogade 3\n1620 København V"),
        )
    }
}
