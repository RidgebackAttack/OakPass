package io.github.ridgebackattack.oakpass

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Eine Karte in der Wallet: eigene Karte (Kundenkarte, Gutschein …) oder ein Apple-Wallet-Ticket (.pkpass).
 * Alles hier wird synchronisiert; Dateien (Ticket, Fotos, PDF) liegen getrennt und werden per Namen verknüpft.
 */
@Serializable
data class Card(
    val id: String = UUID.randomUUID().toString(),
    /** Schlüssel aus [Categories]. */
    val category: String = Categories.LOYALTY,
    val name: String = "",
    val issuer: String = "",
    /** Inhalt des Barcodes (bzw. Kartennummer, wenn es keinen Barcode gibt). */
    val number: String = "",
    /** ZXing-Formatname (QR_CODE, CODE_128 …) oder [Barcodes.NONE]. */
    val format: String = Barcodes.NONE,
    /** Zeichensatz des Barcode-Inhalts, z. B. ISO-8859-1 für binäre Bahn-Tickets; leer = UTF-8. */
    val encoding: String = "",
    /** Text unter dem Barcode; leer = Kartennummer. */
    val altText: String = "",
    /** Kartenfarbe als ARGB; null = aus dem Namen abgeleitet. */
    val color: Int? = null,
    val notes: String = "",
    val balance: String = "",
    val pin: String = "",
    val validFrom: Long? = null,
    val expiresAt: Long? = null,
    /** Termin (Abfahrt, Einlass …) für Tickets. */
    val eventAt: Long? = null,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val deleted: Boolean = false,
    /** Eigene Gruppe/Sammlung, z. B. „Urlaub Dänemark“. */
    val group: String = "",
    val front: String? = null,
    val back: String? = null,
    /** Original-Dokument (PDF) eines Tickets. */
    val doc: String? = null,
    /** Logo des Anbieters (PNG), von dessen Website geladen oder aus einem Bild. */
    val logo: String? = null,
    /** Datei der .pkpass (Apple-Wallet-Ticket). */
    val pass: String? = null,
    val passType: String = "",
    val serial: String = "",
    /** Last-Modified des Ausstellers für Aktualisierungen. */
    val passModified: String = "",
    /** Orte, an denen die Karte angeboten wird (eigene; Orte aus dem Ticket kommen zusätzlich aus der .pkpass). */
    val places: List<Place> = emptyList(),
    /** Ticketgruppe: Karten mit gleichem Wert liegen als Stapel zusammen (z. B. vier Konzertkarten). */
    val stack: String = "",
    /** Platz in der eigenen Reihenfolge (kleiner = weiter oben). */
    val order: Long = 0,
    /** Stempelkarte: gesammelte Stempel und Stempel bis zur Prämie (0 = keine Stempelkarte). */
    val stamps: Int = 0,
    val stampGoal: Int = 0,
    /** Gutschein eingelöst (Zeitpunkt). */
    val redeemedAt: Long? = null,
    /** Verlauf des Guthabens, neueste zuerst. */
    val balanceLog: List<BalanceEntry> = emptyList(),
    /** Geschützt: öffnet sich nur nach Fingerabdruck bzw. Bildschirmsperre. */
    val locked: Boolean = false,
    /** Sitzplatz o. Ä. (z. B. „Reihe 17 · Platz 14“) – unterscheidet Tickets eines Stapels. */
    val seat: String = "",
    /** Eigener Name im Stapel (z. B. „Anna“, „Kind“, „Erwachsener“) statt „Ticket 2“. */
    val ticketName: String = "",
    /** Keine „In der Nähe“-Benachrichtigung für diese Karte. */
    val nearbyOff: Boolean = false,
    /** Weitere Codes vom selben Ticket: gleiche Nummer in anderer Form (z. B. Strichcode) oder Ausweichcodes. */
    val alts: List<AltCode> = emptyList(),
    /** Veranstaltungsort (z. B. „Stage Theater des Westens“) und Anschrift. */
    val venue: String = "",
    val venueAddress: String = "",
    /** Seite im angehängten PDF, zu der dieses Ticket gehört (0-basiert, -1 = unbekannt). */
    val docPage: Int = -1,
    /** Eigenes Hintergrundbild der Karte (mit Effekt). */
    val bgImage: String? = null,
    /** Logo unscharf als Kartenhintergrund verwenden (wenn kein eigenes Bild gesetzt ist). */
    val logoArt: Boolean = true,
    /** Eigene Angaben (z. B. Spendernummer, Blutgruppe) – unabhängig vom Barcode. */
    val infos: List<InfoField> = emptyList(),
    /** Die ersten zwei eigenen Angaben auf der Vorderseite zeigen. */
    val infosOnFront: Boolean = true,
    val createdAt: Long = now(),
    val updatedAt: Long = now(),
) {
    val isPass: Boolean get() = pass != null
    val active: Boolean get() = !deleted && !archived
    val displayName: String
        get() = name.ifBlank { issuer }.ifBlank { if (Barcodes.printable(number)) number.take(40) else "" }.ifBlank { Categories.label(category) }
    val files: List<String> get() = listOfNotNull(front, back, doc, pass, logo, bgImage)
}

@Serializable
data class Place(val lat: Double, val lon: Double, val label: String = "")

