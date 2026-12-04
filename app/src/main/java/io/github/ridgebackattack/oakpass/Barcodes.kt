package io.github.ridgebackattack.oakpass

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.datamatrix.encoder.SymbolShapeHint
import com.google.zxing.multi.GenericMultipleBarcodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.EnumMap

/** Barcodes erzeugen und erkennen (ZXing). */
object Barcodes {
    const val NONE = "NONE"
    const val LATIN1 = "ISO-8859-1"

    /** Reihenfolge in der Auswahl: die häufigsten zuerst. */
    val formats = listOf(
        "QR_CODE", "CODE_128", "EAN_13", "AZTEC", "PDF_417", "DATA_MATRIX",
        "CODE_39", "CODE_93", "EAN_8", "UPC_A", "UPC_E", "ITF", "CODABAR",
    )

    fun label(f: String): String = when (f) {
        "QR_CODE" -> "QR-Code"
        "AZTEC" -> "Aztec"
        "PDF_417" -> "PDF417"
        "DATA_MATRIX" -> "Data Matrix"
        "CODE_128" -> "Code 128"
        "CODE_39" -> "Code 39"
        "CODE_93" -> "Code 93"
        "EAN_13" -> "EAN-13"
        "EAN_8" -> "EAN-8"
        "UPC_A" -> "UPC-A"
        "UPC_E" -> "UPC-E"
        "ITF" -> "ITF"
        "CODABAR" -> "Codabar"
        else -> str(R.string.no_barcode)
    }

    fun isSquare(f: String) = f == "QR_CODE" || f == "AZTEC" || f == "DATA_MATRIX"
    fun isLinear(f: String) = f != NONE && !isSquare(f) && f != "PDF_417"
    fun valid(f: String) = f in formats

