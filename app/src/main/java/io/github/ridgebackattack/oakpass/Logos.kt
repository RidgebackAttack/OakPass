package io.github.ridgebackattack.oakpass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Logos für eigene Karten. Geladen wird direkt von der Website des Anbieters (App-Icon der Seite,
 * Web-App-Manifest oder Favicon) – ohne Dienste Dritter und nur, wenn man es selbst antippt.
 */
object Logos {
    private const val MAX_HTML = 2 * 1024 * 1024
    private const val MAX_IMAGE = 2 * 1024 * 1024
    private const val SIZE = 256

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private const val UA = "Mozilla/5.0 (Linux; Android) OakPass"

    /** Vorschlag für die Website aus dem Namen, z. B. „Edeka“ → edeka.de. */
    fun guessDomain(name: String): String {
        val word = name.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()
            ?.replace("ä", "ae")?.replace("ö", "oe")?.replace("ü", "ue")?.replace("ß", "ss")
            ?.replace("æ", "ae")?.replace("ø", "oe")?.replace("å", "aa")
            ?.filter { it.isLetterOrDigit() || it == '-' } ?: return ""
        if (word.isEmpty()) return ""
        val tld = when (appLocale().language) {
            "de" -> "de"
            "da" -> "dk"
            else -> "com"
        }
        return "$word.$tld"
    }

