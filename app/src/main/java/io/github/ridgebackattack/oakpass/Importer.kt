package io.github.ridgebackattack.oakpass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Vorschlag für eine neue Karte aus Scanner, Bild oder PDF – wird im Formular noch ergänzt. */
data class Draft(
    val number: String = "",
    val format: String = Barcodes.NONE,
    val encoding: String = "",
    val name: String = "",
    val category: String = Categories.LOYALTY,
    val doc: String? = null,
    val front: String? = null,
    /** Termin (aus dem PDF-Text, ab Android 15). */
    val eventAt: Long? = null,
    /** Veranstaltungsort und Anschrift (aus dem PDF-Text, ab Android 15). */
    val venue: String = "",
    val venueAddress: String = "",
    /** Seite des ersten Tickets im PDF. */
    val docPage: Int = -1,
    /** Sitzplatz des ersten Tickets (aus dem PDF-Text, ab Android 15). */
    val seat: String = "",
    /** Weitere Codes des ersten Tickets (gleiche Nummer als Strichcode, Ausweichcodes). */
    val alts: List<AltCode> = emptyList(),
    /** Weitere gefundene Tickets (z. B. mehrere Seiten eines PDFs) – werden als Stapel mitgespeichert. */
    val extras: List<TicketCode> = emptyList(),
    val note: String? = null,
    /** Angaben aus einer NFC-Karte. */
    val infos: List<InfoField> = emptyList(),
)

/** Ein Ticket-Code mit Sitzplatz (falls bekannt) und weiteren Codes desselben Tickets. */
data class TicketCode(val scan: Barcodes.Scan, val seat: String = "", val alts: List<AltCode> = emptyList(), val page: Int = -1)

fun Barcodes.Scan.toAlt() = AltCode(text, format, encoding)

/** Übergabe des Vorschlags an das Formular (statt langer Navigationsadressen). */
object Drafts {
    @Volatile var pending: Draft? = null
    /** Ergebnis, wenn der Scanner aus dem Formular heraus geöffnet wurde. */
    @Volatile var scanned: Barcodes.Scan? = null
    /** QR-Code mit Link, der im eingebauten Browser geöffnet wird – falls man ihn doch so speichern will. */
    @Volatile var linkFallback: Barcodes.Scan? = null
}

object Importer {
    /** Fortschritt langer Importe (z. B. „Seite 2 von 5“) für die Anzeige über der App. */
    val progress = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    sealed class Outcome {
        /** Tickets direkt gespeichert (neu bzw. aktualisiert). */
        data class Saved(val ids: List<String>, val updated: Int, val message: String? = null) : Outcome()
        /** Code erkannt bzw. Datei übernommen – Formular zum Ergänzen öffnen. */
        data class NeedsForm(val draft: Draft) : Outcome()
        data class Failed(val message: String) : Outcome()
    }

    private const val MAX_BYTES = 40 * 1024 * 1024

