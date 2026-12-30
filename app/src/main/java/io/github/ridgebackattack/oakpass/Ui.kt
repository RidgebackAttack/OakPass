package io.github.ridgebackattack.oakpass

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.LocalActivity
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Loyalty
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

@Composable
fun BackButton(nav: NavController) {
    IconButton(onClick = { nav.popBackStack() }) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str(R.string.back))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, count: Int? = null, line: Boolean = false) {
    val label = if (count != null) "$text · $count" else text
    if (!line) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = modifier.padding(top = 8.dp))
        return
    }
    Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)))
    }
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, info: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (info != null) Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceChips(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) ->
            FilterChip(
                selected = key == selected,
                onClick = { onSelect(key) },
                label = { Text(label) },
                leadingIcon = if (key == selected) ({ Icon(Icons.Default.Check, contentDescription = null, Modifier.size(18.dp)) }) else null,
            )
        }
    }
}

/** Auswahlfeld mit Liste (ohne Texteingabe). */
@Composable
fun PickerField(label: String, value: String, options: List<Pair<String, String>>, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedCard(Modifier.fillMaxWidth().clickable { open = true }) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyLarge)
                }
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (key, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(key) })
            }
        }
    }
}

fun formatDate(t: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, appLocale()).format(Date(t))
fun formatDateTime(t: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, appLocale()).format(Date(t))
fun formatShort(t: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, appLocale()).format(Date(t))

/** Datum (optional mit Uhrzeit) wählen; „Entfernen“ setzt auf null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: Long?, withTime: Boolean, modifier: Modifier = Modifier, onChange: (Long?) -> Unit) {
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf<Long?>(null) }
    OutlinedCard(modifier.fillMaxWidth().clickable { pickDate = true }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    value?.let { if (withTime) formatDateTime(it) else formatDate(it) } ?: "–",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            if (value != null) TextButton(onClick = { onChange(null) }) { Text(str(R.string.remove)) }
        }
    }
    if (pickDate) {
        // Der Datumswähler rechnet in UTC-Mitternacht
        val local = value?.let { Calendar.getInstance().apply { timeInMillis = it } }
        val initialUtc = local?.let {
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear(); set(it.get(Calendar.YEAR), it.get(Calendar.MONTH), it.get(Calendar.DAY_OF_MONTH))
            }.timeInMillis
        }
        val state = rememberDatePickerState(initialSelectedDateMillis = initialUtc)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickDate = false
                    val sel = state.selectedDateMillis ?: return@TextButton
                    val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = sel }
                    val c = Calendar.getInstance().apply {
                        clear()
                        set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
                        if (withTime && local != null) {
                            set(Calendar.HOUR_OF_DAY, local.get(Calendar.HOUR_OF_DAY)); set(Calendar.MINUTE, local.get(Calendar.MINUTE))
                        } else if (!withTime) {
                            // Gültig bis Tagesende
                            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59)
                        }
                    }
                    if (withTime) pickTime = c.timeInMillis else onChange(c.timeInMillis)
                }) { Text(str(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(str(R.string.cancel)) } },
        ) { DatePicker(state) }
    }
    pickTime?.let { base ->
        val c = Calendar.getInstance().apply { timeInMillis = base }
        val state = rememberTimePickerState(
            initialHour = if (value != null) c.get(Calendar.HOUR_OF_DAY) else 9,
            initialMinute = if (value != null) c.get(Calendar.MINUTE) else 0,
            is24Hour = android.text.format.DateFormat.is24HourFormat(LocalContext.current),
        )
        AlertDialog(
            onDismissRequest = { pickTime = null },
            confirmButton = {
                TextButton(onClick = {
                    c.set(Calendar.HOUR_OF_DAY, state.hour); c.set(Calendar.MINUTE, state.minute)
                    pickTime = null
                    onChange(c.timeInMillis)
                }) { Text(str(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickTime = null }) { Text(str(R.string.cancel)) } },
            text = { TimePicker(state) },
        )
    }
}

fun categoryIcon(c: Card): ImageVector = when (c.category) {
    Categories.LOYALTY -> Icons.Default.Loyalty
    Categories.MEMBERSHIP -> Icons.Default.CardMembership
    Categories.GIFTCARD -> Icons.Default.CardGiftcard
    Categories.COUPON -> Icons.Default.LocalOffer
    Categories.EVENT -> Icons.Default.LocalActivity
    Categories.TICKET -> Icons.Default.ConfirmationNumber
    Categories.IDCARD -> Icons.Default.Badge
    Categories.TRAVEL -> when {
        c.name.contains("bahn", true) || c.name.contains("zug", true) || c.issuer.contains("bahn", true) -> Icons.Default.Train
        else -> Icons.Default.Flight
    }
    else -> Icons.Default.Style
}

fun transitIcon(type: String?): ImageVector? = when (type) {
    "PKTransitTypeAir" -> Icons.Default.Flight
    "PKTransitTypeTrain" -> Icons.Default.Train
    "PKTransitTypeBus" -> Icons.Default.DirectionsBus
    "PKTransitTypeBoat" -> Icons.Default.DirectionsBoat
    "PKTransitTypeGeneric" -> Icons.Default.ConfirmationNumber
    else -> null
}

/** PNG-Bytes (aus der .pkpass) als Bild; null bei Fehlern. */
/** Zwischenspeicher für dekodierte Bilder: Zurückblättern und Scrollen ohne erneutes Dekodieren. */
internal object ImageCache {
    private val files = object : android.util.LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val pngs = object : android.util.LruCache<ByteArray, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: ByteArray, value: ImageBitmap) = value.width * value.height * 4
    }
    fun file(key: String): ImageBitmap? = files.get(key)
    fun putFile(key: String, img: ImageBitmap) { files.put(key, img) }
    fun png(b: ByteArray): ImageBitmap? = pngs.get(b)
    fun putPng(b: ByteArray, img: ImageBitmap) { pngs.put(b, img) }
}