    /** Adresse vervollständigen: „edeka.de“ → https://edeka.de/ */
    fun normalize(input: String): HttpUrl? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
        return s.toHttpUrlOrNull()
    }

    internal class Candidate(val url: HttpUrl, val size: Int)

    /** Logo suchen und speichern; liefert den Dateinamen. */
    suspend fun fetch(ctx: Context, input: String): String = withContext(Dispatchers.IO) {
        val start = normalize(input) ?: throw IOException(str(R.string.logo_bad_address))
        val (page, html) = loadPage(start)
        val candidates = mutableListOf<Candidate>()
        if (html != null) candidates += fromHtml(page, html)
        val origin = page.newBuilder().encodedPath("/").query(null).fragment(null).build()
        listOf("apple-touch-icon.png" to 180, "apple-touch-icon-precomposed.png" to 180, "favicon.ico" to 32)
            .forEach { (p, s) -> origin.resolve(p)?.let { candidates += Candidate(it, s) } }
        val seen = HashSet<String>()
        for (c in candidates.sortedByDescending { it.size }) {
            if (!seen.add(c.url.toString())) continue
            val bmp = runCatching { downloadImage(c.url) }.getOrNull() ?: continue
            if (bmp.width < 32 || bmp.height < 32) continue
            return@withContext store(ctx, bmp)
        }
        throw IOException(str(R.string.logo_not_found))
    }

    /** Startseite laden (Weiterleitungen folgen); liefert die endgültige Adresse und das HTML. */
    private fun loadPage(url: HttpUrl): Pair<HttpUrl, String?> {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "text/html,*/*").build()
        http.newCall(req).execute().use { r ->
            val final = r.request.url
            if (!r.isSuccessful) return final to null
            val type = r.header("Content-Type") ?: ""
            if (!type.contains("html", ignoreCase = true)) return final to null
            val bytes = readLimited(r.body.byteStream(), MAX_HTML)
            return final to String(bytes, Charsets.UTF_8)
        }
    }

    private fun readLimited(input: java.io.InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        while (out.size() < max) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private val linkTag = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val attr = Regex("""([a-zA-Z][\w:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")

    /** Icons aus den <link>-Angaben der Seite, dazu die aus dem Web-App-Manifest. */
    internal fun fromHtml(page: HttpUrl, html: String, manifests: Boolean = true): List<Candidate> {
        val head = html.substringBefore("</head>", html.take(300_000))
        val out = mutableListOf<Candidate>()
        for (m in linkTag.findAll(head)) {
            val a = attr.findAll(m.value).associate { it.groupValues[1].lowercase() to (it.groups[2] ?: it.groups[3] ?: it.groups[4])!!.value }
            val rel = a["rel"]?.lowercase() ?: continue
            val href = a["href"]?.takeIf { it.isNotBlank() } ?: continue
            val url = page.resolve(href.replace("&amp;", "&")) ?: continue
            when {
                rel.contains("manifest") -> if (manifests) out += fromManifest(url)
                rel.contains("apple-touch-icon") || rel.split(' ').contains("icon") -> {
                    if (isSvg(href, a["type"])) continue
                    val size = biggest(a["sizes"]) ?: if (rel.contains("apple-touch-icon")) 180 else 32
                    out += Candidate(url, size)
                }
            }
        }
        return out
    }

    private fun fromManifest(url: HttpUrl): List<Candidate> = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use emptyList<Candidate>()
            val text = String(readLimited(r.body.byteStream(), 256 * 1024), Charsets.UTF_8)
            val icons = (Json.parseToJsonElement(text) as? JsonObject)?.get("icons") as? JsonArray ?: return@use emptyList<Candidate>()
            icons.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val src = (o["src"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (isSvg(src, (o["type"] as? JsonPrimitive)?.contentOrNull)) return@mapNotNull null
                // „maskable“-Icons haben viel Rand – nur nehmen, wenn es nichts anderes gibt
                val purpose = (o["purpose"] as? JsonPrimitive)?.contentOrNull ?: ""
                val size = biggest((o["sizes"] as? JsonPrimitive)?.contentOrNull) ?: 192
                r.request.url.resolve(src)?.let { Candidate(it, if (purpose.contains("maskable") && !purpose.contains("any")) size / 4 else size) }
            }
        }
    }.getOrDefault(emptyList())

    private fun isSvg(href: String, type: String?) =
        type?.contains("svg", true) == true || href.substringBefore('?').endsWith(".svg", true)

    /** „16x16 32x32“ → 32; „any“ → 512. */
    private fun biggest(sizes: String?): Int? {
        if (sizes.isNullOrBlank()) return null
        if (sizes.contains("any", true)) return 512
        return sizes.split(' ').mapNotNull { it.lowercase().substringBefore('x').toIntOrNull() }.maxOrNull()
    }

    private fun downloadImage(url: HttpUrl): Bitmap? {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "image/*").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val bytes = readLimited(r.body.byteStream(), MAX_IMAGE)
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }

    /** Logo aus einem Bild der Galerie. */
    suspend fun fromImage(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            val bmp = Importer.decodeBitmap(bytes, 1024) ?: return@runCatching null
            store(ctx, Photos.applyExif(bytes, bmp))
        }.getOrNull()
    }

    /** Auf höchstens 256 px verkleinern und als PNG speichern (Transparenz bleibt erhalten). */
    private fun store(ctx: Context, src: Bitmap): String {
        val scale = minOf(1f, SIZE / maxOf(src.width, src.height).toFloat())
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true) else src
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return FileStore.save(ctx, out.toByteArray(), "png")
    }

    /** Vorherrschende Farbe eines Logos – als Vorschlag für die Kartenfarbe. */
    fun dominantColor(ctx: Context, name: String): Int? = colors(ctx, name, 1).firstOrNull()

    /**
     * Die kräftigsten Farben eines Logos (ohne Weiß, Schwarz, Grau und Durchsichtiges), häufigste zuerst.
     * Je Farbgruppe wird der Mittelwert der echten Pixel genommen, damit der Ton genau stimmt.
     */
    fun colors(ctx: Context, name: String, max: Int = 3): List<Int> = runCatching {
        val bmp = BitmapFactory.decodeFile(FileStore.file(ctx, name).absolutePath) ?: return emptyList()
        val small = Bitmap.createScaledBitmap(bmp, 64, 64, true)
        class Bucket { var n = 0; var r = 0L; var g = 0L; var b = 0L }
        val buckets = HashMap<Int, Bucket>()
        var counted = 0
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val c = small.getPixel(x, y)
            if (Color.alpha(c) < 200) continue
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val hi = maxOf(r, g, b)
            val lo = minOf(r, g, b)
            if (hi > 235 && lo > 215) continue // fast weiß
            if (hi < 35) continue // fast schwarz
            if (hi - lo < 28) continue // grau
            counted++
            val key = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
            val bk = buckets.getOrPut(key) { Bucket() }
            bk.n++; bk.r += r; bk.g += g; bk.b += b
        }
        if (counted == 0) return emptyList()
        val out = mutableListOf<Int>()
        for (bk in buckets.values.sortedByDescending { it.n }) {
            // Kleine Farbtupfer (unter 6 % der farbigen Fläche) zählen nicht
            if (bk.n * 100 < counted * 6) break
            val col = Color.rgb((bk.r / bk.n).toInt(), (bk.g / bk.n).toInt(), (bk.b / bk.n).toInt())
            // Fast gleiche Farben nur einmal
            if (out.none { similar(it, col) }) out += col
            if (out.size >= max) break
        }
        out
    }.getOrDefault(emptyList())

    private fun similar(a: Int, b: Int): Boolean =
        abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)) < 60
}
