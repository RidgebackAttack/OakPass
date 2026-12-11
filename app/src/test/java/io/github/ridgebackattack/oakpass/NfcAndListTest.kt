package io.github.ridgebackattack.oakpass

import org.junit.Assert.assertEquals
import org.junit.Test

class NfcAndListTest {
    @Test
    fun textFieldsFindsNumbersAndText() {
        val raw = byteArrayOf(0, 0, 3) + "0412773391".toByteArray() + byteArrayOf(0, 0x7F) +
            "Max Muster".toByteArray() + byteArrayOf(0, 1) + "ab".toByteArray() + byteArrayOf(0) + "1234".toByteArray()
        val f = NfcRead.textFields(raw, emptySet())
        assertEquals(listOf("#num" to "0412773391", "#text" to "Max Muster"), f.map { it.label to it.value })
    }

    @Test
    fun textFieldsSkipsKnownAndNoise() {
        val raw = "Hallo Welt".toByteArray() + byteArrayOf(0) + "#.%/&!?=".toByteArray()
        assertEquals(emptyList<String>(), NfcRead.textFields(raw, setOf("Hallo Welt")).map { it.value })
    }

    @Test
    fun niceIssuerCleansUrlsAndCase() {
        assertEquals("Cittimarkt", niceIssuer("cittimarkt.de/"))
        assertEquals("Cittimarkt", niceIssuer("https://www.cittimarkt.de/"))
        assertEquals("Rewe", niceIssuer("rewe"))
        assertEquals("Jacques Weindepot", niceIssuer("Jacques Weindepot"))
        assertEquals("DM", niceIssuer("DM"))
    }
}
