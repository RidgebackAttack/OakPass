package io.github.ridgebackattack.oakpass

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Eingebauter Browser für „Zur Wallet hinzufügen“-Seiten, die eine Anmeldung, Zustimmung oder JavaScript brauchen.
 * Er gibt sich als iPhone aus; sobald die Seite eine Apple-Wallet-Datei herunterlädt, übernimmt OakPass sie.
 * Cookies und Seitendaten werden beim Schließen gelöscht.
 */
object BrowserDownload {
    private const val MAX_BYTES = 40 * 1024 * 1024
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()

    /** Datei mit den Cookies des Browsers laden; liefert Inhalt und Dateityp. */
    fun get(url: String): Pair<ByteArray, String?> {
        val b = Request.Builder().url(url).header("User-Agent", WalletLinks.IOS_UA)
        CookieManager.getInstance().getCookie(url)?.let { b.header("Cookie", it) }
        http.newCall(b.build()).execute().use { r ->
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
            return out.toByteArray() to r.header("Content-Type")
        }
    }

    /** „data:…;base64,…“ → Bytes. */
    fun decodeDataUrl(data: String): ByteArray? {
        val comma = data.indexOf(',')
        if (!data.startsWith("data:") || comma < 0) return null
        val meta = data.substring(5, comma)
        val payload = data.substring(comma + 1)
        return if (meta.endsWith(";base64")) runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull()
        else Uri.decode(payload).toByteArray(Charsets.ISO_8859_1)
    }

    fun blobScript(url: String): String {
        val safe = url.replace("\\", "\\\\").replace("'", "\\'")
        return "(function(){fetch('$safe').then(function(r){return r.blob();}).then(function(b){" +
            "var f=new FileReader();f.onloadend=function(){OakPass.onBlob(f.result);};f.readAsDataURL(b);});})();"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun WalletBrowserScreen(nav: NavHostController, url: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableIntStateOf(0) }
    var host by remember { mutableStateOf(Uri.parse(url).host ?: "") }
    var busy by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(str(R.string.browser_info)) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    // QR-Code aus dem Scanner, falls man ihn doch einfach so speichern will
    val fallback = remember { Drafts.linkFallback.also { Drafts.linkFallback = null } }
    val expectBlob = remember { AtomicBoolean(false) }
    val done = remember { AtomicBoolean(false) }

    fun take(bytes: ByteArray, mime: String?) {
        if (done.get()) return
        scope.launch {
            busy = true
            val r = withContext(Dispatchers.IO) { Importer.fromBytes(ctx, bytes, mime) }
            busy = false
            if (r is Importer.Outcome.Failed || (r is Importer.Outcome.NeedsForm && r.draft.number.isEmpty() && r.draft.doc == null)) {
                info = str(R.string.browser_not_pass)
            } else if (done.compareAndSet(false, true)) {
                nav.popBackStack()
                showOutcome(nav, r)
            }
        }
    }

    fun download(u: String, mime: String?) {
        scope.launch {
            busy = true
            val r = withContext(Dispatchers.IO) { runCatching { BrowserDownload.get(u) } }
            busy = false
            r.onSuccess { (bytes, type) -> take(bytes, type ?: mime) }
                .onFailure { info = str(R.string.error_prefix, it.message ?: "") }
        }
    }

    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else nav.popBackStack()
    }
    DisposableEffect(Unit) {
        onDispose {
            webView?.destroy()
            // Keine Spuren behalten: Anmeldung und Seitendaten löschen
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(str(R.string.browser_title), maxLines = 1)
                        Text(host, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.Default.Close, contentDescription = str(R.string.cancel)) } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (busy || progress in 1..99) LinearProgressIndicator(Modifier.fillMaxWidth())
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Text(info, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            AndroidView(
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = WalletLinks.IOS_UA
                        settings.setSupportMultipleWindows(false)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val u = request.url
                                return when (u.scheme?.lowercase()) {
                                    "https", "http" -> {
                                        if (u.host?.contains("pay.google.com") == true) {
                                            info = str(R.string.browser_google)
                                            true
                                        } else false
                                    }
                                    "data" -> {
                                        BrowserDownload.decodeDataUrl(u.toString())?.let { take(it, null) }
                                        true
                                    }
                                    // intent:, market:, shoebox: (Apple Wallet) usw. nicht öffnen
                                    else -> true
                                }
                            }

                            override fun onPageFinished(view: WebView, u: String?) {
                                u?.let { Uri.parse(it).host }?.let { host = it }
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        // Nur Dateien annehmen, die die Seite gerade selbst herunterladen wollte
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun onBlob(dataUrl: String) {
                                if (!expectBlob.getAndSet(false)) return
                                val bytes = BrowserDownload.decodeDataUrl(dataUrl) ?: return
                                ContextCompat.getMainExecutor(ctx).execute { take(bytes, null) }
                            }
                        }, "OakPass")
                        setDownloadListener { u, _, _, mime, _ ->
                            when {
                                u.startsWith("blob:") -> {
                                    expectBlob.set(true)
                                    evaluateJavascript(BrowserDownload.blobScript(u), null)
                                }
                                u.startsWith("data:") -> BrowserDownload.decodeDataUrl(u)?.let { take(it, mime) }
                                else -> download(u, mime)
                            }
                        }
                        webView = this
                        loadUrl(url)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            if (fallback != null) {
                OutlinedButton(
                    onClick = {
                        Drafts.pending = Draft(number = fallback.text, format = fallback.format, encoding = fallback.encoding)
                        nav.popBackStack()
                        nav.navigate("edit/new")
                    },
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Default.QrCode, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(str(R.string.browser_keep_qr))
                }
            }
        }
    }
}
