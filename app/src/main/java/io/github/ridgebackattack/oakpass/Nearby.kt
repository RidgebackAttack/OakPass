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
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * „In der Nähe“: Hinweis, wenn man an einen Ort kommt, an dem eine Karte gebraucht wird
 * (eigene Orte einer Karte und Orte aus Tickets). Nutzt die Geofencing-Funktion von Android selbst,
 * ohne Google-Dienste. Nur wenn in den Einstellungen eingeschaltet.
 */
object Nearby {
    private const val MAX_ALERTS = 100
    const val EXTRA_CARD = "card"
    const val EXTRA_TEXT = "text"
    const val EXTRA_HOURS = "hours"
    const val ACTION_CARD_OFF = "io.github.ridgebackattack.oakpass.NEARBY_CARD_OFF"
    const val ACTION_PAUSE = "io.github.ridgebackattack.oakpass.NEARBY_PAUSE"
    const val EXTRA_LAT = "lat"
    const val EXTRA_LON = "lon"
    /** Raststätten sind groß; dafür kommt der Hinweis erst, wenn man dort bleibt. */
    const val REST_RADIUS_M = 250
    private const val ACTION_ALERT = "io.github.ridgebackattack.oakpass.NEARBY."

    fun hasForeground(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackground(ctx: Context) = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Ein Ort, an dem eine Karte gebraucht wird; [hours] = Öffnungszeiten aus OpenStreetMap (falls bekannt). */
    private data class Target(val card: Card, val lat: Double, val lon: Double, val text: String?, val hours: String, val rest: Boolean = false) {
        /** Kartenkennung; Bons gemeinsam, damit nach dem Einlösen nicht der nächste Bon erneut meldet. */
        val key: String get() = keyOf(card)
    }

    fun keyOf(card: Card) = if (Sanifair.isBon(card)) Sanifair.STACK else card.id

    /** Karte zu einer Kennung; bei Bons der zuerst ablaufende. */
    fun cardOf(key: String): Card? = if (key == Sanifair.STACK) Sanifair.bons().firstOrNull() else CardStore.get(key)

    private val mutableFlag get() = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0

    private fun intent(ctx: Context, i: Int, t: Target?): PendingIntent {
        val it = Intent(ctx, NearbyReceiver::class.java).setAction(ACTION_ALERT + i)
        if (t != null) it.putExtra(EXTRA_CARD, t.key).putExtra(EXTRA_TEXT, t.text).putExtra(EXTRA_HOURS, t.hours)
        if (t != null && t.rest) it.putExtra(EXTRA_LAT, t.lat).putExtra(EXTRA_LON, t.lon)
        // Android trägt „betreten/verlassen“ in den Intent ein → muss veränderbar sein
        return PendingIntent.getBroadcast(ctx, 7000 + i, it, PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag)
    }

    /** Alle Orte für eingeschaltete Karten; eigene Orte und Ticket-Orte zuerst, dann Raststätten für Bons und Filialen (nächstgelegene zuerst). */
    private fun targets(ctx: Context, prefs: Prefs): List<Target> {
        val active = Sanifair.onePerStack(CardStore.visible().filter { it.active && !it.nearbyOff })
        val own = active.flatMap { c ->
            c.places.map { Target(c, it.lat, it.lon, it.label.ifBlank { null }, "") } +
                (PassCache.get(ctx, c.pass)?.locations ?: emptyList()).map { Target(c, it.lat, it.lon, it.text, "") }
        }
        val byId = active.associateBy { it.id }
        val stores = if (prefs.storeLookup) StoreArea.entries(ctx).mapNotNull { e ->
            byId[e.cardId]?.let { Target(it, e.lat, e.lon, e.name, e.hours) }
        } else emptyList()
        val bon = active.firstOrNull { Sanifair.isBon(it) }
        val rest = if (prefs.storeLookup && bon != null) StoreArea.restStops(ctx).map { Target(bon, it.lat, it.lon, it.name, "", rest = true) }
        else emptyList()
        return (own + rest + stores).take(MAX_ALERTS)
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
        val on = prefs.nearby && hasForeground(ctx) && hasBackground(ctx)
        val list = if (on) targets(ctx, prefs) else emptyList()
        val sig = signature(on, list, prefs.nearbyRadius)
        if (!force) {
            // Nach Neustart, Update oder „Beenden erzwingen“ sind die Anmeldungen weg → dann doch neu anmelden
            val alive = prefs.nearbyCount == 0 || alertsAlive(ctx)
            if (alive && sig == prefs.nearbySignature) return
        }
        for (i in 0 until prefs.nearbyCount) runCatching { lm.removeProximityAlert(intent(ctx, i, null)) }
        prefs.nearbyCount = 0
        var n = 0
        for (t in list) {
            runCatching {
                lm.addProximityAlert(t.lat, t.lon, (if (t.rest) REST_RADIUS_M else prefs.nearbyRadius).toFloat(), -1, intent(ctx, n, t))
                n++
            }.onFailure { DebugLog.error("Ort nicht angemeldet", it) }
        }
        prefs.nearbyCount = n
        prefs.nearbySignature = sig
    }

    /** Gibt es die Anmeldung beim System noch? (FLAG_NO_CREATE liefert sonst null) */
    private fun alertsAlive(ctx: Context): Boolean {
        val it = Intent(ctx, NearbyReceiver::class.java).setAction(ACTION_ALERT + 0)
        return PendingIntent.getBroadcast(ctx, 7000, it, PendingIntent.FLAG_NO_CREATE or mutableFlag) != null
    }

    /** Kurzer Fingerabdruck aller anzumeldenden Orte samt Umkreis. */
    private fun signature(on: Boolean, list: List<Target>, radius: Int): String {
        if (!on) return "off"
        val sb = StringBuilder().append(radius).append('|')
        list.forEach { sb.append(it.key).append(it.lat).append(',').append(it.lon).append(it.text).append(it.hours).append(';') }
        return sb.toString().hashCode().toString() + ":" + sb.length
    }

    /** Hinweise für eine Weile stummschalten ([until] = Zeitstempel, Long.MAX_VALUE = bis zum Wiedereinschalten). */
    fun pause(ctx: Context, until: Long) {
        Prefs(ctx).nearbyPauseUntil = until
        NearbyTile.refresh(ctx)
    }

    fun resume(ctx: Context) = pause(ctx, 0L)

    /** Zeitpunkt „Ende des heutigen Tages“. */
    fun endOfDay(): Long = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 23); set(java.util.Calendar.MINUTE, 59); set(java.util.Calendar.SECOND, 59)
    }.timeInMillis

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
        val key = intent.getStringExtra(Nearby.EXTRA_CARD) ?: return
        when (intent.action) {
            // Knöpfe in der Benachrichtigung
            Nearby.ACTION_CARD_OFF -> {
                LockTicket.hideNearby(ctx, key)
                val cards = if (key == Sanifair.STACK) Sanifair.bons() else listOfNotNull(CardStore.get(key))
                CardStore.saveAll(cards.map { it.copy(nearbyOff = true) })
                return
            }
            Nearby.ACTION_PAUSE -> {
                LockTicket.hideNearby(ctx, key)
                Nearby.pause(ctx, now() + 3 * 3600_000L)
                return
            }
        }
        val rest = intent.hasExtra(Nearby.EXTRA_LAT)
        // Laden verlassen: Hinweis mit Code wieder wegnehmen
        if (!intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false)) {
            if (rest) RestStopWorker.cancel(ctx, intent)
            LockTicket.hideNearby(ctx, key)
            return
        }
        if (rest) RestStopWorker.schedule(ctx, intent)
        else hint(ctx, key, intent.getStringExtra(Nearby.EXTRA_TEXT), intent.getStringExtra(Nearby.EXTRA_HOURS))
    }

    companion object {
        /** Hinweis zeigen, wenn nichts dagegen spricht (abgeschaltet, Pause, geschlossen, vor Kurzem schon gemeldet). */
        fun hint(ctx: Context, key: String, place: String?, hours: String?) {
            val card = Nearby.cardOf(key)?.takeIf { it.active && !it.nearbyOff } ?: return
            val prefs = Prefs(ctx)
            if (!prefs.nearby || prefs.nearbyPaused) return
            // Laden laut OpenStreetMap gerade geschlossen (z. B. sonntags) → kein Hinweis; unbekannt → Hinweis
            if (OpeningHours.isOpen(hours) == false) return
            // Höchstens alle 6 Stunden je Karte
            val mark = "near:$key:${now() / (6 * 60 * 60 * 1000L)}"
            val done = prefs.notified
            if (mark in done) return
            prefs.notified = done + mark
            val text = if (key == Sanifair.STACK) listOfNotNull(place, Sanifair.summary(Sanifair.bons()).subtitle).joinToString(" · ")
            else place ?: str(R.string.notif_nearby_text)
            LockTicket.showNearby(ctx, card, text)
        }
    }
}

