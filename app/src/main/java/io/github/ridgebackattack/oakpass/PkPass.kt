package io.github.ridgebackattack.oakpass

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.IOException
import java.text.DateFormat
import java.text.NumberFormat
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Currency
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream

class PassField(
    val key: String,
    val label: String,
    val value: String,
    val changeMessage: String?,
    val alignment: String?,
    /** Rohwert (vor dem Formatieren), um Änderungen zu erkennen. */
    val raw: String,
    /** Wert mit HTML-Links (<a href>), wenn der Aussteller welche mitschickt – für die Rückseite. */
    val html: String? = null,
)

class PassLocation(val lat: Double, val lon: Double, val text: String?)

class PassBarcode(val message: String, val format: String, val encoding: String, val altText: String?)

/** Inhalt einer .pkpass-Datei (Apple-Wallet-Format), bereits in die gewünschte Sprache übersetzt. */
class Pass(
    val style: String,
    val transitType: String?,
    val description: String,
    val organization: String,
    val logoText: String?,
    val passType: String,
    val serial: String,
    val webServiceUrl: String?,
    val authToken: String?,
    val background: Int?,
    val foreground: Int?,
    val labelColor: Int?,
    val header: List<PassField>,
    val primary: List<PassField>,
    val secondary: List<PassField>,
    val auxiliary: List<PassField>,
    val back: List<PassField>,
    val barcode: PassBarcode?,
    val relevantDate: Long?,
    val expirationDate: Long?,
    val voided: Boolean,
    val locations: List<PassLocation>,
    val grouping: String?,
    /** Bilder (logo, icon, strip, thumbnail, background, footer) in der besten Auflösung. */
    val images: Map<String, ByteArray>,
) {
    val allFields: List<PassField> get() = header + primary + secondary + auxiliary + back
    val canUpdate: Boolean get() = !webServiceUrl.isNullOrBlank() && !authToken.isNullOrBlank()

    /** Passende Kategorie für eine neue Karte. */
    val category: String
        get() = when (style) {
            "boardingPass" -> Categories.TRAVEL
            "eventTicket" -> Categories.EVENT
            "coupon" -> Categories.COUPON
            "storeCard" -> Categories.LOYALTY
            else -> if (relevantDate != null) Categories.TICKET else Categories.MEMBERSHIP
        }

    /** Name für die Liste: Beschreibung, sonst Logo-Text oder Aussteller. */
    val title: String get() = description.ifBlank { logoText ?: "" }.ifBlank { organization }
}

object PkPass {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val styles = listOf("boardingPass", "coupon", "eventTicket", "generic", "storeCard")
    private val imageNames = listOf("logo", "icon", "strip", "thumbnail", "background", "footer")

