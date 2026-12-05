package io.github.ridgebackattack.oakpass

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.CalendarContract
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Kalender, Karten-App und Weitergeben einzelner Tickets. */
object TicketShare {
    private const val HOUR = 3600_000L

    // --- Kalender & Karte ------------------------------------------------------------------------

    /** Termin in der Kalender-App anlegen (der Nutzer bestätigt dort). Ein Stapel ergibt einen Termin. */
    fun addToCalendar(ctx: Context, card: Card, members: List<Card>) {
        val start = card.eventAt ?: return
        val seats = members.mapIndexedNotNull { i, m ->
            m.seat.takeIf { it.isNotBlank() }?.let { if (members.size > 1) memberName(members, i) + ": " + it else it }
        }
        val description = buildList {
            if (members.size > 1) add(
                if (members.all { Categories.isTicket(it.category) }) plural(R.plurals.pl_tickets, members.size)
                else str(R.string.stack_count, members.size)
            )
            addAll(seats)
            if (card.notes.isNotBlank()) add(card.notes)
            add(str(R.string.calendar_in_oakpass))
        }.joinToString("\n")
        val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, card.displayName)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3 * HOUR)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, card.venueLine)
            .putExtra(CalendarContract.Events.DESCRIPTION, description)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            MainActivity.messages.value = str(R.string.no_calendar)
        }
    }

    /** Ort in der Karten-App suchen (Name und Anschrift). */
    fun openVenue(ctx: Context, card: Card) {
        val q = card.venueLine.ifBlank { return }
        val uri = Uri.parse("geo:0,0?q=" + Uri.encode(q))
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { MainActivity.messages.value = str(R.string.no_app) }
    }

    // --- Weitergeben ---------------------------------------------------------------------------

    private fun exportDir(ctx: Context) = File(ctx.cacheDir, "export").apply { mkdirs() }

    private fun fileName(card: Card, members: List<Card>, ext: String): String {
        val base = card.displayName.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "OakPass" }
        val i = members.indexOfFirst { it.id == card.id }
        val suffix = if (members.size > 1 && i >= 0) " " + memberName(members, i) else ""
        return "$base$suffix.$ext"
    }

    /** Fertige Datei über das Teilen-Menü von Android weitergeben (auf dem Hauptthread aufrufen). */
    fun send(ctx: Context, export: Export) {
        val uris = export.files.map { FileStore.uri(ctx, it) }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.setType(export.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Leserechte für alle Dateien weiterreichen
        val clip = android.content.ClipData.newRawUri(null, uris[0])
        uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
        intent.clipData = clip
        ctx.startActivity(Intent.createChooser(intent, str(R.string.share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Datei(en) zum Weitergeben mit ihrem Typ. */
    data class Export(val files: List<File>, val mime: String) {
        constructor(file: File, mime: String) : this(listOf(file), mime)
    }

    /** Mehrere Einzel-Exporte zu einem zusammenfassen (z. B. alle Tickets eines Stapels). */
    private fun many(list: List<Export>): Export? =
        if (list.isEmpty()) null else Export(list.flatMap { it.files }, list.first().mime)

    /** Stapelname ohne „Ticket n“ für gemeinsame Dateien. */
    private fun stackFileName(card: Card, ext: String): String =
        card.displayName.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "OakPass" } + " (alle).$ext"

    fun allOriginalPasses(ctx: Context, members: List<Card>): Export? = many(members.mapNotNull { originalPass(ctx, it, members) })

    fun allImages(ctx: Context, members: List<Card>): Export? = many(members.map { image(ctx, it, members) })

    fun allOwnPasses(ctx: Context, members: List<Card>): Export? = many(members.mapNotNull { ownPass(ctx, it, members) })

    /** Alle Tickets in einer .pkpasses-Datei (Apples Sammelformat: ZIP mit den einzelnen .pkpass). */
    fun ownPassBundle(ctx: Context, card: Card, members: List<Card>): Export? {
        val singles = members.mapNotNull { m ->
            if (m.pass != null) originalPass(ctx, m, members) else ownPass(ctx, m, members)
        }.flatMap { it.files }
        if (singles.isEmpty()) return null
        val f = File(exportDir(ctx), stackFileName(card, "pkpasses"))
        ZipOutputStream(f.outputStream()).use { zip ->
            singles.forEachIndexed { i, file ->
                zip.putNextEntry(ZipEntry("ticket${i + 1}.pkpass")); zip.write(file.readBytes()); zip.closeEntry()
            }
        }
        return Export(f, "application/vnd.apple.pkpasses")
    }

    /** Alle Tickets in einem PDF: je Ticket die Angaben-Seite und die Originalseite. */
    fun allPdf(ctx: Context, card: Card, members: List<Card>): Export {
        val doc = PdfDocument()
        var n = 1
        return try {
            for (m in members) {
                val info = sheet(ctx, m, members, 1240)
                addImagePage(doc, info, 595, 842, n++)
                info.recycle()
                originalPage(ctx, m, members)?.let { page ->
                    addImagePage(doc, page, 595, 842, n++)
                    page.recycle()
                }
            }
            val f = File(exportDir(ctx), stackFileName(card, "pdf"))
            f.outputStream().use { doc.writeTo(it) }
            Export(f, "application/pdf")
        } finally {
            doc.close()
        }
    }

    /** Originale pkpass-Datei des Herausgebers (Signatur bleibt gültig). */
    fun originalPass(ctx: Context, card: Card, members: List<Card>): Export? {
        val pass = card.pass?.takeIf { FileStore.exists(ctx, it) } ?: return null
        val copy = File(exportDir(ctx), fileName(card, members, "pkpass"))
        FileStore.file(ctx, pass).copyTo(copy, overwrite = true)
        return Export(copy, "application/vnd.apple.pkpass")
    }

    /** Ticket als Bild mit allen Angaben und Codes. */
    fun image(ctx: Context, card: Card, members: List<Card>): Export {
        val bmp = sheet(ctx, card, members, 1080)
        val f = File(exportDir(ctx), fileName(card, members, "png"))
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return Export(f, "image/png")
    }

    /** Ticket als PDF: Seite 1 alle Angaben und Codes, Seite 2 die Originalseite aus dem Ticket-PDF (falls vorhanden). */
    fun pdf(ctx: Context, card: Card, members: List<Card>): Export {
        val doc = PdfDocument()
        val a4w = 595
        val a4h = 842
        return try {
            val info = sheet(ctx, card, members, 1240)
            addImagePage(doc, info, a4w, a4h, 1)
            info.recycle()
            originalPage(ctx, card, members)?.let { page ->
                addImagePage(doc, page, a4w, a4h, 2)
                page.recycle()
            }
            val f = File(exportDir(ctx), fileName(card, members, "pdf"))
            f.outputStream().use { doc.writeTo(it) }
            Export(f, "application/pdf")
        } finally {
            doc.close()
        }
    }

    private fun addImagePage(doc: PdfDocument, bmp: Bitmap, w: Int, h: Int, n: Int) {
        val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, n).create())
        val margin = 24f
        val scale = minOf((w - 2 * margin) / bmp.width, (h - 2 * margin) / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val left = (w - dw) / 2
        page.canvas.drawBitmap(bmp, null, RectF(left, margin, left + dw, margin + dh), Paint().apply { isFilterBitmap = false })
        doc.finishPage(page)
    }

    /** Seite des Original-PDFs zu diesem Ticket als Bild (ca. 200 dpi). */
    private fun originalPage(ctx: Context, card: Card, members: List<Card>): Bitmap? {
        val name = card.doc?.takeIf { it.endsWith(".pdf") && FileStore.exists(ctx, it) } ?: return null
        return runCatching {
            ParcelFileDescriptor.open(FileStore.file(ctx, name), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    // Ältere Importe kennen ihre Seite nicht: bei gleicher Anzahl Seiten wie Tickets die Position im Stapel
                    val index = when {
                        card.docPage in 0 until r.pageCount -> card.docPage
                        r.pageCount == 1 -> 0
                        members.size == r.pageCount -> members.indexOfFirst { it.id == card.id }
                        else -> -1
                    }
                    if (index < 0) return@use null
                    r.openPage(index).use { p ->
                        val scale = 200f / 72f
                        val bmp = Bitmap.createBitmap((p.width * scale).toInt(), (p.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        bmp
                    }
                }
            }
        }.getOrNull()
    }

    // --- Ticket-Blatt (Bild und PDF) -----------------------------------------------------------

    /** Alle Angaben und Codes eines Tickets auf einem weißen Blatt der Breite [w]. */
    fun sheet(ctx: Context, card: Card, members: List<Card>, w: Int): Bitmap {
        val u = w / 400f
        val tall = Bitmap.createBitmap(w, (w * 4.5f).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(tall)
        c.drawColor(Color.WHITE)
        val pad = 24 * u
        val inner = (w - 2 * pad).toInt()
        val bg = CardColors.of(card)
        val fg = CardColors.onColor(bg)

        // Kopf in Kartenfarbe
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; textSize = 24 * u; typeface = Typeface.DEFAULT_BOLD }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; alpha = 210; textSize = 15 * u }
        val logo = card.logo?.let { runCatching { BitmapFactory.decodeFile(FileStore.file(ctx, it).absolutePath) }.getOrNull() }
        val logoSize = if (logo != null) 56 * u else 0f
        val textW = (inner - (if (logo != null) logoSize + 14 * u else 0f)).toInt()
        val title = layout(card.displayName, titlePaint, textW, 3)
        val subText = listOf(card.issuer, card.venue).filter { it.isNotBlank() && it != card.displayName }.distinct().joinToString(" · ")
        val sub = subText.takeIf { it.isNotBlank() }?.let { layout(it, subPaint, textW, 2) }
        val headH = pad * 2 + maxOf(logoSize, title.height + (sub?.height?.plus(6 * u) ?: 0f))
        c.drawRect(0f, 0f, w.toFloat(), headH, Paint().apply { color = bg })
        if (logo != null) {
            val r = RectF(pad, pad, pad + logoSize, pad + logoSize)
            c.drawRoundRect(r, 10 * u, 10 * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            val inset = 5 * u
            val s = minOf((logoSize - 2 * inset) / logo.width, (logoSize - 2 * inset) / logo.height)
            val lw = logo.width * s
            val lh = logo.height * s
            c.drawBitmap(logo, null, RectF(r.centerX() - lw / 2, r.centerY() - lh / 2, r.centerX() + lw / 2, r.centerY() + lh / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val tx = pad + (if (logo != null) logoSize + 14 * u else 0f)
        c.save(); c.translate(tx, pad); title.draw(c); c.restore()
        sub?.let { c.save(); c.translate(tx, pad + title.height + 6 * u); it.draw(c); c.restore() }
        var y = headH + pad

        // Angaben
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6B6B6B.toInt(); textSize = 11 * u; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.06f }
        val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1B1B.toInt(); textSize = 17 * u }
        val index = members.indexOfFirst { it.id == card.id }
        val facts = buildList {
            card.eventAt?.let { add(str(R.string.event_time) to formatDateTime(it)) }
            if (card.venueLine.isNotBlank()) add(str(R.string.venue) to listOf(card.venue, card.venueAddress).filter { it.isNotBlank() }.joinToString("\n"))
            if (card.seat.isNotBlank()) add(str(R.string.seat) to card.seat)
            if (members.size > 1 && index >= 0) add(str(R.string.ticket_label) to memberTitle(members, index).substringBefore(" · "))
            if (card.balance.isNotBlank()) add(str(R.string.balance) to card.balance)
            card.expiresAt?.let { add(str(R.string.valid_until) to formatDate(it)) }
            if (card.notes.isNotBlank()) add(str(R.string.notes) to card.notes.take(400))
        }
        for ((label, value) in facts) {
            val l = layout(label.uppercase(appLocale()), labelPaint, inner, 1)
            c.save(); c.translate(pad, y); l.draw(c); c.restore()
            y += l.height + 3 * u
            val v = layout(value, valuePaint, inner, 8)
            c.save(); c.translate(pad, y); v.draw(c); c.restore()
            y += v.height + 14 * u
        }

        // Codes: Hauptcode groß, weitere darunter (z. B. dieselbe Nummer als Strichcode)
        val codes = if (card.locked) emptyList() else card.codes.filter { it.format != Barcodes.NONE && it.number.isNotEmpty() }
        val line = Paint().apply { color = 0xFFDDDDDD.toInt(); strokeWidth = 1.5f * u }
        val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1B1B.toInt(); textSize = 16 * u; typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER }
        codes.forEachIndexed { i, code ->
            c.drawLine(pad, y, w - pad, y, line)
            y += 12 * u
            val l = layout(CodeChoice.label(card, code).uppercase(appLocale()), labelPaint, inner, 1)
            c.save(); c.translate(pad, y); l.draw(c); c.restore()
            y += l.height + 10 * u
            val src = Barcodes.render(code.number, code.format, code.encoding) ?: return@forEachIndexed
            val maxW = if (Barcodes.isLinear(code.format)) inner.toFloat() else if (i == 0) inner * 0.7f else inner * 0.5f
            val maxH = if (Barcodes.isLinear(code.format)) 90 * u else maxW
            // Ganze Vielfache je Modul, damit Kanten scharf bleiben
            val scale = maxOf(1, minOf(maxW / src.width, if (Barcodes.isLinear(code.format)) Float.MAX_VALUE else maxH / src.height).toInt())
            val dw = src.width * scale.toFloat()
            val dh = if (Barcodes.isLinear(code.format)) maxH else src.height * scale.toFloat()
            val left = (w - dw) / 2
            c.drawBitmap(src, null, RectF(left, y, left + dw, y + dh), Paint().apply { isFilterBitmap = false })
            y += dh + 8 * u
            if (Barcodes.printable(code.number)) {
                c.drawText(code.number, w / 2f, y + captionPaint.textSize, captionPaint)
                y += captionPaint.textSize + 8 * u
            }
            y += 14 * u
        }

        // Fußzeile
        val foot = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9E9E9E.toInt(); textSize = 10 * u; textAlign = Paint.Align.CENTER }
        y += 4 * u
        c.drawText(str(R.string.share_footer), w / 2f, y + foot.textSize, foot)
        y += foot.textSize + pad

        val h = y.toInt().coerceAtMost(tall.height)
        return Bitmap.createBitmap(tall, 0, 0, w, h).also { if (it !== tall) tall.recycle() }
    }

    private fun layout(text: String, paint: TextPaint, width: Int, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()

    // --- pkpass (ohne Apple-Signatur, zum Ausprobieren) ----------------------------------------

    private val pkFormats = mapOf(
        "QR_CODE" to "PKBarcodeFormatQR", "PDF_417" to "PKBarcodeFormatPDF417",
        "AZTEC" to "PKBarcodeFormatAztec", "CODE_128" to "PKBarcodeFormatCode128",
    )

    /** Code, den eine pkpass-Datei tragen kann (Data Matrix kennt das Format nicht). */
    fun passCode(card: Card): AltCode? =
        if (card.locked) null else card.codes.firstOrNull { it.format in pkFormats && it.number.isNotEmpty() }

    fun canExportPass(card: Card) = card.pass == null && passCode(card) != null

    fun canExportAllPasses(members: List<Card>) = members.any { canExportPass(it) }

    /** Eigene pkpass-Datei bauen: pass.json, Bilder, manifest.json – ohne Signatur (die kann nur Apple vergeben). */
    fun ownPass(ctx: Context, card: Card, members: List<Card>): Export? {
        val code = passCode(card) ?: return null
        val files = linkedMapOf<String, ByteArray>()
        files["pass.json"] = passJson(card, members, code).toString().toByteArray()
        val icon = Shortcuts.icon(ctx, card)
        files["icon.png"] = png(Bitmap.createScaledBitmap(icon, 58, 58, true))
        files["icon@2x.png"] = png(Bitmap.createScaledBitmap(icon, 116, 116, true))
        card.logo?.takeIf { FileStore.exists(ctx, it) }?.let { name ->
            BitmapFactory.decodeFile(FileStore.file(ctx, name).absolutePath)?.let { logo ->
                val s = 100f / logo.height
                files["logo@2x.png"] = png(Bitmap.createScaledBitmap(logo, (logo.width * s).toInt().coerceIn(1, 320), 100, true))
            }
        }
        val manifest = buildJsonObject { files.forEach { (n, b) -> put(n, sha1(b)) } }
        files["manifest.json"] = manifest.toString().toByteArray()
        val f = File(exportDir(ctx), fileName(card, members, "pkpass"))
        ZipOutputStream(f.outputStream()).use { zip ->
            files.forEach { (n, b) -> zip.putNextEntry(ZipEntry(n)); zip.write(b); zip.closeEntry() }
        }
        return Export(f, "application/vnd.apple.pkpass")
    }

    private fun passJson(card: Card, members: List<Card>, code: AltCode): JsonObject {
        val bg = CardColors.of(card)
        val fg = CardColors.onColor(bg)
        fun rgb(c: Int) = "rgb(${Color.red(c)}, ${Color.green(c)}, ${Color.blue(c)})"
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mmXXX", Locale.ROOT)
        val style = when {
            Categories.isTicket(card.category) -> "eventTicket"
            card.category == Categories.COUPON -> "coupon"
            card.category == Categories.LOYALTY || card.category == Categories.GIFTCARD -> "storeCard"
            else -> "generic"
        }
        fun field(key: String, label: String, value: String) = buildJsonObject { put("key", key); put("label", label); put("value", value) }
        val index = members.indexOfFirst { it.id == card.id }
        val barcode = buildJsonObject {
            put("format", pkFormats.getValue(code.format))
            put("message", code.number)
            put("messageEncoding", "iso-8859-1")
            if (Barcodes.printable(code.number)) put("altText", card.altText.ifBlank { code.number })
        }
        return buildJsonObject {
            put("formatVersion", 1)
            put("passTypeIdentifier", "pass.io.github.ridgebackattack.oakpass")
            put("serialNumber", card.id)
            put("teamIdentifier", "OAKPASS")
            put("organizationName", card.issuer.ifBlank { card.displayName })
            put("description", card.displayName)
            // Tickets eines Stapels gehören zusammen (Wallet-Apps zeigen sie gruppiert)
            if (members.size > 1 && card.stack.isNotBlank()) put("groupingIdentifier", card.stack)
            put("logoText", card.displayName)
            put("backgroundColor", rgb(bg))
            put("foregroundColor", rgb(fg))
            put("labelColor", rgb(fg))
            card.eventAt?.let { put("relevantDate", iso.format(Date(it))) }
            card.expiresAt?.let { put("expirationDate", iso.format(Date(it))) }
            put("barcode", barcode)
            put("barcodes", buildJsonArray { add(barcode) })
            put(style, buildJsonObject {
                put("primaryFields", JsonArray(listOf(field("name", "", card.displayName))))
                put("secondaryFields", JsonArray(buildList {
                    card.eventAt?.let {
                        add(buildJsonObject {
                            put("key", "date"); put("label", str(R.string.event_time)); put("value", iso.format(Date(it)))
                            put("dateStyle", "PKDateStyleMedium"); put("timeStyle", "PKDateStyleShort")
                        })
                    }
                    if (card.venue.isNotBlank()) add(field("venue", str(R.string.venue), card.venue))
                }))
                put("auxiliaryFields", JsonArray(buildList {
                    if (card.seat.isNotBlank()) add(field("seat", str(R.string.seat), card.seat))
                    if (members.size > 1 && index >= 0) add(field("ticket", str(R.string.ticket_label), "${index + 1} / ${members.size}"))
                    if (card.balance.isNotBlank()) add(field("balance", str(R.string.balance), card.balance))
                }))
                put("backFields", JsonArray(buildList {
                    if (card.venueLine.isNotBlank()) add(field("address", str(R.string.venue), card.venueLine))
                    if (Barcodes.printable(card.number)) add(field("number", str(R.string.card_number), card.number))
                    if (card.notes.isNotBlank()) add(field("notes", str(R.string.notes), card.notes))
                    add(field("source", "OakPass", str(R.string.share_footer)))
                }))
            })
        }
    }

    private fun png(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private fun sha1(b: ByteArray): String = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
}

/** Auswahl beim Teilen eines einzelnen Tickets. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(card: Card, members: List<Card>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    // Datei im Hintergrund erzeugen, dann auf dem Hauptthread teilen
    // Läuft in der App weiter, auch wenn das Menü schon geschlossen ist (sonst würde die Arbeit abgebrochen)
    fun run(block: (Context) -> TicketShare.Export?) {
        onDismiss()
        App.instance.scope.launch(Dispatchers.Main) {
            val r = withContext(Dispatchers.IO) { runCatching { block(ctx) } }
            r.exceptionOrNull()?.let { DebugLog.error("Teilen", it) }
            val export = r.getOrNull()
            if (export != null) runCatching { TicketShare.send(ctx, export) }.onFailure { DebugLog.error("Teilen", it) }
            else MainActivity.messages.value = str(R.string.share_failed)
        }
    }
    var all by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            val index = members.indexOfFirst { it.id == card.id }
            ListItem(
                headlineContent = { Text(str(R.string.share), style = MaterialTheme.typography.titleMedium) },
                supportingContent = { Text(if (members.size > 1 && index >= 0) card.displayName + " · " + memberTitle(members, index) else card.displayName) },
            )
            HorizontalDivider()
            if (members.size > 1) {
                androidx.compose.foundation.layout.Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    androidx.compose.material3.FilterChip(
                        selected = !all, onClick = { all = false },
                        label = { Text(if (index >= 0) memberName(members, index) else str(R.string.share_this)) },
                    )
                    androidx.compose.material3.FilterChip(
                        selected = all, onClick = { all = true },
                        label = { Text(str(R.string.share_all, members.size)) },
                    )
                }
            }
            if (all) {
                ShareOption(Icons.Default.PictureAsPdf, str(R.string.share_pdf), str(R.string.share_all_pdf_info)) {
                    run { TicketShare.allPdf(it, card, members) }
                }
                ShareOption(Icons.Default.Image, str(R.string.share_images), str(R.string.share_image_info)) {
                    run { TicketShare.allImages(it, members) }
                }
                if (members.any { it.pass != null }) ShareOption(Icons.Default.ConfirmationNumber, str(R.string.share_pkpass_original), str(R.string.share_all_pkpass_files)) {
                    run { TicketShare.allOriginalPasses(it, members) }
                }
                if (TicketShare.canExportAllPasses(members)) ShareOption(Icons.Default.Science, str(R.string.share_pkpass_own), str(R.string.share_all_pkpass_files)) {
                    run { TicketShare.allOwnPasses(it, members) }
                }
                if (TicketShare.canExportAllPasses(members) || members.any { it.pass != null }) ShareOption(Icons.Default.Inventory2, str(R.string.share_pkpasses), str(R.string.share_pkpasses_info)) {
                    run { TicketShare.ownPassBundle(it, card, members) }
                }
                return@Column
            }
            ShareOption(Icons.Default.PictureAsPdf, str(R.string.share_pdf), str(if (card.doc?.endsWith(".pdf") == true) R.string.share_pdf_info_original else R.string.share_pdf_info)) {
                run { TicketShare.pdf(it, card, members) }
            }
            ShareOption(Icons.Default.Image, str(R.string.share_image), str(R.string.share_image_info)) {
                run { TicketShare.image(it, card, members) }
            }
            if (card.pass != null) ShareOption(Icons.Default.ConfirmationNumber, str(R.string.share_pkpass_original), str(R.string.share_pkpass_original_info)) {
                run { TicketShare.originalPass(it, card, members) }
            }
            if (TicketShare.canExportPass(card)) ShareOption(Icons.Default.Science, str(R.string.share_pkpass_own), str(R.string.share_pkpass_own_info)) {
                run { TicketShare.ownPass(it, card, members) }
            }
            if (card.pass == null && Barcodes.printable(card.number)) ShareOption(Icons.AutoMirrored.Filled.Send, str(R.string.share_text), card.number) {
                onDismiss()
                val text = listOf(card.displayName, card.seat, card.number).filter { it.isNotBlank() }.joinToString("\n")
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                ctx.startActivity(Intent.createChooser(i, str(R.string.share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

@Composable
private fun ShareOption(icon: ImageVector, title: String, info: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(info) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
