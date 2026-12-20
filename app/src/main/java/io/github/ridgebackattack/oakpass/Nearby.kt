package io.github.ridgebackattack.oakpass

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume

/**
 * „In der Nähe“: Hinweis, wenn man an einen Ort kommt, an dem eine Karte gebraucht wird
 * (eigene Orte einer Karte und Orte aus Tickets). Nutzt die Geofencing-Funktion von Android selbst,
 * ohne Google-Dienste. Nur wenn in den Einstellungen eingeschaltet.
 */
object Nearby {
    private const val RADIUS_M = 150f
    private const val MAX_ALERTS = 100
    const val EXTRA_CARD = "card"
    const val EXTRA_TEXT = "text"

    fun hasForeground(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackground(ctx: Context) = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun intent(ctx: Context, i: Int, cardId: String?, text: String?): PendingIntent {
        val it = Intent(ctx, NearbyReceiver::class.java).setAction("io.github.ridgebackattack.oakpass.NEARBY.$i")
        if (cardId != null) it.putExtra(EXTRA_CARD, cardId).putExtra(EXTRA_TEXT, text)
        // Android trägt „betreten/verlassen“ in den Intent ein → muss veränderbar sein
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(ctx, 7000 + i, it, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
    }

    /**
     * Alle Orte neu anmelden (nach Änderungen, Neustart, Ein-/Ausschalten).
     * Mit [force] = false bleibt alles, wie es ist, wenn sich die Orte nicht geändert haben – spart
     * unnötige Standortabfragen und verhindert doppelte Hinweise, wenn man schon im Laden steht.
     */
    @SuppressLint("MissingPermission")
    fun register(ctx: Context, force: Boolean = true) {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        val prefs = Prefs(ctx)
        if (!force) {
            // Nach Neustart, Update oder „Beenden erzwingen“ sind die Anmeldungen weg → dann doch neu anmelden
            val alive = prefs.nearbyCount == 0 || alertsAlive(ctx)
            if (alive && signature(ctx, prefs) == prefs.nearbySignature) return
        }
        val previous = prefs.nearbyCount
        for (i in 0 until previous) runCatching { lm.removeProximityAlert(intent(ctx, i, null, null)) }
        prefs.nearbyCount = 0
        if (!prefs.nearby || !hasForeground(ctx) || !hasBackground(ctx)) return
        val active = CardStore.visible().filter { it.active }
        val own = active.flatMap { c ->
            c.places.map { Triple(c, it.lat to it.lon, it.label.ifBlank { null }) } +
                (PassCache.get(ctx, c.pass)?.locations ?: emptyList()).map { Triple(c, it.lat to it.lon, it.text) }
        }
        // Dazu Filialen aus OpenStreetMap (nächstgelegene zuerst)
        val byId = active.associateBy { it.id }
        val stores = if (prefs.storeLookup) StoreArea.entries(ctx).mapNotNull { e ->
            byId[e.cardId]?.let { Triple(it, e.lat to e.lon, e.name) }
        } else emptyList()
        val targets = (own + stores).take(MAX_ALERTS)
        var n = 0
        for ((card, pos, text) in targets) {
            runCatching {
                lm.addProximityAlert(pos.first, pos.second, RADIUS_M, -1, intent(ctx, n, card.id, text))
                n++
            }.onFailure { DebugLog.error("Ort nicht angemeldet", it) }
        }
        prefs.nearbyCount = n
        prefs.nearbySignature = signature(ctx, prefs)
    }

    /** Gibt es die Anmeldung beim System noch? (FLAG_NO_CREATE liefert sonst null) */
    private fun alertsAlive(ctx: Context): Boolean {
        val it = Intent(ctx, NearbyReceiver::class.java).setAction("io.github.ridgebackattack.oakpass.NEARBY.0")
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(ctx, 7000, it, PendingIntent.FLAG_NO_CREATE or mutable) != null
    }

    /** Kurzer Fingerabdruck aller anzumeldenden Orte samt Einstellungen. */
    private fun signature(ctx: Context, prefs: Prefs): String {
        if (!prefs.nearby || !hasForeground(ctx) || !hasBackground(ctx)) return "off"
        val active = CardStore.visible().filter { it.active }
        val sb = StringBuilder()
        for (c in active) {
            c.places.forEach { sb.append(c.id).append(it.lat).append(',').append(it.lon).append(it.label).append(';') }
            PassCache.get(ctx, c.pass)?.locations?.forEach { sb.append(c.id).append(it.lat).append(',').append(it.lon).append(it.text).append(';') }
        }
        if (prefs.storeLookup) {
            val ids = active.mapTo(HashSet()) { it.id }
            StoreArea.entries(ctx).filter { it.cardId in ids }.forEach { sb.append(it.cardId).append(it.lat).append(',').append(it.lon).append(it.name).append(';') }
        }
        return sb.toString().hashCode().toString() + ":" + sb.length
    }

    /** Letzte bekannte Position ohne neue Ortung (beliebiges Alter). */
    @SuppressLint("MissingPermission")
    fun lastKnown(ctx: Context): Location? {
        if (!hasForeground(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.PASSIVE_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** Aktuelle Position einmal bestimmen (für „Ort hinzufügen“). */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(ctx: Context, coarse: Boolean = false): Location? {
        if (!hasForeground(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        // coarse: Funknetz zuerst – reicht für „Laden in der Nähe“ und schont den Akku gegenüber GPS
        val order = if (coarse) listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        else listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        val providers = order.filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val recent = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < 2 * 60_000L }
            .minByOrNull { it.accuracy }
        if (recent != null) return recent
        val provider = providers.firstOrNull() ?: return null
        val executor = Executor { it.run() }
        return withTimeoutOrNull(30_000L) {
            suspendCancellableCoroutine { cont ->
                val signal = android.os.CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                LocationManagerCompat.getCurrentLocation(lm, provider, signal, executor) { loc: Location? ->
                    if (cont.isActive) cont.resume(loc)
                }
            }
        }
    }
}

/** Empfängt „Ort betreten“ und zeigt die passende Karte als Benachrichtigung. */
class NearbyReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(Nearby.EXTRA_CARD) ?: return
        // Laden verlassen: Hinweis mit Code wieder wegnehmen
        if (!intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false)) {
            LockTicket.hideNearby(ctx, id)
            return
        }
        val card = CardStore.get(id)?.takeIf { it.active } ?: return
        val prefs = Prefs(ctx)
        // Höchstens alle 6 Stunden je Karte
        val key = "near:$id:${now() / (6 * 60 * 60 * 1000L)}"
        val done = prefs.notified
        if (key in done) return
        prefs.notified = done + key
        val text = intent.getStringExtra(Nearby.EXTRA_TEXT) ?: str(R.string.notif_nearby_text)
        LockTicket.showNearby(ctx, card, text)
    }
}

/** Nach dem Neustart des Geräts: Orte wieder anmelden (Android vergisst sie). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { Nearby.register(ctx) }
    }
}
