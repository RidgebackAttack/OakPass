package io.github.ridgebackattack.oakpass

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Ein Geschäft aus OpenStreetMap. */
@Serializable
data class OsmStore(val name: String, val lat: Double, val lon: Double, val brand: String = "", val operator: String = "", val hours: String = "", val services: Boolean = false)

/** Abgleich „Kartenname ↔ Geschäft“ – ohne Netz, damit testbar. */
object StoreMatch {
    /** Wörter, die nichts über die Kette aussagen. */
    private val stop = setOf(
        "karte", "kundenkarte", "card", "kort", "kundekort", "club", "klub", "family", "familie", "plus", "app",
        "bonus", "bonuskarte", "mitglied", "mitgliedschaft", "member", "membership", "medlem", "gutschein", "coupon",
        "kupon", "gift", "geschenkkarte", "gavekort", "the", "der", "die", "das", "und", "and", "og", "gmbh", "ag",
        "kg", "co", "ohg", "ev", "aps", "as", "ltd", "inc", "deutschland", "germany", "danmark", "denmark", "filiale",
    )

    fun normalize(s: String): String {
        val lower = s.lowercase(Locale.ROOT)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .replace("æ", "ae").replace("ø", "oe").replace("å", "aa")
        val noAccents = Normalizer.normalize(lower, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return noAccents.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    fun words(s: String): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() && it !in stop }

    /** Suchbegriffe einer Karte: Anbieter, Name, Aussteller des Tickets. */
    fun cardKeys(c: Card, organization: String? = null): List<List<String>> =
        listOfNotNull(c.issuer, c.name, organization).map { words(it) }.filter { it.isNotEmpty() }.distinct()

    fun storeKeys(s: OsmStore): List<List<String>> =
        listOf(s.brand, s.name, s.operator).map { words(it) }.filter { it.isNotEmpty() }.distinct()

    private fun containsSeq(hay: List<String>, needle: List<String>): Boolean {
        if (needle.isEmpty() || needle.size > hay.size) return false
        for (i in 0..hay.size - needle.size) if (hay.subList(i, i + needle.size) == needle) return true
        return false
    }

    /**
     * Treffer, wenn der Kartenname im Geschäftsnamen vorkommt („Edeka“ ↔ „EDEKA Center Müller“)
     * oder die Marke des Geschäfts im Kartennamen („IKEA“ ↔ „IKEA Family“).
     */
    fun matches(card: List<List<String>>, store: List<List<String>>): Boolean =
        card.any { c -> store.any { s -> containsSeq(s, c) || containsSeq(c, s) } }

    /** Längster Suchbegriff je Karte – für die Abfrage eines ganzen Gebiets. */
    fun phrases(cards: List<List<List<String>>>): List<String> =
        cards.flatMap { keys -> keys.map { it.joinToString(" ") } }.filter { it.isNotBlank() }.distinct()

    /** Entfernung in Metern (Haversine). */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(sqrt(a))
    }
}

/**
 * Abfragen bei OpenStreetMap (Overpass-API). Übertragen wird nur ein Gebiet bzw. ein auf etwa 100 m
 * gerundeter Punkt – keine Kartendaten, keine Kennung des Geräts.
 */
object Overpass {
    private val servers = listOf("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter")
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(70, TimeUnit.SECONDS)
        .callTimeout(80, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    private fun ua() = "OakPass/${BuildConfig.VERSION_NAME} (+https://github.com/RidgebackAttack/OakPass)"

    private fun run(query: String): List<OsmStore> {
        var last: Exception? = null
        for (url in servers) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", ua())
                    .post(FormBody.Builder().add("data", query).build()).build()
                http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("Overpass HTTP ${r.code}")
                    return parse(r.body.string())
                }
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("Overpass")
    }

