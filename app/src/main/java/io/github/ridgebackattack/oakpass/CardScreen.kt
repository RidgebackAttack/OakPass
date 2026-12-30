package io.github.ridgebackattack.oakpass

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.nfc.NfcAdapter
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LayersClear
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import java.io.File

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardScreen(nav: NavHostController, routeId: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx) }
    val all by CardStore.all.collectAsStateWithLifecycle()
    // Im Stapel wechselt die Ansicht das Ticket selbst (mit Blätter-Animation) statt neu zu navigieren
    var id by rememberSaveable(routeId) { mutableStateOf(routeId) }
    var forward by remember { mutableStateOf(true) }
    val card = all.firstOrNull { it.id == id && !it.deleted }
    if (card == null) {
        // Gelöscht (auch über Sync): einmal zurück – nur wenn diese Karte noch oben liegt
        LaunchedEffect(Unit) {
            val top = nav.currentBackStackEntry
            if (top?.destination?.route == "card/{id}" && top.arguments?.getString("id") == routeId) nav.popBackStack()
        }
        return
    }
    val pass = remember(card.pass) { PassCache.get(ctx, card.pass) }
    var menu by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDeleteStack by remember { mutableStateOf(false) }
    var shareSheet by remember { mutableStateOf(false) }
    var showPin by remember { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    var flipped by rememberSaveable(id) { mutableStateOf(false) }
    var stackPicker by remember { mutableStateOf(false) }
    var balanceDialog by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val members = stackOf(card, all)
    val rename: ((Card, String) -> Unit)? = if (Sanifair.isBon(card)) null else { m, name -> CardStore.save(m.copy(ticketName = name)) }

    // Geschützte Karte: erst nach Fingerabdruck bzw. Bildschirmsperre zeigen
    var unlocked by remember(id) { mutableStateOf(!card.locked || CardLock.isOpen(id)) }
    val activity = remember { ctx.findActivity() as? androidx.fragment.app.FragmentActivity }
    fun requestUnlock() {
        val a = activity
        if (a == null) unlocked = true else Auth.prompt(a, card.displayName) { CardLock.open(id); unlocked = true }
    }
    LaunchedEffect(id, card.locked) { if (!card.locked) unlocked = true else if (!unlocked) requestUnlock() }

    LaunchedEffect(id) { prefs.recordUse(id) }
    if (unlocked) ShowingCard(prefs)

    OakBackground(Color(pass?.background ?: CardColors.of(card))) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent,
                ),
                title = { Text(card.displayName, maxLines = 1) },
                navigationIcon = { BackButton(nav) },
                actions = {
                    if (!unlocked) return@TopAppBar
                    IconButton(onClick = { CardStore.save(card.copy(favorite = !card.favorite)) }) {
                        Icon(
                            if (card.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = str(R.string.favorite),
                        )
                    }
                    IconButton(onClick = { nav.navigate("edit/${card.id}") }) { Icon(Icons.Default.Edit, contentDescription = str(R.string.edit)) }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = str(R.string.more)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(str(R.string.share)) }, leadingIcon = { Icon(Icons.Default.Share, null) },
                            onClick = { menu = false; shareSheet = true },
                        )
                        if (card.eventAt != null) DropdownMenuItem(
                            text = { Text(str(R.string.calendar_add)) }, leadingIcon = { Icon(Icons.Default.Event, null) },
                            onClick = { menu = false; TicketShare.addToCalendar(ctx, card, members) },
                        )
                        DropdownMenuItem(
                            text = { Text(str(R.string.pin_home)) }, leadingIcon = { Icon(Icons.Default.AddToHomeScreen, null) },
                            onClick = {
                                menu = false
                                if (!Shortcuts.pin(ctx, card)) scope.launch { snackbar.showSnackbar(str(R.string.pin_unsupported)) }
                            },
                        )
                        if (card.format != Barcodes.NONE && card.number.isNotEmpty() && !card.locked) {
                            val pinned = LockTicket.isPinned(ctx, card.id)
                            DropdownMenuItem(
                                text = { Text(str(if (pinned) R.string.lock_unpin else R.string.lock_pin)) },
                                leadingIcon = { Icon(Icons.Default.ScreenLockPortrait, null) },
                                onClick = {
                                    menu = false
                                    if (pinned) LockTicket.unpin(ctx, card.id)
                                    else if (!Notifications.allowed(ctx)) scope.launch { snackbar.showSnackbar(str(R.string.notif_blocked)) }
                                    else {
                                        LockTicket.pin(ctx, card)
                                        scope.launch { snackbar.showSnackbar(str(R.string.lock_pinned_done)) }
                                    }
                                },
                            )
                        }
                        if (pass?.canUpdate == true) DropdownMenuItem(
                            text = { Text(str(R.string.update_pass)) }, leadingIcon = { Icon(Icons.Default.Refresh, null) },
                            onClick = {
                                menu = false
                                scope.launch {
                                    updating = true
                                    val r = PassUpdater.update(ctx, card)
                                    updating = false
                                    snackbar.showSnackbar(
                                        str(
                                            when (r) {
                                                PassUpdater.Result.UPDATED -> R.string.update_done
                                                PassUpdater.Result.UNCHANGED -> R.string.update_unchanged
                                                else -> R.string.update_failed
                                            }
                                        )
                                    )
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(str(R.string.stack_with)) }, leadingIcon = { Icon(Icons.Default.Layers, null) },
                            onClick = { menu = false; stackPicker = true },
                        )
                        if (card.stack.isNotBlank()) DropdownMenuItem(
                            text = { Text(str(R.string.stack_leave)) }, leadingIcon = { Icon(Icons.Default.LayersClear, null) },
                            onClick = { menu = false; CardStore.save(card.copy(stack = "")) },
                        )
                        if (members.size > 1) DropdownMenuItem(
                            text = { Text(str(R.string.stack_delete)) }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { menu = false; confirmDeleteStack = true },
                        )
                        DropdownMenuItem(
                            text = { Text(str(if (card.archived) R.string.unarchive else R.string.do_archive)) },
                            leadingIcon = { Icon(if (card.archived) Icons.Default.Unarchive else Icons.Default.Archive, null) },
                            onClick = {
                                menu = false
                                CardStore.save(card.copy(archived = !card.archived, redeemedAt = if (card.archived) null else card.redeemedAt))
                                if (!card.archived) nav.popBackStack()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(str(R.string.delete)) }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { menu = false; confirmDelete = true },
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        if (!unlocked) {
            LockedCard(card, Modifier.padding(pad)) { requestUnlock() }
            return@Scaffold
        }
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            val index = members.indexOfFirst { it.id == card.id }
            // Buchseite ab Android 13: seitlich wischen blättert, die Karte dreht man über den Knopf um
            val curl = PageCurl.supported && members.size > 1

            // Eine Seite des Stapels; nur die aktuelle zeigt ggf. ihre Rückseite
            val sideOf: @Composable (String, Boolean) -> Unit = { pid, backSide ->
                val shown = all.firstOrNull { it.id == pid && !it.deleted } ?: card
                val shownPass = remember(shown.pass) { PassCache.get(ctx, shown.pass) }
                if (!backSide) {
                    val i = members.indexOfFirst { it.id == shown.id }
                    CardFront(shown, shownPass, if (members.size > 1 && i >= 0) memberTitle(members, i).substringBefore(" · ") else null) { fullscreen = true }
                } else CardBack(
                    shown, shownPass, showPin,
                    onTogglePin = { showPin = !showPin },
                    onCopy = { v -> copyText(ctx, v); scope.launch { snackbar.showSnackbar(str(R.string.copied)) } },
                    onPhoto = { photo = it },
                    onBalance = { balanceDialog = true },
                )
            }
            val pageOf: @Composable (String) -> Unit = { pid ->
                FlipCard(
                    flipped = if (pid == card.id) flipped else false,
                    onFlip = { flipped = !flipped },
                    front = { sideOf(pid, false) },
                    back = { sideOf(pid, true) },
                    swipeFlip = !curl,
                )
            }

            if (curl) {
                // top = Seite, die gerade umgeblättert wird; under = Seite darunter
                data class Turn(val top: String, val under: String, val forward: Boolean)
                var turning by remember { mutableStateOf<Turn?>(null) }
                var turnT by remember { mutableFloatStateOf(0f) }
                var settling by remember { mutableStateOf(false) }
                var gripY by remember { mutableFloatStateOf(0.75f) }
                val backs = remember { androidx.compose.runtime.mutableStateMapOf<String, ImageBitmap>() }
                val ease = androidx.compose.animation.core.CubicBezierEasing(0.3f, 0.05f, 0.2f, 1f)

                fun settle(t: Turn, done: Boolean) = scope.launch {
                    settling = true
                    // vorwärts fertig → ganz weg (1); rückwärts fertig → ganz flach (0)
                    val target = if (done == t.forward) 1f else 0f
                    val ms = (kotlin.math.abs(target - turnT) * 1300f).toInt().coerceAtLeast(380)
                    androidx.compose.animation.core.animate(turnT, target, animationSpec = tween(ms, easing = ease)) { v, _ -> turnT = v }
                    if (done) {
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        id = if (t.forward) t.under else t.top
                    }
                    turning = null
                    turnT = 0f
                    settling = false
                }
                fun turnTo(targetId: String) {
                    if (turning != null || targetId == card.id) return
                    val ti = members.indexOfFirst { it.id == targetId }
                    if (ti < 0) return
                    val t = if (ti > index) Turn(card.id, targetId, true) else Turn(targetId, card.id, false)
                    gripY = 0.8f
                    turnT = if (t.forward) 0f else 1f
                    turning = t
                    settle(t, true)
                }

                StackBar(members, card.id, onSelect = { other -> turnTo(other.id) }, onRename = rename)

                val gesture = Modifier.pointerInput(card.id, members.size) {
                    var dx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { o -> dx = 0f; gripY = (o.y / size.height).coerceIn(0.05f, 0.95f) },
                        onDragEnd = { if (!settling) turning?.let { t -> settle(t, if (t.forward) turnT > 0.35f else turnT < 0.65f) } },
                        onDragCancel = { if (!settling) turning?.let { t -> settle(t, false) } },
                    ) { change, amount ->
                        change.consume()
                        if (settling) return@detectHorizontalDragGestures
                        dx += amount
                        if (turning == null) {
                            val nt = when {
                                dx < 0 && index < members.size - 1 -> Turn(card.id, members[index + 1].id, true)
                                dx > 0 && index > 0 -> Turn(members[index - 1].id, card.id, false)
                                else -> null
                            }
                            if (nt != null) { turnT = if (nt.forward) 0f else 1f; turning = nt }
                        }
                        val t = turning ?: return@detectHorizontalDragGestures
                        val w = size.width * 0.85f
                        val p = if (t.forward) -dx / w else 1f - dx / w
                        gripY = (change.position.y / size.height).coerceIn(0.05f, 0.95f)
                        turnT = p.coerceIn(0f, 1f)
                    }
                }
                Box(gesture) {
                    // Rückseiten vorab unsichtbar abbilden: aktuelle Seite (andere Seite) und vorige Seite
                    HiddenCapture(Triple(card.id, flipped, card.updatedAt), { backs[card.id] = it }) { sideOf(card.id, !flipped) }
                    members.getOrNull(index - 1)?.let { prev ->
                        HiddenCapture(Pair(prev.id, prev.updatedAt), { backs[prev.id] = it }) { sideOf(prev.id, true) }
                    }
                    val t = turning
                    val ids = if (t == null) listOf(card.id) else listOf(t.under, t.top)
                    ids.forEach { pid ->
                        androidx.compose.runtime.key(pid) {
                            val isTop = t != null && pid == t.top
                            Box(if (isTop) Modifier.pageCurl({ PageCurl.Frame(turnT, gripY) }, backs[pid]) else Modifier) {
                                pageOf(pid)
                            }
                        }
                    }
                }
            } else {
            if (members.size > 1) StackBar(members, card.id, onSelect = { other ->
                forward = members.indexOfFirst { it.id == other.id } > members.indexOfFirst { it.id == card.id }
                id = other.id
            }, onRename = rename)
            fun go(step: Int) {
                val target = members.getOrNull(index + step) ?: return
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                forward = step > 0
                id = target.id
            }
            // Im Stapel: auf dem Ticket nach oben wischen = nächstes, nach unten = voriges
            // Das Ticket folgt beim Wischen dem Finger (gebremst) und federt danach weich zurück
            val drag = remember { androidx.compose.animation.core.Animatable(0f) }
            val swipe = if (members.size > 1) Modifier.pointerInput(card.id, members.size) {
                var dy = 0f
                var armed = false
                val limit = 56.dp.toPx()
                fun settle() = scope.launch {
                    drag.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 260f))
                }
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f; armed = false },
                    onDragEnd = {
                        if (dy < -limit) go(1) else if (dy > limit) go(-1)
                        settle()
                    },
                    onDragCancel = { settle() },
                ) { change, amount ->
                    dy += amount
                    change.consume()
                    val hasNext = if (dy < 0) index < members.size - 1 else index > 0
                    // ohne Nachbarn nur leichter Gummiband-Effekt
                    val pull = if (hasNext) dy * 0.45f else dy * 0.15f
                    scope.launch { drag.snapTo(pull) }
                    val past = hasNext && kotlin.math.abs(dy) > limit
                    if (past != armed) {
                        armed = past
                        if (past) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    }
                }
            } else Modifier
            Box(swipe.graphicsLayer {
                val h = size.height.coerceAtLeast(1f)
                translationY = drag.value
                rotationX = (drag.value / h) * 14f
                cameraDistance = 16f * density
                val s = 1f - kotlin.math.abs(drag.value / h) * 0.06f
                scaleX = s; scaleY = s
            }) {
            PageFlip(card.id, forward) { shownId -> pageOf(shownId) }
            }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    str(if (flipped) R.string.flip_hint_back else if (members.size > 1) (if (PageCurl.supported) R.string.flip_hint_turn else R.string.flip_hint_stack) else R.string.flip_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { flipped = !flipped }) {
                    Icon(if (flipped) Icons.Default.FlipToFront else Icons.Default.FlipToBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str(if (flipped) R.string.front_side else R.string.back_side))
                }
            }
            if (updating) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())

            if (card.stampGoal > 0) StampControls(card) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
            if (card.redeemedAt != null) {
                Text(str(R.string.redeemed_at, formatDateTime(card.redeemedAt)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
            } else if (!card.archived && Sanifair.isBon(card)) {
                // Bon an der Kasse: einlösen und gleich den nächsten zeigen, versehentliches Tippen lässt sich zurücknehmen
                val next = members.firstOrNull { it.id != card.id }
                Button(
                    onClick = {
                        LockTicket.hideNearby(ctx, Sanifair.STACK)
                        if (next != null) id = next.id
                        CardStore.save(card.copy(redeemedAt = now(), archived = true))
                        if (next == null) {
                            MainActivity.messages.value = str(R.string.redeemed_done)
                            nav.popBackStack()
                        } else scope.launch {
                            val r = snackbar.showSnackbar(str(R.string.redeemed_done), str(R.string.undo), duration = SnackbarDuration.Short)
                            if (r == SnackbarResult.ActionPerformed) {
                                CardStore.save(card)
                                id = card.id
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.TaskAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(str(if (next != null) R.string.bon_redeem_next else R.string.redeem))
                }
            } else if (!card.archived && (card.category == Categories.COUPON || card.category == Categories.GIFTCARD)) {
                OutlinedButton(
                    onClick = {
                        CardStore.save(card.copy(redeemedAt = now(), archived = true))
                        MainActivity.messages.value = str(R.string.redeemed_done)
                        nav.popBackStack()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.TaskAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(str(R.string.redeem))
                }
            }

            if (card.doc != null && FileStore.exists(ctx, card.doc)) {
                OutlinedButton(onClick = { openFile(ctx, card.doc) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(str(R.string.open_original))
                }
            }

            val meta = listOfNotNull(
                card.issuer.takeIf { it.isNotBlank() }?.let { str(R.string.issuer) + ": " + it },
                Categories.label(card.category),
                if (card.format != Barcodes.NONE) Barcodes.label(card.format) else null,
                str(R.string.changed_at, formatShort(card.updatedAt)),
            )
            Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
        }
    }
    }

    if (fullscreen) BarcodeFullscreen(members.filter { it.format != Barcodes.NONE && it.number.isNotEmpty() }.ifEmpty { listOf(card) }, card.id) { fullscreen = false }
    if (stackPicker) StackPicker(card, all) { target ->
        stackPicker = false
        if (target != null) {
            val key = target.stack.ifBlank { card.stack }.ifBlank { "s:" + java.util.UUID.randomUUID().toString() }
            CardStore.save(card.copy(stack = key))
            if (target.stack != key) CardStore.save(target.copy(stack = key))
        }
    }
    if (balanceDialog) BalanceDialog(card, onDismiss = { balanceDialog = false }) { balance, change ->
        balanceDialog = false
        CardStore.save(card.copy(balance = balance, balanceLog = (listOf(BalanceEntry(now(), balance, change)) + card.balanceLog).take(50)))
    }
    photo?.let { PhotoFullscreen(it) { photo = null } }
    if (shareSheet) ShareSheet(card, members) { shareSheet = false }
    if (confirmDeleteStack) ConfirmDialog(
        str(R.string.stack_delete), plural(R.plurals.pl_stack_delete_text, members.size), str(R.string.delete),
        onConfirm = { CardStore.deleteMany(CardStore.stackMembers(card).map { it.id }) },
        onDismiss = { confirmDeleteStack = false },
    )
    if (confirmDelete) ConfirmDialog(
        str(R.string.delete_title), str(R.string.delete_text, card.displayName), str(R.string.delete),
        onConfirm = { CardStore.delete(card.id) },
        onDismiss = { confirmDelete = false },
    )
}

/** Karte mit Vorder- und Rückseite: zur Seite wischen oder Knopf dreht sie um. */
@Composable
private fun FlipCard(flipped: Boolean, onFlip: () -> Unit, front: @Composable () -> Unit, back: @Composable () -> Unit, swipeFlip: Boolean = true) {
    val rotation by animateFloatAsState(
        if (flipped) 180f else 0f, animationSpec = tween(560, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "flip",
    )
    val density = LocalDensity.current.density
    var drag by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                rotationY = rotation
                cameraDistance = 12f * density
                // Beim Umdrehen kurz etwas kleiner – wirkt, als hebe man die Karte an
                val lift = 1f - 0.08f * kotlin.math.sin(Math.toRadians(rotation.toDouble())).toFloat()
                scaleX = lift; scaleY = lift
            }
            .then(if (!swipeFlip) Modifier else Modifier.pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = { if (abs(drag) > 60 * density) onFlip() },
                ) { change, amount -> drag += amount; change.consume() }
            }),
    ) {
        if (rotation <= 90f) front()
        else Box(Modifier.graphicsLayer { rotationY = 180f }) { back() }
    }
}