    /** Barcode als Pixelmatrix in natürlicher Größe (ein Pixel je Modul, ohne Rand). */
    fun matrix(content: String, format: String, encoding: String = ""): BitMatrix {
        val fmt = BarcodeFormat.valueOf(format)
        val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java)
        hints[EncodeHintType.MARGIN] = 0
        val ascii = content.all { it.code < 128 }
        // ISO-8859-1 ist bei allen Formaten der Standard: ohne Angabe entsteht kein ECI-Zusatz und der Code
        // bleibt Byte für Byte wie das Original (wichtig für binäre Bahn-Tickets)
        val charset = if (encoding.equals(LATIN1, ignoreCase = true)) "" else encoding.ifBlank { if (ascii) "" else "UTF-8" }
        when (fmt) {
            BarcodeFormat.QR_CODE -> {
                hints[EncodeHintType.ERROR_CORRECTION] = ErrorCorrectionLevel.M
                if (charset.isNotEmpty()) hints[EncodeHintType.CHARACTER_SET] = charset
            }
            BarcodeFormat.AZTEC, BarcodeFormat.PDF_417 ->
                if (charset.isNotEmpty()) hints[EncodeHintType.CHARACTER_SET] = charset
            BarcodeFormat.DATA_MATRIX -> {
                hints[EncodeHintType.DATA_MATRIX_SHAPE] = SymbolShapeHint.FORCE_SQUARE
                if (charset.isNotEmpty()) hints[EncodeHintType.CHARACTER_SET] = charset
            }
            else -> {}
        }
        return MultiFormatWriter().encode(content, fmt, 1, 1, hints)
    }

    fun bitmap(m: BitMatrix): Bitmap {
        val w = m.width
        val h = m.height
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val off = y * w
            for (x in 0 until w) px[off + x] = if (m[x, y]) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Barcode-Bild oder null, wenn der Inhalt nicht zum Format passt. */
    fun render(content: String, format: String, encoding: String = ""): Bitmap? {
        if (!valid(format) || content.isEmpty()) return null
        return runCatching { bitmap(matrix(content, format, encoding)) }.getOrNull()
    }

    /** Fehlermeldung, wenn der Inhalt nicht zum Format passt; sonst null. */
    fun check(content: String, format: String, encoding: String = ""): String? {
        if (!valid(format) || content.isEmpty()) return null
        return runCatching { matrix(content, format, encoding); null }.getOrElse { str(R.string.code_invalid, label(format)) }
    }

    /** Barcode für Widget und Verknüpfungen: weiß hinterlegt, auf Zielgröße skaliert (ohne Unschärfe). */
    fun renderScaled(content: String, format: String, encoding: String, maxW: Int, maxH: Int): Bitmap? {
        val src = render(content, format, encoding) ?: return null
        val linearH = if (isLinear(format)) (maxW * 0.4f).toInt().coerceAtMost(maxH) else 0
        val srcH = if (isLinear(format)) linearH.toFloat() else src.height.toFloat()
        val scale = minOf(maxW / src.width.toFloat(), maxH / srcH).coerceAtLeast(1f)
        val w = (src.width * scale).toInt()
        val h = if (isLinear(format)) linearH else (src.height * scale).toInt()
        val out = Bitmap.createBitmap(w, h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        val m = Matrix().apply { setScale(w / src.width.toFloat(), h / src.height.toFloat()) }
        c.drawBitmap(src, m, null)
        return out
    }

    // --- Erkennen ---------------------------------------------------------------------------------

    data class Scan(val text: String, val format: String, val encoding: String)

    private val decodeHints: Map<DecodeHintType, Any> = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(DecodeHintType.TRY_HARDER, true)
        put(DecodeHintType.POSSIBLE_FORMATS, formats.map { BarcodeFormat.valueOf(it) })
    }

    /** Alle Barcodes in einem Bild (Foto, Screenshot, PDF-Seite). */
    fun decode(bmp: Bitmap): List<Scan> {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, px)
        decodeSource(source).let { if (it.isNotEmpty()) return it }
        // Hochkant gedrehte Strichcodes: Bild um 90° gedreht erneut versuchen
        val rotated = Bitmap.createBitmap(bmp, 0, 0, w, h, Matrix().apply { postRotate(90f) }, false)
        val rp = IntArray(rotated.width * rotated.height)
        rotated.getPixels(rp, 0, rotated.width, 0, 0, rotated.width, rotated.height)
        return decodeSource(RGBLuminanceSource(rotated.width, rotated.height, rp))
    }

    private val fastHints: Map<DecodeHintType, Any> = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(DecodeHintType.POSSIBLE_FORMATS, formats.map { BarcodeFormat.valueOf(it) })
    }

    /** Schnell für den Live-Scanner (ein Code je Bild, ohne aufwendige Zusatzversuche). */
    fun decodeFast(source: LuminanceSource): Scan? {
        val reader = MultiFormatReader()
        return runCatching { fromResult(reader.decode(BinaryBitmap(HybridBinarizer(source)), fastHints)) }.getOrNull()
    }

    fun decodeSource(source: LuminanceSource, multiple: Boolean = true): List<Scan> {
        val reader = MultiFormatReader()
        for (bin in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            val bb = BinaryBitmap(bin)
            val found = runCatching {
                if (multiple) GenericMultipleBarcodeReader(reader).decodeMultiple(bb, decodeHints).toList()
                else listOf(reader.decode(bb, decodeHints))
            }.getOrNull()
            if (!found.isNullOrEmpty()) return found.map { fromResult(it) }.distinct()
        }
        // Helle Codes auf dunklem Grund
        val found = runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source.invert())), decodeHints) }.getOrNull()
        return if (found != null) listOf(fromResult(found)) else emptyList()
    }

    /** Inhalt so übernehmen, dass der Code später Byte für Byte gleich erzeugt wird (auch binäre Bahn-Tickets). */
    fun fromResult(r: Result): Scan {
        val format = r.barcodeFormat.name
        @Suppress("UNCHECKED_CAST")
        val segments = r.resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? List<ByteArray>
        if (!segments.isNullOrEmpty()) {
            val bytes = segments.fold(ByteArray(0)) { acc, b -> acc + b }
            val utf8 = decodeUtf8(bytes)
            return if (utf8 != null) Scan(utf8, format, "") else Scan(String(bytes, Charsets.ISO_8859_1), format, LATIN1)
        }
        val text = r.text ?: ""
        // Aztec liefert binäre Inhalte als ISO-8859-1-Zeichen
        val enc = if (format == "AZTEC" && text.any { it.code in 0x80..0xFF }) LATIN1 else ""
        return Scan(text, format, enc)
    }

    private fun decodeUtf8(b: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
            .takeIf { s -> s.none { it.code < 32 && it != '\n' && it != '\r' && it != '\t' } }
    } catch (e: CharacterCodingException) {
        null
    }

    /** Lesbarer Inhalt für die Anzeige (binäre Inhalte nicht als Zeichensalat). */
    fun printable(text: String): Boolean = text.none { it.code < 32 && it != '\n' && it != '\r' && it != '\t' } &&
        text.count { it.code in 0x80..0xFF } * 4 < text.length.coerceAtLeast(1)
}
