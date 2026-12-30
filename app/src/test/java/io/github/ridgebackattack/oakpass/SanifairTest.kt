package io.github.ridgebackattack.oakpass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

class SanifairTest {
    // Aufbau wie auf echten Bons, Prüfsumme erfunden
    private val code = "https://qr.sanifair.de/TUR;6;0;0190;01;2;2;230805083648;261231;100;ABCDEF0123456789"

    private fun fmt(t: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(t)

    @Test fun readsDatesAndValue() {
        val b = Sanifair.parse(code)!!
        assertEquals("2023-08-05 08:36:48", fmt(b.issuedAt))
        assertEquals("2026-12-31 23:59:59", fmt(b.expiresAt))
        assertEquals(100, b.cents)
    }

    @Test fun rejectsOtherCodes() {
        assertNull(Sanifair.parse(code.replace("261231", "261399")))
        assertNull(Sanifair.parse(code.replace("sanifair.de", "example.org")))
        assertFalse(Sanifair.isLink("https://sanifair.de.example.org/x"))
        assertFalse(Sanifair.isLink("https://notsanifair.de/x"))
        assertTrue(Sanifair.isLink("https://www.sanifair.de/"))
    }

    @Test fun bonsSortByExpiryOthersByAge() {
        fun bon(id: String, exp: Long, created: Long) = Card(id = id, stack = Sanifair.STACK, expiresAt = exp, createdAt = created)
        assertEquals(listOf("b", "a"), listOf(bon("a", 200, 1), bon("b", 100, 2)).sortedWith(stackOrder).map { it.id })
        fun ticket(id: String, exp: Long, created: Long) = Card(id = id, stack = "s:1", expiresAt = exp, createdAt = created)
        assertEquals(listOf("a", "b"), listOf(ticket("a", 200, 1), ticket("b", 100, 2)).sortedWith(stackOrder).map { it.id })
    }

    @Test fun onlyMotorwayRestStops() {
        fun s(name: String, op: String = "", services: Boolean = true) = OsmStore(name, 0.0, 0.0, operator = op, services = services)
        assertTrue(Sanifair.isRestStop(s("Hüttener Berge West", "Autobahn Tank & Rast GmbH")))
        assertTrue(Sanifair.isRestStop(s("Raststätte Beispiel Ost")))
        assertFalse(Sanifair.isRestStop(s("Autohof Beispiel")))
        assertFalse(Sanifair.isRestStop(s("Gaststätte Raststätte", services = false)))
    }
}
