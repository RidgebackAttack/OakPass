package io.github.ridgebackattack.oakpass

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * „Zur Wallet hinzufügen“-Links (z. B. aus einem QR-Code am PC): Viele Anbieter liefern die Apple-Wallet-Datei
 * nur an iPhones und schicken Android-Geräte zu Google Wallet. OakPass ruft den Link deshalb wie Safari auf
 * dem iPhone ab, folgt Weiterleitungen und sucht auf der Seite nach der .pkpass-Datei.
 */
object WalletLinks {
    const val IOS_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1"
    private const val MAX_BYTES = 40 * 1024 * 1024
    private const val MAX_STEPS = 8

    /** Cookies nur für einen Abruf (manche Seiten setzen sie bei der Weiterleitung). */
    private object Jar : CookieJar {
        private val store = ArrayList<Cookie>()
        fun clear() = synchronized(store) { store.clear() }
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = synchronized(store) {
            store.removeAll { old -> cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }
            store.addAll(cookies)
            Unit
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(store) {
            store.filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() }
        }
    }

    private val http = OkHttpClient.Builder()
        .cookieJar(Jar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Ein einzelner https-Link ohne weiteren Text. */
    fun isLink(text: String): Boolean {
        val t = text.trim()
        return t.startsWith("https://", ignoreCase = true) && t.none { it.isWhitespace() } && t.toHttpUrlOrNull() != null
    }

    /** Ersten https-Link aus einem Text holen (z. B. „Schau mal: https://…“ beim Teilen). */
    fun extractUrl(text: String): String? =
        Regex("""https://[^\s<>"']+""", RegexOption.IGNORE_CASE).find(text)?.value?.trimEnd('.', ',', ')', ';', '!', '?')

    private class Page(val url: HttpUrl, val type: String, val bytes: ByteArray) {
        val isHtml: Boolean
            get() = type.contains("html", true) ||
                String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1).trimStart().startsWith("<")
    }

    private fun fetch(url: HttpUrl): Page {
        val req = Request.Builder().url(url)
            .header("User-Agent", IOS_UA)
            .header("Accept", "application/vnd.apple.pkpass,application/vnd.apple.pkpasses;q=0.95,text/html;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.7")
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException(httpMessage(r.code))
            val out = ByteArrayOutputStream()
            val input = r.body.byteStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_BYTES) throw IOException(str(R.string.import_too_large))
            }
            return Page(r.request.url, r.header("Content-Type") ?: "", out.toByteArray())
        }
    }

    /** Link abrufen und die Karte übernehmen (oder ein PDF-Ticket ins Formular geben). */
    suspend fun load(ctx: Context, url: String): Importer.Outcome = withContext(Dispatchers.IO) {
        // Sanifair-Bon: steckt ganz im Link; ein Abruf könnte den Papierbon ungültig machen
        if (Sanifair.isLink(url)) {
            val scan = Barcodes.Scan(url.trim(), "QR_CODE", "")
            return@withContext Sanifair.addAll(listOf(scan))
                ?: Importer.Outcome.NeedsForm(Draft(number = scan.text, format = scan.format, category = Categories.COUPON))
        }
        val start = url.trim().toHttpUrlOrNull()
        if (start == null || start.scheme != "https") return@withContext Importer.Outcome.Failed(str(R.string.logo_bad_address))
        Jar.clear()
        val queue = ArrayDeque(listOf(start))
        val seen = HashSet<String>()
        var steps = 0
        var lastError: String? = null
        while (queue.isNotEmpty() && steps < MAX_STEPS) {
            val u = queue.removeFirst()
            if (!seen.add(u.toString()) || Sanifair.isLink(u.toString())) continue
            steps++
            val page = try {
                fetch(u)
            } catch (e: Exception) {
                lastError = e.message
                continue
            }
            if (PkPass.isZip(page.bytes)) return@withContext Importer.fromBytes(ctx, page.bytes)
            if (page.type.contains("pdf", true) || String(page.bytes, 0, minOf(4, page.bytes.size), Charsets.ISO_8859_1) == "%PDF") {
                return@withContext Importer.fromBytes(ctx, page.bytes, "application/pdf")
            }
            if (page.isHtml) {
                // Weiterleitungen zuerst, dann Links, die nach Apple Wallet aussehen
                findLinks(page.url, String(page.bytes, Charsets.UTF_8)).forEach { if (it.toString() !in seen) queue.addLast(it) }
            }
        }
        Jar.clear()
        Importer.Outcome.Failed(lastError?.let { str(R.string.link_no_pass) + " (" + it + ")" } ?: str(R.string.link_no_pass))
    }

    private val metaRefresh = Regex(
        """<meta[^>]+http-equiv\s*=\s*["']?refresh["']?[^>]*content\s*=\s*["']\s*\d*\s*;?\s*url\s*=\s*['"]?([^"'>\s]+)""",
        RegexOption.IGNORE_CASE,
    )
    private val jsRedirect = Regex(
        """(?:window\.|document\.|top\.)?location(?:\.href)?\s*=\s*["']([^"']+)["']|location\.(?:replace|assign)\(\s*["']([^"']+)["']""",
    )
    private val attrLink = Regex("""(?:href|src|data-href|data-url|action)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val bareLink = Regex("""https?:(?:\\?/){2}[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val passHints = listOf(
        ".pkpass", "pkpass", "applewallet", "apple-wallet", "apple_wallet", "passbook", "/passes/", "/pass/",
        "wallet/apple", "type=apple", "platform=ios", "os=ios", "device=ios", "addtowallet", "add-to-wallet",
    )
    private val avoid = listOf("pay.google.com", "play.google.com", "apps.apple.com", "itunes.apple.com", "googleapis.com/walletobjects")

    /** Weiterleitungen und Links zur Apple-Wallet-Datei in einer Seite, in sinnvoller Reihenfolge. */
    internal fun findLinks(base: HttpUrl, html: String): List<HttpUrl> {
        fun clean(s: String) = s.replace("\\/", "/").replace("&amp;", "&").trim()
        fun resolve(s: String): HttpUrl? = base.resolve(clean(s))?.takeIf { it.scheme == "https" }
        fun ok(u: HttpUrl) = avoid.none { u.toString().contains(it, true) }

        val redirects = (metaRefresh.findAll(html).map { it.groupValues[1] } +
            jsRedirect.findAll(html).map { it.groupValues[1].ifEmpty { it.groupValues[2] } })
            .mapNotNull { resolve(it) }.filter { ok(it) }.toList()
        val links = (attrLink.findAll(html).map { it.groupValues[1] } + bareLink.findAll(html).map { it.value })
            .map { clean(it) }
            .filter { l -> passHints.any { l.contains(it, ignoreCase = true) } }
            .mapNotNull { resolve(it) }.filter { ok(it) }.toList()
        // .pkpass-Links vor allgemeinen Wallet-Links
        val sorted = links.sortedByDescending { if (it.encodedPath.endsWith(".pkpass", true)) 2 else if (it.toString().contains("pkpass", true)) 1 else 0 }
        return (redirects + sorted).distinctBy { it.toString() }.take(6)
    }
}
