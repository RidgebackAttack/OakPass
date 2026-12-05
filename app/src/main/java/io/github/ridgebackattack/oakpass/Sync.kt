package io.github.ridgebackattack.oakpass

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

fun httpMessage(code: Int): String = when (code) {
    401 -> str(R.string.http_401)
    403 -> str(R.string.http_403)
    404 -> str(R.string.http_404)
    409 -> str(R.string.http_409)
    507 -> str(R.string.http_507)
    else -> str(R.string.http_other, code)
}

/** Was der Sync vom Server braucht (in Tests durch einen Speicher-Server ersetzbar). */
interface Dav {
    fun get(path: String): WebDavClient.Result
    fun head(path: String): Int
    fun delete(path: String): Int
    fun put(path: String, data: ByteArray, type: String, ifMatch: String? = null, ifNoneMatch: Boolean = false): Int
    fun ensureDir(path: String)
}

class WebDavClient(baseUrl: String, user: String, password: String) : Dav {
    private val base = baseUrl.trim().trimEnd('/')
    private val auth = Credentials.basic(user.trim(), password)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    class Result(val code: Int, val body: ByteArray?, val etag: String?)

    private fun req(path: String) = Request.Builder()
        .url(if (path.isEmpty()) "$base/" else "$base/${encodePath(path)}")
        .header("Authorization", auth)
        // Ohne Komprimierung: Reverse-Proxys (z. B. nginx mit gzip) machen ETags sonst „schwach“ (W/…)
        .header("Accept-Encoding", "identity")

    private fun exec(r: Request): Result = client.newCall(r).execute().use {
        Result(it.code, if (it.isSuccessful) it.body.bytes() else null, it.header("ETag"))
    }

    override fun get(path: String) = exec(req(path).get().build())

    fun propfind(path: String, xml: String): Result {
        val url = if (path.isEmpty()) "$base/" else "$base/${encodePath(path)}/"
        return exec(
            Request.Builder().url(url).header("Authorization", auth).header("Depth", "1")
                .method("PROPFIND", xml.toRequestBody("application/xml; charset=utf-8".toMediaType()))
                .build()
        )
    }

    override fun head(path: String): Int = exec(req(path).head().build()).code

    /** Verschieben ohne Überschreiben; gelingt nur einem Gerät, wenn mehrere gleichzeitig zugreifen. */
    fun move(from: String, to: String): Int =
        exec(req(from).method("MOVE", null).header("Destination", "$base/${encodePath(to)}").header("Overwrite", "F").build()).code
    override fun delete(path: String): Int = exec(req(path).delete().build()).code

    override fun put(path: String, data: ByteArray, type: String, ifMatch: String?, ifNoneMatch: Boolean): Int {
        val b = req(path).put(data.toRequestBody(type.toMediaType()))
        if (ifMatch != null) b.header("If-Match", ifMatch.removePrefix("W/"))
        if (ifNoneMatch) b.header("If-None-Match", "*")
        return exec(b.build()).code
    }

    /** Legt einen Ordner an; "existiert schon" (405) ist ok. */
    override fun ensureDir(path: String) {
        val code = exec(req(path).method("MKCOL", null).build()).code
        if (code != 405 && code !in 200..299) throw IOException(httpMessage(code))
    }
}

@Serializable
data class SyncData(
    val format: Int = 1,
    val cards: List<Card> = emptyList(),
)

data class SyncResult(val ok: Boolean, val message: String)

/**
 * Synchronisation über eine gemeinsame JSON-Datei im WebDAV-Ordner (wie bei Fuel & Wrench):
 * - Jede Karte hat eine ID und einen Änderungszeitstempel; je Karte gewinnt die neuere Version.
 * - Löschungen sind Löschvermerke, damit sie auf alle Geräte kommen.
 * - Hochladen nur mit If-Match (ETag): Hat ein anderes Gerät zwischenzeitlich geschrieben, wird neu zusammengeführt.
 * - Dateien (Tickets, Fotos, PDFs) haben eindeutige Namen und ändern sich nie: fehlende werden übertragen.
 */
object SyncManager {
    private const val FILE = "oakpass.json"
    const val FILES_DIR = "files"
    private const val PURGE_AFTER_MS = 365L * 24 * 60 * 60 * 1000
    private val json = CardStore.json
    private val mutex = Mutex()
    val running = MutableStateFlow(false)
    val status = MutableStateFlow("")
    internal var connect: (Prefs) -> Dav = { WebDavClient(it.url, it.user, it.password) }

