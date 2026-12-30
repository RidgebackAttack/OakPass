package io.github.ridgebackattack.oakpass

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.RoundingMode

/** Guthaben rechnen: Zahl aus „37,50 €“ lesen, Betrag abziehen/aufladen, in derselben Schreibweise zurückgeben. */
object Money {
    private val number = Regex("""[-+]?(?:\d{1,3}(?:[ .,\u00A0]\d{3})+(?:[.,]\d+)?|\d+(?:[.,]\d+)?)""")

    /** [comma]: Dezimalkomma; [group]: Tausendertrennzeichen (falls im Original); [scale]: Nachkommastellen im Original. */
    data class Parsed(val value: BigDecimal, val prefix: String, val suffix: String, val comma: Boolean, val group: Char? = null, val scale: Int = 0)

    /** [defaultComma]: Schreibweise, wenn das Guthaben keine Nachkommastellen hat (Deutsch/Dänisch: Komma). */
    fun parse(s: String, defaultComma: Boolean = true): Parsed? {
        val m = number.find(s) ?: return null
        val n = interpret(m.value, defaultComma) ?: return null
        return Parsed(n.value, s.substring(0, m.range.first), s.substring(m.range.last + 1), n.comma, n.group, n.value.scale().coerceAtLeast(0))
    }

    /** Eingabe wie „12,50“, „12.5“ oder „1.000“ → Betrag (immer positiv). */
    fun amount(s: String, defaultComma: Boolean = true): BigDecimal? {
        val t = s.trim().replace("€", "").replace("kr.", "").replace("kr", "").replace("$", "").trim()
        val m = number.matchEntire(t) ?: return null
        return interpret(m.value, defaultComma)?.value?.abs()?.takeIf { it.signum() > 0 }
    }

    private class Num(val value: BigDecimal, val comma: Boolean, val group: Char?)

    /** Welches Zeichen ist Dezimal-, welches Tausendertrennzeichen? Beide vorhanden: das letzte ist dezimal. */
    private fun interpret(raw: String, defaultComma: Boolean): Num? {
        val sign = if (raw.startsWith("-")) "-" else ""
        val body = raw.trimStart('-', '+')
        val seps = body.filter { it == '.' || it == ',' }
        var group: Char? = body.firstOrNull { it == ' ' || it == '\u00A0' }
        val decimal: Char? = when {
            seps.isEmpty() -> null
            seps.toSet().size == 2 -> seps.last()
            seps.length > 1 -> null // 1.234.567
            else -> {
                val c = seps[0]
                val after = body.length - body.lastIndexOf(c) - 1
                val before = body.substring(0, body.indexOf(c)).filter { it.isDigit() }.length
                // „1.234“ ist auf Deutsch tausend­zweihundert…, „1,234“ auf Englisch – sonst Dezimalzeichen
                if (after == 3 && before in 1..3 && group == null && (c == ',') != defaultComma) null else c
            }
        }
        if (decimal == null && seps.isNotEmpty()) group = seps[0]
        else if (decimal != null) seps.firstOrNull { it != decimal }?.let { group = it }
        val digits = buildString {
            for (ch in body) when {
                ch.isDigit() -> append(ch)
                ch == decimal -> append('.')
            }
        }
        val v = (sign + digits).toBigDecimalOrNull() ?: return null
        return Num(v, decimal?.let { it == ',' } ?: defaultComma, group)
    }

    fun format(p: Parsed, v: BigDecimal): String {
        val scale = maxOf(p.scale, v.stripTrailingZeros().scale().coerceAtLeast(0)).coerceAtMost(4)
        return p.prefix + plain(v, scale, p.comma, p.group) + p.suffix
    }

    fun formatChange(p: Parsed?, delta: BigDecimal): String {
        val scale = maxOf(p?.scale ?: 0, delta.stripTrailingZeros().scale().coerceAtLeast(0)).coerceAtMost(4)
        return (if (delta.signum() < 0) "−" else "+") + plain(delta.abs(), scale, p?.comma != false, p?.group)
    }

    private fun plain(v: BigDecimal, scale: Int, comma: Boolean, group: Char?): String {
        val text = v.setScale(scale, RoundingMode.HALF_UP).toPlainString()
        val neg = text.startsWith("-")
        val (int, frac) = text.removePrefix("-").split('.').let { it[0] to it.getOrNull(1) }
        val grouped = if (group != null) int.reversed().chunked(3).joinToString(group.toString()).reversed() else int
        return (if (neg) "-" else "") + grouped + (frac?.let { (if (comma) "," else ".") + it } ?: "")
    }
}

