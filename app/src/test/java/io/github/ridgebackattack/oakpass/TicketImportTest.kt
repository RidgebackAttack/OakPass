package io.github.ridgebackattack.oakpass

import com.google.zxing.common.BitMatrix
import org.junit.Assert.assertEquals
import org.junit.Test

class TicketImportTest {
    private fun f(text: String, format: String, y: Float) = Barcodes.Found(Barcodes.Scan(text, format, ""), y)

    @Test
    fun eventimPageKeepsOnlyTheAdmissionCode() {
        // Eventim TICKETDIRECT: Einlasscode als Data Matrix und Strichcode, dazu Abriss-Nummer und Fehltreffer im Hintergrundmuster
        val found = listOf(
            f("156116405601", "CODE_128", 1088f),
            f("37473315953", "CODE_128", 2159f),
            f("34447932", "EAN_8", 776f),
            f("37473315953", "DATA_MATRIX", 370f),
            f("37473315953", "DATA_MATRIX", 2163f),
        )
        assertEquals(listOf(Barcodes.Scan("37473315953", "DATA_MATRIX", "")), Barcodes.pickTicketCodes(found))
    }

    @Test
    fun withoutTwoDCodesRetailHitsAreDropped() {
        val found = listOf(f("12177703", "UPC_E", 900f), f("ABC123", "CODE_128", 400f))
        assertEquals(listOf("ABC123"), Barcodes.pickTicketCodes(found).map { it.text })
        // Nur ein EAN (z. B. Kundenkarte fotografiert) bleibt erhalten
        assertEquals(listOf("4006381333931"), Barcodes.pickTicketCodes(listOf(f("4006381333931", "EAN_13", 10f))).map { it.text })
    }

    @Test
    fun twoTicketsOnOnePageTopToBottomAndLinksOnlyAsLastResort() {
        val found = listOf(
            f("TICKET-B", "QR_CODE", 900f),
            f("https://example.org/app", "QR_CODE", 50f),
            f("TICKET-A", "QR_CODE", 200f),
        )
        assertEquals(listOf("TICKET-A", "TICKET-B"), Barcodes.pickTicketCodes(found).map { it.text })
        assertEquals(listOf("https://x.de/t/1"), Barcodes.pickTicketCodes(listOf(f("https://x.de/t/1", "QR_CODE", 0f))).map { it.text })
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
        assertEquals(listOf(Barcodes.Scan("37473315953", "DATA_MATRIX", "")), Barcodes.decodePixels(px, w, h))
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
}