    fun parse(text: String): List<OsmStore> {
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val elements = root["elements"] as? JsonArray ?: return emptyList()
        return elements.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val tags = o["tags"] as? JsonObject ?: return@mapNotNull null
            fun tag(k: String) = (tags[k] as? JsonPrimitive)?.contentOrNull ?: ""
            val center = o["center"] as? JsonObject
            val lat = ((o["lat"] ?: center?.get("lat")) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val lon = ((o["lon"] ?: center?.get("lon")) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val name = tag("name").ifBlank { tag("brand") }
            if (name.isBlank()) return@mapNotNull null
            OsmStore(name, lat, lon, tag("brand"), tag("operator"), tag("opening_hours"), tag("highway") == "services")
        }
    }

    /** Alle benannten Geschäfte und Einrichtungen in der Umgebung eines (gerundeten) Punktes. */
    suspend fun around(lat: Double, lon: Double, radius: Int): List<OsmStore> = withContext(Dispatchers.IO) {
        val q = """
            [out:json][timeout:20];
            nwr(around:$radius,${"%.3f".format(Locale.ROOT, lat)},${"%.3f".format(Locale.ROOT, lon)})["name"][~"^(shop|amenity|leisure|tourism|craft|office)${'$'}"~"."];
            out tags center 400;
        """.trimIndent()
        run(q)
    }

    /** Raststätten in einem Gebiet (Süd, West, Nord, Ost). */
    suspend fun services(s: Double, w: Double, n: Double, e: Double): List<OsmStore> = withContext(Dispatchers.IO) {
        val bbox = listOf(s, w, n, e).joinToString(",") { "%.4f".format(Locale.ROOT, it) }
        run("[out:json][timeout:60][bbox:$bbox];\nnwr[\"highway\"=\"services\"];\nout tags center 500;")
    }

    /** Filialen bestimmter Marken in einem Gebiet (Süd, West, Nord, Ost). */
    suspend fun area(s: Double, w: Double, n: Double, e: Double, phrases: List<String>): List<OsmStore> = withContext(Dispatchers.IO) {
        if (phrases.isEmpty()) return@withContext emptyList()
        // Begriffe sind schon normalisiert (nur a–z, 0–9, Leerzeichen); Umlaute wieder zulassen
        fun esc(p: String) = p.filter { it.isLetterOrDigit() || it == ' ' }
            .replace("ae", "(ae|ä|æ)").replace("oe", "(oe|ö|ø)").replace("ue", "(ue|ü)").replace("aa", "(aa|å)").replace("ss", "(ss|ß)")
        // Kurze Begriffe (z. B. „dm“) nur über die Marke, sonst auch über den Namen
        val brand = phrases.joinToString("|") { esc(it).replace(" ", "[ -]?") }
        val names = phrases.filter { it.length >= 4 }.joinToString("|") { esc(it).replace(" ", "[ -]?") }
        val bbox = listOf(s, w, n, e).joinToString(",") { "%.4f".format(Locale.ROOT, it) }
        val q = buildString {
            append("[out:json][timeout:60][bbox:$bbox];\n(\n")
            append("  nwr[\"brand\"~\"^($brand)${'$'}\",i];\n")
            if (names.isNotEmpty()) {
                append("  nwr[\"name\"~\"($names)\",i][\"shop\"];\n")
                append("  nwr[\"name\"~\"($names)\",i][\"amenity\"];\n")
            }
            append(");\nout tags center 3000;")
        }
        run(q)
    }
}

/** „Hier in der Nähe“ beim Öffnen der App: aktuelle Position live mit OpenStreetMap abgleichen. */
object StoresNow {
    data class Suggestion(val card: Card, val label: String, val meters: Int)

    val suggestions = MutableStateFlow<List<Suggestion>>(emptyList())
    private var lastAt = 0L
    private var lastLat = 0.0
    private var lastLon = 0.0
    private const val RADIUS_M = 200

