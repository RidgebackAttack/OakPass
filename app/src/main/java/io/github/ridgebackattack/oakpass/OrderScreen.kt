package io.github.ridgebackattack.oakpass

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation.NavHostController

private val ROW = 64.dp
private val GAP = 8.dp

/** Eigene Reihenfolge: Karten am Griff ziehen oder mit den Pfeilen verschieben. Stapel bewegen sich als Ganzes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val start = remember { orderedForEditing(CardStore.all.value) }
    val items = remember { mutableStateListOf<Pair<Card, Int>>().apply { addAll(start) } }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val step = with(LocalDensity.current) { (ROW + GAP).toPx() }

    fun move(from: Int, to: Int) {
        if (from == to || from !in items.indices || to !in items.indices) return
        items.add(to, items.removeAt(from))
    }

    fun save() {
        val all = CardStore.all.value.filter { !it.deleted }
        val changes = mutableListOf<Card>()
        items.forEachIndexed { i, (rep, _) ->
            val order = (i + 1).toLong()
            val members = if (rep.stack.isBlank()) all.filter { it.id == rep.id } else all.filter { it.stack == rep.stack }
            members.filter { it.order != order }.forEach { changes += it.copy(order = order) }
        }
        CardStore.saveAll(changes)
        prefs.sortMode = "custom"
        nav.popBackStack()
    }

    OakBackground() {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.order_title)) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str(R.string.back)) }
                },
                actions = {
                    IconButton(onClick = {
                        val sorted = items.sortedBy { it.first.displayName.lowercase() }
                        items.clear(); items.addAll(sorted)
                    }) { Icon(Icons.Default.SortByAlpha, contentDescription = str(R.string.sort_name)) }
                    TextButton(onClick = { save() }) {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(str(R.string.save))
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            Text(
                str(R.string.order_info), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp),
            )
            items.forEachIndexed { index, (card, count) ->
                key(card.id) {
                    val active = dragging == card.id
                    OrderRow(
                        card, count,
                        modifier = Modifier
                            .zIndex(if (active) 1f else 0f)
                            .graphicsLayer { translationY = if (active) offset else 0f }
                            .then(if (active) Modifier.shadow(8.dp, RoundedCornerShape(16.dp)) else Modifier),
                        canUp = index > 0, canDown = index < items.lastIndex,
                        onUp = { move(index, index - 1) }, onDown = { move(index, index + 1) },
                        handle = Modifier.pointerInput(card.id) {
                            detectVerticalDragGestures(
                                onDragStart = { dragging = card.id; offset = 0f },
                                onDragEnd = { dragging = null; offset = 0f },
                                onDragCancel = { dragging = null; offset = 0f },
                            ) { change, dy ->
                                change.consume()
                                offset += dy
                                val i = items.indexOfFirst { it.first.id == card.id }
                                if (offset > step / 2 && i < items.lastIndex) { move(i, i + 1); offset -= step }
                                else if (offset < -step / 2 && i > 0) { move(i, i - 1); offset += step }
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    }
}

@Composable
private fun OrderRow(
    card: Card, count: Int, modifier: Modifier, canUp: Boolean, canDown: Boolean,
    onUp: () -> Unit, onDown: () -> Unit, handle: Modifier,
) {
    val bg = Color(CardColors.of(card))
    val fg = Color(CardColors.onColor(CardColors.of(card)))
    Row(
        modifier.fillMaxWidth().height(ROW).clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            LogoBox(card.logo, 32.dp) { Icon(categoryIcon(card), contentDescription = null, tint = fg, modifier = Modifier.size(20.dp)) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(card.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(
                card.issuer.takeIf { it.isNotBlank() && it != card.displayName },
                if (count > 1) str(R.string.stack_badge, count) else null,
            ).joinToString(" · ")
            if (sub.isNotEmpty()) Text(
                sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onUp, enabled = canUp) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = str(R.string.order_up)) }
        IconButton(onClick = onDown, enabled = canDown) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = str(R.string.order_down)) }
        Box(handle.size(48.dp, ROW), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.DragHandle, contentDescription = str(R.string.order_drag), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Aktive Karten als Stapel-Vertreter in der gespeicherten Reihenfolge; ohne Reihenfolge alphabetisch dahinter. */
internal fun orderedForEditing(all: List<Card>): List<Pair<Card, Int>> =
    collapseStacks(
        all.filter { !it.deleted && !it.archived }
            .sortedWith(compareBy<Card> { if (it.order > 0) it.order else Long.MAX_VALUE }.thenBy { it.displayName.lowercase() }.thenBy { it.id })
    )