/** Bild aus Wallet-Pass-Daten; dekodiert im Hintergrund statt im Haupt-Thread. */
@Composable
fun rememberPng(bytes: ByteArray?): ImageBitmap? {
    val state = produceState(bytes?.let { ImageCache.png(it) }, bytes) {
        val b = bytes ?: run { value = null; return@produceState }
        value = ImageCache.png(b) ?: withContext(Dispatchers.Default) {
            runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull()?.also { ImageCache.putPng(b, it) }
        }
    }
    return state.value
}

/** Gespeichertes Bild; dekodiert im Hintergrund (vorher blockierte das große Bilder im Haupt-Thread). */
@Composable
fun rememberFileImage(name: String?, maxSide: Int = 1600): ImageBitmap? {
    val ctx = LocalContext.current
    val key = name?.let { "$it@$maxSide" }
    val state = produceState(key?.let { ImageCache.file(it) }, key) {
        val k = key ?: run { value = null; return@produceState }
        value = ImageCache.file(k) ?: withContext(Dispatchers.IO) {
            runCatching {
                val f = FileStore.file(ctx, name)
                if (!f.exists()) null else Importer.decodeBitmap(f.readBytes(), maxSide)?.asImageBitmap()
            }.getOrNull()?.also { ImageCache.putFile(k, it) }
        }
    }
    return state.value
}

/** Logo auf weißem, abgerundetem Feld (Logos sind meist für hellen Grund gemacht). */
@Composable
fun LogoBox(name: String?, size: androidx.compose.ui.unit.Dp, placeholder: (@Composable () -> Unit)? = null) {
    val img = rememberFileImage(name, 512)
    if (img == null && placeholder == null) return
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 5)).background(if (img != null) Color.White else MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (img != null) Image(img, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.padding(size / 10).fillMaxWidth())
        else placeholder?.invoke()
    }
}