    /** Prüft höchstens alle zwei Minuten bzw. nach 100 m Ortswechsel neu. */
    suspend fun check(ctx: Context, force: Boolean = false) {
        val prefs = Prefs(ctx)
        if (!prefs.storeLookup || !Nearby.hasForeground(ctx)) {
            suggestions.value = emptyList()
            return
        }
        // Innerhalb von zwei Minuten keine neue Ortung anstoßen, nur die letzte bekannte Position vergleichen
        val recent = !force && now() - lastAt < 120_000L
        val loc = (if (recent) Nearby.lastKnown(ctx) else Nearby.currentLocation(ctx, coarse = true)) ?: return
        val moved = StoreMatch.distance(loc.latitude, loc.longitude, lastLat, lastLon)
        if (!force && now() - lastAt < 120_000L && moved < 100) return
        lastAt = now(); lastLat = loc.latitude; lastLon = loc.longitude

        val cards = Sanifair.onePerStack(CardStore.visible().filter { it.active })
        val result = mutableListOf<Suggestion>()
        // 1. Eigene Orte und Orte aus Tickets – ohne Netz
        for (c in cards) {
            val places = c.places.map { Triple(it.lat, it.lon, it.label) } +
                (PassCache.get(ctx, c.pass)?.locations ?: emptyList()).map { Triple(it.lat, it.lon, it.text ?: "") }
            places.map { (la, lo, l) -> l to StoreMatch.distance(loc.latitude, loc.longitude, la, lo) }
                .filter { it.second <= RADIUS_M }.minByOrNull { it.second }
                ?.let { (l, d) -> result += Suggestion(c, l.ifBlank { c.displayName }, d.toInt()) }
        }
        // Sanifair-Bons an der Raststätte (aus dem gespeicherten Gebiet, ohne Netz)
        cards.firstOrNull { Sanifair.isBon(it) }?.let { bon ->
            StoreArea.restStops(ctx).map { it to StoreMatch.distance(loc.latitude, loc.longitude, it.lat, it.lon).toInt() }
                .filter { it.second <= Nearby.REST_RADIUS_M }.minByOrNull { it.second }
                ?.let { (stop, d) -> result += Suggestion(bon, stop.name, d) }
        }
        suggestions.value = result.sortedBy { it.meters }
        // 2. Geschäfte aus OpenStreetMap
        val stores = runCatching { Overpass.around(loc.latitude, loc.longitude, RADIUS_M + 100) }
            .onFailure { DebugLog.error("Filialsuche", it) }.getOrNull() ?: return
        val keys = cards.associateWith { StoreMatch.cardKeys(it, PassCache.get(ctx, it.pass)?.organization) }
        for (c in cards) {
            if (Sanifair.isBon(c) || result.any { it.card.id == c.id }) continue
            val best = stores.filter { StoreMatch.matches(keys[c] ?: emptyList(), StoreMatch.storeKeys(it)) }
                .map { it to StoreMatch.distance(loc.latitude, loc.longitude, it.lat, it.lon) }
                .filter { it.second <= RADIUS_M }
                .minByOrNull { it.second } ?: continue
            result += Suggestion(c, best.first.name, best.second.toInt())
        }
        suggestions.value = result.sortedBy { it.meters }
        // Gelegenheit nutzen: Gebiet für Benachrichtigungen bei Bedarf neu laden
        runCatching { StoreArea.refreshIfNeeded(ctx, loc.latitude, loc.longitude) }
    }
}

/**
 * Filialen in der Umgebung (ca. 25 km) für „In der Nähe“-Benachrichtigungen ohne geöffnete App.
 * Abgefragt wird ein gerundetes Gebiet; neu geladen nach 7 Tagen, nach 15 km Ortswechsel oder neuen Karten.
 */
object StoreArea {
    @Serializable
    data class Entry(val cardId: String, val name: String, val lat: Double, val lon: Double, val hours: String = "")

    @Serializable
    data class Cache(val lat: Double = 0.0, val lon: Double = 0.0, val at: Long = 0, val keys: String = "", val entries: List<Entry> = emptyList())

    private const val HALF_DEG = 0.22 // ca. 25 km
    private const val PER_CARD = 12
    /** Raststätten weiträumiger (ca. 100 km), damit sie auf langen Fahrten rechtzeitig bekannt sind. */
    private const val REST_HALF_DEG = 0.9
    private const val MAX_REST = 30
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun file(ctx: Context) = File(ctx.filesDir, "stores.json")

    fun load(ctx: Context): Cache = runCatching { json.decodeFromString(Cache.serializer(), file(ctx).readText()) }.getOrDefault(Cache())

    private fun save(ctx: Context, c: Cache) {
        file(ctx).writeText(json.encodeToString(Cache.serializer(), c))
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
    }