    suspend fun sync(ctx: Context): SyncResult = mutex.withLock {
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        if (!prefs.configured) return@withLock SyncResult(true, str(R.string.sync_not_configured))
        running.value = true
        val result = try {
            SyncResult(true, withContext(Dispatchers.IO) { doSync(app, prefs) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncCrypto.WrongPassword) {
            SyncResult(false, str(R.string.e2e_wrong_password))
        } catch (e: Exception) {
            DebugLog.error("Synchronisierung fehlgeschlagen", e)
            if (LocalNet.missing(app, prefs.url)) SyncResult(false, str(R.string.lan_permission_needed))
            else SyncResult(false, str(R.string.error_prefix, e.message ?: e.javaClass.simpleName))
        } finally {
            running.value = false
        }
        val stamped = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, appLocale()).format(Date()) + " – " + result.message
        prefs.lastSync = stamped
        status.value = stamped
        SyncLog.add(app, stamped)
        result
    }

    private fun doSync(ctx: Context, prefs: Prefs): String {
        val dav = connect(prefs)
        dav.ensureDir("")
        dav.ensureDir(FILES_DIR)
        val crypt = Crypt(dav, prefs)
        crypt.prepare()

        var previousEtag: String? = null
        var etagUnreliable = false
        repeat(5) {
            val remote = dav.get(FILE)
            val remoteEncrypted = remote.body?.let { SyncCrypto.isEncrypted(it) } == true
            val remoteData: SyncData? = when {
                remote.code == 404 -> null
                remote.code in 200..299 -> json.decodeFromString(
                    SyncData.serializer(),
                    remote.body?.let { crypt.open(it) }?.decodeToString() ?: "{}",
                )
                else -> throw IOException(httpMessage(remote.code))
            }
            val cutoff = now() - PURGE_AFTER_MS
            val rAll = remoteData?.cards ?: emptyList()
            val r = rAll.filterNot { it.deleted && it.updatedAt < cutoff }
            CardStore.purge(cutoff)

            val (merged, changed) = mergeRecords(CardStore.all.value, r)
            CardStore.replace(changed)

            val remoteChanged = remoteData == null || remoteEncrypted != crypt.enabled || r.size != rAll.size ||
                merged.toSet() != r.toSet()
            if (remoteChanged) {
                val code = dav.put(
                    FILE,
                    crypt.seal(json.encodeToString(SyncData.serializer(), SyncData(cards = merged)).toByteArray()),
                    crypt.type("application/json"),
                    ifMatch = if (remoteData != null && !etagUnreliable) remote.etag else null,
                    ifNoneMatch = remoteData == null,
                )
                if (code == 412) {
                    if (remote.etag != null && remote.etag == previousEtag) etagUnreliable = true
                    previousEtag = remote.etag
                    return@repeat
                }
                if (code !in 200..299) throw IOException(httpMessage(code))
            }
            crypt.finish()
            val up = if (remoteChanged) (merged.toSet() - r.toSet()).size else 0
            val files = syncFiles(ctx, dav, prefs, crypt, merged.filter { !it.deleted }.flatMap { it.files })
            // Eingangsordner abarbeiten (Dateien, die man am PC in die Nextcloud gelegt hat)
            val fromInbox = (dav as? WebDavClient)?.let { runCatching { Inbox.process(ctx, it) }.onFailure { e -> DebugLog.error("Eingang", e) }.getOrDefault(0) } ?: 0
            if (prefs.reuploadFiles) prefs.reuploadFiles = false
            if (changed.isNotEmpty()) {
                PassCache.clear()
                CardStore.changed(sync = false)
            }
            val n = merged.count { !it.deleted }
            return str(R.string.sync_ok, plural(R.plurals.pl_cards, n)) +
                " (" + str(R.string.sync_log_details, changed.size, up, files.second, files.first) + ")" +
                (if (fromInbox > 0) " · " + plural(R.plurals.pl_inbox, fromInbox) else "")
        }
        throw IOException(str(R.string.sync_conflict))
    }

    /** Fehlende Dateien hoch- bzw. herunterladen. Liefert (hochgeladen, heruntergeladen). */
    private fun syncFiles(ctx: Context, dav: Dav, prefs: Prefs, crypt: Crypt, names: List<String>): Pair<Int, Int> {
        var nUp = 0
        var nDown = 0
        val reupload = prefs.reuploadFiles
        val uploaded = prefs.uploadedFiles.toMutableSet()
        for (name in names.distinct()) {
            if (name.contains('/') || name.startsWith(".")) continue
            val file = FileStore.file(ctx, name)
            val remotePath = "$FILES_DIR/$name"
            if (file.exists()) {
                if (name in uploaded && !reupload) continue
                if (reupload || dav.head(remotePath) == 404) {
                    val code = dav.put(remotePath, crypt.seal(file.readBytes()), crypt.type(FileStore.mime(name)))
                    if (code !in 200..299) continue
                    nUp++
                }
                uploaded += name
            } else {
                val got = dav.get(remotePath)
                val body = got.body
                if (got.code in 200..299 && body != null) {
                    file.writeBytes(crypt.open(body))
                    uploaded += name
                    nDown++
                }
            }
        }
        prefs.uploadedFiles = uploaded
        return nUp to nDown
    }
}

/**
 * Führt zwei Stände zusammen: je Karte gewinnt die neuere Änderung (updatedAt), bei Gleichstand der Server.
 * Liefert den zusammengeführten Stand und die Karten, die lokal übernommen werden müssen.
 */
fun mergeRecords(local: List<Card>, remote: List<Card>): Pair<List<Card>, List<Card>> {
    val result = local.associateBy { it.id }.toMutableMap()
    val changed = mutableListOf<Card>()
    for (item in remote) {
        val l = result[item.id]
        if (l == null || item.updatedAt > l.updatedAt || (item.updatedAt == l.updatedAt && item != l)) {
            result[item.id] = item
            changed += item
        }
    }
    return result.values.toList() to changed
}

/**
 * Ver- und Entschlüsseln für einen Sync-Durchlauf. Ob verschlüsselt wird, entscheidet der Server:
 * Liegt dort [SyncCrypto.KEY_FILE], verschlüsseln alle Geräte.
 */
private class Crypt(private val dav: Dav, private val prefs: Prefs) {
    private var salt: ByteArray? = null
    private var key: javax.crypto.SecretKey? = null
    var enabled = false
        private set