/** Kachel in der Liste: Kartenfarbe, Logo bzw. Initialen, Name, Aussteller, Termin. */
@Composable
fun CardTile(
    card: Card, compact: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, stackCount: Int = 1,
    onLongClick: (() -> Unit)? = null,
    /** Hinweis unten rechts, z. B. Countdown „in 23 Tagen“. */
    badge: String? = null,
    /** Große Karte (nächstes Ticket oben in der Übersicht). */
    hero: Boolean = false,
    /** Listen-Darstellung als Zeile: 'A' neutral, 'B' mit Farbring, 'C' mit Mini-Karte; null = Karten-Kachel. */
    rowStyle: Char? = null,
    /** Lage in einer gruppierten Liste: Bit 1 = erste Zeile, Bit 2 = letzte Zeile. */
    pos: Int = 3,
    /** Zusammenfassung eines Bon-Stapels (Anzahl, Gesamtwert, Ablauf-Warnung). */
    bons: Sanifair.Summary? = null,
) {
    if (rowStyle != null) {
        if (hero) HeroRow(card, onClick, modifier, stackCount, onLongClick, badge)
        else CardRow(card, rowStyle, onClick, modifier, stackCount, onLongClick, badge, pos, bons)
        return
    }
    val small = compact && !hero
    if (stackCount > 1) {
        // Stapel: zwei leicht gefächerte Karten dahinter
        val back = Color(CardColors.of(card))
        val shape = RoundedCornerShape(if (small) 14.dp else 20.dp)
        Box(modifier.fillMaxWidth().padding(top = 12.dp)) {
            Box(
                Modifier.matchParentSize().padding(horizontal = 20.dp).offset(y = (-12).dp)
                    .graphicsLayer { rotationZ = -2.2f }
                    .shadow(2.dp, shape).clip(shape).background(lerp(back, Color.Black, 0.28f)),
            )
            Box(
                Modifier.matchParentSize().padding(horizontal = 10.dp).offset(y = (-6).dp)
                    .graphicsLayer { rotationZ = 1.4f }
                    .shadow(3.dp, shape).clip(shape).background(lerp(back, Color.Black, 0.14f)),
            )
            CardTileBody(card, small, onClick, Modifier, stackCount, onLongClick, bons?.warning ?: badge, hero, bons)
        }
    } else CardTileBody(card, small, onClick, modifier, 1, onLongClick, bons?.warning ?: badge, hero, bons)
}

