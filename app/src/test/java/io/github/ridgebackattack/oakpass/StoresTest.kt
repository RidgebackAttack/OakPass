package io.github.ridgebackattack.oakpass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoresTest {
    private fun card(issuer: String = "", name: String = "") = Card(id = "x", issuer = issuer, name = name)
    private fun store(name: String, brand: String = "") = OsmStore(name, 0.0, 0.0, brand)
    private fun match(c: Card, s: OsmStore) = StoreMatch.matches(StoreMatch.cardKeys(c), StoreMatch.storeKeys(s))

    @Test
    fun matchesChains() {
        assertTrue(match(card(name = "Edeka"), store("EDEKA Center Kröger", "EDEKA")))
        assertTrue(match(card(name = "IKEA Family"), store("IKEA Hamburg-Altona", "IKEA")))
        assertTrue(match(card(name = "dm Payback"), store("dm-drogerie markt", "dm")))
        assertTrue(match(card(issuer = "Müller"), store("Müller Drogerie", "Müller")))
        assertTrue(match(card(name = "Føtex Plus"), store("føtex", "Føtex")))
    }

    @Test
    fun noFalseFriends() {
        assertFalse(match(card(name = "Edeka"), store("Rewe City", "REWE")))
        assertFalse(match(card(name = "dm"), store("Admiral Spielhalle")))
        assertFalse(match(card(name = "Kundenkarte"), store("Kundencenter")))
    }

    @Test
    fun normalizesUmlauts() {
        assertEquals(listOf("mueller"), StoreMatch.words("MÜLLER GmbH"))
        assertEquals(listOf("foetex"), StoreMatch.words("Føtex Kundekort"))
    }

    @Test
    fun parsesOverpass() {
        val json = """
            {"elements":[
              {"type":"node","id":1,"lat":53.55,"lon":9.99,"tags":{"name":"EDEKA Müller","brand":"EDEKA","shop":"supermarket"}},
              {"type":"way","id":2,"center":{"lat":53.56,"lon":10.0},"tags":{"brand":"dm","shop":"chemist"}},
              {"type":"node","id":3,"lat":1,"lon":2}
            ]}
        """.trimIndent()
        val l = Overpass.parse(json)
        assertEquals(2, l.size)
        assertEquals("EDEKA Müller", l[0].name)
        assertEquals("dm", l[1].name)
        assertEquals(53.56, l[1].lat, 0.0001)
    }

    @Test
    fun distanceIsPlausible() {
        val d = StoreMatch.distance(53.5511, 9.9937, 53.5521, 9.9937)
        assertTrue(d in 100.0..120.0)
    }
}