/** Rückseite: Nummer, Guthaben, Gültigkeit, PIN, Notizen, Fotos, Orte und die Rückseite des Tickets. */
@Composable
private fun CardBack(
    card: Card, pass: Pass?, showPin: Boolean, onTogglePin: () -> Unit, onCopy: (String) -> Unit, onPhoto: (String) -> Unit,
    onBalance: () -> Unit,
) {
    val ctx = LocalContext.current
    val bg = Color(pass?.background ?: CardColors.of(card))
    val fg = Color(pass?.foreground ?: CardColors.onColor(pass?.background ?: CardColors.of(card)))
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(2.dp, bg, shape),
    ) {
        Row(Modifier.fillMaxWidth().background(bg).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(card.displayName, color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(categoryIcon(card), contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val details = buildList {
                // Eigene Angaben zuerst (z. B. Spendernummer)
                card.infos.filter { it.value.isNotBlank() }.forEach { add(it.label.ifBlank { str(R.string.info_field) } to it.value) }
                if (card.number.isNotBlank() && Barcodes.printable(card.number)) {
                    add((if (card.infos.isNotEmpty()) str(R.string.card_number_barcode) else str(R.string.card_number)) to card.number)
                }
                card.validFrom?.let { add(str(R.string.valid_from) to formatDate(it)) }
                card.expiresAt?.let { add(str(R.string.valid_until) to formatDateTime(it)) }
                if (pass == null) card.eventAt?.let { add(str(R.string.event_time) to formatDateTime(it)) }
                if (card.seat.isNotBlank()) add(str(R.string.seat) to card.seat)
                card.otherCodes.takeIf { it.isNotEmpty() }?.let { codes ->
                    add(str(R.string.alt_codes) to codes.joinToString("\n") { "${it.number} (${Barcodes.label(it.format)})" })
                }
                if (card.group.isNotBlank()) add(str(R.string.group) to card.group)
            }
            details.forEach { (l, v) ->
                DetailRow(l, v, mono = l == str(R.string.card_number) || l == str(R.string.card_number_barcode) || v.any { it.isDigit() } && v.none { it.isLetter() }) { onCopy(v) }
            }
            if (card.balance.isNotBlank() || card.category == Categories.GIFTCARD) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(str(R.string.balance), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(card.balance.ifBlank { "–" }, style = MaterialTheme.typography.bodyLarge)
                    }
                    TextButton(onClick = onBalance) { Text(str(R.string.balance_change)) }
                }
                card.balanceLog.take(5).forEach { e ->
                    Text(
                        formatShort(e.at) + " · " + listOf(e.change, e.balance).filter { it.isNotBlank() }.joinToString(" → "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (card.pin.isNotBlank()) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(str(R.string.pin), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (showPin) card.pin else "••••", style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace))
                    }
                    IconButton(onClick = onTogglePin) {
                        Icon(if (showPin) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = str(R.string.pin_show))
                    }
                }
            }
            if (card.notes.isNotBlank()) {
                Text(str(R.string.notes), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinkText(card.notes)
            }
            val photos = listOfNotNull(card.front, card.back)
            if (photos.isNotEmpty()) {
                Text(str(R.string.section_photos), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    photos.forEach { name ->
                        val img = rememberFileImage(name, 900)
                        if (img != null) Image(
                            img, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).aspectRatio(1.586f).clip(RoundedCornerShape(12.dp)).clickable { onPhoto(name) },
                        )
                    }
                    if (photos.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (card.venueLine.isNotBlank()) {
                Text(str(R.string.venue), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().clickable { TicketShare.openVenue(ctx, card) }.padding(vertical = 4.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        if (card.venue.isNotBlank()) Text(card.venue, style = MaterialTheme.typography.bodyMedium)
                        if (card.venueAddress.isNotBlank()) Text(
                            card.venueAddress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val places = card.places.map { it.label.ifBlank { str(R.string.place_on_map) } to (it.lat to it.lon) } +
                (pass?.locations ?: emptyList()).map { (it.text?.takeIf { t -> t.isNotBlank() } ?: str(R.string.place_on_map)) to (it.lat to it.lon) }
            if (places.isNotEmpty()) {
                Text(str(R.string.places), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                places.forEach { (label, pos) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { openMap(ctx, pos.first, pos.second, label) }.padding(vertical = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            val back = pass?.back ?: emptyList()
            if (back.isNotEmpty()) {
                if (details.isNotEmpty() || card.notes.isNotBlank() || photos.isNotEmpty() || places.isNotEmpty()) HorizontalDivider()
                back.forEach { f ->
                    if (f.label.isNotBlank()) Text(f.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LinkText(f.html ?: f.value)
                }
            }
            if (details.isEmpty() && card.balance.isBlank() && card.pin.isBlank() && card.notes.isBlank() && photos.isEmpty() && places.isEmpty() && back.isEmpty()) {
                Text(str(R.string.back_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Beim Vorzeigen: Bildschirm hell und an, kontaktloses Bezahlen gesperrt (je nach Einstellung). */
@Composable
private fun ShowingCard(prefs: Prefs) {
    val ctx = LocalContext.current
    val activity = remember { ctx.findActivity() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(activity) {
        val window = activity?.window
        val before = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (prefs.maxBrightness) {
                // Sanft auf volle Helligkeit statt schlagartig
                val from = if (before >= 0f) before else 0.5f
                android.animation.ValueAnimator.ofFloat(from, 1f).apply {
                    duration = 450
                    addUpdateListener { a -> window.attributes = window.attributes.apply { screenBrightness = a.animatedValue as Float } }
                    start()
                }
            }
        }
        val nfc = if (prefs.nfcGuard && activity != null) runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() else null
        fun guardOn() {
            if (nfc == null || activity == null) return
            runCatching {
                nfc.enableReaderMode(
                    activity, { },
                    NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
                        NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE or
                        NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,
                    null,
                )
            }
        }
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) guardOn() }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) guardOn()
        onDispose {
            lifecycle.removeObserver(observer)
            if (nfc != null && activity != null) runCatching { nfc.disableReaderMode(activity) }
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                window.attributes = window.attributes.apply { screenBrightness = before }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, mono: Boolean, onCopy: () -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = if (mono) MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge)
        }
        IconButton(onClick = onCopy) { Icon(Icons.Default.ContentCopy, contentDescription = str(R.string.copy)) }
    }
}

/** Text mit anklickbaren Links, Mailadressen und Telefonnummern. */
@Composable
fun LinkText(text: String) {
    val color = MaterialTheme.colorScheme.primary
    val annotated = remember(text, color) {
        val style = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
        val pattern = Regex("""(https?://[^\s<>"]+)|([\w.+-]+@[\w-]+\.[\w.-]+)|((?<![\w/.-])(?:\+|00|0)\d[\d /]{6,}\d(?![\w:-])(?!\.\d))""")
        // Schlichter Text: Adressen, Mails und Telefonnummern als Links
        fun androidx.compose.ui.text.AnnotatedString.Builder.plain(t: String) {
            var last = 0
            for (m in pattern.findAll(t)) {
                append(t.substring(last, m.range.first))
                val v = m.value
                val url = when {
                    m.groups[1] != null -> v
                    m.groups[2] != null -> "mailto:$v"
                    else -> "tel:" + v.filter { it.isDigit() || it == '+' }
                }
                withLink(LinkAnnotation.Url(url, style)) { append(v) }
                last = m.range.last + 1
            }
            append(t.substring(last))
        }
        buildAnnotatedString {
            // HTML-Links des Ausstellers (<a href="…">Text</a>) als echte Links, übriges HTML als Text
            val anchor = Regex("""<a\b[^>]*?href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            var last = 0
            for (m in anchor.findAll(text)) {
                plain(PkPass.htmlSegment(text.substring(last, m.range.first)))
                val href = m.groupValues[1].trim()
                val label = PkPass.htmlToText(m.groupValues[2]).ifBlank { href.substringAfter(':') }
                if (href.startsWith("http", true) || href.startsWith("tel:", true) || href.startsWith("mailto:", true)) {
                    withLink(LinkAnnotation.Url(href, style)) { append(label) }
                } else append(label)
                last = m.range.last + 1
            }
            plain(PkPass.htmlSegment(text.substring(last)).trimEnd())
        }
    }
    Text(annotated, style = MaterialTheme.typography.bodyMedium)
}


fun openFile(ctx: Context, name: String) {
    val f = FileStore.file(ctx, name)
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(FileStore.uri(ctx, f), FileStore.mime(name))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(i) }.onFailure { MainActivity.messages.value = str(R.string.no_app) }
}

fun openMap(ctx: Context, lat: Double, lon: Double, label: String) {
    val uri = android.net.Uri.parse("geo:$lat,$lon?q=$lat,$lon(" + android.net.Uri.encode(label) + ")")
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { MainActivity.messages.value = str(R.string.no_app) }
}

/** Ticket als .pkpass teilen, eigene Karte als Barcode-Bild mit Nummer. */
fun share(ctx: Context, card: Card) {
    val dir = File(ctx.cacheDir, "export").apply { mkdirs() }
    val intent = Intent(Intent.ACTION_SEND).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val safeName = card.displayName.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "OakPass" }
    if (card.pass != null && FileStore.exists(ctx, card.pass)) {
        val copy = File(dir, "$safeName.pkpass")
        FileStore.file(ctx, card.pass).copyTo(copy, overwrite = true)
        intent.setType("application/vnd.apple.pkpass").putExtra(Intent.EXTRA_STREAM, FileStore.uri(ctx, copy))
    } else {
        val text = listOf(card.displayName, card.number.takeIf { Barcodes.printable(it) } ?: "").filter { it.isNotBlank() }.joinToString("\n")
        intent.putExtra(Intent.EXTRA_TEXT, text)
        val bmp = Barcodes.renderScaled(card.number, card.format, card.encoding, 900, 900)
        if (bmp != null) {
            val f = File(dir, "$safeName.png")
            f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            intent.setType("image/png").putExtra(Intent.EXTRA_STREAM, FileStore.uri(ctx, f))
        } else intent.setType("text/plain")
    }
    ctx.startActivity(Intent.createChooser(intent, str(R.string.share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun copyText(ctx: Context, text: String) {
    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(android.content.ClipData.newPlainText("OakPass", text))
}

/**
 * Umblättern im Stapel: vorwärts klappt das alte Ticket nach oben weg und gibt das neue frei,
 * rückwärts klappt das vorige Ticket von oben herunter.
 */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
private fun PageFlip(key: String, forward: Boolean, content: @Composable (String) -> Unit) {
    androidx.compose.animation.AnimatedContent(
        targetState = key,
        transitionSpec = {
            androidx.compose.animation.ContentTransform(
                androidx.compose.animation.fadeIn(tween(1)),
                androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished,
                targetContentZIndex = if (forward) -1f else 1f,
                sizeTransform = androidx.compose.animation.SizeTransform(clip = false),
            )
        },
        label = "page",
    ) { target ->
        val exiting = transition.targetState == androidx.compose.animation.EnterExitState.PostExit
        // 0 = liegt flach und sichtbar, 1 = weggeklappt bzw. noch nicht da
        val p by transition.animateFloat(
            transitionSpec = { tween(640, easing = androidx.compose.animation.core.CubicBezierEasing(0.33f, 0f, 0.15f, 1f)) }, label = "flip",
        ) { s -> if (s == androidx.compose.animation.EnterExitState.Visible) 0f else 1f }
        val density = LocalDensity.current.density
        Box(
            Modifier.graphicsLayer {
                cameraDistance = 16f * density
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                val flips = (forward && exiting) || (!forward && !exiting)
                // weiche Kurve für die Deckkraft, damit nichts „aufblitzt“
                val fade = p * p * (3f - 2f * p)
                if (flips) {
                    // Blatt hebt sich und klappt um die Oberkante nach oben weg bzw. von oben herunter
                    rotationX = -78f * p
                    translationY = -28f * density * p
                    alpha = 1f - fade
                } else {
                    // Blatt darunter: kommt sanft aus der Tiefe bzw. sinkt zurück
                    val s = 1f - 0.05f * p
                    scaleX = s; scaleY = s
                    translationY = 14f * density * p
                    alpha = 1f - 0.65f * fade
                }
            },
        ) { content(target) }
    }
}
