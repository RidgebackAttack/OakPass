package io.github.ridgebackattack.oakpass

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Aktualisierte Tickets beim Aussteller abholen (Apple-Wallet-Webdienst, „webServiceURL“).
 * Apple stößt Änderungen per Push an; das geht ohne Apple-Konto nicht – OakPass fragt deshalb selbst nach
 * (beim Öffnen, beim Herunterziehen der Liste und regelmäßig im Hintergrund).
 */
object PassUpdater {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    enum class Result { UPDATED, UNCHANGED, NOT_SUPPORTED, FAILED }

    suspend fun update(ctx: Context, card: Card, notify: Boolean = true): Result = withContext(Dispatchers.IO) {
        val old = PassCache.get(ctx, card.pass) ?: return@withContext Result.NOT_SUPPORTED
        if (!old.canUpdate || old.passType.isBlank() || old.serial.isBlank()) return@withContext Result.NOT_SUPPORTED
        val base = old.webServiceUrl!!.trimEnd('/')
        if (!base.startsWith("https://")) return@withContext Result.NOT_SUPPORTED
        val url = "$base/v1/passes/${Uri.encode(old.passType)}/${Uri.encode(old.serial)}"
        try {
            val b = Request.Builder().url(url)
                .header("Authorization", "ApplePass ${old.authToken}")
                .header("User-Agent", "OakPass/${BuildConfig.VERSION_NAME} (Android)")
            if (card.passModified.isNotBlank()) b.header("If-Modified-Since", card.passModified)
            http.newCall(b.build()).execute().use { r ->
                when (r.code) {
                    304 -> return@withContext Result.UNCHANGED
                    in 200..299 -> {
                        val bytes = r.body.bytes()
                        if (!PkPass.isZip(bytes)) return@withContext Result.FAILED
                        val fresh = PkPass.parse(bytes, appLocale())
                        if (fresh.serial != old.serial || fresh.passType != old.passType) return@withContext Result.FAILED
                        val file = FileStore.save(ctx, bytes, "pkpass")
                        val modified = r.header("Last-Modified") ?: ""
                        if (file == card.pass) {
                            if (modified != card.passModified) CardStore.save(card.copy(passModified = modified))
                            return@withContext Result.UNCHANGED
                        }
                        val current = CardStore.get(card.id) ?: return@withContext Result.FAILED
                        CardStore.save(Importer.applyPass(current, fresh, file, old).copy(passModified = modified))
                        PassCache.clear()
                        if (notify) notifyChanges(ctx, current, old, fresh)
                        Result.UPDATED
                    }
                    else -> {
                        DebugLog.info("Ticket-Aktualisierung: HTTP ${r.code}")
                        Result.FAILED
                    }
                }
            }
        } catch (e: Exception) {
            DebugLog.error("Ticket-Aktualisierung fehlgeschlagen", e)
            Result.FAILED
        }
    }

    /** Wie Apple Wallet: Felder mit „changeMessage“ melden ihre Änderung (z. B. neues Gleis). */
    fun changes(old: Pass, fresh: Pass): List<String> {
        val before = old.allFields.associateBy { it.key }
        return fresh.allFields.mapNotNull { f ->
            val msg = f.changeMessage ?: return@mapNotNull null
            val prev = before[f.key] ?: return@mapNotNull null
            if (prev.raw == f.raw) null else msg.replace("%@", f.value)
        }
    }

    private fun notifyChanges(ctx: Context, card: Card, old: Pass, fresh: Pass) {
        val list = changes(old, fresh)
        if (list.isEmpty()) return
        Notifications.show(
            ctx, Notifications.CH_UPDATES, ("upd" + card.id).hashCode(),
            card.displayName, list.joinToString("\n"), card.id,
        )
    }

    /** Alle aktualisierbaren Tickets prüfen; liefert die Zahl der geänderten. */
    suspend fun updateAll(ctx: Context): Int {
        var n = 0
        for (c in CardStore.visible().filter { it.isPass && !it.archived }) {
            if (update(ctx, c) == Result.UPDATED) n++
        }
        Prefs(ctx).lastPassCheck = now()
        return n
    }
}
