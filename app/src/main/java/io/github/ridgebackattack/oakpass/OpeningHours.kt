package io.github.ridgebackattack.oakpass

import java.util.Calendar

/**
 * Öffnungszeiten aus OpenStreetMap („opening_hours“) – die gängige Teilmenge:
 * „Mo-Sa 08:00-20:00; Su off“, „Mo-Fr 09:00-12:00,14:00-18:00“, „24/7“, „PH off“, über Mitternacht.
 * Alles Kompliziertere (Monate, Wochen, Sonnenaufgang, Kommentare …) gilt als unbekannt (null),
 * dann wird lieber einmal zu viel als zu wenig erinnert.
 *
 * Feiertage: bundesweite deutsche. Ohne eigene PH-Regel zählt ein Feiertag wie ein Sonntag.
 */
object OpeningHours {
    private val dayNames = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
    private const val PH = 7

    private class Rule(val days: Set<Int>?, val ranges: List<IntRange>)

    /** true = geöffnet, false = geschlossen, null = unbekannt/zu kompliziert. */
    fun isOpen(spec: String?, at: Calendar = Calendar.getInstance()): Boolean? {
        val s = spec?.trim().orEmpty()
        if (s.isEmpty()) return null
        if (s == "24/7") return true
        val rules = parse(s) ?: return null
        val minute = at.get(Calendar.HOUR_OF_DAY) * 60 + at.get(Calendar.MINUTE)
        val yesterday = (at.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
        val today = rangesFor(rules, at)
        val before = rangesFor(rules, yesterday)
        // Zeiten über Mitternacht (22:00-02:00) als Bereich über 24:00 hinaus abgelegt
        return today.any { minute in it } || before.any { it.last >= 1440 && minute + 1440 in it }
    }

    private fun rangesFor(rules: List<Rule>, c: Calendar): List<IntRange> {
        val weekday = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Mo = 0 … Su = 6
        val day = if (isHoliday(c)) {
            if (rules.any { it.days?.contains(PH) == true }) PH else 6
        } else weekday
        // spätere Regeln überschreiben frühere für denselben Tag
        return rules.lastOrNull { it.days == null || day in it.days }?.ranges ?: emptyList()
    }

    private fun parse(spec: String): List<Rule>? {
        if (spec.contains("||") || spec.contains('"') || spec.contains('[') || spec.contains("sunrise") || spec.contains("sunset")) return null
        // „; “ trennt Regeln; ein Komma vor einem Wochentag beginnt ebenfalls eine neue Regel
        val parts = spec.split(';').flatMap {
            it.split(Regex("(?<=\\d|off|closed)\\s*,\\s*(?=(Mo|Tu|We|Th|Fr|Sa|Su|PH)\\b)"))
        }.map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        return parts.map { parseRule(it) ?: return null }
    }

    private fun parseRule(rule: String): Rule? {
        val m = Regex("^([A-Za-z,\\- ]*?)\\s*((?:\\d|off\\b|closed\\b|open\\b).*)?$").matchEntire(rule) ?: return null
        val dayPart = m.groupValues[1].trim()
        val timePart = m.groupValues[2].trim()
        val days = if (dayPart.isEmpty()) null else parseDays(dayPart) ?: return null
        val ranges = when {
            timePart.isEmpty() || timePart == "open" -> listOf(0 until 1440)
            timePart == "off" || timePart == "closed" -> emptyList()
            else -> timePart.split(',').map { parseRange(it.trim()) ?: return null }
        }
        return Rule(days, ranges)
    }

    private fun parseDays(part: String): Set<Int>? {
        val out = mutableSetOf<Int>()
        for (tok in part.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
            if (tok == "PH") { out += PH; continue }
            val ends = tok.split('-').map { it.trim() }
            val a = dayNames.indexOf(ends[0]).takeIf { it >= 0 } ?: return null
            if (ends.size == 1) { out += a; continue }
            if (ends.size != 2) return null
            val b = dayNames.indexOf(ends[1]).takeIf { it >= 0 } ?: return null
            var d = a
            while (true) { out += d; if (d == b) break; d = (d + 1) % 7 }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun parseRange(r: String): IntRange? {
        val m = Regex("^(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})$").matchEntire(r) ?: return null
        val (h1, m1, h2, m2) = m.destructured
        val start = h1.toInt() * 60 + m1.toInt()
        var end = h2.toInt() * 60 + m2.toInt()
        if (start > 1440 || end > 48 * 60) return null
        if (end <= start) end += 1440 // über Mitternacht
        return start until end
    }

    /** Bundesweite gesetzliche Feiertage in Deutschland. */
    fun isHoliday(c: Calendar): Boolean {
        val y = c.get(Calendar.YEAR)
        val md = (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
        if (md in setOf(101, 501, 1003, 1225, 1226)) return true
        // Karfreitag, Ostermontag, Christi Himmelfahrt, Pfingstmontag (Abstand zum Ostersonntag)
        val easter = easter(y).get(Calendar.DAY_OF_YEAR)
        return c.get(Calendar.DAY_OF_YEAR) - easter in setOf(-2, 1, 39, 50)
    }

    /** Ostersonntag (Gauß/Anonymer gregorianischer Algorithmus). */
    private fun easter(y: Int): Calendar {
        val a = y % 19; val b = y / 100; val c = y % 100
        val d = b / 4; val e = b % 4; val f = (b + 8) / 25; val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4; val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return Calendar.getInstance().apply { clear(); set(y, month - 1, day) }
    }
}
