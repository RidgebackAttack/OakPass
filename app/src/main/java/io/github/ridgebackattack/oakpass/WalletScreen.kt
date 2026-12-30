package io.github.ridgebackattack.oakpass

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsPaused
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(nav: NavHostController, archive: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx) }
    val all by CardStore.all.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("all") }
    var sort by remember { mutableStateOf(prefs.sortMode) }
    var listStyle by remember { mutableStateOf(prefs.listStyle) }
    var styleDialog by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var addSheet by remember { mutableStateOf(false) }
    var nfcSheet by remember { mutableStateOf(false) }
    var pauseDialog by remember { mutableStateOf(false) }
    var linkDialog by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var usageTick by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val message by MainActivity.messages.collectAsStateWithLifecycle()

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        MainActivity.messages.value = null
        snackbar.showSnackbar(m)
    }
    // Beim Öffnen: abgelaufene Tickets archivieren, Tickets mit Webdienst gelegentlich aktualisieren
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { Checks.run(ctx) }
            if (prefs.passUpdates && now() - prefs.lastPassCheck > 60 * 60 * 1000L) runCatching { PassUpdater.updateAll(ctx) }
        }
        usageTick++
    }

    // Hier in der Nähe: beim Öffnen und bei jeder Rückkehr in die App live prüfen
    val nearbyNow by StoresNow.suggestions.collectAsStateWithLifecycle()
    // In einem Laden mit genau einer passenden Karte: beim Öffnen gleich die Karte zeigen (einmal je Rückkehr in die App)
    LaunchedEffect(nearbyNow) {
        if (archive || !QuickOpen.armed || !prefs.openNearby) return@LaunchedEffect
        val cards = nearbyNow.map { it.card }.filter { !it.deleted && it.active }.distinctBy { it.stack.ifBlank { "#" + it.id } }
        if (cards.size == 1 && nearbyNow.minOf { it.meters } <= 150) {
            QuickOpen.armed = false
            nav.navigate("card/${cards[0].id}")
        }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !archive) scope.launch { runCatching { StoresNow.check(ctx) } }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { handleImport(ctx, nav, uris, null) }
    }
    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { handleImport(ctx, nav, listOf(uri), "image/*") }
    }

    // Nach dem Prüflauf neu lesen (usageTick), sonst bei jedem Neuzeichnen
    // Listen nur neu berechnen, wenn sich Karten, Suche, Filter oder Sortierung ändern – nicht bei jedem Neuzeichnen
    val usage = remember(usageTick) { prefs.usage() }
    val t = now()
    val base = remember(all, archive) { all.filter { !it.deleted && it.archived == archive } }
    val q = query.trim()
    val matches = remember(base, q, filter) { base.filter { c ->
        (q.isEmpty() || listOf(c.name, c.issuer, c.group, c.ticketName, Categories.label(c.category)).any { it.contains(q, ignoreCase = true) } ||
            (!c.locked && c.notes.contains(q, ignoreCase = true)) ||
            (!c.locked && c.infos.any { it.value.contains(q, ignoreCase = true) || it.label.contains(q, ignoreCase = true) }) ||
            (!c.locked && Barcodes.printable(c.number) && c.number.contains(q, ignoreCase = true))) &&
            when (filter) {
                "all" -> true
                "fav" -> c.favorite
                else -> if (filter.startsWith("g:")) c.group == filter.removePrefix("g:") else c.category == filter
            }
    } }
    // Stapel (z. B. mehrere Tickets einer Buchung) erscheinen als eine Kachel
    val stacks = remember(matches) { matches.groupBy { stackKey(it) } }
    val reps = remember(stacks) {
        stacks.values.map { g ->
            g.filter { (it.eventAt ?: Long.MAX_VALUE) > t - 6 * 3600_000L }.minWithOrNull(stackOrder) ?: g.minWith(stackOrder)
        }
    }
    val counts = remember(stacks) { stacks.mapValues { it.value.size } }
    val favKeys = remember(stacks) { stacks.filterValues { g -> g.any { it.favorite } }.keys }
    val sorted = remember(reps, sort, usage) {
        fun uses(c: Card) = stacks[stackKey(c)].orEmpty().sumOf { usage[it.id]?.count ?: 0 }
        fun last(c: Card) = stacks[stackKey(c)].orEmpty().maxOfOrNull { usage[it.id]?.last ?: 0L } ?: 0L
        when (sort) {
            "name" -> reps.sortedBy { it.displayName.lowercase() }
            "recent" -> reps.sortedByDescending { last(it) }
            "added" -> reps.sortedByDescending { it.createdAt }
            "custom" -> reps.sortedWith(compareBy<Card> { if (it.order > 0) it.order else Long.MAX_VALUE }.thenBy { it.displayName.lowercase() })
            else -> reps.sortedWith(compareByDescending<Card> { uses(it) }.thenBy { it.displayName.lowercase() })
        }
    }
    val sectioned = !archive && filter == "all" && q.isEmpty()
    val upcoming = remember(sorted, sectioned) {
        if (sectioned) sorted.filter { c -> c.eventAt?.let { it > t - 6 * 3600_000L && it < t + 30L * 24 * 3600_000L } == true }
            .sortedBy { it.eventAt } else emptyList()
    }
    // Bei eigener Reihenfolge keine eigene Favoriten-Gruppe – die Liste soll genau so bleiben wie angeordnet
    val favorites = remember(sorted, upcoming, favKeys, sectioned, sort) {
        val up = upcoming.mapTo(HashSet()) { it.id }
        if (sectioned && sort != "custom") sorted.filter { stackKey(it) in favKeys && it.id !in up } else emptyList()
    }
    val rest = remember(sorted, upcoming, favorites) {
        val skip = (upcoming + favorites).mapTo(HashSet()) { it.id }
        sorted.filter { it.id !in skip }
    }
    fun count(c: Card) = counts[stackKey(c)] ?: 1
    val bonSummary = remember(stacks, usageTick) { stacks[Sanifair.STACK]?.takeIf { !archive }?.let { Sanifair.summary(it) } }
    fun bons(c: Card) = if (Sanifair.isBon(c)) bonSummary else null
    // Bereits eingeblendete Kacheln (Animation nur beim ersten Erscheinen)
    val seen = remember { mutableSetOf<String>() }
    // Lange drücken: Optionen für Karte bzw. ganzen Stapel
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var actionCard by remember { mutableStateOf<Card?>(null) }
    var deleteCard by remember { mutableStateOf<Card?>(null) }
    fun longPress(c: Card) {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        actionCard = c
    }
    if (styleDialog) {
        val options = listOf(
            "cards" to R.string.view_large, "compact" to R.string.view_compact,
            "rowA" to R.string.view_row_a, "rowB" to R.string.view_row_b, "rowC" to R.string.view_row_c,
        )
        AlertDialog(
            onDismissRequest = { styleDialog = false },
            title = { Text(str(R.string.view_style)) },
            text = {
                Column {
                    options.forEach { (key, label) ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable { listStyle = key; prefs.listStyle = key; styleDialog = false }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(selected = listStyle == key, onClick = { listStyle = key; prefs.listStyle = key; styleDialog = false })
                            Text(str(label))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { styleDialog = false }) { Text(str(R.string.close)) } },
        )
    }
    actionCard?.let { c ->
        CardActionsSheet(
            c, onDismiss = { actionCard = null },
            onOpen = { nav.navigate("card/${c.id}") }, onEdit = { nav.navigate("edit/${c.id}") },
            onDelete = { deleteCard = c },
        )
    }
    deleteCard?.let { c -> DeleteCardDialog(c) { deleteCard = null } }
    val categories = remember(base) { base.map { it.category }.distinct().sortedBy { Categories.all.indexOf(it) } }
    val groups = remember(base) { base.map { it.group }.filter { it.isNotBlank() }.distinct().sorted() }
    val compact = listStyle == "compact"
    val rowStyle: Char? = when (listStyle) { "rowA" -> 'A'; "rowB" -> 'B'; "rowC" -> 'C'; else -> null }
    // Listen-Darstellungen: Zeilen einer Gruppe hängen zusammen, Abstände nur um Überschriften u. Ä.
    val gap = if (rowStyle != null) 8.dp else 0.dp
    fun pos(i: Int, size: Int) = (if (i == 0) 1 else 0) or (if (i == size - 1) 2 else 0)

    // Kopfzeile: beim Scrollen leicht waldgrün getönt mit feinem Schatten
    val appBarScroll = androidx.compose.material3.TopAppBarDefaults.pinnedScrollBehavior()
    // derivedStateOf: sonst würde jeder Scroll-Schritt die ganze Übersicht neu aufbauen
    val scrolled by remember { androidx.compose.runtime.derivedStateOf { appBarScroll.state.overlappedFraction > 0.01f } }
    val barShadow by androidx.compose.animation.core.animateDpAsState(if (scrolled) 6.dp else 0.dp, label = "barShadow")
    OakBackground() {
    Scaffold(
        containerColor = Color.Transparent,
        modifier = Modifier.nestedScroll(appBarScroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = appBarScroll,
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                    scrolledContainerColor = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary, 0.10f),
                ),
                modifier = Modifier.shadow(barShadow),
                title = {
                    if (searching) {
                        TextField(
                            query, { query = it }, singleLine = true, placeholder = { Text(str(R.string.search_hint)) },
                            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else Text(if (archive) str(R.string.archive) else "OakPass")
                },
                navigationIcon = {
                    if (archive) IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                        Icon(if (searching) Icons.Default.Close else Icons.Default.Search, contentDescription = str(R.string.search))
                    }
                    Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.Default.SwapVert, contentDescription = str(R.string.sort)) }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            listOf(
                                "frequent" to R.string.sort_frequent, "recent" to R.string.sort_recent,
                                "name" to R.string.sort_name, "added" to R.string.sort_added,
                                "custom" to R.string.sort_custom,
                            ).forEach { (k, res) ->
                                DropdownMenuItem(
                                    text = { Text(str(res)) },
                                    leadingIcon = { if (sort == k) Icon(Icons.Default.Check, contentDescription = null) },
                                    onClick = { sort = k; prefs.sortMode = k; sortMenu = false },
                                )
                            }
                            if (sort == "custom" && !archive) {
                                androidx.compose.material3.HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(str(R.string.order_edit)) },
                                    leadingIcon = { Icon(Icons.Default.DragHandle, contentDescription = null) },
                                    onClick = { sortMenu = false; nav.navigate("order") },
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { moreMenu = true }) { Icon(Icons.Default.MoreVert, contentDescription = str(R.string.more)) }
                        DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(str(R.string.view_style)) },
                                leadingIcon = { Icon(Icons.Default.ViewAgenda, contentDescription = null) },
                                onClick = {
                                    styleDialog = true; moreMenu = false
                                },
                            )
                            // Laden-Hinweise pausieren bzw. wieder einschalten
                            if (prefs.nearby) {
                                val paused = prefs.nearbyPaused
                                DropdownMenuItem(
                                    text = { Text(if (paused) str(R.string.nearby_resume, NearbyTile.pausedText(ctx)) else str(R.string.nearby_pause)) },
                                    leadingIcon = { Icon(if (paused) Icons.Default.NotificationsActive else Icons.Default.NotificationsPaused, contentDescription = null) },
                                    onClick = {
                                        moreMenu = false
                                        if (paused) Nearby.resume(ctx) else pauseDialog = true
                                    },
                                )
                            }
                            if (!archive) DropdownMenuItem(
                                text = { Text(str(R.string.archive)) },
                                leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null) },
                                onClick = { moreMenu = false; nav.navigate("archive") },
                            )
                            DropdownMenuItem(
                                text = { Text(str(R.string.settings)) },
                                leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                onClick = { moreMenu = false; nav.navigate("settings") },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (!archive) ExtendedFloatingActionButton(
                onClick = { addSheet = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(str(R.string.add)) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    launch { runCatching { StoresNow.check(ctx, force = true) } }
                    val n = runCatching { PassUpdater.updateAll(ctx) }.getOrDefault(0)
                    val res = if (prefs.configured) SyncManager.sync(ctx) else null
                    refreshing = false
                    snackbar.showSnackbar(
                        listOfNotNull(
                            if (n > 0) plural(R.plurals.pl_updated, n) else null,
                            res?.message,
                        ).joinToString(" · ").ifEmpty { str(R.string.refresh_nothing) }
                    )
                }
            },
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            if (base.isEmpty()) {
                EmptyState(archive) { addSheet = true }
            } else LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(if (rowStyle != null) 0.dp else if (compact) 8.dp else 12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (categories.size + groups.size > 1 || base.any { it.favorite }) item(key = "filters") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = gap)) {
                        val chips = listOf("all" to str(R.string.filter_all)) +
                            (if (base.any { it.favorite }) listOf("fav" to str(R.string.favorites)) else emptyList()) +
                            categories.map { it to Categories.label(it) } +
                            groups.map { "g:$it" to it }
                        items(chips, key = { it.first }) { (k, label) ->
                            FilterChip(selected = filter == k, onClick = { filter = if (filter == k && k != "all") "all" else k }, label = { Text(label) })
                        }
                    }
                }
                val here = if (sectioned) nearbyNow.filter { n -> base.any { it.id == n.card.id } }.distinctBy { stackKey(it.card) } else emptyList()
                if (here.isNotEmpty()) {
                    item(key = "h_near") { SectionTitle(str(R.string.section_nearby), Modifier.padding(bottom = gap), line = true) }
                    items(here, key = { "n" + it.card.id }) { n ->
                        val c = base.first { it.id == n.card.id }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = gap)) {
                            Text(
                                str(R.string.nearby_label, n.label, n.meters), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            CardTile(c, compact, rowStyle = rowStyle, onClick = { nav.navigate("card/${c.id}") }, stackCount = stackOf(c, base).size, onLongClick = { longPress(c) }, bons = bons(c))
                        }
                    }
                }
                if (upcoming.isNotEmpty()) {
                    // Nächstes Ticket groß mit Countdown, weitere Termine darunter
                    val next = upcoming.first()
                    item(key = "h_next") { SectionTitle(str(R.string.section_next), Modifier.padding(top = gap, bottom = gap), line = true) }
                    item(key = "hero" + next.id) {
                        Appear("hero" + next.id, 0, seen, Modifier.animateItem()) {
                            CardTile(
                                next, compact, onClick = { nav.navigate("card/${next.id}") }, stackCount = count(next),
                                onLongClick = { longPress(next) }, badge = next.eventAt?.let { countdown(it) }, hero = true,
                                rowStyle = rowStyle, modifier = Modifier.padding(bottom = gap),
                            )
                        }
                    }
                    if (upcoming.size > 1) {
                        item(key = "h_up") { SectionTitle(str(R.string.section_upcoming), Modifier.padding(top = gap, bottom = gap), count = upcoming.size - 1, line = true) }
                        itemsIndexed(upcoming.drop(1), key = { _, c -> "u" + c.id }) { i, c ->
                            Appear("u" + c.id, i + 1, seen, Modifier.animateItem()) {
                                CardTile(
                                    c, compact, rowStyle = rowStyle, onClick = { nav.navigate("card/${c.id}") }, stackCount = count(c),
                                    onLongClick = { longPress(c) }, badge = c.eventAt?.let { countdown(it) },
                                    pos = pos(i, upcoming.size - 1),
                                )
                            }
                        }
                    }
                }
                if (favorites.isNotEmpty()) {
                    item(key = "h_fav") { SectionTitle(str(R.string.favorites), Modifier.padding(top = gap, bottom = gap), count = favorites.size, line = true) }
                    if (rowStyle != null) item(key = "favstrip") {
                        Appear("favstrip", upcoming.size, seen, Modifier.animateItem()) {
                            Box(Modifier.padding(bottom = gap)) {
                                FavoriteStrip(favorites, onClick = { c -> nav.navigate("card/${c.id}") }, onLongClick = { c -> longPress(c) })
                            }
                        }
                    } else itemsIndexed(favorites, key = { _, c -> "f" + c.id }) { i, c ->
                        Appear("f" + c.id, upcoming.size + i, seen, Modifier.animateItem()) {
                            CardTile(c, compact, rowStyle = rowStyle, onClick = { nav.navigate("card/${c.id}") }, stackCount = count(c), onLongClick = { longPress(c) }, pos = pos(i, favorites.size), bons = bons(c))
                        }
                    }
                }
                if (rest.isNotEmpty() && (upcoming.isNotEmpty() || favorites.isNotEmpty())) {
                    item(key = "h_all") { SectionTitle(str(R.string.section_all), Modifier.padding(top = gap, bottom = gap), count = rest.size, line = true) }
                }
                itemsIndexed(rest, key = { _, c -> c.id }) { i, c ->
                    Appear(c.id, upcoming.size + favorites.size + i, seen, Modifier.animateItem()) {
                        CardTile(c, compact, rowStyle = rowStyle, onClick = { nav.navigate("card/${c.id}") }, stackCount = count(c), onLongClick = { longPress(c) }, pos = pos(i, rest.size), bons = bons(c))
                    }
                }
                if (matches.isEmpty()) item(key = "none") {
                    Text(
                        str(R.string.no_matches), style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
    }

    if (pauseDialog) androidx.compose.material3.AlertDialog(
        onDismissRequest = { pauseDialog = false },
        title = { Text(str(R.string.nearby_pause)) },
        text = {
            Column {
                listOf(
                    R.string.nearby_pause_1h to { now() + 3600_000L },
                    R.string.nearby_pause_3h_long to { now() + 3 * 3600_000L },
                    R.string.nearby_pause_day to { Nearby.endOfDay() },
                    R.string.nearby_pause_forever to { Long.MAX_VALUE },
                ).forEach { (res, until) ->
                    TextButton(onClick = { Nearby.pause(ctx, until()); pauseDialog = false }, modifier = Modifier.fillMaxWidth()) {
                        Text(str(res), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { pauseDialog = false }) { Text(str(R.string.cancel)) } },
    )

    if (nfcSheet) NfcSheet(onDismiss = { nfcSheet = false }, onTake = { taken ->
        nfcSheet = false
        Drafts.pending = Draft(infos = taken)
        nav.navigate("edit/new")
    })

    if (linkDialog) LinkDialog(onLoad = { url -> scope.launch { handleLink(ctx, nav, url) } }, onDismiss = { linkDialog = false })

    if (addSheet) {
        ModalBottomSheet(onDismissRequest = { addSheet = false }) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(str(R.string.add_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                AddOption(Icons.Default.QrCodeScanner, str(R.string.add_scan), str(R.string.add_scan_info)) {
                    addSheet = false; nav.navigate("scan")
                }
                AddOption(Icons.Default.Description, str(R.string.add_file), str(R.string.add_file_info)) {
                    addSheet = false
                    fileLauncher.launch(
                        arrayOf(
                            "application/vnd.apple.pkpass", "application/vnd.apple.pkpasses", "application/vnd-com.apple.pkpass",
                            "application/pdf", "application/zip", "application/octet-stream", "image/*",
                        )
                    )
                }
                AddOption(Icons.Default.Link, str(R.string.add_link), str(R.string.add_link_info)) {
                    addSheet = false; linkDialog = true
                }
                AddOption(Icons.Default.Image, str(R.string.add_image), str(R.string.add_image_info)) {
                    addSheet = false
                    imageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                if (NfcRead.available(ctx)) AddOption(Icons.Default.Nfc, str(R.string.nfc_add), str(R.string.nfc_add_info)) {
                    addSheet = false; nfcSheet = true
                }
                AddOption(Icons.Default.Edit, str(R.string.add_manual), str(R.string.add_manual_info)) {
                    addSheet = false; Drafts.pending = null; nav.navigate("edit/new")
                }
            }
        }
    }
}

@Composable
private fun LinkDialog(onLoad: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    // Link aus der Zwischenablage vorschlagen
    val clip = remember {
        runCatching {
            ctx.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString()
        }.getOrNull()?.let { WalletLinks.extractUrl(it) } ?: ""
    }
    var url by remember { mutableStateOf(clip) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.add_link)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    url, { url = it }, label = { Text(str(R.string.link_field)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(str(R.string.link_info), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = WalletLinks.extractUrl(url) != null, onClick = {
                onDismiss(); WalletLinks.extractUrl(url)?.let(onLoad)
            }) { Text(str(R.string.logo_load)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) } },
    )
}

@Composable
private fun AddOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, info: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(info) },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp),
    )
}

