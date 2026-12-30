package io.github.ridgebackattack.oakpass

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** Etwas, das von außen hereinkommt: Karte öffnen oder Datei importieren. */
sealed class Incoming {
    data class OpenCard(val id: String) : Incoming()
    data class Import(val uris: List<Uri>, val mime: String?) : Incoming()
    data class Link(val url: String) : Incoming()
}

class MainActivity : FragmentActivity() {
    companion object {
        const val EXTRA_CARD = "io.github.ridgebackattack.oakpass.CARD"
        /** Meldungen für die Snackbar der Startseite. */
        val messages = MutableStateFlow<String?>(null)
    }

    private val incoming = MutableStateFlow<Incoming?>(null)
    private val locked = MutableStateFlow(false)
    private var backgroundSince = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        ThemeSettings.load(this)
        enableEdgeToEdge()
        applySecureFlag()
        if (savedInstanceState == null) {
            readIntent(intent)
            locked.value = Prefs(this).appLock
        }
        setContent {
            AppTheme {
                val isLocked by locked.collectAsStateWithLifecycle()
                if (isLocked) LockScreen { unlock() } else AppNav(incoming)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        applySecureFlag()
        val p = Prefs(this)
        if (p.appLock && backgroundSince > 0 && now() - backgroundSince > 30_000L) locked.value = true
        if (locked.value) unlock()
    }

    override fun onResume() {
        super.onResume()
        SyncScheduler.syncSoon(this, delaySeconds = 0)
    }

    override fun onStop() {
        // Beim nächsten Öffnen darf die Laden-Karte wieder direkt erscheinen
        QuickOpen.armed = true
        super.onStop()
        backgroundSince = now()
        // Geschützte Karten beim Verlassen der App wieder verschließen (nicht beim Entsperr-Dialog selbst)
        if (!isChangingConfigurations) CardLock.closeAll()
    }

    fun applySecureFlag() {
        if (Prefs(this).blockScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun readIntent(i: Intent?) {
        i ?: return
        i.getStringExtra(EXTRA_CARD)?.let { incoming.value = Incoming.OpenCard(it); return }
        // Geteilter Text mit Link (z. B. „Zur Wallet hinzufügen“-Link aus Mail oder Browser)
        if (i.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true) {
            i.getStringExtra(Intent.EXTRA_TEXT)?.let { WalletLinks.extractUrl(it) }?.let { incoming.value = Incoming.Link(it); return }
        }
        val uris = when (i.action) {
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) incoming.value = Incoming.Import(uris, i.type)
    }

    private fun unlock() {
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            // Ohne Bildschirmsperre auf dem Gerät gibt es nichts zu prüfen
            locked.value = false
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                locked.value = false
                backgroundSince = 0
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.unlock_title))
            .setAllowedAuthenticators(auth)
            .build()
        runCatching { prompt.authenticate(info) }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(140.dp))
            Text("OakPass", style = MaterialTheme.typography.headlineMedium)
            Button(onClick = onUnlock) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(str(R.string.unlock))
            }
        }
    }
}

