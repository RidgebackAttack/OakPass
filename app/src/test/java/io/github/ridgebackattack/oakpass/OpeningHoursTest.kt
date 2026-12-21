package io.github.ridgebackattack.oakpass

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class OpeningHoursTest {
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, min) }

    // 20.12.2026 = Sonntag, 21.12.2026 = Montag, 25.12.2026 = Freitag (Feiertag), 3.4.2026 = Karfreitag
    @Test fun weekdaysAndSunday() {
        val s = "Mo-Sa 08:00-20:00; Su off"
        assertEquals(false, OpeningHours.isOpen(s, at(2026, 12, 20, 14)))
        assertEquals(true, OpeningHours.isOpen(s, at(2026, 12, 21, 14)))
        assertEquals(false, OpeningHours.isOpen(s, at(2026, 12, 21, 20, 0)))
        assertEquals(false, OpeningHours.isOpen(s, at(2026, 12, 21, 7, 59)))
    }

    @Test fun unmentionedDayIsClosed() {
        assertEquals(false, OpeningHours.isOpen("Mo-Sa 09:00-19:00", at(2026, 12, 20, 12)))
    }

    @Test fun splitTimesAndCommaRules() {
        val s = "Mo-Fr 09:00-12:00,14:00-18:00, Sa 10:00-14:00"
        assertEquals(false, OpeningHours.isOpen(s, at(2026, 12, 21, 13)))
        assertEquals(true, OpeningHours.isOpen(s, at(2026, 12, 21, 15)))
        assertEquals(true, OpeningHours.isOpen(s, at(2026, 12, 19, 11)))
    }

    @Test fun holidaysCountLikeSundayUnlessPh() {
        assertEquals(false, OpeningHours.isOpen("Mo-Sa 08:00-20:00", at(2026, 12, 25, 12)))
        assertEquals(true, OpeningHours.isOpen("Mo-Su 08:00-20:00", at(2026, 12, 25, 12)))
        assertEquals(false, OpeningHours.isOpen("Mo-Su 08:00-20:00; PH off", at(2026, 12, 25, 12)))
        assertEquals(false, OpeningHours.isOpen("Mo-Sa 08:00-20:00", at(2026, 4, 3, 12)))
    }

    @Test fun overMidnightAnd247() {
        val s = "Fr-Sa 20:00-03:00"
        assertEquals(true, OpeningHours.isOpen(s, at(2026, 12, 19, 1)))   // Sa 1 Uhr, von Fr
        assertEquals(true, OpeningHours.isOpen(s, at(2026, 12, 20, 2)))   // So 2 Uhr, von Sa
        assertEquals(false, OpeningHours.isOpen(s, at(2026, 12, 21, 2)))  // Mo 2 Uhr
        assertEquals(true, OpeningHours.isOpen("24/7", at(2026, 12, 20, 3)))
    }

    @Test fun unknownStaysNull() {
        assertEquals(null, OpeningHours.isOpen("", at(2026, 12, 21, 12)))
        assertEquals(null, OpeningHours.isOpen("Mo-Fr 08:00-18:00; Dec 24 off", at(2026, 12, 21, 12)))
        assertEquals(null, OpeningHours.isOpen("Mo-Fr sunrise-sunset", at(2026, 12, 21, 12)))
    }
}