@Composable
private fun EmptyState(archive: Boolean, onAdd: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        item {
            Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyIllustration(Modifier.size(width = 220.dp, height = 170.dp))
                Spacer(Modifier.height(20.dp))
                Text(
                    str(if (archive) R.string.archive_empty else R.string.empty_title),
                    style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                )
                if (!archive) {
                    Spacer(Modifier.height(8.dp))
                    Text(str(R.string.empty_text), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(20.dp))
                    Row {
                        androidx.compose.material3.Button(onClick = onAdd) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(str(R.string.add_first))
                        }
                    }
                }
            }
        }
    }
}

private fun stackKey(c: Card) = c.stack.ifBlank { "#" + c.id }

/** Drei gefächerte Karten, die sanft schweben – für die leere Übersicht. */
@Composable
private fun EmptyIllustration(modifier: Modifier) {
    val float = androidx.compose.animation.core.rememberInfiniteTransition(label = "float")
    val dy by float.animateFloat(
        initialValue = -6f, targetValue = 6f, label = "dy",
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(2200, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
    )
    val colors = listOf(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.primary)
    val on = MaterialTheme.colorScheme.onPrimary
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width * 0.72f
        val h = w / 1.6f
        val r = androidx.compose.ui.geometry.CornerRadius(h * 0.12f)
        val cx = size.width / 2
        val cy = size.height / 2
        listOf(-14f, -5f, 4f).forEachIndexed { i, angle ->
            val lift = if (i == 2) dy else dy * 0.4f * i
            rotate(angle, androidx.compose.ui.geometry.Offset(cx, cy)) {
                drawRoundRect(
                    colors[i], topLeft = androidx.compose.ui.geometry.Offset(cx - w / 2, cy - h / 2 + lift - (2 - i) * 6f),
                    size = androidx.compose.ui.geometry.Size(w, h), cornerRadius = r,
                )
            }
        }
        // Vorderste Karte: Chip und angedeuteter Strichcode
        val left = cx - w / 2
        val top = cy - h / 2 + dy
        drawRoundRect(on.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(left + w * 0.08f, top + h * 0.16f), androidx.compose.ui.geometry.Size(w * 0.16f, h * 0.18f), androidx.compose.ui.geometry.CornerRadius(6f))
        drawRoundRect(on.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(left + w * 0.30f, top + h * 0.19f), androidx.compose.ui.geometry.Size(w * 0.42f, h * 0.07f), androidx.compose.ui.geometry.CornerRadius(8f))
        val bars = listOf(3, 1, 2, 1, 3, 2, 1, 1, 3, 1, 2, 3, 1, 2, 1, 3, 1, 2)
        var x = left + w * 0.08f
        val unit = w * 0.84f / bars.sum() / 1.6f
        bars.forEachIndexed { i, b ->
            if (i % 2 == 0) drawRect(on.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(x, top + h * 0.56f), androidx.compose.ui.geometry.Size(b * unit, h * 0.28f))
            x += b * unit * 1.6f
        }
    }
}

/** Merker für „direkt zur Karte“: nur einmal nach dem Öffnen bzw. der Rückkehr in die App. */
object QuickOpen {
    @Volatile var armed = true
}
