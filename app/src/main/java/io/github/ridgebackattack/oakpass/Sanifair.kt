package io.github.ridgebackattack.oakpass

import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Currency
import java.util.Locale

/**
 * Sanifair-Wertbons: Alles Nötige (Ausgabe, Ablauf, Wert) steht im QR-Code selbst, z. B.
 * „https://qr.sanifair.de/TUR;6;0;0190;01;2;2;230805083648;261231;100;…“.
 * Der Link wird nie aufgerufen: Die Seite dahinter überträgt den Bon in eine andere Wallet und macht das Papier ungültig.
 * Alle Bons liegen in einem gemeinsamen Stapel, der zuerst ablaufende vorn.
 */
object Sanifair {
    /** [Card.stack] aller Bons; dient auch als Schlüssel für Raststätten-Hinweise (gilt für den ganzen Stapel). */
    const val STACK = "sanifair"
    private const val NAME = "Sanifair"
    /** Startseite für das Logo (nicht der Link im Bon). */
    const val SITE = "www.sanifair.de"
    private const val COLOR = 0xFFA8A32A.toInt()
    /** Ab so vielen Tagen vor Ablauf warnen. */
    const val WARN_DAYS = 30

    private val link = Regex("""^https?://(?:[a-z0-9-]+\.)*sanifair\.de(?:[/?#].*)?$""", RegexOption.IGNORE_CASE)
    private val fields = Regex(""";(\d{12});(\d{6});(\d{1,5})(?:;|$)""")

    data class Bon(val issuedAt: Long, val expiresAt: Long, val cents: Int)

    /** Ergebnis eines Scans: neuer Bon oder schon vorhanden (dann mit passendem Hinweis). */
    data class Added(val card: Card, val isNew: Boolean, val message: String)

    /** Anzeige des Stapels in der Übersicht. */
    data class Summary(val subtitle: String, val total: String, val warning: String?)

    fun isLink(text: String) = link.matches(text.trim())

    fun isBon(card: Card) = card.stack == STACK

    fun parse(text: String): Bon? {
        if (!isLink(text)) return null
        val (issued, until, cents) = fields.find(text)?.destructured ?: return null
        val start = date("yyMMddHHmmss", issued) ?: return null
        val day = date("yyMMdd", until) ?: return null
        val end = Calendar.getInstance().apply {
            timeInMillis = day
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59)
        }.timeInMillis
        return Bon(start, end, cents.toInt())
    }

    private fun date(pattern: String, s: String): Long? =
        runCatching { SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }.parse(s)?.time }.getOrNull()

    private fun money(cents: Int): String =
        NumberFormat.getCurrencyInstance(appLocale()).apply { currency = Currency.getInstance("EUR") }.format(cents / 100.0)

    /** Vorhandene Bons, der zuerst ablaufende vorn. */
    fun bons(): List<Card> = CardStore.visible().filter { isBon(it) && it.active }.sortedWith(stackOrder)

    /** Karten ohne Bons, dazu höchstens ein Bon stellvertretend für den Stapel (für Orte und Hinweise). */
    fun onePerStack(cards: List<Card>): List<Card> {
        val (bons, others) = cards.partition { isBon(it) }
        return others + listOfNotNull(bons.minWithOrNull(stackOrder))
    }

    /** Bon in den Stapel legen; null, wenn der Code nicht lesbar aufgebaut ist. */
    fun add(scan: Barcodes.Scan): Added? {
        val bon = parse(scan.text) ?: return null
        CardStore.visible().firstOrNull { it.number == scan.text }?.let { old ->
            val msg = old.redeemedAt?.let { str(R.string.bon_already_redeemed, formatDate(it)) } ?: str(R.string.bon_duplicate)
            return Added(old, false, msg)
        }
        // Aussehen und Hinweis-Einstellung wie bei den bisherigen Bons
        val like = bons().firstOrNull() ?: CardStore.visible().filter { isBon(it) }.maxByOrNull { it.updatedAt }
        val card = CardStore.save(
            Card(
                name = like?.name ?: NAME, issuer = NAME, category = Categories.COUPON, stack = STACK,
                number = scan.text, format = scan.format, encoding = scan.encoding,
                altText = str(R.string.notif_expires_soon, formatDate(bon.expiresAt)),
                balance = money(bon.cents), expiresAt = bon.expiresAt,
                infos = listOf(InfoField(str(R.string.bon_issued), formatDateTime(bon.issuedAt))), infosOnFront = false,
                color = like?.color ?: COLOR, logo = like?.logo, group = like?.group.orEmpty(), order = like?.order ?: 0,
                favorite = like?.favorite ?: false, nearbyOff = like?.nearbyOff ?: false,
            )
        )
        if (card.logo == null) App.instance.scope.launch { Logos.ensureBonLogo(App.instance) }
        return Added(card, true, str(R.string.bon_added, card.balance, formatDate(bon.expiresAt)))
    }

    /** Bons aus einem Bild oder Link übernehmen; null, wenn keiner dabei ist. */
    fun addAll(scans: List<Barcodes.Scan>): Importer.Outcome.Saved? {
        val added = scans.distinctBy { it.text }.mapNotNull { add(it) }
        if (added.isEmpty()) return null
        return Importer.Outcome.Saved(added.map { it.card.id }, 0, added.singleOrNull()?.message)
    }

    fun summary(bons: List<Card>): Summary {
        val total = money(bons.sumOf { parse(it.number)?.cents ?: 0 })
        return Summary(plural(R.plurals.pl_bons, bons.size) + " · " + total, total, warning(bons))
    }

    /** „1 läuft morgen ab“ für die zuerst ablaufenden Bons, sonst null. */
    private fun warning(bons: List<Card>): String? {
        val days = bons.mapNotNull { it.expiresAt }.filter { it > now() }.map { daysUntil(it) }
        val first = days.minOrNull()?.takeIf { it <= WARN_DAYS } ?: return null
        val n = days.count { it == first }
        return when (first) {
            0 -> plural(R.plurals.pl_bon_today, n)
            1 -> plural(R.plurals.pl_bon_tomorrow, n)
            else -> plural(R.plurals.pl_bon_days, n, n, first)
        }
    }

    /** Autobahn-Raststätte (nicht Autohof): am Betreiber oder am Namen zu erkennen. */
    fun isRestStop(s: OsmStore): Boolean = s.services &&
        (Regex("""tank\s*(?:&|\+|und)\s*rast""", RegexOption.IGNORE_CASE).containsMatchIn(s.operator + " " + s.brand) ||
            Regex("""rast(?:st[äa]tte|hof|anlage)""", RegexOption.IGNORE_CASE).containsMatchIn(s.name))
}
