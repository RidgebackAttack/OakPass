package io.github.ridgebackattack.oakpass

import android.content.Context
import java.util.UUID

/**
 * Eingangsordner: Dateien, die man (z. B. am PC) in den Ordner „Eingang“ im Sync-Ordner legt, übernimmt
 * OakPass beim nächsten Abgleich – .pkpass, PDF-Tickets und Bilder mit Barcode.
 * Erst wird die Datei per MOVE „beansprucht“ (gelingt nur einem Gerät), dann übernommen und gelöscht.
 * Was nicht klappt, landet in „Eingang/Fehler“.
 */
object Inbox {
    const val DIR = "Eingang"
    private const val FAILED = "$DIR/Fehler"
    private const val MAX_BYTES = 40L * 1024 * 1024
    private val types = setOf("pkpass", "pkpasses", "pdf", "png", "jpg", "jpeg", "webp", "zip")

    fun process(ctx: Context, dav: WebDavClient): Int {
        runCatching { dav.ensureDir(DIR) }
        val files = dav.listFilesWithSize(DIR).filter { (name, size) ->
            name.substringAfterLast('.', "").lowercase() in types && size <= MAX_BYTES
        }
        val imported = mutableListOf<Card>()
        for ((name, _) in files) {
            val claim = "$DIR/.oakpass-${UUID.randomUUID().toString().take(8)}-$name"
            if (dav.move("$DIR/$name", claim) !in 200..299) continue
            val got = runCatching { dav.get(claim) }.getOrNull()
            val body = got?.body
            val card = if (got != null && got.code in 200..299 && body != null) runCatching { import(ctx, name, body) }.getOrNull() else null
            if (card != null) {
                imported += card
                runCatching { dav.delete(claim) }
            } else {
                runCatching { dav.ensureDir(FAILED) }
                if (dav.move(claim, "$FAILED/$name") !in 200..299) dav.move(claim, "$FAILED/${now()}-$name")
            }
        }
        if (imported.isNotEmpty()) {
            Notifications.show(
                ctx, Notifications.CH_UPDATES, "inbox".hashCode(),
                plural(R.plurals.pl_inbox, imported.size),
                imported.joinToString(", ") { it.displayName },
                imported.singleOrNull()?.id,
            )
        }
        return imported.size
    }

    /** Eine Datei übernehmen; liefert die neue bzw. aktualisierte Karte. */
    fun import(ctx: Context, fileName: String, bytes: ByteArray): Card? {
        val mime = if (fileName.endsWith(".pdf", true)) "application/pdf" else null
        return when (val r = Importer.fromBytes(ctx, bytes, mime)) {
            is Importer.Outcome.Saved -> r.ids.firstOrNull()?.let { CardStore.get(it) }
            is Importer.Outcome.NeedsForm -> {
                val d = r.draft
                // Ohne Formular: Dateiname wird zum Kartennamen (z. B. „Bahn Hamburg 24.12.pdf“)
                val title = fileName.substringBeforeLast('.').replace('_', ' ').trim()
                Importer.saveWithExtras(
                    Card(
                        name = d.name.ifBlank { title }, number = d.number, format = d.format, encoding = d.encoding,
                        category = d.category, doc = d.doc, front = d.front, seat = d.seat, alts = d.alts, eventAt = d.eventAt,
                        venue = d.venue, venueAddress = d.venueAddress, docPage = d.docPage,
                    ),
                    d.extras,
                )
            }
            is Importer.Outcome.Failed -> null
        }
    }
}
