package io.github.ridgebackattack.oakpass

/**
 * Sitzplatz aus dem Text einer Ticketseite lesen. Funktioniert für beide üblichen Anordnungen:
 * „Reihe 17 Platz 14“ und Überschriften nebeneinander mit den Werten darunter („Reihe Platz“ / „17 14“).
 */
object TicketText {
    enum class Kind { GATE, BLOCK, ROW, SEAT }

    private val labels: Map<String, Kind> = mapOf(
        "block" to Kind.BLOCK, "bereich" to Kind.BLOCK, "sektor" to Kind.BLOCK, "section" to Kind.BLOCK, "sec" to Kind.BLOCK,
        "reihe" to Kind.ROW, "row" to Kind.ROW, "række" to Kind.ROW, "raekke" to Kind.ROW,
        "platz" to Kind.SEAT, "sitz" to Kind.SEAT, "sitzplatz" to Kind.SEAT, "seat" to Kind.SEAT, "plads" to Kind.SEAT, "sæde" to Kind.SEAT,
        "eingang" to Kind.GATE, "tor" to Kind.GATE, "gate" to Kind.GATE, "entrance" to Kind.GATE, "indgang" to Kind.GATE,
    )

    /** Werte sind kurz und enthalten eine Ziffer („17“, „B3“) oder sind ein bis zwei Großbuchstaben („A“). */
    private val value = Regex("""^(?=.*\d)[0-9A-Za-z]{1,5}$|^[A-Z]{1,2}$""")

    private fun labelOf(token: String): Kind? = labels[token.trimEnd(':', '.').lowercase()]

    /** Gefundene Angaben in fester Reihenfolge (Eingang, Block, Reihe, Platz); jede Art höchstens einmal. */
    fun seat(text: String): List<Pair<Kind, String>> {
        val tokens = text.split(Regex("""[\s|/]+""")).filter { it.isNotEmpty() }
        val found = LinkedHashMap<Kind, String>()
        var i = 0
        while (i < tokens.size) {
            // Folge von Überschriften (1–4), danach genauso viele Werte
            var k = 0
            while (i + k < tokens.size && k < 4 && labelOf(tokens[i + k]) != null) k++
            if (k == 0) { i++; continue }
            val values = tokens.subList(i + k, minOf(tokens.size, i + 2 * k))
            if (values.size == k && values.all { value.matches(it.trimEnd(':', ',', '.')) }) {
                for (j in 0 until k) {
                    val kind = labelOf(tokens[i + j])!!
                    found.putIfAbsent(kind, values[j].trimEnd(':', ',', '.'))
                }
                i += 2 * k
            } else {
                // Nur die erste Überschrift mit dem direkt folgenden Wert versuchen
                val v = tokens.getOrNull(i + 1)?.trimEnd(':', ',', '.')
                if (k == 1 && v != null && value.matches(v)) {
                    found.putIfAbsent(labelOf(tokens[i])!!, v)
                    i += 2
                } else i += k
            }
        }
        return Kind.entries.mapNotNull { kind -> found[kind]?.let { kind to it } }
    }

    // --- Titel ---------------------------------------------------------------------------------

    /** Formular-Überschriften, die kein Veranstaltungstitel sind. */
    private val boilerplate = listOf(
        "ticket", "hinweis", "anleitung", "bedingung", "buchung", "agb", "wichtig", "einlass", "kunde", "rechnung",
        "terms", "condition", "information", "important", "booking",
        "billet", "betingelse", "vigtig", "indgang", "kvittering",
    )
    private val smallWords = setOf(
        "mit", "und", "von", "vom", "der", "die", "das", "den", "dem", "des", "im", "in", "am", "an", "auf", "für", "zu", "zum", "zur",
        "of", "the", "and", "a", "on", "at", "to", "for", "og", "i", "på", "med", "til", "af", "en", "et",
    )

    /**
     * Veranstaltungstitel: erste Zeile in Großbuchstaben mit mehreren Wörtern (ohne Formular-Begriffe).
     * Androids PDF-Text hängt mitunter Nummern direkt davor („37473315953WEIHNACHTEN …“) – Zahlen am Rand fallen weg.
     */
    fun title(text: String): String? {
        for (raw in text.split(Regex("""[\r\n]+"""))) {
            val spaced = raw.replace('\u00A0', ' ')
                .replace(Regex("""(?<=\d)(?=\p{L})|(?<=\p{L})(?=\d)"""), " ")
                .trim().replace(Regex("""\s+"""), " ")
            val words = spaced.split(' ').toMutableList()
            while (words.isNotEmpty() && words.first().none { it.isLetter() } && words.first() != "&") words.removeAt(0)
            while (words.isNotEmpty() && words.last().none { it.isLetter() } && words.last() != "&") words.removeAt(words.lastIndex)
            val line = words.joinToString(" ")
            if (line.length !in 6..70) continue
            val letters = line.filter { it.isLetter() }
            if (letters.length < 5 || letters != letters.uppercase()) continue
            if (words.count { w -> w.any { it.isLetter() } } < 2) continue
            if (boilerplate.any { line.contains(it, ignoreCase = true) }) continue
            return niceCase(line)
        }
        return null
    }

