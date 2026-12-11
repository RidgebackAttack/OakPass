package io.github.ridgebackattack.oakpass

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Liest NFC-Karten aus: NDEF-Inhalte, frei lesbare Speicherbereiche, Chip-ID. Zahlungskarten werden nicht gelesen. */
object NfcRead {
    data class Field(val label: String, val value: String, val selected: Boolean = true)

    data class Result(
        val chip: String,
        val uid: String,
        val fields: List<Field>,
        val readable: Int,
        val locked: Int,
        val payment: Boolean = false,
        val raw: String = "",
    )

    fun available(ctx: Context): Boolean = NfcAdapter.getDefaultAdapter(ctx) != null

    fun hex(b: ByteArray, sep: String = ":") = b.joinToString(sep) { "%02X".format(it.toInt() and 0xFF) }

    fun read(tag: Tag): Result {
        val uid = hex(tag.id ?: ByteArray(0))
        val techs = tag.techList.map { it.substringAfterLast('.') }
        val fields = mutableListOf<Field>()
        val bytes = java.io.ByteArrayOutputStream()
        var readable = 0
        var locked = 0
        var chip = when {
            "MifareClassic" in techs -> "Mifare Classic"
            "MifareUltralight" in techs -> "Mifare Ultralight / NTAG"
            "IsoDep" in techs -> "ISO 14443-4"
            "NfcV" in techs -> "ISO 15693"
            "NfcF" in techs -> "FeliCa"
            else -> techs.firstOrNull() ?: "NFC"
        }

        // Zahlungskarten erkennen und nicht weiter lesen
        IsoDep.get(tag)?.let { iso ->
            runCatching {
                iso.connect()
                iso.timeout = 1500
                val payment = listOf("2PAY.SYS.DDF01", "1PAY.SYS.DDF01").any { name ->
                    val n = name.toByteArray(Charsets.US_ASCII)
                    val r = iso.transceive(byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, n.size.toByte()) + n + byteArrayOf(0x00))
                    r.size >= 2 && r[r.size - 2] == 0x90.toByte() && r[r.size - 1] == 0x00.toByte()
                }
                if (payment) {
                    runCatching { iso.close() }
                    return Result(chip, "", emptyList(), 0, 0, payment = true)
                }
                // DESFire: Anwendungen zählen (Inhalte sind ohne Schlüssel nicht lesbar)
                val r = iso.transceive(byteArrayOf(0x90.toByte(), 0x6A, 0x00, 0x00, 0x00))
                if (r.size >= 2 && r[r.size - 2] == 0x91.toByte() && r[r.size - 1] == 0x00.toByte()) {
                    chip = "Mifare DESFire"
                    locked += (r.size - 2) / 3
                }
            }
            runCatching { iso.close() }
        }

        // NDEF: Texte, Links, Kontakte
        Ndef.get(tag)?.let { ndef ->
            val msg: NdefMessage? = ndef.cachedNdefMessage ?: runCatching {
                ndef.connect(); ndef.ndefMessage.also { runCatching { ndef.close() } }
            }.getOrNull()
            if (msg != null) {
                readable++
                fields += ndefFields(msg)
            }
        }

        // Mifare Classic: Sektoren mit bekannten Standardschlüsseln
        MifareClassic.get(tag)?.let { mc ->
            runCatching {
                mc.connect()
                val keys = listOf(MifareClassic.KEY_DEFAULT, MifareClassic.KEY_MIFARE_APPLICATION_DIRECTORY, MifareClassic.KEY_NFC_FORUM)
                for (s in 0 until mc.sectorCount) {
                    val ok = keys.any { k -> runCatching { mc.authenticateSectorWithKeyA(s, k) }.getOrDefault(false) }
                    if (!ok) { locked++; continue }
                    readable++
                    val first = mc.sectorToBlock(s)
                    val n = mc.getBlockCountInSector(s)
                    for (b in first until first + n - 1) {
                        if (s == 0 && b == 0) continue // Herstellerblock
                        runCatching { bytes.write(mc.readBlock(b)) }
                    }
                }
            }
            runCatching { mc.close() }
        }

        // Ultralight / NTAG: Nutzerseiten ab Seite 4
        if (fields.isEmpty()) MifareUltralight.get(tag)?.let { mu ->
            runCatching {
                mu.connect()
                var page = 4
                while (page < 256) {
                    val r = runCatching { mu.readPages(page) }.getOrNull() ?: break
                    bytes.write(r)
                    page += 4
                }
                if (page > 4) readable++
            }
            runCatching { mu.close() }
        }

