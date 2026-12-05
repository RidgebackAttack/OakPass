package io.github.ridgebackattack.oakpass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class CardExtrasTest {
    private fun spend(balance: String, input: String, comma: Boolean = true): String {
        val p = Money.parse(balance, comma)!!
        return Money.format(p, p.value - Money.amount(input, comma)!!)
    }

    private fun topUp(balance: String, input: String, comma: Boolean = true): String {
        val p = Money.parse(balance, comma)!!
        return Money.format(p, p.value + Money.amount(input, comma)!!)
    }

    @Test
    fun keepsTheWayTheBalanceIsWritten() {
        assertEquals("25,00 €", spend("37,50 €", "12,5"))
        assertEquals("€ 40.00", topUp("€ 30.00", "10"))
        assertEquals("1000,00 €", topUp("987,65 €", "12,35"))
        assertEquals("230 Punkte", spend("250 Punkte", "20"))
        assertEquals("1.200 Punkte", topUp("1.000 Punkte", "200"))
        assertEquals("1 234,50 kr.", topUp("1 200,00 kr.", "34,5"))
        assertEquals("-5,00 €", spend("10,00 €", "15"))
    }

    @Test
    fun readsThousandsAndDecimals() {
        assertEquals(BigDecimal("1234.56"), Money.parse("1.234,56 €")!!.value)
        assertEquals(BigDecimal("1234.56"), Money.parse("$1,234.56", false)!!.value)
        assertEquals(BigDecimal("1234"), Money.parse("1.234 €", true)!!.value)
        assertEquals(BigDecimal("1.234"), Money.parse("1.234", false)!!.value)
        assertEquals(BigDecimal("12.5"), Money.amount("12,5"))
        assertEquals(BigDecimal("12.5"), Money.amount("12.5"))
        assertEquals(BigDecimal("1000"), Money.amount("1.000"))
        assertNull(Money.amount("0"))
        assertNull(Money.amount("abc"))
        assertNull(Money.parse("Gold"))
    }

    @Test
    fun changeIsSignedAndInTheSameStyle() {
        val p = Money.parse("37,50 €")!!
        assertEquals("−12,50", Money.formatChange(p, BigDecimal("-12.5")))
        assertEquals("+10,00", Money.formatChange(p, BigDecimal("10")))
        assertEquals("+3", Money.formatChange(Money.parse("7 Punkte"), BigDecimal("3")))
    }

    @Test
    fun stacksCollapseToTheirFirstCard() {
        val a = Card(id = "a", name = "A")
        val t1 = Card(id = "t1", name = "Ticket", stack = "b:1")
        val t2 = Card(id = "t2", name = "Ticket", stack = "b:1")
        val t3 = Card(id = "t3", name = "Ticket", stack = "b:1")
        val c = Card(id = "c", name = "C")
        val out = collapseStacks(listOf(t2, a, t1, c, t3))
        assertEquals(listOf("t2" to 3, "a" to 1, "c" to 1), out.map { it.first.id to it.second })
    }

    @Test
    fun stackMembersAreOrderedByEvent() {
        val t1 = Card(id = "t1", stack = "s", eventAt = 300)
        val t2 = Card(id = "t2", stack = "s", eventAt = 100)
        val t3 = Card(id = "t3", stack = "s", eventAt = 200, archived = true)
        val other = Card(id = "x")
        assertEquals(listOf("t2", "t1"), stackOf(t1, listOf(t1, t2, t3, other)).map { it.id })
        assertEquals(listOf("x"), stackOf(other, listOf(t1, other)).map { it.id })
    }
}
