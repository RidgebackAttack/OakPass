package io.github.ridgebackattack.oakpass

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavHostController, section: String?) {
    val title = when (section) {
        "appearance" -> str(R.string.set_appearance)
        "security" -> str(R.string.set_security)
        "notifications" -> str(R.string.set_notifications)
        "sync" -> str(R.string.set_sync)
        "backup" -> str(R.string.set_backup)
        "about" -> str(R.string.set_about)
        else -> str(R.string.settings)
    }
    OakBackground() {
    Scaffold(
        containerColor = Color.Transparent,topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(nav) }) }) { pad ->
        Column(
            Modifier.padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (section) {
                null -> Overview(nav)
                "appearance" -> AppearanceSection()
                "security" -> SecuritySection()
                "notifications" -> NotificationSection()
                "sync" -> SyncSection()
                "backup" -> BackupSection()
                "about" -> AboutSection()
            }
        }
    }
    }
}

@Composable
private fun Overview(nav: NavHostController) {
    val status by SyncManager.status.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    LaunchedEffect(Unit) { if (SyncManager.status.value.isBlank()) SyncManager.status.value = prefs.lastSync }
    listOf(
        Triple(Icons.Default.Palette, R.string.set_appearance, R.string.set_appearance_info) to "appearance",
        Triple(Icons.Default.Security, R.string.set_security, R.string.set_security_info) to "security",
        Triple(Icons.Default.Notifications, R.string.set_notifications, R.string.set_notifications_info) to "notifications",
        Triple(Icons.Default.Sync, R.string.set_sync, R.string.set_sync_info) to "sync",
        Triple(Icons.Default.Backup, R.string.set_backup, R.string.set_backup_info) to "backup",
        Triple(Icons.Default.Info, R.string.set_about, R.string.set_about_info) to "about",
    ).forEach { (t, key) ->
        val sub = if (key == "sync" && prefs.configured && status.isNotBlank()) status else str(t.third)
        ListItem(
            headlineContent = { Text(str(t.second)) },
            supportingContent = { Text(sub, maxLines = 2) },
            leadingContent = { Icon(t.first, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            modifier = Modifier.clickable { nav.navigate("settings/$key") },
        )
    }
}

@Composable
private fun AppearanceSection() {
    val ctx = LocalContext.current
    val cfg by ThemeSettings.state.collectAsStateWithLifecycle()
    SectionTitle(str(R.string.theme_mode))
    ChoiceChips(
        listOf("system" to str(R.string.theme_system), "light" to str(R.string.theme_light), "dark" to str(R.string.theme_dark)),
        cfg.mode,
    ) { ThemeSettings.update(ctx, cfg.copy(mode = it)) }
    SectionTitle(str(R.string.color_scheme))
    ChoiceChips(
        listOf("oak" to "OakTrails") + if (Build.VERSION.SDK_INT >= 31) listOf("dynamic" to str(R.string.colors_system)) else emptyList(),
        cfg.palette,
    ) { ThemeSettings.update(ctx, cfg.copy(palette = it)) }
    LabeledSwitch(str(R.string.amoled), cfg.amoled, str(R.string.amoled_info)) { ThemeSettings.update(ctx, cfg.copy(amoled = it)) }
    val prefs = remember { Prefs(ctx) }
    var autoLogo by remember { mutableStateOf(prefs.autoLogo) }
    LabeledSwitch(str(R.string.auto_logo), autoLogo, str(R.string.auto_logo_info)) { autoLogo = it; prefs.autoLogo = it }
    if (Build.VERSION.SDK_INT >= 33) {
        OutlinedButton(
            onClick = {
                runCatching {
                    ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS).setData(Uri.fromParts("package", ctx.packageName, null)))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(str(R.string.language_button, appLocale().getDisplayLanguage(appLocale()))) }
    }
}

@Composable
private fun SecuritySection() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var bright by remember { mutableStateOf(prefs.maxBrightness) }
    var nfc by remember { mutableStateOf(prefs.nfcGuard) }
    var shots by remember { mutableStateOf(prefs.blockScreenshots) }
    var lock by remember { mutableStateOf(prefs.appLock) }
    SectionTitle(str(R.string.sec_showing))
    LabeledSwitch(str(R.string.max_brightness), bright, str(R.string.max_brightness_info)) { bright = it; prefs.maxBrightness = it }
    LabeledSwitch(str(R.string.nfc_guard), nfc, str(R.string.nfc_guard_info)) { nfc = it; prefs.nfcGuard = it }
    SectionTitle(str(R.string.sec_protection))
    LabeledSwitch(str(R.string.app_lock), lock, str(R.string.app_lock_info)) { lock = it; prefs.appLock = it }
    LabeledSwitch(str(R.string.block_screenshots), shots, str(R.string.block_screenshots_info)) {
        shots = it; prefs.blockScreenshots = it
        (ctx.findActivity() as? MainActivity)?.applySecureFlag()
    }
}

@Composable
private fun NotificationSection() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    var event by remember { mutableStateOf(prefs.eventReminder) }
    var lead by remember { mutableStateOf(prefs.eventLead) }
    var expiry by remember { mutableStateOf(prefs.expiryReminder) }
    var lockTicket by remember { mutableStateOf(prefs.lockTicket) }
    var archive by remember { mutableStateOf(prefs.autoArchive) }
    var updates by remember { mutableStateOf(prefs.passUpdates) }
    var nearby by remember { mutableStateOf(prefs.nearby) }
    var stores by remember { mutableStateOf(prefs.storeLookup) }
    var info by remember { mutableStateOf<String?>(null) }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (!Notifications.allowed(ctx) && Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val bgPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { nearby = true; prefs.nearby = true; Nearby.register(ctx); info = null } else info = str(R.string.nearby_need_always)
    }
    fun storesOn() {
        stores = true; prefs.storeLookup = true
        scope.launch {
            StoresNow.check(ctx, force = true)
            Nearby.register(ctx)
        }
    }
    val storePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) storesOn() else info = str(R.string.location_denied)
    }
    val fgPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) info = str(R.string.location_denied)
        else if (Build.VERSION.SDK_INT >= 29 && !Nearby.hasBackground(ctx)) bgPerm.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        else { nearby = true; prefs.nearby = true; Nearby.register(ctx) }
    }

    SectionTitle(str(R.string.notif_tickets))
    LabeledSwitch(str(R.string.event_reminder), event, str(R.string.event_reminder_info)) { event = it; prefs.eventReminder = it }
    if (event) ChoiceChips(
        listOf(30, 60, 120, 240, 1440).map { it.toString() to if (it < 60) "$it min" else if (it < 1440) "${it / 60} h" else str(R.string.one_day) },
        lead.toString(),
    ) { lead = it.toInt(); prefs.eventLead = lead }
    if (event) LabeledSwitch(str(R.string.lock_ticket), lockTicket, str(R.string.lock_ticket_info)) { lockTicket = it; prefs.lockTicket = it }
    LabeledSwitch(str(R.string.expiry_reminder), expiry, str(R.string.expiry_reminder_info)) { expiry = it; prefs.expiryReminder = it }
    LabeledSwitch(str(R.string.pass_updates), updates, str(R.string.pass_updates_info)) { updates = it; prefs.passUpdates = it }
    LabeledSwitch(str(R.string.auto_archive), archive, str(R.string.auto_archive_info)) { archive = it; prefs.autoArchive = it }

    SectionTitle(str(R.string.nearby_title))
    LabeledSwitch(str(R.string.nearby), nearby, str(R.string.nearby_info)) { on ->
        if (!on) {
            nearby = false; prefs.nearby = false
            scope.launch { Nearby.register(ctx) }
        } else when {
            !Nearby.hasForeground(ctx) -> fgPerm.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            !Nearby.hasBackground(ctx) && Build.VERSION.SDK_INT >= 29 -> bgPerm.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            else -> { nearby = true; prefs.nearby = true; Nearby.register(ctx) }
        }
    }
    LabeledSwitch(str(R.string.store_lookup), stores, str(R.string.store_lookup_info)) { on ->
        if (!on) {
            stores = false; prefs.storeLookup = false
            StoresNow.suggestions.value = emptyList()
            scope.launch { StoreArea.clear(ctx); Nearby.register(ctx) }
        } else if (!Nearby.hasForeground(ctx)) storePerm.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        else storesOn()
    }
    var radius by remember { mutableFloatStateOf(prefs.nearbyRadius.toFloat()) }
    Text(str(R.string.nearby_radius, radius.toInt()), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
    androidx.compose.material3.Slider(
        value = radius, onValueChange = { radius = it }, valueRange = 30f..200f, steps = 16,
        onValueChangeFinished = {
            prefs.nearbyRadius = radius.toInt()
            scope.launch(kotlinx.coroutines.Dispatchers.IO) { Nearby.register(ctx) }
        },
    )
    Text(str(R.string.nearby_radius_info), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var nearbyCode by remember { mutableStateOf(prefs.nearbyBarcode) }
    var openNearby by remember { mutableStateOf(prefs.openNearby) }
    LabeledSwitch(str(R.string.nearby_barcode), nearbyCode, str(R.string.nearby_barcode_info)) { nearbyCode = it; prefs.nearbyBarcode = it }
    LabeledSwitch(str(R.string.open_nearby), openNearby, str(R.string.open_nearby_info)) { openNearby = it; prefs.openNearby = it }
    info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (!Notifications.allowed(ctx)) {
        Text(str(R.string.notif_blocked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = {
            runCatching {
                ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }
        }) { Text(str(R.string.open_settings)) }
    }
}

@Composable
private fun SyncSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx) }
    var server by remember { mutableStateOf(prefs.server) }
    var folder by remember { mutableStateOf(prefs.folder.ifBlank { if (prefs.url.isBlank()) "OakPass" else "" }) }
    var user by remember { mutableStateOf(prefs.user) }
    var password by remember { mutableStateOf(prefs.password) }
    var e2e by remember { mutableStateOf(prefs.syncEncrypt) }
    var e2ePass by remember { mutableStateOf(prefs.syncPassphrase) }
    val e2eOk = !e2e || e2ePass.length >= 8
    var cloudInfo by remember { mutableStateOf<String?>(null) }
    var loggingIn by remember { mutableStateOf(false) }
    var pickerDav by remember { mutableStateOf<WebDavClient?>(null) }
    val status by SyncManager.status.collectAsStateWithLifecycle()
    val running by SyncManager.running.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (SyncManager.status.value.isBlank()) SyncManager.status.value = prefs.lastSync }

    // Android 17+: Zugriff aufs lokale Netz erst erfragen, wenn der Server wirklich dort liegt
    var lanAnswer by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    val lanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { lanAnswer?.complete(it) }
    suspend fun ensureLan() {
        if (!LocalNet.missing(ctx, server)) return
        val answer = CompletableDeferred<Boolean>()
        lanAnswer = answer
        lanLauncher.launch(LocalNet.PERMISSION)
        answer.await()
    }
    suspend fun resolveRoot(): String {
        val srv = Nextcloud.normalizeServer(server)
        return if (Nextcloud.isNextcloud(srv)) Nextcloud.davRoot(srv, user) else srv
    }

    Text(str(R.string.sync_help), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(
        server, { server = it }, label = { Text(str(R.string.server_hint)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
    )
    Button(
        enabled = server.isNotBlank() && !loggingIn,
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            scope.launch {
                val srv = Nextcloud.normalizeServer(server)
                server = srv
                ensureLan()
                loggingIn = true
                try {
                    val start = Nextcloud.startLogin(srv)
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(start.loginUrl)))
                    cloudInfo = str(R.string.login_browser)
                    repeat(600) {
                        delay(2000)
                        val res = Nextcloud.poll(start)
                        if (res != null) {
                            user = res.loginName
                            password = res.appPassword
                            cloudInfo = str(R.string.logged_in_as, res.loginName)
                            return@launch
                        }
                    }
                    cloudInfo = str(R.string.login_expired)
                } catch (e: Exception) {
                    cloudInfo = str(R.string.login_failed, e.message ?: str(R.string.server_unreachable))
                } finally {
                    loggingIn = false
                }
            }
        },
    ) { Text(str(if (loggingIn) R.string.login_waiting else R.string.login_nextcloud)) }
    cloudInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    OutlinedTextField(user, { user = it }, label = { Text(str(R.string.user)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(
        password, { password = it }, label = { Text(str(R.string.app_password)) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(str(R.string.folder), style = MaterialTheme.typography.labelMedium)
            Text("/$folder", style = MaterialTheme.typography.bodyLarge)
        }
        OutlinedButton(
            enabled = server.isNotBlank() && user.isNotBlank() && password.isNotBlank(),
            onClick = {
                scope.launch {
                    ensureLan()
                    cloudInfo = str(R.string.connecting)
                    val root = resolveRoot()
                    cloudInfo = null
                    pickerDav = WebDavClient(root, user, password)
                }
            },
        ) { Text(str(R.string.choose_folder)) }
    }
    LabeledSwitch(str(R.string.e2e_title), e2e, str(R.string.e2e_info)) { e2e = it }
    OutlinedTextField(
        e2ePass, { e2ePass = it }, label = { Text(str(R.string.e2e_password)) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        isError = !e2eOk,
        supportingText = if (!e2eOk) ({ Text(str(R.string.e2e_too_short)) }) else null,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            scope.launch {
                if (e2e != prefs.syncEncrypt) {
                    prefs.syncEncrypt = e2e
                    prefs.syncEncryptChanged = true
                }
                prefs.syncPassphrase = e2ePass
                ensureLan()
                val root = resolveRoot()
                prefs.server = Nextcloud.normalizeServer(server)
                prefs.folder = folder
                prefs.url = if (folder.isBlank()) root else root + "/" + encodePath(folder)
                prefs.user = user
                prefs.password = password
                prefs.uploadedFiles = emptySet()
                SyncScheduler.schedulePeriodic(ctx)
                SyncManager.sync(ctx)
            }
        },
        enabled = !running && e2eOk && server.isNotBlank() && user.isNotBlank() && password.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(str(R.string.save_and_sync)) }
    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (status.isNotBlank()) Text(str(R.string.last_sync, status), style = MaterialTheme.typography.bodyMedium)
    Text(str(R.string.sync_auto_info), style = MaterialTheme.typography.bodySmall)
    SectionTitle(str(R.string.inbox_title))
    Text(str(R.string.inbox_info, if (folder.isBlank()) Inbox.DIR else "$folder/${Inbox.DIR}"), style = MaterialTheme.typography.bodySmall)
    val log = remember(status) { SyncLog.entries(ctx).take(8) }
    if (log.size > 1) {
        SectionTitle(str(R.string.sync_log))
        log.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }

    pickerDav?.let { dav ->
        FolderPickerDialog(dav = dav, initial = folder, onPick = { folder = it; pickerDav = null }, onDismiss = { pickerDav = null })
    }
}

@Composable
private fun BackupSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun summary(s: Backup.Summary) = str(R.string.backup_summary, plural(R.plurals.pl_cards, s.cards), plural(R.plurals.pl_files, s.files))
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            info = runCatching { Backup.export(ctx, uri) }.fold({ str(R.string.backup_done) + " " + summary(it) }, { str(R.string.error_prefix, it.message ?: "") })
            busy = false
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            info = runCatching { Backup.restore(ctx, uri) }.fold({ str(R.string.restore_done) + " " + summary(it) }, { str(R.string.error_prefix, it.message ?: "") })
            busy = false
        }
    }
    Text(str(R.string.backup_info), style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { exportLauncher.launch(Backup.suggestedName()) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text(str(R.string.backup_create)) }
        OutlinedButton(
            onClick = { restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) },
            enabled = !busy, modifier = Modifier.weight(1f),
        ) { Text(str(R.string.backup_restore)) }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    info?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun AboutSection() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var debug by remember { mutableStateOf(prefs.debugLog) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(96.dp))
        Column {
            Text("OakPass", style = MaterialTheme.typography.headlineMedium)
            Text(str(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
        }
    }
    Text(str(R.string.about_text), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onClick = {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RidgebackAttack/OakPass"))) }
    }, modifier = Modifier.fillMaxWidth()) { Text(str(R.string.source_code)) }
    SectionTitle(str(R.string.licenses))
    Text(str(R.string.licenses_text), style = MaterialTheme.typography.bodySmall)
    SectionTitle(str(R.string.debug))
    LabeledSwitch(str(R.string.debug_log), debug, str(R.string.debug_log_info)) { debug = it; DebugLog.setEnabled(ctx, it) }
    if (debug || CrashLog.entries(ctx).isNotEmpty()) TextButton(onClick = { runCatching { DebugLog.share(ctx) } }) { Text(str(R.string.debug_log_share)) }
}