/** Platzhalter für eine geschützte Karte, bis sie entsperrt ist. */
@Composable
fun LockedCard(card: Card, modifier: Modifier, onUnlock: () -> Unit) {
    val bg = Color(CardColors.of(card))
    val fg = Color(CardColors.onColor(CardColors.of(card)))
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.586f).clip(RoundedCornerShape(22.dp)).background(bg).clickable(onClick = onUnlock),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = fg, modifier = Modifier.size(40.dp))
                Text(card.displayName, color = fg, style = MaterialTheme.typography.titleLarge)
                Text(str(R.string.card_locked_hint), color = fg.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Lock, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(str(R.string.unlock))
        }
    }
}

/** „Ticket 2“ bzw. „Karte 2“ für eine Karte im Stapel. */
fun memberName(members: List<Card>, index: Int): String =
    members.getOrNull(index)?.let { if (Sanifair.isBon(it)) it.balance else it.ticketName }?.trim()?.takeIf { it.isNotEmpty() }
        ?: str(if (members.all { Categories.isTicket(it.category) }) R.string.stack_ticket_n else R.string.stack_card_n, index + 1)

/** „Ticket 2 von 5“ (mit Sitzplatz, falls bekannt). */
fun memberTitle(members: List<Card>, index: Int): String {
    val t = str(
        if (members.all { Categories.isTicket(it.category) }) R.string.stack_ticket_of else R.string.stack_card_of,
        index + 1, members.size,
    )
    val seat = members.getOrNull(index)?.seat.orEmpty()
    val name = members.getOrNull(index)?.ticketName?.trim().orEmpty()
    return listOf(name, t, seat).filter { it.isNotBlank() }.joinToString(" · ")
}

/** Auswahl über einer Karte im Stapel: je Ticket ein Feld mit Nummer und Sitzplatz. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun StackBar(members: List<Card>, current: String, onSelect: (Card) -> Unit, onRename: ((Card, String) -> Unit)? = null) {
    var renaming by remember { mutableStateOf<Card?>(null) }
    val tickets = members.all { Categories.isTicket(it.category) }
    val scroll = rememberScrollState()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            when {
                members.all { Sanifair.isBon(it) } -> Sanifair.summary(members).subtitle
                tickets -> plural(R.plurals.pl_tickets, members.size)
                else -> str(R.string.stack_count, members.size)
            } +
                (if (onRename != null) " · " + str(R.string.ticket_rename_hint) else ""),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            members.forEachIndexed { i, m ->
                val selected = m.id == current
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        if (selected) 2.dp else 1.dp,
                        if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Column(
                        Modifier.combinedClickable(
                            onClick = { if (!selected) onSelect(m) },
                            onLongClick = if (onRename != null) ({ renaming = m }) else null,
                        ).padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(memberName(members, i), style = MaterialTheme.typography.labelLarge)
                        val detail = if (Sanifair.isBon(m)) m.expiresAt?.let { str(R.string.bon_until, formatDate(it)) }.orEmpty() else m.seat
                        if (detail.isNotBlank()) Text(
                            detail, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        )
                    }
                }
            }
        }
    }
    renaming?.let { m ->
        TicketNameDialog(m.ticketName, onDismiss = { renaming = null }) { name ->
            renaming = null
            onRename?.invoke(m, name)
        }
    }
}

/** Ticket im Stapel benennen, mit Vorschlägen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TicketNameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.ticket_rename)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    text, { text = it }, singleLine = true, label = { Text(str(R.string.ticket_name)) },
                    placeholder = { Text(str(R.string.ticket_name_hint)) }, modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.ticket_adult, R.string.ticket_child, R.string.ticket_reduced).forEach { res ->
                        val v = str(res)
                        androidx.compose.material3.SuggestionChip(onClick = { text = v }, label = { Text(v) })
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onSave(text.trim()) }) { Text(str(R.string.save)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) } },
    )
}

/** Stempel als Punkte (auf der Kartenvorderseite). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StampRow(card: Card, color: Color) {
    if (card.stampGoal <= 0) return
    if (card.stampGoal > 20) {
        Text(str(R.string.stamps_count, card.stamps, card.stampGoal), color = color, style = MaterialTheme.typography.titleMedium)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(card.stampGoal) { i ->
            val full = i < card.stamps
            // Neuer Stempel ploppt kurz auf
            val pop = remember(card.id, i) { androidx.compose.animation.core.Animatable(1f) }
            val was = remember(card.id, i) { androidx.compose.runtime.mutableStateOf(full) }
            androidx.compose.runtime.LaunchedEffect(full) {
                if (full && !was.value) {
                    pop.snapTo(0.3f)
                    pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.35f, stiffness = 500f))
                }
                was.value = full
            }
            Box(
                Modifier.size(18.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape)
                    .then(if (full) Modifier.background(color) else Modifier.border(2.dp, color.copy(alpha = 0.6f), CircleShape)),
            )
        }
    }
}

/** Stempel dazu/weg und Prämie einlösen (unter der Karte). */
@Composable
fun StampControls(card: Card, onMessage: (String) -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(str(R.string.stamps_count, card.stamps, card.stampGoal), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(enabled = card.stamps > 0, onClick = { CardStore.save(card.copy(stamps = card.stamps - 1)) }) {
                    Icon(Icons.Default.Remove, contentDescription = str(R.string.stamp_remove))
                }
                FilledTonalButton(enabled = card.stamps < card.stampGoal, onClick = {
                    val n = card.stamps + 1
                    CardStore.save(card.copy(stamps = n))
                    if (n >= card.stampGoal) onMessage(str(R.string.stamps_full))
                }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str(R.string.stamp_add))
                }
            }
            if (card.stamps >= card.stampGoal) Button(onClick = {
                CardStore.save(card.copy(stamps = 0))
                onMessage(str(R.string.reward_done))
            }, modifier = Modifier.fillMaxWidth()) { Text(str(R.string.reward_redeem)) }
        }
    }
}