    fun isZip(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()

    /** Dateien einer ZIP-Datei (Name → Inhalt); Ordner werden übergangen. */
    fun unzip(bytes: ByteArray, maxTotal: Long = 40L * 1024 * 1024): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.isDirectory) continue
                val data = zin.readBytes()
                total += data.size
                if (total > maxTotal) throw IOException("archive too large")
                // Pfade wie „./de.lproj/…“ vereinheitlichen
                out[e.name.removePrefix("./").replace('\\', '/')] = data
            }
        }
        return out
    }

    /** Einzelne .pkpass-Dateien aus einer .pkpass oder einer Sammlung (.pkpasses). */
    fun split(bytes: ByteArray): List<ByteArray> {
        val files = unzip(bytes)
        if (files.keys.any { it.equals("pass.json", ignoreCase = true) }) return listOf(bytes)
        return files.filterKeys { it.lowercase().endsWith(".pkpass") }.values.filter { isZip(it) }
    }

    fun parse(bytes: ByteArray, locale: Locale = Locale.getDefault(), zone: TimeZone = TimeZone.getDefault()): Pass =
        parseFiles(unzip(bytes), locale, zone)

    fun parseFiles(files: Map<String, ByteArray>, locale: Locale, zone: TimeZone): Pass {
        val passJson = files.entries.firstOrNull { it.key.equals("pass.json", ignoreCase = true) }?.value
            ?: throw IOException("pass.json missing")
        val root = json.parseToJsonElement(decodeText(passJson)).jsonObject

        // Übersetzungen: Gerätesprache, sonst Englisch, sonst irgendeine
        val lprojs = files.keys.filter { it.contains(".lproj/") }.map { it.substringBefore(".lproj/") }.distinct()
        val lang = pickLanguage(lprojs, locale)
        val strings = lang?.let { l -> files["$l.lproj/pass.strings"]?.let { parseStrings(it) } } ?: emptyMap()
        fun tr(s: String?): String? = s?.let { strings[it] ?: it }

        val style = styles.firstOrNull { root[it] is JsonObject } ?: "generic"
        val body = root[style] as? JsonObject ?: JsonObject(emptyMap())

        fun fields(name: String): List<PassField> = (body[name] as? JsonArray)?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val rawValue = o["attributedValue"]?.let { primitiveText(it) }
                ?: o["value"]?.let { primitiveText(it) } ?: return@mapNotNull null
            // Manche Aussteller schicken HTML (auch als &lt;a href…&gt;) – Links behalten, Rest als Text
            val text = decodeEntities(tr(rawValue) ?: rawValue)
            val html = if (htmlTag.containsMatchIn(text)) text else null
            PassField(
                key = o.str("key") ?: "",
                label = decodeEntities(tr(o.str("label")) ?: ""),
                value = formatValue(o, if (html != null) htmlToText(html) else text, locale, zone),
                changeMessage = tr(o.str("changeMessage")),
                alignment = o.str("textAlignment"),
                raw = rawValue,
                html = html,
            )
        } ?: emptyList()

        val barcodeObj = (root["barcodes"] as? JsonArray)?.firstOrNull { it is JsonObject && formatOf(it.jsonObject.str("format")) != null }?.jsonObject
            ?: (root["barcode"] as? JsonObject)
        val barcode = barcodeObj?.let { b ->
            val fmt = formatOf(b.str("format")) ?: return@let null
            val msg = b.str("message") ?: return@let null
            PassBarcode(msg, fmt, charsetOf(b.str("messageEncoding")), tr(b.str("altText")))
        }

        val semantics = root["semantics"] as? JsonObject
        val relevantDates = (root["relevantDates"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o -> o.str("startDate") ?: o.str("date") } }
        val relevant = parseDate(root.str("relevantDate"))
            ?: relevantDates?.firstNotNullOfOrNull { parseDate(it) }
            ?: parseDate(semantics?.str("currentDepartureDate"))
            ?: parseDate(semantics?.str("originalDepartureDate"))
            ?: parseDate(semantics?.str("eventStartDate"))

        val locations = (root["locations"] as? JsonArray)?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val lat = o["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lon = o["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            PassLocation(lat, lon, tr(o.str("relevantText")))
        } ?: emptyList()

        return Pass(
            style = style,
            transitType = body.str("transitType"),
            description = tr(root.str("description")) ?: "",
            organization = tr(root.str("organizationName")) ?: "",
            logoText = tr(root.str("logoText")),
            passType = root.str("passTypeIdentifier") ?: "",
            serial = root.str("serialNumber") ?: "",
            webServiceUrl = root.str("webServiceURL"),
            authToken = root.str("authenticationToken"),
            background = parseColor(root.str("backgroundColor")),
            foreground = parseColor(root.str("foregroundColor")),
            labelColor = parseColor(root.str("labelColor")),
            header = fields("headerFields"),
            primary = fields("primaryFields"),
            secondary = fields("secondaryFields"),
            auxiliary = fields("auxiliaryFields"),
            back = fields("backFields"),
            barcode = barcode,
            relevantDate = relevant,
            expirationDate = parseDate(root.str("expirationDate")),
            voided = root["voided"]?.jsonPrimitive?.booleanOrNull == true,
            locations = locations,
            grouping = root.str("groupingIdentifier"),
            images = imageNames.mapNotNull { n -> bestImage(files, n, lang)?.let { n to it } }.toMap(),
        )
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

    private fun primitiveText(e: JsonElement): String? = (e as? JsonPrimitive)?.contentOrNull

    private val htmlTag = Regex("""<\s*/?\s*(a|br|b|i|u|p|span|div|strong|em)\b[^>]*>""", RegexOption.IGNORE_CASE)

    /** HTML-Zeichen wie &lt; &amp; &#228; in Text umwandeln. */
    fun decodeEntities(s: String): String {
        if (!s.contains('&')) return s
        return s.replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
            .replace(Regex("&#[xX]([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value }
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
    }

    /** HTML als schlichter Text: Zeilenumbrüche behalten, Tags entfernen. */
    fun htmlToText(s: String): String = htmlSegment(s).trim()

    /** Wie [htmlToText], aber ohne Leerzeichen am Rand abzuschneiden (für Textstücke zwischen Links). */
    fun htmlSegment(s: String): String = s
        .replace(Regex("<\\s*br\\s*/?\\s*>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</\\s*(p|div)\\s*>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")

    fun pickLanguage(available: List<String>, locale: Locale): String? {
        if (available.isEmpty()) return null
        val want = locale.language.lowercase()
        return available.firstOrNull { it.lowercase() == want }
            ?: available.firstOrNull { it.lowercase().substringBefore('-').substringBefore('_') == want }
            ?: available.firstOrNull { it.lowercase().startsWith("en") }
            ?: available.first()
    }

    private fun bestImage(files: Map<String, ByteArray>, name: String, lang: String?): ByteArray? {
        val prefixes = listOfNotNull(lang?.let { "$it.lproj/" }, "")
        for (p in prefixes) for (suffix in listOf("@3x", "@2x", "")) {
            files["$p$name$suffix.png"]?.let { return it }
        }
        return null
    }

    fun formatOf(f: String?): String? = when (f) {
        "PKBarcodeFormatQR" -> "QR_CODE"
        "PKBarcodeFormatPDF417" -> "PDF_417"
        "PKBarcodeFormatAztec" -> "AZTEC"
        "PKBarcodeFormatCode128" -> "CODE_128"
        else -> null
    }

    private fun charsetOf(e: String?): String = when (e?.lowercase()?.replace("_", "-")) {
        null, "", "utf-8", "utf8" -> ""
        "iso-8859-1", "iso8859-1", "latin1", "latin-1" -> Barcodes.LATIN1
        else -> e?.let { runCatching { charset(it).name() }.getOrNull() } ?: ""
    }

    /** Texte können als UTF-8 oder UTF-16 (mit BOM) vorliegen. */
    fun decodeText(b: ByteArray): String = when {
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> String(b, 3, b.size - 3, Charsets.UTF_8)
        // UTF-16 ohne BOM: jedes zweite Byte 0
        b.size >= 4 && b[1] == 0.toByte() && b[3] == 0.toByte() -> String(b, Charsets.UTF_16LE)
        else -> String(b, Charsets.UTF_8)
    }

    /** Apple-„.strings“: "Schlüssel" = "Wert"; mit Kommentaren und Escapes. */
    fun parseStrings(b: ByteArray): Map<String, String> {
        val text = decodeText(b)
        val out = HashMap<String, String>()
        var i = 0
        val n = text.length
        fun skipWs() {
            while (i < n) {
                when {
                    text[i].isWhitespace() -> i++
                    text.startsWith("//", i) -> { while (i < n && text[i] != '\n') i++ }
                    text.startsWith("/*", i) -> { val e = text.indexOf("*/", i + 2); i = if (e < 0) n else e + 2 }
                    else -> return
                }
            }
        }
        fun readString(): String? {
            if (i >= n || text[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < n && text[i] != '"') {
                val c = text[i]
                if (c == '\\' && i + 1 < n) {
                    i++
                    when (val e = text[i]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'U', 'u' -> {
                            val hex = text.substring(i + 1, minOf(i + 5, n))
                            hex.toIntOrNull(16)?.let { sb.append(it.toChar()); i += 4 } ?: sb.append(e)
                        }
                        else -> sb.append(e)
                    }
                } else sb.append(c)
                i++
            }
            i++ // schließendes "
            return sb.toString()
        }
        while (i < n) {
            skipWs()
            val k = readString() ?: break
            skipWs()
            if (i < n && text[i] == '=') i++ else break
            skipWs()
            val v = readString() ?: break
            skipWs()
            if (i < n && text[i] == ';') i++
            out[k] = v
        }
        return out
    }

    /** "rgb(12, 34, 56)" oder "#0C2238" → ARGB. */
    fun parseColor(s: String?): Int? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        Regex("""rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)""").find(t)?.let { m ->
            val (r, g, b) = m.destructured
            return (0xFF shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
        }
        if (t.startsWith("#") && t.length == 7) return t.substring(1).toIntOrNull(16)?.let { it or (0xFF shl 24) }
        return null
    }

    /** W3C-Datum/Zeit (mit oder ohne Sekunden, Zeitzone mit oder ohne Doppelpunkt) → Millisekunden. */
    fun parseDate(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val t = s.trim().replace(Regex("""([+-]\d{2})(\d{2})$"""), "$1:$2")
        runCatching { return OffsetDateTime.parse(t).toInstant().toEpochMilli() }
        runCatching { return java.time.LocalDateTime.parse(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        runCatching { return LocalDate.parse(t).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        return null
    }

    private fun dateStyle(s: String?): Int? = when (s) {
        "PKDateStyleShort" -> DateFormat.SHORT
        "PKDateStyleMedium" -> DateFormat.MEDIUM
        "PKDateStyleLong" -> DateFormat.LONG
        "PKDateStyleFull" -> DateFormat.FULL
        else -> null
    }

    /** Wert eines Feldes wie in Apple Wallet formatieren (Datum, Uhrzeit, Währung, Zahl). */
    fun formatValue(o: JsonObject, value: String, locale: Locale, zone: TimeZone): String {
        val ds = dateStyle(o.str("dateStyle"))
        val ts = dateStyle(o.str("timeStyle"))
        if (ds != null || ts != null) {
            val millis = parseDate(value) ?: return value
            val ignoresZone = o["ignoresTimeZone"]?.jsonPrimitive?.booleanOrNull == true
            val fmt = when {
                ds != null && ts != null -> DateFormat.getDateTimeInstance(ds, ts, locale)
                ds != null -> DateFormat.getDateInstance(ds, locale)
                else -> DateFormat.getTimeInstance(ts!!, locale)
            }
            fmt.timeZone = if (ignoresZone) zoneOf(value) ?: zone else zone
            return fmt.format(Date(millis))
        }
        val number = value.trim().toBigDecimalOrNull()
        val code = o.str("currencyCode")
        if (number != null && code != null) {
            return runCatching {
                val nf = NumberFormat.getCurrencyInstance(locale)
                nf.currency = Currency.getInstance(code)
                nf.format(number)
            }.getOrDefault(value)
        }
        if (number != null) when (o.str("numberStyle")) {
            "PKNumberStylePercent" -> return NumberFormat.getPercentInstance(locale).format(number)
            "PKNumberStyleDecimal" -> return NumberFormat.getNumberInstance(locale).format(number)
            "PKNumberStyleScientific" -> return number.toString()
            "PKNumberStyleSpellOut" -> return NumberFormat.getNumberInstance(locale).format(number)
        }
        return value
    }

    /** Zeitzone aus dem Text selbst (für „ignoresTimeZone“: Ortszeit des Ereignisses). */
    private fun zoneOf(value: String): TimeZone? = runCatching {
        val t = value.trim().replace(Regex("""([+-]\d{2})(\d{2})$"""), "$1:$2")
        TimeZone.getTimeZone(OffsetDateTime.parse(t).offset)
    }.getOrNull()
}

/** Bereits gelesene Tickets (Parsen und Entpacken nur einmal je Datei und Sprache). */
object PassCache {
    private val cache = object : LinkedHashMap<String, Pass>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pass>?) = size > 48
    }

    fun get(ctx: android.content.Context, name: String?): Pass? {
        if (name == null) return null
        val key = name + "|" + appLocale().language
        synchronized(cache) { cache[key]?.let { return it } }
        val f = FileStore.file(ctx, name)
        if (!f.exists()) return null
        val p = runCatching { PkPass.parse(f.readBytes(), appLocale()) }.onFailure { DebugLog.error("Ticket nicht lesbar", it) }.getOrNull()
            ?: return null
        synchronized(cache) { cache[key] = p }
        return p
    }

    fun clear() = synchronized(cache) { cache.clear() }
}