/** Kalendertage bis zu einem Termin (0 = heute). */
fun daysUntil(at: Long, now: Long = now()): Int {
    fun day(t: Long) = java.util.Calendar.getInstance().apply {
        timeInMillis = t
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    return ((day(at) - day(now) + 12 * 3600_000L) / (24 * 3600_000L)).toInt()
}

/** Countdown bis zu einem Termin: „Heute, 15:30“, „Morgen, 15:30“, „in 23 Tagen“, „Läuft“. */
fun countdown(at: Long, now: Long = now()): String {
    if (at <= now) return str(R.string.cd_running)
    val days = daysUntil(at, now)
    val time = DateFormat.getTimeInstance(DateFormat.SHORT, appLocale()).format(Date(at))
    return when (days) {
        0 -> str(R.string.cd_today, time)
        1 -> str(R.string.cd_tomorrow, time)
        else -> plural(R.plurals.pl_cd_days, days)
    }
}

/** Element blendet beim ersten Erscheinen sanft ein (leicht gestaffelt); beim Zurückscrollen nicht erneut. */
@Composable
fun Appear(key: String, index: Int, seen: MutableSet<String>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val fresh = remember(key) { seen.add(key) }
    val anim = remember(key) { androidx.compose.animation.core.Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(key) {
        if (anim.value < 1f) {
            kotlinx.coroutines.delay(minOf(index, 10) * 45L)
            anim.animateTo(1f, androidx.compose.animation.core.tween(380, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }
    Box(modifier.graphicsLayer { alpha = anim.value; translationY = (1f - anim.value) * 48f }) { content() }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun CardTileBody(
    card: Card, compact: Boolean, onClick: () -> Unit, modifier: Modifier, stackCount: Int, onLongClick: (() -> Unit)?,
    badge: String? = null, hero: Boolean = false, bons: Sanifair.Summary? = null,
) {
    val ctx = LocalContext.current
    val pass = remember(card.pass) { PassCache.get(ctx, card.pass) }
    val bg = Color(CardColors.of(card))
    // Logo bzw. eigenes Bild als Hintergrund: dann immer helle Schrift auf dunklem Schleier
    val art = rememberCardArt(card, pass)
    val fg = if (art != null) Color.White else pass?.foreground?.let { Color(it) } ?: Color(CardColors.onColor(CardColors.of(card)))
    val sub = if (art != null) Color.White.copy(alpha = 0.82f) else pass?.labelColor?.let { Color(it) } ?: fg.copy(alpha = 0.78f)
    val logo = rememberPng(pass?.images?.get("logo") ?: pass?.images?.get("icon"))
    val shape = RoundedCornerShape(if (compact) 14.dp else 20.dp)
    val border = if (CardColors.isLight(CardColors.of(card))) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape) else Modifier
    // Tiefe: Verlauf aus der Kartenfarbe, Glanz oben links, weicher farbiger Schatten
    val gradient = Brush.linearGradient(listOf(lerp(bg, Color.White, 0.16f), bg, lerp(bg, Color.Black, 0.18f)))
    val gloss = Brush.linearGradient(
        0f to Color.White.copy(alpha = if (CardColors.isLight(CardColors.of(card))) 0.10f else 0.20f),
        0.42f to Color.Transparent, 1f to Color.Transparent,
    )
    Box(
        modifier.fillMaxWidth().then(if (compact) Modifier.heightIn(min = 64.dp) else Modifier.aspectRatio(if (hero) 1.75f else 2.1f))
            .shadow(if (compact) 3.dp else if (hero) 12.dp else 7.dp, shape, ambientColor = bg, spotColor = bg)
            .clip(shape).then(border).background(gradient).cardArt(art).background(gloss)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(if (hero) 20.dp else 16.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (card.logo != null && FileStore.exists(ctx, card.logo)) {
                    LogoBox(card.logo, 36.dp)
                    Spacer(Modifier.width(10.dp))
                } else if (logo != null) {
                    Image(logo, contentDescription = null, modifier = Modifier.height(28.dp).widthIn(max = 120.dp), contentScale = ContentScale.Fit)
                    Spacer(Modifier.width(10.dp))
                } else {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(fg.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(categoryIcon(card), contentDescription = null, tint = fg, modifier = Modifier.size(20.dp)) }
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        card.displayName, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    )
                    val line = listOfNotNull(
                        card.issuer.takeIf { it.isNotBlank() && it != card.displayName },
                        card.eventAt?.let { formatShort(it) },
                    ).joinToString(" · ")
                    if (line.isNotEmpty()) Text(line, color = sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (compact && badge != null) Text(
                    badge, color = fg, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50)).background(fg.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
                if (stackCount > 1) Text(
                    str(R.string.stack_badge, stackCount), color = fg, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(8.dp)).background(fg.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
                if (card.locked) Icon(Icons.Default.Lock, contentDescription = str(R.string.card_locked), tint = fg.copy(alpha = 0.9f), modifier = Modifier.padding(end = 4.dp).size(18.dp))
                if (card.favorite) Icon(Icons.Default.Star, contentDescription = str(R.string.favorite), tint = fg.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
            }
            if (!compact) {
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.Bottom) {
                    val primary = pass?.primary?.firstOrNull()
                    Column(Modifier.weight(1f)) {
                        if (card.locked) {
                            Text(str(R.string.card_locked), color = sub, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        } else if (primary != null) {
                            if (primary.label.isNotBlank()) Text(primary.label.uppercase(), color = sub, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            Text(primary.value, color = fg, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else if (card.balance.isNotBlank()) {
                            Text(str(R.string.balance).uppercase(), color = sub, style = MaterialTheme.typography.labelSmall)
                            Text(bons?.total ?: card.balance, color = fg, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                        } else if (card.stampGoal > 0) {
                            Text(str(R.string.stamps_count, card.stamps, card.stampGoal), color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        } else if (!card.locked && card.number.isNotBlank() && Barcodes.printable(card.number) && card.number.length <= 28) {
                            Text(card.number, color = sub, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), maxLines = 1)
                        }
                    }
                    if (badge != null) Text(
                        badge, color = fg, style = if (hero) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(fg.copy(alpha = 0.18f))
                            .padding(horizontal = if (hero) 12.dp else 9.dp, vertical = if (hero) 5.dp else 3.dp),
                    ) else Text(
                        Categories.label(card.category), color = sub, style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

/** Barcode groß auf Weiß, darunter der Text; Antippen = Vollbild. */
@Composable
fun BarcodeBox(card: Card, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    // Mehrere Codes (z. B. Data Matrix und Strichcode derselben Nummer): einer sichtbar, darunter umschalten
    val code = card.codes[CodeChoice.of(card)]
    val bmp = remember(code) { Barcodes.render(code.number, code.format, code.encoding)?.asImageBitmap() }
    val caption = if (code.number == card.number) card.altText.ifBlank { if (Barcodes.printable(card.number)) card.number else "" }
    else if (Barcodes.printable(code.number)) code.number else ""
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color.White)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (bmp != null) {
            val sizeMod = when {
                Barcodes.isSquare(code.format) -> Modifier.fillMaxWidth(0.72f).aspectRatio(bmp.width.toFloat() / bmp.height)
                Barcodes.isLinear(code.format) -> Modifier.fillMaxWidth().height(110.dp)
                else -> Modifier.fillMaxWidth().aspectRatio((bmp.width.toFloat() / bmp.height).coerceIn(1.2f, 6f))
            }
            Image(
                bmp, contentDescription = str(R.string.barcode_desc, Barcodes.label(code.format)),
                modifier = sizeMod, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None,
            )
        }
        if (caption.isNotBlank()) {
            Text(
                caption, color = Color(0xFF1B1B1B), textAlign = TextAlign.Center,
                fontFamily = if (card.altText.isBlank() || code.number != card.number) FontFamily.Monospace else null,
                fontWeight = FontWeight.Medium, fontSize = if (caption.length > 24) 14.sp else 17.sp,
                modifier = Modifier.padding(top = if (bmp != null) 10.dp else 0.dp),
            )
        }
        CodeSwitch(card, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) } },
    )
}


/** Symbol der Karte: eigenes Logo, Logo des Wallet-Passes oder Anfangsbuchstabe.
 *  Logos werden auf ihren Inhalt zugeschnitten und füllen die Fläche in ihrer eigenen Grundfarbe. */
@Composable
private fun CardSymbol(
    card: Card, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape, background: Color, inset: Dp,
) {
    val ctx = LocalContext.current
    // Logo laden und zuschneiden im Hintergrund; aus dem Zwischenspeicher sofort
    val key = "${card.logo}|${card.pass}"
    val sym by produceState(LogoTrim.symbol(key), key) {
        value = LogoTrim.symbol(key) ?: withContext(Dispatchers.IO) { LogoTrim.load(ctx, card, key) }
    }
    val logo = sym?.let { s -> s.img?.let { it to s.bg } }
    val bg = when {
        logo == null -> background
        else -> logo.second ?: Color.White
    }
    val gloss = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.5f), Color.Transparent), endY = 40f)
    Box(
        modifier.shadow(3.dp, shape).clip(shape).background(bg)
            .drawWithContent {
                drawContent()
                // Lichtkante oben: wirkt leicht plastisch
                drawOutline(shape.createOutline(size, layoutDirection, this), gloss, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            },
        contentAlignment = Alignment.Center,
    ) {
        if (logo != null) Image(logo.first, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(inset))
        else if (sym != null) Text(
            card.displayName.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium,
            color = Color(CardColors.onColor(background.toArgb())),
        )
    }
}

/** Schneidet einfarbige bzw. transparente Ränder ab und merkt sich die Grundfarbe des Logos. */
private object LogoTrim {
    private val cache = android.util.LruCache<ImageBitmap, Pair<ImageBitmap, Color?>>(96)

    /** Fertiges Kartensymbol (img = null: kein Logo vorhanden). */
    class Symbol(val img: ImageBitmap?, val bg: Color?)
    private val symbols = android.util.LruCache<String, Symbol>(160)

    fun symbol(key: String): Symbol? = symbols.get(key)

    fun load(ctx: android.content.Context, card: Card, key: String): Symbol {
        val own = card.logo?.takeIf { FileStore.exists(ctx, it) }?.let { n ->
            runCatching { Importer.decodeBitmap(FileStore.file(ctx, n).readBytes(), 256)?.asImageBitmap() }.getOrNull()
        }
        val img = own ?: PassCache.get(ctx, card.pass)?.images?.let { it["icon"] ?: it["logo"] }?.let { b ->
            runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull()
        }
        val sym = img?.let { of(it) }?.let { Symbol(it.first, it.second) } ?: Symbol(null, null)
        symbols.put(key, sym)
        return sym
    }

    fun of(img: ImageBitmap): Pair<ImageBitmap, Color?> =
        cache.get(img) ?: (runCatching { compute(img) }.getOrNull() ?: (img to null)).also { cache.put(img, it) }

    private fun near(a: Int, r: Int): Boolean {
        val aa = a ushr 24; val ra = r ushr 24
        if (aa < 24 && ra < 24) return true
        if (kotlin.math.abs(aa - ra) > 48) return false
        val dr = ((a shr 16) and 255) - ((r shr 16) and 255)
        val dg = ((a shr 8) and 255) - ((r shr 8) and 255)
        val db = (a and 255) - (r and 255)
        return dr * dr + dg * dg + db * db < 42 * 42
    }

    private fun compute(img: ImageBitmap): Pair<ImageBitmap, Color?> {
        var b = img.asAndroidBitmap()
        if (b.config == android.graphics.Bitmap.Config.HARDWARE) b = b.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        val w = b.width; val h = b.height
        if (w < 8 || h < 8) return img to null
        val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        val ref = px[0]
        val corners = listOf(px[w - 1], px[(h - 1) * w], px[h * w - 1])
        if (!corners.all { near(it, ref) }) return img to null
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (!near(px[y * w + x], ref)) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 - x0 < 3 || y1 - y0 < 3) return img to null
        val crop = android.graphics.Bitmap.createBitmap(b, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
        val bg = if ((ref ushr 24) < 200) null else Color(ref or 0xFF000000.toInt())
        return crop.asImageBitmap() to bg
    }
}

/** Untertitel einer Listenzeile: Termin, Aussteller (aufgeräumt), sonst Endziffern bzw. Kategorie. */
private fun rowSubtitle(card: Card, stackCount: Int): String = buildList {
    val issuer = niceIssuer(card.issuer)
    when {
        card.eventAt != null && Categories.isTicket(card.category) -> add(formatDate(card.eventAt))
        issuer.isNotBlank() && !issuer.equals(card.displayName.trim(), ignoreCase = true) -> add(issuer)
        card.category == Categories.LOYALTY && !card.locked && card.number.length >= 4 -> add("•••• " + card.number.takeLast(4))
        else -> add(Categories.label(card.category))
    }
    if (stackCount > 1) add(
        if (Categories.isTicket(card.category)) plural(R.plurals.pl_tickets, stackCount) else str(R.string.stack_count, stackCount)
    )
    if (card.locked) add(str(R.string.card_locked))
}.joinToString(" · ")

/** „https://www.cittimarkt.de/“ → „Cittimarkt“, „rewe“ → „Rewe“. */
internal fun niceIssuer(raw: String): String {
    var t = raw.trim()
    if (' ' !in t && Regex("^(https?://|www\\.)|\\.[a-z]{2,6}/?$", RegexOption.IGNORE_CASE).containsMatchIn(t)) {
        t = t.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").removePrefix("www.").substringBefore('/')
        if ('.' in t) t = t.substringBeforeLast('.')
    }
    if (t.isNotEmpty() && t == t.lowercase()) t = t.replaceFirstChar { it.uppercase() }
    return t
}

/** „Als Nächstes“ in den Listen-Darstellungen: Ticket-Band mit Kerben, Titel, Termin, Anzahl und großem Countdown. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun HeroRow(card: Card, onClick: () -> Unit, modifier: Modifier, stackCount: Int, onLongClick: (() -> Unit)?, badge: String?) {
    val argb = CardColors.of(card)
    val bg = Color(argb)
    val fg = Color(CardColors.onColor(argb))
    val line = listOfNotNull(
        card.eventAt?.let { formatDateTime(it) },
        card.venue.takeIf { it.isNotBlank() },
        if (stackCount > 1) plural(R.plurals.pl_tickets, stackCount) else null,
    ).joinToString(" · ")
    val density = LocalDensity.current
    val shape = remember(density) { with(density) { TicketShape(20.dp.toPx(), null, 9.dp.toPx(), centered = true) } }
    val days = card.eventAt?.let { daysUntil(it) }
    Row(
        modifier.fillMaxWidth().shadow(8.dp, shape, ambientColor = bg, spotColor = bg)
            .clip(shape)
            .background(Brush.linearGradient(listOf(lerp(bg, Color.White, 0.10f), bg, lerp(bg, Color.Black, 0.18f))))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CardSymbol(card, Modifier.size(46.dp), CircleShape, lerp(bg, Color.White, 0.18f), 9.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(card.displayName, style = MaterialTheme.typography.titleMedium, color = fg, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.8f), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (days != null && days >= 2) {
            // gestrichelte Abrisslinie, dann großer Countdown
            Box(
                Modifier.padding(horizontal = 12.dp).width(1.dp).height(44.dp).drawBehind {
                    drawLine(
                        fg.copy(alpha = 0.35f), androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(0f, size.height), 1.dp.toPx(),
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                    )
                },
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(days.toString(), style = MaterialTheme.typography.headlineSmall, color = fg)
                Text(plural(R.plurals.pl_days_unit, days), style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.8f))
            }
        } else if (badge != null) Text(
            badge, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1,
            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(fg.copy(alpha = 0.16f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Favoriten als waagerecht wischbare Mini-Karten. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun FavoriteStrip(cards: List<Card>, onClick: (Card) -> Unit, onLongClick: (Card) -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        items(cards.size, key = { cards[it].id }) { i ->
            val c = cards[i]
            val argb = CardColors.of(c)
            val bg = Color(argb)
            val fg = Color(CardColors.onColor(argb))
            val shape = RoundedCornerShape(14.dp)
            val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val pressed by press.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(stiffness = 600f), label = "favPress")
            Column(
                Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
                    .size(width = 148.dp, height = 92.dp)
                    .shadow(5.dp, shape, ambientColor = bg, spotColor = bg).clip(shape)
                    .background(Brush.linearGradient(listOf(lerp(bg, Color.White, 0.12f), bg, lerp(bg, Color.Black, 0.15f))))
                    .drawWithContent {
                        drawContent()
                        drawOutline(
                            shape.createOutline(size, layoutDirection, this),
                            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent), endY = 50f),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                        )
                    }
                    .combinedClickable(
                        interactionSource = press, indication = null,
                        onClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onClick(c) },
                        onLongClick = { onLongClick(c) },
                    )
                    .padding(10.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardSymbol(c, Modifier.size(28.dp), CircleShape, lerp(bg, Color.White, 0.2f), 5.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(c.displayName, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Text(
                    if (!c.locked && c.number.length >= 4) "•••• " + c.number.takeLast(4) else Categories.label(c.category),
                    style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.8f), maxLines = 1,
                )
            }
        }
    }
}

/** Kartenzeile im Stil einer Wallet-Liste: Symbol, Name, zweite Zeile, rechts Stern bzw. Countdown. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun CardRow(
    card: Card, style: Char, onClick: () -> Unit, modifier: Modifier, stackCount: Int, onLongClick: (() -> Unit)?, badge: String?, pos: Int,
    bons: Sanifair.Summary?,
) {
    val color = Color(CardColors.of(card))
    val subtitle = bons?.subtitle ?: rowSubtitle(card, stackCount)
    val r = 20.dp
    val shape = RoundedCornerShape(
        topStart = if (pos and 1 != 0) r else 0.dp, topEnd = if (pos and 1 != 0) r else 0.dp,
        bottomStart = if (pos and 2 != 0) r else 0.dp, bottomEnd = if (pos and 2 != 0) r else 0.dp,
    )
    val divider = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val last = pos and 2 != 0
    val first = pos and 1 != 0
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, spring(stiffness = 600f), label = "press")
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val bg by animateColorAsState(if (pressed) MaterialTheme.colorScheme.surfaceContainerHighest else base, label = "pressBg")
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(base)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(if (pressed) RoundedCornerShape(14.dp) else shape)
            .background(bg)
            .drawBehind {
                if (!last) drawLine(divider, androidx.compose.ui.geometry.Offset(76.dp.toPx(), size.height - 0.5f), androidx.compose.ui.geometry.Offset(size.width - 16.dp.toPx(), size.height - 0.5f), 1f)
                // Farbkante der Karte am linken Rand
                val inset = 10.dp.toPx()
                drawRoundRect(
                    color, androidx.compose.ui.geometry.Offset(0f, if (first) inset else 0f),
                    androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height - (if (first) inset else 0f) - (if (last) inset else 0f)),
                    androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()),
                )
            }
            .combinedClickable(
                interactionSource = press, indication = null,
                onClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onClick() },
                onLongClick = onLongClick,
            )
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (style) {
            'C' -> CardSymbol(card, Modifier.size(width = 58.dp, height = 38.dp), RoundedCornerShape(7.dp), color, 5.dp)
            'B' -> CardSymbol(
                card, Modifier.size(46.dp).border(3.dp, color, CircleShape).padding(5.dp), CircleShape, color, 6.dp,
            )
            else -> CardSymbol(card, Modifier.size(46.dp), CircleShape, color, 9.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(card.displayName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(
                subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        if (bons?.warning != null) {
            Text(
                bons.warning, style = MaterialTheme.typography.labelMedium, maxLines = 1, color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        } else if (style == 'B' && badge != null) {
            Text(
                badge, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        } else {
            // Nur Favoriten tragen einen Stern; umschalten über langes Drücken
            if (card.favorite) Icon(
                Icons.Default.Star, contentDescription = str(R.string.favorite),
                tint = Color(0xFFE8B84A), modifier = Modifier.padding(start = 8.dp).size(20.dp),
            )
        }
    }
}