/** Andere Karte wählen, mit der diese zu einem Stapel wird. */
@Composable
fun StackPicker(card: Card, all: List<Card>, onPick: (Card?) -> Unit) {
    val others = all.filter { !it.deleted && it.archived == card.archived && it.id != card.id && (card.stack.isBlank() || it.stack != card.stack) }
        .sortedWith(compareByDescending<Card> { Categories.isTicket(it.category) }.thenBy { it.displayName.lowercase() })
    AlertDialog(
        onDismissRequest = { onPick(null) },
        title = { Text(str(R.string.stack_with)) },
        text = {
            if (others.isEmpty()) Text(str(R.string.no_matches))
            else LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(others, key = { it.id }) { o -> CardTile(o, compact = true, onClick = { onPick(o) }) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { onPick(null) }) { Text(str(R.string.cancel)) } },
    )
}

/** Guthaben ändern: Betrag abziehen, aufladen oder neuen Stand eintragen. */
@Composable
fun BalanceDialog(card: Card, onDismiss: () -> Unit, onSave: (balance: String, change: String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val comma = appLocale().language != "en"
    val current = Money.parse(card.balance, comma)
    val amount = Money.amount(input, comma)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.balance_change)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(str(R.string.balance_now, card.balance.ifBlank { "–" }), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    input, { input = it }, label = { Text(str(R.string.balance_amount)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                )
                if (current == null && card.balance.isNotBlank()) Text(str(R.string.balance_no_number), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = current != null && amount != null, onClick = {
                    val v = current!!.value - amount!!
                    onSave(Money.format(current, v), Money.formatChange(current, amount.negate()))
                }) { Text(str(R.string.balance_spend)) }
                TextButton(enabled = current != null && amount != null, onClick = {
                    val v = current!!.value + amount!!
                    onSave(Money.format(current, v), Money.formatChange(current, amount))
                }) { Text(str(R.string.balance_add)) }
                TextButton(enabled = input.isNotBlank(), onClick = {
                    // Neuer Stand: reine Zahl bekommt die Schreibweise des alten Guthabens (z. B. „ €“)
                    val newText = if (current != null && amount != null && input.trim().all { it.isDigit() || it == ',' || it == '.' }) Money.format(current, amount) else input.trim()
                    onSave(newText, "")
                }) { Text(str(R.string.balance_set)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) } },
    )
}

/** Welcher Code einer Karte gerade gezeigt wird (gemeinsam für Karte und Vollbild, nur bis zum Neustart der App). */
object CodeChoice {
    private val selected = androidx.compose.runtime.mutableStateMapOf<String, Int>()

    fun of(card: Card): Int = (selected[card.id] ?: 0).let { if (it in card.codes.indices) it else 0 }

    fun set(card: Card, index: Int) {
        selected[card.id] = index
    }

    /** Kurzname für die Auswahl: Bauart, bei anderer Nummer mit den letzten Ziffern. */
    fun label(card: Card, code: AltCode): String {
        val kind = Barcodes.label(code.format)
        return if (code.number == card.number) kind else "$kind · …" + code.number.takeLast(4)
    }
}

/** Umschalter zwischen den Codes einer Karte (nur bei mehr als einem Code). */
@Composable
fun CodeSwitch(card: Card, dark: Boolean = false, modifier: Modifier = Modifier) {
    val codes = card.codes
    if (codes.size < 2) return
    val current = CodeChoice.of(card)
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        codes.forEachIndexed { i, code ->
            val selected = i == current
            Surface(
                onClick = { CodeChoice.set(card, i) },
                shape = RoundedCornerShape(50),
                color = if (selected) Color(0xFF1B1B1B) else Color.Transparent,
                border = BorderStroke(1.dp, Color(if (dark) 0xFF1B1B1B else 0xFF9E9E9E)),
            ) {
                Text(
                    CodeChoice.label(card, code), color = if (selected) Color.White else Color(0xFF1B1B1B),
                    style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}
