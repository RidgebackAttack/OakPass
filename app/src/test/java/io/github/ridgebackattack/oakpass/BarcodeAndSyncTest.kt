package io.github.ridgebackattack.oakpass

import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeAndSyncTest {
    /** Matrix mit weißem Rand vergrößert in Pixel umwandeln und wieder lesen. */
    private fun roundTrip(content: String, format: String, encoding: String = ""): Barcodes.Scan {
        val m: BitMatrix = Barcodes.matrix(content, format, encoding)
        val scale = 4
        val quiet = 12
        val linear = Barcodes.isLinear(format)
        val h = if (linear) 60 else m.height * scale
        val w = m.width * scale + 2 * quiet * scale
        val fullH = h + 2 * quiet * scale
        val px = IntArray(w * fullH) { -1 }
        for (y in 0 until h) for (x in 0 until m.width * scale) {
            val on = m[x / scale, if (linear) 0 else y / scale]
            if (on) px[(y + quiet * scale) * w + x + quiet * scale] = 0xFF000000.toInt()
        }
        val r = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, fullH, px))))
        return Barcodes.fromResult(r)
    }

    @Test
    fun qrRoundTrip() {
        val s = roundTrip("https://example.org/ä", "QR_CODE")
        assertEquals("https://example.org/ä", s.text)
    }

    @Test
    fun code128RoundTrip() {
        assertEquals("1234567890", roundTrip("1234567890", "CODE_128").text)
    }

    @Test
    fun ean13RoundTrip() {
        assertEquals("4006381333931", roundTrip("4006381333931", "EAN_13").text)
    }

    @Test
    fun binaryAztecKeepsBytes() {
        val binary = String(ByteArray(64) { (it * 7).toByte() }, Charsets.ISO_8859_1)
        val s = roundTrip(binary, "AZTEC", Barcodes.LATIN1)
        assertEquals(binary, s.text)
        assertEquals(Barcodes.LATIN1, s.encoding)
    }

    @Test
    fun mergeTakesNewerAndKeepsLocalOnly() {
        val a = Card(id = "a", name = "lokal", updatedAt = 10)
        val b = Card(id = "b", name = "nur lokal", updatedAt = 5)
        val aRemote = a.copy(name = "neu", updatedAt = 20)
        val c = Card(id = "c", name = "nur Server", updatedAt = 7)
        val (merged, changed) = mergeRecords(listOf(a, b), listOf(aRemote, c))
        assertEquals(setOf("a", "b", "c"), merged.map { it.id }.toSet())
        assertEquals("neu", merged.first { it.id == "a" }.name)
        assertEquals(setOf("a", "c"), changed.map { it.id }.toSet())
    }

    @Test
    fun mergeKeepsNewerLocal() {
        val local = Card(id = "a", name = "lokal neu", updatedAt = 30)
        val remote = Card(id = "a", name = "alt", updatedAt = 20)
        val (merged, changed) = mergeRecords(listOf(local), listOf(remote))
        assertEquals("lokal neu", merged.single().name)
        assertTrue(changed.isEmpty())
    }

    @Test
    fun deletionWins() {
        val local = Card(id = "a", name = "x", updatedAt = 10)
        val tomb = Card(id = "a", deleted = true, updatedAt = 11)
        val (merged, _) = mergeRecords(listOf(local), listOf(tomb))
        assertTrue(merged.single().deleted)
    }

    @Test
    fun cardSerializationIsStable() {
        val c = Card(id = "x", name = "Kaffee", places = listOf(Place(1.0, 2.0, "Laden")), color = 0xFF2F5D43.toInt())
        val json = CardStore.json.encodeToString(Card.serializer(), c)
        assertEquals(c, CardStore.json.decodeFromString(Card.serializer(), json))
    }
}