/** Eintrag im Guthaben-Verlauf: neuer Stand und die Änderung (z. B. „−12,50“). */
/** Ort als eine Zeile, z. B. für Kalender und Karten-App. */
val Card.venueLine: String
    get() = listOf(venue, venueAddress).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

/** Eigene Angabe einer Karte: Bezeichnung und Wert. */
@Serializable
data class InfoField(val label: String, val value: String)

/** Zusätzlicher Code einer Karte. */
@Serializable
data class AltCode(val number: String, val format: String, val encoding: String = "")

/**
 * Alle Codes einer Karte zum Durchschalten: zuerst der Hauptcode, dann dieselbe Nummer in anderer Bauart
 * (z. B. Strichcode statt Data Matrix), dann weitere Nummern vom Ticket.
 */
val Card.codes: List<AltCode>
    get() {
        val main = AltCode(number, format, encoding)
        if (alts.isEmpty() || format == Barcodes.NONE) return listOf(main)
        val same = alts.filter { it.number == number && it.format != format && it.format != Barcodes.NONE }
        return (listOf(main) + same + otherCodes).distinctBy { it.number to it.format }
    }

/** Codes mit anderer Nummer (z. B. vom Abriss) – zum Umschalten am Einlass. */
val Card.otherCodes: List<AltCode>
    get() = alts.filter { it.number != number && it.number.isNotEmpty() }.distinctBy { it.number }

@Serializable
data class BalanceEntry(val at: Long, val balance: String, val change: String = "")

/** Karten mit gleichem [Card.stack] zu Stapeln zusammenfassen; der erste vertritt den Stapel. */
fun collapseStacks(cards: List<Card>): List<Pair<Card, Int>> {
    val seen = HashMap<String, Int>()
    val out = mutableListOf<Pair<Card, Int>>()
    for (c in cards) {
        if (c.stack.isBlank()) { out += c to 1; continue }
        val i = seen[c.stack]
        if (i == null) { seen[c.stack] = out.size; out += c to 1 } else out[i] = out[i].first to out[i].second + 1
    }
    return out
}

/** Alle Karten eines Stapels in fester Reihenfolge. */
fun stackOf(card: Card, all: List<Card>): List<Card> =
    if (card.stack.isBlank()) listOf(card)
    else all.filter { !it.deleted && it.stack == card.stack && it.archived == card.archived }
        .sortedWith(stackOrder)

/** Reihenfolge im Stapel: nach Termin, Bons nach Ablauf, sonst in der Reihenfolge des Hinzufügens. */
val stackOrder: Comparator<Card> = compareBy<Card> { it.eventAt ?: Long.MAX_VALUE }
    .thenBy { if (Sanifair.isBon(it)) it.expiresAt ?: Long.MAX_VALUE else 0L }
    .thenBy { it.createdAt }.thenBy { it.id }

object Categories {
    const val LOYALTY = "loyalty"
    const val MEMBERSHIP = "membership"
    const val GIFTCARD = "giftcard"
    const val COUPON = "coupon"
    const val TRAVEL = "travel"
    const val EVENT = "event"
    const val TICKET = "ticket"
    const val IDCARD = "id"
    const val OTHER = "other"

    val all = listOf(LOYALTY, MEMBERSHIP, GIFTCARD, COUPON, TRAVEL, EVENT, TICKET, IDCARD, OTHER)

    /** Tickets mit Termin (werden unter „Demnächst“ gezeigt und nach dem Termin archiviert). */
    fun isTicket(c: String) = c == TRAVEL || c == EVENT || c == TICKET

    fun label(c: String): String = when (c) {
        LOYALTY -> str(R.string.cat_loyalty)
        MEMBERSHIP -> str(R.string.cat_membership)
        GIFTCARD -> str(R.string.cat_giftcard)
        COUPON -> str(R.string.cat_coupon)
        TRAVEL -> str(R.string.cat_travel)
        EVENT -> str(R.string.cat_event)
        TICKET -> str(R.string.cat_ticket)
        IDCARD -> str(R.string.cat_id)
        else -> str(R.string.cat_other)
    }
}

/** Farben für eigene Karten (gedeckt, gut lesbar mit weißer Schrift – bis auf die hellen am Ende). */
object CardColors {
    val palette = listOf(
        0xFF2F5D43.toInt(), 0xFF1F3A2E.toInt(), 0xFF46624F.toInt(), 0xFF7A4E2A.toInt(),
        0xFFA86A35.toInt(), 0xFFB3261E.toInt(), 0xFFC2410C.toInt(), 0xFF1C4E8A.toInt(),
        0xFF0F5C6E.toInt(), 0xFF5B3A8C.toInt(), 0xFF8A1F5A.toInt(), 0xFF3C4753.toInt(),
        0xFF111111.toInt(), 0xFFF2C46B.toInt(), 0xFFE6EEE7.toInt(), 0xFFFFFFFF.toInt(),
    )

    /** Feste Farbe aus dem Namen, damit dieselbe Karte überall gleich aussieht. */
    fun forName(name: String): Int {
        val h = name.trim().lowercase().hashCode()
        val dark = palette.take(12)
        return dark[Math.floorMod(h, dark.size)]
    }

    fun of(c: Card): Int = c.color ?: forName(c.name.ifBlank { c.issuer }.ifBlank { c.id })

    fun isLight(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000 > 150
    }

    fun onColor(argb: Int): Int = if (isLight(argb)) 0xFF1B1B1B.toInt() else 0xFFFFFFFF.toInt()
}