    private fun readSalt(): ByteArray? {
        val kf = dav.get(SyncCrypto.KEY_FILE)
        return when {
            kf.code in 200..299 -> kf.body?.let { SyncCrypto.saltFrom(it) } ?: throw IOException(str(R.string.e2e_key_file_broken))
            kf.code == 404 -> null
            else -> throw IOException(httpMessage(kf.code))
        }
    }

    fun prepare() {
        salt = readSalt()
        if (prefs.syncEncryptChanged) {
            enabled = prefs.syncEncrypt
            if (enabled && salt == null) {
                if (prefs.syncPassphrase.isBlank()) throw IOException(str(R.string.e2e_need_password))
                val s = SyncCrypto.newSalt()
                val code = dav.put(SyncCrypto.KEY_FILE, SyncCrypto.keyFile(s), "application/octet-stream", ifNoneMatch = true)
                salt = if (code == 412) readSalt() else if (code in 200..299) s else throw IOException(httpMessage(code))
            }
            prefs.reuploadFiles = true
        } else {
            enabled = salt != null
            if (enabled != prefs.syncEncrypt) {
                prefs.syncEncrypt = enabled
                prefs.reuploadFiles = true
            }
        }
        if (enabled && prefs.syncPassphrase.isBlank()) throw IOException(str(R.string.e2e_need_password))
    }

    fun finish() {
        if (!prefs.syncEncryptChanged) return
        if (!enabled && salt != null) {
            val code = dav.delete(SyncCrypto.KEY_FILE)
            if (code !in 200..299 && code != 404) throw IOException(httpMessage(code))
        }
        prefs.syncEncryptChanged = false
    }

    private fun key(): javax.crypto.SecretKey {
        key?.let { return it }
        val s = salt ?: throw IOException(str(R.string.e2e_key_file_broken))
        val pass = prefs.syncPassphrase.ifBlank { throw IOException(str(R.string.e2e_need_password)) }
        return SyncCrypto.derive(pass, s).also { key = it }
    }

    fun open(b: ByteArray): ByteArray = if (SyncCrypto.isEncrypted(b)) SyncCrypto.decrypt(key(), b) else b
    fun seal(b: ByteArray): ByteArray = if (enabled) SyncCrypto.encrypt(key(), b) else b
    fun type(plain: String) = if (enabled) "application/octet-stream" else plain
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val res = SyncManager.sync(applicationContext)
        return if (res.ok) Result.success() else if (runAttemptCount < 3) Result.retry() else Result.failure()
    }
}

object SyncScheduler {
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePeriodic(ctx: Context) {
        if (!Prefs(ctx).configured) return
        val req = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES).setConstraints(network).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("sync-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun syncSoon(ctx: Context, delaySeconds: Long = 2) {
        if (!Prefs(ctx).configured) return
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setConstraints(network)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("sync-now", ExistingWorkPolicy.REPLACE, req)
    }
}