    /** „WEIHNACHTEN MIT BIBI & TINA“ → „Weihnachten mit Bibi & Tina“. */
    fun niceCase(line: String): String = line.split(' ').mapIndexed { i, w ->
        when {
            w.contains('/') || w.contains('.') -> w
            i > 0 && w.lowercase() in smallWords -> w.lowercase()
            else -> w.split('-').joinToString("-") { part -> part.lowercase().replaceFirstChar { it.titlecase() } }
        }
    }.joinToString(" ")

    // --- Termin --------------------------------------------------------------------------------

    private val months = mapOf(
        "jan" to 1, "feb" to 2, "mär" to 3, "mar" to 3, "mae" to 3, "mrz" to 3, "apr" to 4, "mai" to 5, "may" to 5, "maj" to 5,
        "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "okt" to 10, "oct" to 10, "nov" to 11, "dez" to 12, "dec" to 12,
    )
    private val dateRe = Regex("""(?<![\d.])(\d{1,2})\.\s?(\d{1,2}\.|[A-Za-zÄÖÜäöüÆØÅæøå]{3,9}\.?)\s?(\d{4}|\d{2})(?!\d)""")
    private val timeRe = Regex("""(?<![\d.:])([01]?\d|2[0-3]):([0-5]\d)(?![\d:])|(?<![\d.:])([01]?\d|2[0-3])\.([0-5]\d)\s*Uhr""")

    /**
     * Termin der Veranstaltung: Datum mit Uhrzeit dahinter (oder davor in derselben Zeile).
     * Vergangene Zeitpunkte (z. B. Buchungsdatum) zählen nicht; von mehreren gilt der früheste kommende, mit Uhrzeit bevorzugt.
     */
    fun eventTime(text: String, now: Long): Long? {
        val candidates = mutableListOf<Pair<Long, Boolean>>()
        for (m in dateRe.findAll(text)) {
            val day = m.groupValues[1].toInt()
            val mon = m.groupValues[2].trimEnd('.').let { t -> t.toIntOrNull() ?: months[t.lowercase().take(3)] } ?: continue
            val y = m.groupValues[3].toInt().let { if (it < 100) 2000 + it else it }
            if (day !in 1..31 || mon !in 1..12 || y !in 2000..2100) continue
            val after = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 61))
            val lineStart = text.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
            val before = text.substring(maxOf(lineStart, m.range.first - 30), m.range.first)
            val t = timeRe.find(after) ?: timeRe.findAll(before).lastOrNull()
            val hour = t?.let { (it.groups[1] ?: it.groups[3])!!.value.toInt() } ?: 0
            val min = t?.let { (it.groups[2] ?: it.groups[4])!!.value.toInt() } ?: 0
            val cal = java.util.Calendar.getInstance().apply {
                clear()
                isLenient = false
                set(y, mon - 1, day, hour, min, 0)
            }
            val at = runCatching { cal.timeInMillis }.getOrNull() ?: continue
            candidates += at to (t != null)
        }
        // Nur kommende Termine (Buchungsdatum liegt immer zurück); ohne Uhrzeit zählt der ganze Tag
        val coming = candidates.filter { (at, timed) -> (if (timed) at else at + 24 * 3600_000L - 1) > now }
        return (coming.filter { it.second }.ifEmpty { coming }).minOfOrNull { it.first }
    }

    // --- Veranstaltungsort -----------------------------------------------------------------------

    private val postcodeLine = Regex("""^(?:[A-Z]{1,2}-)?\d{4,5}\s+\p{L}[\p{L} .\-/()]{1,40}$""")
    private val streetLine = Regex("""^\p{L}[\p{L} .'\-]{1,50}\s\d{1,4}\s?[a-zA-Z]?(?:\s?[-–]\s?\d{1,4}[a-zA-Z]?)?(?:,.*)?$""")
    private val company = Regex("""(?i)(\bgmbh\b|\bmbh\b|\bag\b|\bkg\b|\be\.\s?v\.|\bltd\b|\binc\b|\baps\b|\ba/s\b|\bug\b|produktionsges|gesellschaft)""")
    private val notVenue = Regex("""(?i)veranstalter|organi[sz]er|arrangør|rechnung|invoice|kunde|customer|käufer|buyer|besteller|lieferadresse""")

    /**
     * Veranstaltungsort aus dem Text: Name, darunter Straße mit Hausnummer, darunter Postleitzahl und Ort.
     * Firmenanschriften (GmbH …) und Blöcke beim Wort „Veranstalter“ oder „Kunde“ werden übersprungen.
     */
    fun venue(text: String): Pair<String, String>? {
        val lines = text.split(Regex("""[\r\n]+""")).map { it.trim().replace(Regex("""\s+"""), " ") }.filter { it.isNotEmpty() }
        for (i in 2 until lines.size) {
            if (!postcodeLine.matches(lines[i])) continue
            val street = lines[i - 1]
            val name = lines[i - 2]
            if (!streetLine.matches(street)) continue
            if (name.length !in 3..60 || !name.any { it.isLetter() } || name.endsWith(":")) continue
            if (listOf(name, street, lines[i]).any { company.containsMatchIn(it) }) continue
            val around = listOfNotNull(lines.getOrNull(i - 3), lines.getOrNull(i + 1), name)
            if (around.any { notVenue.containsMatchIn(it) }) continue
            return name to "$street, ${lines[i]}"
        }
        return null
    }
}