    suspend fun fromUri(ctx: Context, uri: Uri, mime: String? = null): Outcome = withContext(Dispatchers.IO) {
        // Link aus dem Browser (nur https): wie ein iPhone abrufen, damit die Apple-Wallet-Datei kommt
        if (uri.scheme == "https") return@withContext WalletLinks.load(ctx, uri.toString())
        if (uri.scheme == "http") return@withContext Outcome.Failed(str(R.string.import_failed))
        val bytes = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException(str(R.string.import_too_large))
                }
                out.toByteArray()
            }
        }.getOrElse { return@withContext Outcome.Failed(it.message ?: str(R.string.import_failed)) }
            ?: return@withContext Outcome.Failed(str(R.string.import_failed))
        fromBytes(ctx, bytes, mime)
    }

    fun fromBytes(ctx: Context, bytes: ByteArray, mime: String? = null): Outcome = try {
        when {
            PkPass.isZip(bytes) -> importPasses(ctx, bytes)
            isPdf(bytes) || mime == "application/pdf" -> fromPdf(ctx, bytes)
            else -> fromImage(ctx, bytes)
        }
    } catch (e: Exception) {
        DebugLog.error("Import fehlgeschlagen", e)
        Outcome.Failed(e.message ?: str(R.string.import_failed))
    }

    private fun isPdf(b: ByteArray) = b.size > 4 && String(b, 0, 4, Charsets.ISO_8859_1) == "%PDF"

    /** .pkpass oder .pkpasses: jedes Ticket speichern; gleiches Ticket (Typ + Seriennummer) wird ersetzt. */
    fun importPasses(ctx: Context, bytes: ByteArray): Outcome {
        val passes = PkPass.split(bytes)
        if (passes.isEmpty()) return Outcome.Failed(str(R.string.import_no_pass))
        val ids = mutableListOf<String>()
        var updated = 0
        // Mehrere Tickets in einer Datei (.pkpasses) liegen als Stapel zusammen
        val bundleStack = if (passes.size > 1) "b:" + java.util.UUID.randomUUID().toString() else ""
        for (b in passes) {
            val pass = PkPass.parse(b, appLocale())
            val file = FileStore.save(ctx, b, "pkpass")
            val existing = CardStore.visible().firstOrNull {
                it.isPass && it.passType == pass.passType && it.serial == pass.serial && pass.serial.isNotEmpty()
            }
            val base = existing ?: Card(category = pass.category, stack = bundleStack)
            val card = applyPass(base, pass, file, existing?.let { PassCache.get(ctx, it.pass) })
            if (existing != null) updated++
            ids += CardStore.save(card.copy(archived = if (existing == null) false else card.archived)).id
        }
        PassCache.clear()
        return Outcome.Saved(ids, updated)
    }

    /** Werte aus dem Ticket übernehmen; vom Nutzer geänderte Namen bleiben. */
    fun applyPass(c: Card, p: Pass, file: String, old: Pass?): Card {
        val nameWasDefault = c.name.isBlank() || c.name == old?.title
        return c.copy(
            pass = file,
            passType = p.passType,
            serial = p.serial,
            name = if (nameWasDefault) p.title else c.name,
            issuer = p.organization,
            number = p.barcode?.message ?: "",
            format = p.barcode?.format ?: Barcodes.NONE,
            encoding = p.barcode?.encoding ?: "",
            altText = p.barcode?.altText ?: "",
            color = p.background ?: c.color,
            eventAt = p.relevantDate,
            expiresAt = p.expirationDate,
            // Apple-Gruppierung (z. B. Hin- und Rückfahrt, mehrere Plätze) als Stapel
            stack = p.grouping?.takeIf { it.isNotBlank() }?.let { "pk:${p.passType}:$it" } ?: c.stack,
        ).let { card ->
            if (card.venue.isNotBlank() || p.style == "boardingPass") card
            else passVenue(p)?.let { (name, address) -> card.copy(venue = name, venueAddress = address) } ?: card
        }
    }

    private val venueLabel = Regex("""(?i)\b(venue|location|veranstaltungsort|spielstätte|spielort|ort|sted|spillested|lieu|address|adresse)\b""")

    /** Ort aus einem Feld des Passes („Venue“, „Ort“, „Spielstätte“ …): erste Zeile Name, Rest Anschrift. */
    internal fun passVenue(p: Pass): Pair<String, String>? {
        val f = p.allFields.firstOrNull { f -> f.value.isNotBlank() && (venueLabel.containsMatchIn(f.label) || venueLabel.containsMatchIn(f.key)) }
            ?: return null
        val parts = f.value.split(Regex("""\s*[\r\n]+\s*""")).filter { it.isNotBlank() }
        return parts.first().take(80) to parts.drop(1).joinToString(", ").take(160)
    }

    /** Karte speichern und weitere Codes derselben Quelle als Stapel dazulegen (gleiche Angaben, anderer Code), in Seitenreihenfolge. */
    fun saveWithExtras(card: Card, extras: List<TicketCode>): Card {
        if (extras.isEmpty()) return CardStore.save(card)
        val stack = card.stack.ifBlank { "s:" + java.util.UUID.randomUUID().toString() }
        val main = CardStore.save(card.copy(stack = stack))
        val base = maxOf(main.createdAt, now())
        extras.forEachIndexed { i, e ->
            CardStore.save(
                card.copy(
                    id = java.util.UUID.randomUUID().toString(), stack = stack, number = e.scan.text, format = e.scan.format,
                    encoding = e.scan.encoding, altText = "", seat = e.seat, alts = e.alts, docPage = e.page,
                    createdAt = base + i + 1, order = 0,
                )
            )
        }
        return main
    }

    fun fromImage(ctx: Context, bytes: ByteArray): Outcome {
        val bmp = decodeBitmap(bytes, 2400) ?: return Outcome.Failed(str(R.string.import_unknown))
        val scans = Barcodes.decodePage(bmp)
        if (scans.isEmpty()) {
            // Kein Code gefunden: Bild als Vorderseite übernehmen (z. B. Ticket ohne lesbaren Code)
            val name = FileStore.save(ctx, jpeg(bmp), "jpg")
            return Outcome.NeedsForm(Draft(front = name, category = Categories.OTHER, note = str(R.string.import_no_code_image)))
        }
        Sanifair.addAll(scans.flatMap { listOf(it.main) + it.alts })?.let { return it }
        val t = scans.first()
        return Outcome.NeedsForm(
            Draft(
                number = t.main.text, format = t.main.format, encoding = t.main.encoding, alts = t.alts.map { it.toAlt() },
                extras = scans.drop(1).map { TicketCode(it.main, alts = it.alts.map { a -> a.toAlt() }) },
            )
        )
    }

    /**
     * PDF-Ticket (z. B. Bahn, Konzert): je Seite den Einlasscode suchen, PDF als Original behalten.
     * Mehrere Seiten = mehrere Tickets in Seitenreihenfolge; ab Android 15 kommt der Sitzplatz aus dem Text.
     */
    fun fromPdf(ctx: Context, bytes: ByteArray): Outcome {
        val docName = FileStore.save(ctx, bytes, "pdf")
        val tickets = mutableListOf<TicketCode>()
        var firstText = ""
        val tmp = File(ctx.cacheDir, "import.pdf")
        tmp.writeBytes(bytes)
        try {
            ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val pages = minOf(renderer.pageCount, 12)
                    for (i in 0 until pages) {
                        if (pages > 1) progress.value = str(R.string.import_reading_page, i + 1, pages)
                        renderer.openPage(i).use { page ->
                            val text = if (Build.VERSION.SDK_INT >= 35) {
                                runCatching { page.textContents.joinToString("\n") { it.text } }.getOrDefault("")
                            } else ""
                            if (firstText.isBlank()) firstText = text
                            val seat = runCatching { seatText(text) }.getOrDefault("")
                            // ca. 200 dpi, höchstens ~5 Megapixel
                            var scale = 200f / 72f
                            val px = page.width * page.height * scale * scale
                            if (px > 5_000_000f) scale *= kotlin.math.sqrt(5_000_000f / px)
                            val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val codes = Barcodes.decodePage(bmp)
                            bmp.recycle()
                            // Sitzplatz nur, wenn die Seite eindeutig ein Ticket ist
                            codes.forEach { tickets += TicketCode(it.main, if (codes.size == 1) seat else "", it.alts.map { a -> a.toAlt() }, i) }
                        }
                    }
                }
            }
        } finally {
            tmp.delete()
            progress.value = null
        }
        val distinct = tickets.distinctBy { it.scan.text }
        val place = runCatching { TicketText.venue(firstText) }.getOrNull()
        val first = distinct.firstOrNull()
        return Outcome.NeedsForm(
            Draft(
                number = first?.scan?.text ?: "",
                // Titel und Termin aus dem Text der ersten Seite (ab Android 15)
                name = runCatching { TicketText.title(firstText) }.getOrNull() ?: "",
                eventAt = runCatching { TicketText.eventTime(firstText, now()) }.getOrNull(),
                venue = place?.first ?: "",
                venueAddress = place?.second ?: "",
                docPage = first?.page ?: -1,
                format = first?.scan?.format ?: Barcodes.NONE,
                encoding = first?.scan?.encoding ?: "",
                category = Categories.TICKET,
                doc = docName,
                seat = first?.seat ?: "",
                alts = first?.alts ?: emptyList(),
                extras = distinct.drop(1),
                note = if (first == null) str(R.string.import_no_code_pdf) else null,
            )
        )
    }

    /** „Reihe 17 · Platz 14“ in der Sprache der App. */
    fun seatText(text: String): String = TicketText.seat(text).joinToString(" · ") { (kind, v) ->
        str(
            when (kind) {
                TicketText.Kind.BLOCK -> R.string.seat_block
                TicketText.Kind.ROW -> R.string.seat_row
                TicketText.Kind.SEAT -> R.string.seat_seat
                TicketText.Kind.GATE -> R.string.seat_gate
            },
            v,
        )
    }

    /** Bild verkleinert laden (Software-Bitmap, damit die Pixel lesbar sind). */
    fun decodeBitmap(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    fun jpeg(bmp: Bitmap, quality: Int = 85): ByteArray =
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    /** Foto für Vorder-/Rückseite: verkleinert und gespeichert; liefert den Dateinamen. */
    fun savePhoto(ctx: Context, uri: Uri): String? = runCatching {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bmp = decodeBitmap(bytes, 1600) ?: return null
        val rotated = Photos.applyExif(bytes, bmp)
        FileStore.save(ctx, jpeg(rotated), "jpg")
    }.onFailure { DebugLog.error("Foto nicht lesbar", it) }.getOrNull()
}

object Photos {
    /** Kamerafotos stehen sonst je nach Gerät auf der Seite. */
    fun applyExif(bytes: ByteArray, bmp: Bitmap): Bitmap {
        val deg = runCatching {
            val exif = androidx.exifinterface.media.ExifInterface(bytes.inputStream())
            when (exif.getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL)) {
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (deg == 0f) return bmp
        val m = android.graphics.Matrix().apply { postRotate(deg) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }
}