        val raw = bytes.toByteArray()
        fields += textFields(raw, fields.map { it.value }.toSet())
        val numbered = renumber(fields)
        val all = numbered + if (uid.isNotEmpty()) listOf(Field(str(R.string.nfc_chip_id), uid, selected = false)) else emptyList()
        return Result(chip, uid, all, readable, locked, raw = if (raw.isEmpty()) "" else dump(raw))
    }

    /** Platzhalter-Bezeichnungen („Text 1“, „Nummer 2“) fortlaufend vergeben. */
    private fun renumber(list: List<Field>): List<Field> {
        var t = 0; var n = 0
        return list.distinctBy { it.value }.map {
            when (it.label) {
                "#text" -> it.copy(label = str(R.string.nfc_text, ++t))
                "#num" -> it.copy(label = str(R.string.nfc_number, ++n))
                else -> it
            }
        }
    }

    private fun ndefFields(msg: NdefMessage): List<Field> = msg.records.flatMap { r ->
        when {
            r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_TEXT) -> listOfNotNull(decodeText(r.payload)?.let { Field(kind(it), it) })
            r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_URI) || r.tnf == NdefRecord.TNF_ABSOLUTE_URI ->
                listOfNotNull(r.toUri()?.toString()?.let { Field(str(R.string.nfc_link), it) })
            r.tnf == NdefRecord.TNF_MIME_MEDIA -> {
                val mime = String(r.type, Charsets.US_ASCII).lowercase()
                val text = runCatching { String(r.payload, Charsets.UTF_8) }.getOrDefault("")
                when {
                    "vcard" in mime -> vcard(text)
                    mime.startsWith("text/") -> listOf(Field(kind(text.trim()), text.trim())).filter { it.value.isNotEmpty() }
                    else -> emptyList()
                }
            }
            r.tnf == NdefRecord.TNF_EXTERNAL_TYPE -> {
                val text = String(r.payload, Charsets.UTF_8).trim()
                if (text.isNotEmpty() && text.all { it.isLetterOrDigit() || it in " -_./:@+#" }) listOf(Field(kind(text), text)) else emptyList()
            }
            else -> emptyList()
        }
    }

    private fun kind(v: String) = if (v.filter { it != ' ' }.all { it.isDigit() }) "#num" else "#text"

    private fun decodeText(p: ByteArray): String? = runCatching {
        val status = p[0].toInt()
        val lang = status and 0x3F
        val cs = if (status and 0x80 != 0) Charsets.UTF_16 else Charsets.UTF_8
        String(p, 1 + lang, p.size - 1 - lang, cs).trim()
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun vcard(text: String): List<Field> = text.lines().mapNotNull { line ->
        val key = line.substringBefore(':').substringBefore(';').uppercase()
        val value = line.substringAfter(':', "").trim()
        if (value.isEmpty()) null else when (key) {
            "FN" -> Field(str(R.string.nfc_name), value)
            "TEL" -> Field(str(R.string.nfc_phone), value)
            "EMAIL" -> Field(str(R.string.nfc_mail), value)
            "ORG", "NOTE", "TITLE" -> Field("#text", value)
            "URL" -> Field(str(R.string.nfc_link), value)
            else -> null
        }
    }

    /** Lesbare Zeichenfolgen aus Rohdaten: Texte ab 4 Zeichen, Ziffernfolgen ab 5 Stellen. */
    internal fun textFields(raw: ByteArray, known: Set<String>): List<Field> {
        val out = mutableListOf<Field>()
        val sb = StringBuilder()
        fun flush() {
            val t = sb.toString().trim()
            sb.clear()
            if (t.length < 4 || t in known) return
            val digits = t.filter { it.isDigit() }
            if (digits.length == t.length && t.length < 5) return
            if (t.count { it.isLetterOrDigit() } < t.length * 0.6) return
            out += Field(if (digits.length == t.length) "#num" else "#text", t)
        }
        for (b in raw) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) sb.append(c.toChar()) else flush()
        }
        flush()
        return out.take(12)
    }

    private fun dump(raw: ByteArray): String = raw.take(1024).chunked(16).joinToString("\n") { row ->
        val h = row.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        val a = row.joinToString("") { val c = it.toInt() and 0xFF; if (c in 0x20..0x7E) c.toChar().toString() else "." }
        h.padEnd(47) + "  " + a
    }

    fun shareText(ctx: Context, fields: List<Field>) {
        val text = fields.joinToString("\n") { "${it.label}: ${it.value}" }
        ctx.startActivity(
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private sealed class NfcState {
    data object Waiting : NfcState()
    data object NoNfc : NfcState()
    data object Off : NfcState()
    data object Error : NfcState()
    data class Done(val result: NfcRead.Result) : NfcState()
}

/** Dialog „Karte anhalten“ → gelesene Angaben auswählen, umbenennen, übernehmen oder teilen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NfcSheet(onDismiss: () -> Unit, onTake: (List<InfoField>) -> Unit) {
    val ctx = LocalContext.current
    val adapter = remember { NfcAdapter.getDefaultAdapter(ctx) }
    var state by remember {
        mutableStateOf<NfcState>(
            when {
                adapter == null -> NfcState.NoNfc
                !adapter.isEnabled -> NfcState.Off
                else -> NfcState.Waiting
            }
        )
    }
    val fields = remember { mutableStateListOf<NfcRead.Field>() }
    val main = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    // Lesemodus nur, solange auf eine Karte gewartet wird
    val waiting = state == NfcState.Waiting
    DisposableEffect(waiting) {
        val act = ctx.activity()
        if (waiting && adapter != null && act != null) {
            val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
            adapter.enableReaderMode(act, { tag ->
                val r = runCatching { NfcRead.read(tag) }
                main.post {
                    r.onSuccess { res ->
                        fields.clear(); fields.addAll(res.fields)
                        state = NfcState.Done(res)
                    }.onFailure {
                        DebugLog.error("NFC-Karte nicht lesbar", it)
                        state = NfcState.Error
                    }
                }
            }, flags, null)
        }
        onDispose { if (act != null) runCatching { adapter?.disableReaderMode(act) } }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (val s = state) {
                NfcState.Waiting, NfcState.NoNfc, NfcState.Off, NfcState.Error -> {
                    Box(
                        Modifier.padding(top = 8.dp, bottom = 16.dp).size(88.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Nfc, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp)) }
                    Text(
                        str(
                            when (s) {
                                NfcState.NoNfc -> R.string.nfc_none
                                NfcState.Off -> R.string.nfc_off
                                else -> R.string.nfc_hold
                            }
                        ),
                        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (s == NfcState.Waiting || s == NfcState.Error) Text(
                        str(if (s == NfcState.Error) R.string.nfc_error else R.string.nfc_hold_info),
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                        color = if (s == NfcState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(18.dp))
                    when (s) {
                        NfcState.Off -> Button(onClick = {
                            runCatching { ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                            state = NfcState.Waiting
                        }) { Text(str(R.string.nfc_settings)) }
                        NfcState.Error -> Button(onClick = { state = NfcState.Waiting }) { Text(str(R.string.nfc_again)) }
                        else -> OutlinedButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
                    }
                }
                is NfcState.Done -> NfcResultView(s.result, fields, onAgain = { state = NfcState.Waiting }, onShare = {
                    NfcRead.shareText(ctx, fields.filter { it.selected })
                }, onTake = {
                    onTake(fields.filter { it.selected }.map { InfoField(it.label.trim(), it.value) })
                })
            }
        }
    }
}

@Composable
private fun NfcResultView(
    r: NfcRead.Result, fields: MutableList<NfcRead.Field>, onAgain: () -> Unit, onShare: () -> Unit, onTake: () -> Unit,
) {
    var showRaw by remember { mutableStateOf(false) }
    if (r.payment) {
        Icon(Icons.Default.CreditCard, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp).size(48.dp))
        Text(str(R.string.nfc_payment), style = MaterialTheme.typography.titleMedium)
        Text(str(R.string.nfc_payment_info), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(18.dp))
        OutlinedButton(onClick = onAgain) { Text(str(R.string.nfc_again)) }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(str(R.string.nfc_done), style = MaterialTheme.typography.titleMedium)
        }
        val total = r.readable + r.locked
        Text(
            if (total > 0) str(R.string.nfc_areas, r.chip, r.readable, total) else r.chip,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        if (fields.none { it.label != str(R.string.nfc_chip_id) }) Text(
            str(R.string.nfc_nothing), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp),
        ) else Text(
            str(R.string.nfc_rename), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        fields.forEachIndexed { i, f ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = f.selected, onCheckedChange = { fields[i] = f.copy(selected = it) })
                Column(Modifier.weight(1f)) {
                    BasicTextField(
                        f.label, { v -> fields[i] = f.copy(label = v) }, singleLine = true,
                        textStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.primary),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        f.value, style = MaterialTheme.typography.bodyLarge,
                        fontFamily = if (f.label == str(R.string.nfc_chip_id)) FontFamily.Monospace else null,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
        if (r.locked > 0) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(plural(R.plurals.pl_nfc_locked, r.locked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (r.raw.isNotEmpty()) {
            TextButton(onClick = { showRaw = !showRaw }) { Text(str(R.string.nfc_raw)) }
            if (showRaw) SelectionContainer {
                Text(
                    r.raw, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp)).padding(8.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        val any = fields.any { it.selected }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onAgain) { Text(str(R.string.nfc_again)) }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onShare, enabled = any) { Text(str(R.string.share)) }
        }
        Button(onClick = onTake, enabled = any, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(str(R.string.nfc_take)) }
    }
}
