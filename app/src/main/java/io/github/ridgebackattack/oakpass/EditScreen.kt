package io.github.ridgebackattack.oakpass

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val CardSaver = Saver<Card, String>(
    save = { CardStore.json.encodeToString(Card.serializer(), it) },
    restore = { CardStore.json.decodeFromString(Card.serializer(), it) },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditScreen(nav: NavHostController, id: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isNew = id == "new"
    val existing = remember(id) { if (isNew) null else CardStore.get(id) }
    val draft = remember { if (isNew) Drafts.pending.also { Drafts.pending = null } else null }
    var c by rememberSaveable(stateSaver = CardSaver) {
        mutableStateOf(
            existing ?: draft?.let { d ->
                Card(
                    name = d.name, number = d.number, format = d.format, encoding = d.encoding,
                    category = d.category, doc = d.doc, front = d.front, seat = d.seat, alts = d.alts, eventAt = d.eventAt,
                        venue = d.venue, venueAddress = d.venueAddress, docPage = d.docPage, infos = d.infos,
                )
            } ?: Card()
        )
    }
    val note = remember {
        draft?.let { d -> listOfNotNull(d.note, if (d.extras.isNotEmpty()) str(R.string.draft_more, d.extras.size) else null).joinToString("\n").ifBlank { null } }
    }
    val snackbar = remember { SnackbarHostState() }
    val hasNfc = remember { NfcRead.available(ctx) }
    val nearbyOn = remember { Prefs(ctx).nearby }
    var nfcSheet by rememberSaveable { mutableStateOf(false) }
    val isPass = c.isPass

    // Ergebnis eines Scans aus dem Formular heraus übernehmen
    LaunchedEffect(Unit) {
        Drafts.scanned?.let { s ->
            Drafts.scanned = null
            c = c.copy(number = s.text, format = s.format, encoding = s.encoding)
        }
    }

    var cameraFor by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraFile = remember { File(ctx.cacheDir, "camera").apply { mkdirs() }.let { File(it, "photo.jpg") } }
    fun setPhoto(side: String?, name: String?) {
        if (name == null) return
        c = if (side == "back") c.copy(back = name) else c.copy(front = name)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val side = cameraFor
        if (ok) scope.launch { setPhoto(side, withContext(Dispatchers.IO) { Importer.savePhoto(ctx, Uri.fromFile(cameraFile)) }) }
    }
    var pickFor by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val side = pickFor
        if (uri != null) scope.launch { setPhoto(side, withContext(Dispatchers.IO) { Importer.savePhoto(ctx, uri) }) }
    }
    var locating by remember { mutableStateOf(false) }
    fun addHere() {
        scope.launch {
            locating = true
            val loc = Nearby.currentLocation(ctx)
            locating = false
            if (loc == null) snackbar.showSnackbar(str(R.string.location_failed))
            else c = c.copy(places = c.places + Place(loc.latitude, loc.longitude, ""))
        }
    }
    // Logo: von der Website des Anbieters oder aus einem Bild
    var logoDialog by remember { mutableStateOf(false) }
    var logoLoading by remember { mutableStateOf(false) }
    // Neues Logo: Kartenfarbe gleich passend dazu (lässt sich danach ändern)
    fun setLogo(name: String?) {
        if (name == null) return
        c = c.copy(logo = name, color = Logos.dominantColor(ctx, name) ?: c.color)
    }
    val logoColors = remember(c.logo) { c.logo?.let { Logos.colors(ctx, it) } ?: emptyList() }
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { Logos.backgroundFromImage(ctx, uri)?.let { c = c.copy(bgImage = it) } }
    }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { setLogo(Logos.fromImage(ctx, uri)) }
    }
    val locPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) addHere() else scope.launch { snackbar.showSnackbar(str(R.string.location_denied)) }
    }

    val codeError = if (!isPass && c.format != Barcodes.NONE) Barcodes.check(c.number, c.format, c.encoding) else null
    val canSave = (c.name.isNotBlank() || c.number.isNotBlank() || c.front != null) && codeError == null
    fun save() {
        var out = c.copy(name = c.name.trim(), issuer = c.issuer.trim(), number = if (Barcodes.printable(c.number)) c.number.trim() else c.number)
        // Guthaben von Hand geändert: im Verlauf festhalten
        if (existing != null && existing.balance != out.balance && out.balance.isNotBlank()) {
            out = out.copy(balanceLog = (listOf(BalanceEntry(now(), out.balance)) + out.balanceLog).take(50))
        }
        if (out.stampGoal <= 0) out = out.copy(stamps = 0, stampGoal = 0)
        out = out.copy(infos = out.infos.map { InfoField(it.label.trim(), it.value.trim()) }.filter { it.label.isNotEmpty() || it.value.isNotEmpty() })
        // Weitere Codes passen nur zur ursprünglichen Nummer; bei anderer Bauart bleibt die bisherige als Alternative
        val startNumber = existing?.number ?: draft?.number
        val startFormat = existing?.format ?: draft?.format
        if (startNumber != null && out.number != startNumber) {
            out = out.copy(alts = out.alts.filter { it.number != startNumber })
        } else if (startNumber != null && startFormat != null && startFormat != Barcodes.NONE && out.format != startFormat) {
            val before = AltCode(startNumber, startFormat, existing?.encoding ?: draft?.encoding ?: "")
            out = out.copy(
                alts = (listOf(before) + out.alts).filterNot { it.number == out.number && it.format == out.format }.distinctBy { it.number to it.format },
            )
        }
        val saved = if (isNew) Importer.saveWithExtras(out, draft?.extras ?: emptyList()) else CardStore.save(out)
        // Logo, Farbe und Raststätten-Hinweis gelten für alle Bons gemeinsam
        if (Sanifair.isBon(saved)) CardStore.saveAll(
            Sanifair.bons().filter { it.logo != saved.logo || it.color != saved.color || it.nearbyOff != saved.nearbyOff }
                .map { it.copy(logo = saved.logo, color = saved.color, nearbyOff = saved.nearbyOff) },
        )
        if (isNew && saved.logo == null) App.instance.scope.launch { Logos.autoFor(App.instance, saved.id) }
        if (isNew) {
            nav.popBackStack()
            nav.navigate("card/${saved.id}")
        } else nav.popBackStack()
    }

    OakBackground() {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(str(if (isNew) R.string.new_card else R.string.edit_card)) },
                navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.Default.Close, contentDescription = str(R.string.cancel)) } },
                actions = {
                    IconButton(onClick = { save() }, enabled = canSave) { Icon(Icons.Default.Check, contentDescription = str(R.string.save)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(
            Modifier.padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)

            // Vorschau
            if (c.format != Barcodes.NONE && c.number.isNotEmpty() && codeError == null || c.name.isNotBlank()) {
                CardTile(c, compact = false, onClick = {})
            }

            OutlinedTextField(c.name, { c = c.copy(name = it) }, label = { Text(str(R.string.name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(c.issuer, { c = c.copy(issuer = it) }, label = { Text(str(R.string.issuer)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoBox(c.logo, 64.dp) {
                    if (logoLoading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    else Icon(categoryIcon(c), contentDescription = null, tint = Color(0xFF46624F))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(str(R.string.logo), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { logoDialog = true }, enabled = !logoLoading) { Text(str(R.string.logo_from_web)) }
                        TextButton(onClick = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !logoLoading) {
                            Text(str(R.string.logo_from_image))
                        }
                        if (c.logo != null) TextButton(onClick = { c = c.copy(logo = null) }) { Text(str(R.string.remove)) }
                    }
                }
            }
            // Eigenes Hintergrundbild (mit Effekt) bzw. Logo als Hintergrund
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    val bgPreview = remember(c.bgImage) {
                        c.bgImage?.let { runCatching { android.graphics.BitmapFactory.decodeFile(FileStore.file(ctx, it).absolutePath)?.asImageBitmap() }.getOrNull() }
                    }
                    if (bgPreview != null) androidx.compose.foundation.Image(
                        bgPreview, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    ) else Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(str(R.string.bg_image), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { bgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text(str(if (c.bgImage == null) R.string.bg_image_pick else R.string.bg_image_change))
                        }
                        if (c.bgImage != null) TextButton(onClick = { c = c.copy(bgImage = null) }) { Text(str(R.string.remove)) }
                    }
                }
            }
            PickerField(str(R.string.category), Categories.label(c.category), Categories.all.map { it to Categories.label(it) }) { c = c.copy(category = it) }

            if (!isPass) {
                SectionTitle(str(R.string.section_code))
                OutlinedTextField(
                    c.number, { c = c.copy(number = it, encoding = if (it.all { ch -> ch.code < 128 }) "" else c.encoding) },
                    label = { Text(str(R.string.card_number)) },
                    singleLine = c.number.length < 40,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    isError = codeError != null,
                    supportingText = if (codeError != null) ({ Text(codeError) }) else null,
                    trailingIcon = {
                        IconButton(onClick = { nav.navigate("scan?fill=1") }) { Icon(Icons.Default.QrCodeScanner, contentDescription = str(R.string.add_scan)) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                PickerField(
                    str(R.string.barcode_format), Barcodes.label(c.format),
                    listOf(Barcodes.NONE to Barcodes.label(Barcodes.NONE)) + Barcodes.formats.map { it to Barcodes.label(it) },
                ) { c = c.copy(format = it) }
                if (c.format != Barcodes.NONE && c.number.isNotEmpty() && codeError == null) BarcodeBox(c, Modifier.fillMaxWidth())
                OutlinedTextField(
                    c.altText, { c = c.copy(altText = it) }, label = { Text(str(R.string.alt_text)) },
                    supportingText = { Text(str(R.string.alt_text_info)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionTitle(str(R.string.color))
            ColorPicker(c.color, logoColors) { c = c.copy(color = it) }

            SectionTitle(str(R.string.section_details))
            if (Categories.isTicket(c.category) || c.eventAt != null) {
                DateField(str(R.string.event_time), c.eventAt, withTime = true) { c = c.copy(eventAt = it) }
            }
            if (c.stack.isNotBlank() || c.ticketName.isNotBlank()) OutlinedTextField(
                c.ticketName, { c = c.copy(ticketName = it) }, label = { Text(str(R.string.ticket_name)) },
                placeholder = { Text(str(R.string.ticket_name_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            if (Categories.isTicket(c.category) || c.seat.isNotBlank()) {
                OutlinedTextField(
                    c.seat, { c = c.copy(seat = it) }, label = { Text(str(R.string.seat)) },
                    supportingText = { Text(str(R.string.seat_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            }
            if (Categories.isTicket(c.category) || c.venue.isNotBlank() || c.venueAddress.isNotBlank()) {
                OutlinedTextField(
                    c.venue, { c = c.copy(venue = it) }, label = { Text(str(R.string.venue)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    c.venueAddress, { c = c.copy(venueAddress = it) }, label = { Text(str(R.string.venue_address)) },
                    supportingText = { Text(str(R.string.venue_address_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(str(R.string.valid_from), c.validFrom, withTime = false, modifier = Modifier.weight(1f)) { v ->
                    // „Gültig ab“ zählt ab Tagesbeginn
                    c = c.copy(validFrom = v?.let { java.util.Calendar.getInstance().apply { timeInMillis = it; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0) }.timeInMillis })
                }
                DateField(str(R.string.valid_until), c.expiresAt, withTime = false, modifier = Modifier.weight(1f)) { c = c.copy(expiresAt = it) }
            }
            OutlinedTextField(c.balance, { c = c.copy(balance = it) }, label = { Text(str(R.string.balance)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                c.pin, { c = c.copy(pin = it) }, label = { Text(str(R.string.pin)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                supportingText = { Text(str(R.string.pin_info)) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(c.group, { c = c.copy(group = it) }, label = { Text(str(R.string.group)) }, singleLine = true,
                supportingText = { Text(str(R.string.group_info)) }, modifier = Modifier.fillMaxWidth())
            // Eigene Angaben: Bezeichnung + Wert, beliebig viele
            SectionTitle(str(R.string.info_fields))
            c.infos.forEachIndexed { i, f ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        f.label, { v -> c = c.copy(infos = c.infos.toMutableList().also { it[i] = f.copy(label = v) }) },
                        label = { Text(str(R.string.info_label)) }, singleLine = true, modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        f.value, { v -> c = c.copy(infos = c.infos.toMutableList().also { it[i] = f.copy(value = v) }) },
                        label = { Text(str(R.string.info_value)) }, singleLine = true, modifier = Modifier.weight(1.3f),
                    )
                    IconButton(onClick = { c = c.copy(infos = c.infos.toMutableList().also { it.removeAt(i) }) }) {
                        Icon(Icons.Default.Close, contentDescription = str(R.string.remove))
                    }
                }
            }
            Row {
                TextButton(onClick = { c = c.copy(infos = c.infos + InfoField("", "")) }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(str(R.string.info_add))
                }
                if (hasNfc) TextButton(onClick = { nfcSheet = true }) {
                    Icon(Icons.Default.Nfc, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(str(R.string.nfc_read))
                }
            }
            if (nfcSheet) NfcSheet(onDismiss = { nfcSheet = false }, onTake = { taken ->
                nfcSheet = false
                c = c.copy(infos = c.infos + taken)
            })
            if (c.infos.isNotEmpty()) LabeledSwitch(str(R.string.info_on_front), c.infosOnFront, str(R.string.info_on_front_info)) {
                c = c.copy(infosOnFront = it)
            }
            OutlinedTextField(c.notes, { c = c.copy(notes = it) }, label = { Text(str(R.string.notes)) }, minLines = 3, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    if (c.stampGoal > 0) c.stampGoal.toString() else "",
                    { v -> c = c.copy(stampGoal = v.filter { it.isDigit() }.take(3).toIntOrNull() ?: 0) },
                    label = { Text(str(R.string.stamp_goal)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { Text(str(R.string.stamp_goal_info)) },
                    modifier = Modifier.weight(1f),
                )
                if (c.stampGoal > 0) OutlinedTextField(
                    c.stamps.toString(),
                    { v -> c = c.copy(stamps = (v.filter { it.isDigit() }.take(3).toIntOrNull() ?: 0).coerceAtMost(c.stampGoal)) },
                    label = { Text(str(R.string.stamps_have)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            LabeledSwitch(str(R.string.favorite), c.favorite) { c = c.copy(favorite = it) }
            if (nearbyOn) LabeledSwitch(str(R.string.card_nearby), !c.nearbyOff, str(R.string.card_nearby_info)) { c = c.copy(nearbyOff = !it) }
            LabeledSwitch(str(R.string.card_locked), c.locked, str(R.string.card_locked_info)) { c = c.copy(locked = it) }

            SectionTitle(str(R.string.section_photos))
            Text(str(R.string.photos_info), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("front" to c.front, "back" to c.back).forEach { (side, name) ->
                    PhotoSlot(
                        label = str(if (side == "front") R.string.photo_front else R.string.photo_back),
                        name = name,
                        modifier = Modifier.weight(1f),
                        onCamera = {
                            cameraFor = side
                            camera.launch(FileStore.uri(ctx, cameraFile))
                        },
                        onPick = {
                            pickFor = side
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onRemove = { c = if (side == "back") c.copy(back = null) else c.copy(front = null) },
                    )
                }
            }

            SectionTitle(str(R.string.places))
            Text(str(R.string.places_info), style = MaterialTheme.typography.bodySmall)
            c.places.forEachIndexed { i, p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        p.label, { v -> c = c.copy(places = c.places.toMutableList().also { it[i] = p.copy(label = v) }) },
                        label = { Text("%.4f, %.4f".format(p.lat, p.lon)) }, singleLine = true, modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { c = c.copy(places = c.places.toMutableList().also { it.removeAt(i) }) }) {
                        Icon(Icons.Default.Delete, contentDescription = str(R.string.remove))
                    }
                }
            }
            OutlinedButton(
                enabled = !locating,
                onClick = { if (Nearby.hasForeground(ctx)) addHere() else locPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(str(if (locating) R.string.locating else R.string.add_place_here))
            }

            Spacer(Modifier.height(8.dp))
            Button(onClick = { save() }, enabled = canSave, modifier = Modifier.fillMaxWidth()) { Text(str(R.string.save)) }
            Spacer(Modifier.height(32.dp))
        }
    }
    }
    if (logoDialog) LogoSearchDialog(
        initial = c.issuer.ifBlank { c.name },
        onPick = { found ->
            scope.launch {
                logoLoading = true
                runCatching { Logos.save(ctx, found) }
                    .onSuccess { setLogo(it) }
                    .onFailure { snackbar.showSnackbar(it.message ?: str(R.string.logo_not_found)) }
                logoLoading = false
            }
        },
        onDismiss = { logoDialog = false },
    )
}

/** Logo suchen (Wikimedia und Website) und aus den Treffern auswählen. */
@Composable
private fun LogoSearchDialog(initial: String, onPick: (Logos.Found) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf(initial) }
    var results by remember { mutableStateOf<List<Logos.Found>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun run() {
        if (query.isBlank() || busy) return
        busy = true
        scope.launch {
            results = runCatching { Logos.search(query) }.getOrDefault(emptyList())
            busy = false
        }
    }
    LaunchedEffect(Unit) { if (initial.isNotBlank()) run() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.logo_search)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    query, { query = it }, label = { Text(str(R.string.logo_search_term)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { run() }),
                    trailingIcon = {
                        IconButton(onClick = { run() }) { Icon(Icons.Default.Search, contentDescription = str(R.string.logo_search)) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    busy -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    results == null -> Text(str(R.string.logo_search_info), style = MaterialTheme.typography.bodySmall)
                    results!!.isEmpty() -> Text(str(R.string.logo_not_found), style = MaterialTheme.typography.bodyMedium)
                    else -> androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(results!!.size) { i ->
                            val f = results!![i]
                            Column(
                                Modifier.clip(RoundedCornerShape(12.dp)).clickable { onDismiss(); onPick(f) }.padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFFF1F1F1)).padding(8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    androidx.compose.foundation.Image(
                                        f.preview.asImageBitmap(), contentDescription = f.title,
                                        contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Text(f.title.ifBlank { f.source }, style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                Text(f.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPicker(selected: Int?, logoColors: List<Int>, onSelect: (Int?) -> Unit) {
    if (logoColors.isNotEmpty()) {
        Text(str(R.string.color_from_logo), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            logoColors.forEach { argb -> ColorDot(argb, selected == argb) { onSelect(argb) } }
        }
        Text(str(R.string.color_other), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                .border(if (selected == null) 3.dp else 1.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                .clickable { onSelect(null) },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.AutoAwesome, contentDescription = str(R.string.color_auto), modifier = Modifier.size(20.dp)) }
        CardColors.palette.forEach { argb -> ColorDot(argb, selected == argb) { onSelect(argb) } }
    }
}

@Composable
private fun ColorDot(argb: Int, chosen: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(Color(argb))
            .border(if (chosen) 3.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (chosen) Icon(Icons.Default.Check, contentDescription = null, tint = Color(CardColors.onColor(argb)), modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PhotoSlot(label: String, name: String?, modifier: Modifier, onCamera: () -> Unit, onPick: () -> Unit, onRemove: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        val img = rememberFileImage(name, 700)
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.586f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (img != null) {
                Image(img, contentDescription = label, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1.586f))
                IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd)) {
                    Icon(Icons.Default.Close, contentDescription = str(R.string.remove), tint = Color.White,
                        modifier = Modifier.clip(CircleShape).background(Color(0x88000000)).padding(4.dp))
                }
            } else Row {
                IconButton(onClick = onCamera) { Icon(Icons.Default.PhotoCamera, contentDescription = str(R.string.take_photo)) }
                IconButton(onClick = onPick) { Icon(Icons.Default.PhotoLibrary, contentDescription = str(R.string.pick_photo)) }
            }
        }
    }
}
