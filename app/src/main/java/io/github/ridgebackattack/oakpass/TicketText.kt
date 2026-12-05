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
}