    /** Einträge für die Ortsanmeldung, nächstgelegene zuerst. */
    fun entries(ctx: Context): List<Entry> {
        val c = load(ctx)
        val active = CardStore.visible().filter { it.active }.map { it.id }.toSet()
        return c.entries.filter { it.cardId in active }.sortedBy { StoreMatch.distance(c.lat, c.lon, it.lat, it.lon) }
    }

    /** Raststätten für Sanifair-Bons, nächstgelegene zuerst. */
    fun restStops(ctx: Context): List<Entry> {
        val c = load(ctx)
        return c.entries.filter { it.cardId == Sanifair.STACK }.sortedBy { StoreMatch.distance(c.lat, c.lon, it.lat, it.lon) }
    }

    suspend fun refreshIfNeeded(ctx: Context, lat: Double, lon: Double) {
        val prefs = Prefs(ctx)
        if (!prefs.storeLookup || !prefs.nearby) return
        val (bons, cards) = CardStore.visible().filter { it.active }.partition { Sanifair.isBon(it) }
        val keys = cards.associate { it.id to StoreMatch.cardKeys(it, PassCache.get(ctx, it.pass)?.organization) }
        // „v2“: seit Öffnungszeiten mitgespeichert werden – ältere Zwischenspeicher einmal neu laden
        val keySig = "v2|" + keys.entries.sortedBy { it.key }.joinToString(";") { it.key + "=" + it.value.joinToString(",") { w -> w.joinToString(" ") } }
            .hashCode().toString() + if (bons.isNotEmpty()) "|bons" else ""
        // Auf ein Raster von 0,1° runden (ca. 11 km) – genauer erfährt der Server die Position nicht
        val cLat = floor(lat * 10) / 10 + 0.05
        val cLon = floor(lon * 10) / 10 + 0.05
        val old = load(ctx)
        val fresh = now() - old.at < 7L * 24 * 60 * 60 * 1000
        val near = StoreMatch.distance(old.lat, old.lon, lat, lon) < 15_000
        if (fresh && near && old.keys == keySig) return
        val lonHalf = HALF_DEG / cos(Math.toRadians(cLat)).coerceAtLeast(0.2)
        val stores = Overpass.area(cLat - HALF_DEG, cLon - lonHalf, cLat + HALF_DEG, cLon + lonHalf, StoreMatch.phrases(keys.values.toList()))
        val entries = cards.flatMap { card ->
            val k = keys[card.id] ?: emptyList()
            stores.filter { StoreMatch.matches(k, StoreMatch.storeKeys(it)) }
                .sortedBy { StoreMatch.distance(lat, lon, it.lat, it.lon) }
                .take(PER_CARD)
                .map { Entry(card.id, it.name, it.lat, it.lon, it.hours) }
        }
        val rest = if (bons.isEmpty()) emptyList() else {
            val restLon = REST_HALF_DEG / cos(Math.toRadians(cLat)).coerceAtLeast(0.2)
            Overpass.services(cLat - REST_HALF_DEG, cLon - restLon, cLat + REST_HALF_DEG, cLon + restLon)
                .filter { Sanifair.isRestStop(it) }
                .sortedBy { StoreMatch.distance(lat, lon, it.lat, it.lon) }
                .take(MAX_REST)
                .map { Entry(Sanifair.STACK, it.name, it.lat, it.lon) }
        }
        save(ctx, Cache(cLat, cLon, now(), keySig, entries + rest))
        Nearby.register(ctx, force = false)
    }

    /** Für den Hintergrund: letzte bekannte Position verwenden (ohne GPS einzuschalten). */
    @android.annotation.SuppressLint("MissingPermission")
    suspend fun refreshFromLastKnown(ctx: Context) {
        if (!Nearby.hasForeground(ctx)) return
        val lm = ctx.getSystemService(android.location.LocationManager::class.java) ?: return
        val loc = listOf(android.location.LocationManager.PASSIVE_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.GPS_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time } ?: return
        if (abs(loc.latitude) < 0.001 && abs(loc.longitude) < 0.001) return
        refreshIfNeeded(ctx, loc.latitude, loc.longitude)
    }
}
