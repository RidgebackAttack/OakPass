package io.github.ridgebackattack.oakpass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoLogoTest {
    private fun w(id: String, label: String, file: String = "$id.svg") = Logos.WikiLogo(id, label, "", file)

    @Test fun brandTermDropsFillers() {
        assertEquals("Rewe", Logos.brandTerm("Rewe Bonus"))
        assertEquals("Müller", Logos.brandTerm("Müller Kundenkarte"))
        assertEquals("", Logos.brandTerm("Bonus Karte"))
    }

    @Test fun onlyUniqueExactNames() {
        val found = listOf(w("1", "REWE"), w("1", "REWE", "b.svg"), w("2", "Rewe Group"))
        assertEquals("1.svg", Logos.unique("Rewe", found)?.file)
        assertNull(Logos.unique("Rewe", found + w("3", "Rewe")))
        assertNull(Logos.unique("Penny", found))
    }
}