@Composable
fun AppNav(incoming: MutableStateFlow<Incoming?>) {
    val nav = rememberNavController()
    val ctx = LocalContext.current
    val pending by incoming.collectAsStateWithLifecycle()
    LaunchedEffect(pending) {
        when (val p = pending) {
            is Incoming.OpenCard -> {
                if (CardStore.get(p.id) != null) nav.navigate("card/${p.id}")
                incoming.value = null
            }
            is Incoming.Import -> {
                handleImport(ctx, nav, p.uris, p.mime)
                incoming.value = null
            }
            is Incoming.Link -> {
                incoming.value = null
                handleLink(ctx, nav, p.url)
            }
            null -> {}
        }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && CardStore.visible().isNotEmpty() &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val importing by Importer.progress.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
    NavHost(
        navController = nav,
        startDestination = "wallet",
        enterTransition = { slideInHorizontally(tween(260)) { it / 6 } + fadeIn(tween(260)) },
        exitTransition = { fadeOut(tween(180)) },
        popEnterTransition = { fadeIn(tween(260)) },
        popExitTransition = { slideOutHorizontally(tween(260)) { it / 6 } + fadeOut(tween(200)) },
    ) {
        composable("wallet") { WalletScreen(nav, archive = false) }
        composable("archive") { WalletScreen(nav, archive = true) }
        // Karte öffnet sich aus der Liste heraus (vergrößern + einblenden)
        composable(
            "card/{id}",
            enterTransition = {
                fadeIn(tween(240)) + androidx.compose.animation.scaleIn(tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing), initialScale = 0.92f)
            },
            popExitTransition = {
                fadeOut(tween(200)) + androidx.compose.animation.scaleOut(tween(220), targetScale = 0.94f)
            },
        ) { CardScreen(nav, it.arguments?.getString("id") ?: "") }
        composable("edit/{id}") { EditScreen(nav, it.arguments?.getString("id") ?: "new") }
        composable(
            "scan?fill={fill}",
            arguments = listOf(navArgument("fill") { type = NavType.StringType; defaultValue = "0" }),
        ) { ScanScreen(nav, fill = it.arguments?.getString("fill") == "1") }
        composable(
            "browser?url={url}",
            arguments = listOf(navArgument("url") { type = NavType.StringType; defaultValue = "" }),
        ) { WalletBrowserScreen(nav, it.arguments?.getString("url") ?: "") }
        composable("order") { OrderScreen(nav) }
        composable("settings") { SettingsScreen(nav, null) }
        composable("settings/{section}") { SettingsScreen(nav, it.arguments?.getString("section")) }
    }
    // Langer Import (mehrseitiges PDF): Fortschritt anzeigen
    importing?.let { text ->
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            tonalElevation = 6.dp, shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp),
        ) {
            androidx.compose.foundation.layout.Row(
                Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    }
}

/** Dateien übernehmen: Tickets direkt speichern, sonst Formular mit Vorschlag öffnen. */
suspend fun handleImport(ctx: android.content.Context, nav: NavHostController, uris: List<Uri>, mime: String?) {
    var openForm: Draft? = null
    val saved = mutableListOf<String>()
    var updated = 0
    var message: String? = null
    var error: String? = null
    for (u in uris) {
        when (val r = Importer.fromUri(ctx, u, mime)) {
            is Importer.Outcome.Saved -> { saved += r.ids; updated += r.updated; message = r.message }
            is Importer.Outcome.NeedsForm -> if (openForm == null) openForm = r.draft
            is Importer.Outcome.Failed -> error = r.message
        }
    }
    withContext(Dispatchers.Main) {
        when {
            saved.size == 1 -> {
                MainActivity.messages.value = message ?: str(if (updated > 0) R.string.import_updated else R.string.import_saved)
                nav.navigate("card/${saved.first()}")
            }
            saved.size > 1 -> MainActivity.messages.value = plural(R.plurals.pl_imported, saved.size)
            openForm != null -> {
                Drafts.pending = openForm
                nav.navigate("edit/new")
            }
            error != null -> MainActivity.messages.value = error
        }
    }
}

/** Link abrufen (als iPhone) und das Ergebnis wie einen Datei-Import behandeln. */
suspend fun handleLink(ctx: android.content.Context, nav: NavHostController, url: String) {
    withContext(Dispatchers.Main) { MainActivity.messages.value = str(R.string.link_loading) }
    val r = WalletLinks.load(ctx, url)
    withContext(Dispatchers.Main) {
        if (r is Importer.Outcome.Failed) {
            // Seite braucht Zustimmung, Anmeldung oder JavaScript: im eingebauten Browser öffnen
            MainActivity.messages.value = null
            nav.navigate("browser?url=" + Uri.encode(url))
        } else showOutcome(nav, r)
    }
}

fun showOutcome(nav: NavHostController, r: Importer.Outcome) {
    when (r) {
        is Importer.Outcome.Saved -> {
            MainActivity.messages.value = if (r.ids.size > 1) plural(R.plurals.pl_imported, r.ids.size)
            else r.message ?: str(if (r.updated > 0) R.string.import_updated else R.string.import_saved)
            if (r.ids.size == 1) nav.navigate("card/${r.ids.first()}")
        }
        is Importer.Outcome.NeedsForm -> {
            Drafts.pending = r.draft
            nav.navigate("edit/new")
        }
        is Importer.Outcome.Failed -> MainActivity.messages.value = r.message
    }
}