/** Raststätte: erst nach zwei Minuten melden – wer auf der Autobahn nur vorbeifährt, ist dann längst weg. */
class RestStopWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val lat = inputData.getDouble(Nearby.EXTRA_LAT, 0.0)
        val lon = inputData.getDouble(Nearby.EXTRA_LON, 0.0)
        // Android meldet das Verlassen manchmal verspätet: frische Position gegenprüfen (ohne neue Ortung)
        val loc = Nearby.lastKnown(ctx)?.takeIf { now() - it.time < 3 * 60_000L }
        val left = loc != null && StoreMatch.distance(loc.latitude, loc.longitude, lat, lon) > 2 * Nearby.REST_RADIUS_M
        if (!left) NearbyReceiver.hint(ctx, Sanifair.STACK, inputData.getString(Nearby.EXTRA_TEXT), null)
        return Result.success()
    }

    companion object {
        private fun name(i: Intent) = "rest:${i.getDoubleExtra(Nearby.EXTRA_LAT, 0.0)},${i.getDoubleExtra(Nearby.EXTRA_LON, 0.0)}"

        fun schedule(ctx: Context, i: Intent) {
            val data = Data.Builder()
                .putDouble(Nearby.EXTRA_LAT, i.getDoubleExtra(Nearby.EXTRA_LAT, 0.0))
                .putDouble(Nearby.EXTRA_LON, i.getDoubleExtra(Nearby.EXTRA_LON, 0.0))
                .putString(Nearby.EXTRA_TEXT, i.getStringExtra(Nearby.EXTRA_TEXT))
                .build()
            val req = OneTimeWorkRequestBuilder<RestStopWorker>().setInitialDelay(2, TimeUnit.MINUTES).setInputData(data).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(name(i), ExistingWorkPolicy.KEEP, req)
        }

        fun cancel(ctx: Context, i: Intent) {
            WorkManager.getInstance(ctx).cancelUniqueWork(name(i))
        }
    }
}

/** Nach dem Neustart des Geräts: Orte wieder anmelden (Android vergisst sie). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { Nearby.register(ctx) }
    }
}
