package io.github.ridgebackattack.oakpass

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Alle Karten in einer JSON-Datei (es sind selten mehr als ein paar hundert). Gelöschte Karten bleiben als
 * Löschvermerk erhalten, damit die Löschung per Sync auf alle Geräte kommt.
 */
object CardStore {
    @Serializable
    private data class Stored(val format: Int = 1, val cards: List<Card> = emptyList())

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val state = MutableStateFlow<List<Card>>(emptyList())
    /** Alle Karten einschließlich Löschvermerken. */
    val all: StateFlow<List<Card>> = state
    private var file: File? = null
    private val writeLock = Any()
    private var changedJob: Job? = null

    fun load(ctx: Context) {
        val f = File(ctx.filesDir, "cards.json")
        file = f
        state.value = runCatching {
            if (f.exists()) json.decodeFromString<Stored>(f.readText()).cards else emptyList()
        }.getOrElse {
            DebugLog.error("Kartendatei nicht lesbar", it)
            // Kaputte Datei aufheben statt zu überschreiben
            runCatching { f.copyTo(File(ctx.filesDir, "cards.broken.json"), overwrite = true) }
            emptyList()
        }
    }

    fun get(id: String): Card? = state.value.firstOrNull { it.id == id && !it.deleted }

    fun visible(): List<Card> = state.value.filter { !it.deleted }

    /** Speichert eine geänderte oder neue Karte (Zeitstempel wird gesetzt). */
    fun save(card: Card): Card {
        val old = state.value.firstOrNull { it.id == card.id }
        // Zeitstempel immer größer als der bisherige, auch wenn die Uhr zurückgestellt wurde
        val stamp = maxOf(now(), (old?.updatedAt ?: 0) + 1)
        // Neue Karten kommen in der eigenen Reihenfolge ans Ende
        val order = if (old == null && card.order == 0L) (state.value.maxOfOrNull { it.order } ?: 0L) + 1 else card.order
        val c = card.copy(updatedAt = stamp, order = order)
        replace(listOf(c))
        changed()
        return c
    }

    /** Mehrere bestehende Karten auf einmal speichern (z. B. neue Reihenfolge). */
    fun saveAll(cards: List<Card>) {
        if (cards.isEmpty()) return
        val t = now()
        val byId = state.value.associateBy { it.id }
        replace(cards.map { c -> c.copy(updatedAt = maxOf(t, (byId[c.id]?.updatedAt ?: 0) + 1)) })
        changed()
    }

    fun delete(id: String) = deleteMany(listOf(id))

    /** Mehrere Karten in einem Schritt löschen (z. B. ganzer Stapel) – Löschvermerke für den Sync. */
    fun deleteMany(ids: Collection<String>) {
        val byId = state.value.associateBy { it.id }
        val t = now()
        val marks = ids.distinct().mapNotNull { id ->
            byId[id]?.takeIf { !it.deleted }?.let { old ->
                Card(id = id, deleted = true, createdAt = old.createdAt, updatedAt = maxOf(t, old.updatedAt + 1))
            }
        }
        if (marks.isEmpty()) return
        replace(marks)
        FileStore.removeUnused(App.instance)
        changed()
    }

    /** Alle aktiven Karten eines Stapels (wie [stackOf], aber immer mit dem aktuellen Stand). */
    fun stackMembers(card: Card): List<Card> = stackOf(card, state.value)

    /** Übernahme von Datensätzen aus Sync oder Sicherung (Zeitstempel bleiben). */
    fun replace(items: List<Card>) {
        if (items.isEmpty()) return
        synchronized(writeLock) {
            val m = LinkedHashMap<String, Card>()
            state.value.forEach { m[it.id] = it }
            items.forEach { m[it.id] = it }
            state.value = m.values.toList()
            persist()
        }
    }

    /** Alte Löschvermerke endgültig entfernen. */
    fun purge(cutoff: Long): Int = synchronized(writeLock) {
        val before = state.value.size
        state.value = state.value.filterNot { it.deleted && it.updatedAt < cutoff }
        val n = before - state.value.size
        if (n > 0) persist()
        n
    }

    private fun persist() {
        val f = file ?: return
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json.encodeToString(Stored.serializer(), Stored(cards = state.value)))
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText())
            tmp.delete()
        }
    }

    /** Nach Änderungen: Sync anstoßen, Verknüpfungen, Widgets und Standort-Hinweise auffrischen. */
    fun changed(sync: Boolean = true) {
        val app = App.instance
        if (sync) SyncScheduler.syncSoon(app)
        changedJob?.cancel()
        changedJob = app.scope.launch(Dispatchers.Default) {
            delay(800)
            runCatching { Shortcuts.update(app) }
            runCatching { CardWidget.refreshAll(app) }
            runCatching { FavoritesWidget.refreshAll(app) }
            runCatching { Nearby.register(app, force = false) }
        }
    }
}

/** Dateien zu Karten (Tickets, Fotos, PDFs). Namen enthalten eine Prüfsumme – gleicher Inhalt, gleicher Name. */
object FileStore {
    fun dir(ctx: Context) = File(ctx.filesDir, "files").apply { mkdirs() }
    fun file(ctx: Context, name: String) = File(dir(ctx), name)
    fun exists(ctx: Context, name: String?) = name != null && file(ctx, name).exists()

    fun save(ctx: Context, bytes: ByteArray, ext: String): String {
        val name = hash(bytes) + "." + ext
        val f = file(ctx, name)
        if (!f.exists()) {
            val tmp = File(f.parentFile, "$name.tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(f)
        }
        return name
    }

    fun hash(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).take(16).joinToString("") { "%02x".format(it) }

    fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)

    fun mime(name: String): String = when (name.substringAfterLast('.').lowercase()) {
        "pkpass" -> "application/vnd.apple.pkpass"
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        else -> "image/jpeg"
    }

    /** Dateien löschen, auf die keine Karte mehr verweist (nur auf dem Gerät). */
    fun removeUnused(ctx: Context) {
        val used = CardStore.all.value.flatMap { it.files }.toSet()
        dir(ctx).listFiles()?.forEach { f ->
            // Frisch angelegte Dateien (offenes Formular) nicht anfassen
            if (f.name !in used && now() - f.lastModified() > 60 * 60 * 1000L) f.delete()
        }
    }
}
