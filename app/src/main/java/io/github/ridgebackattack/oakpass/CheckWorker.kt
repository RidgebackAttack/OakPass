package io.github.ridgebackattack.oakpass

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * Läuft regelmäßig im Hintergrund (alle 15 Minuten, so oft erlaubt Android):
 * Termin-Erinnerungen, Ablauf-Hinweise, automatisches Archivieren und Ticket-Aktualisierungen.
 */
class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        runCatching { Checks.run(ctx) }.onFailure { DebugLog.error("Hintergrundprüfung", it) }
        val prefs = Prefs(ctx)
        if (prefs.passUpdates && now() - prefs.lastPassCheck > 4 * HOUR) {
            runCatching { PassUpdater.updateAll(ctx) }
        }
        if (prefs.nearby && prefs.storeLookup) runCatching { StoreArea.refreshFromLastKnown(ctx) }
        return Result.success()
    }

    companion object {
        const val HOUR = 60 * 60 * 1000L

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(false).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("checks", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}

object Checks {
    private const val HOUR = CheckWorker.HOUR
    private const val DAY = 24 * HOUR

    fun run(ctx: Context, t: Long = now()) {
        val prefs = Prefs(ctx)
        val notified = prefs.notified.toMutableSet()
        val before = notified.toSet()
        val cards = CardStore.visible()

        if (prefs.autoArchive) {
            val toArchive = cards.filter { !it.archived && shouldArchive(ctx, it, t) }
            toArchive.forEach { CardStore.save(it.copy(archived = true)) }
        }

        val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, appLocale())
        val dOnly = DateFormat.getDateInstance(DateFormat.MEDIUM, appLocale())
        for (c in CardStore.visible().filter { it.active }) {
            // Termin: Vorlauf wie eingestellt, bis kurz nach Beginn
            val ev = c.eventAt
            if (prefs.eventReminder && ev != null) {
                val key = "evt:${c.id}:$ev"
                val start = ev - prefs.eventLead * 60_000L
                if (prefs.lockTicket && !c.locked && c.format != Barcodes.NONE && c.number.isNotEmpty()) {
                    // Ticket mit Barcode bleibt bis zwei Stunden nach Beginn stehen (auch auf dem Sperrbildschirm)
                    val inWindow = t >= start && t <= ev + 2 * HOUR
                    if (inWindow && "lockoff:${c.id}:$ev" !in notified) {
                        LockTicket.show(ctx, c, key)
                        notified += key
                    } else if (!inWindow && key in notified && c.id !in prefs.lockPinned) LockTicket.hide(ctx, c.id)
                } else if (key !in notified && t >= start && t <= ev + HOUR) {
                    val pass = PassCache.get(ctx, c.pass)
                    val text = pass?.locations?.firstNotNullOfOrNull { it.text } ?: str(R.string.notif_event_text, df.format(Date(ev)))
                    Notifications.show(ctx, Notifications.CH_TICKETS, key.hashCode(), c.displayName, text, c.id)
                    notified += key
                }
            }
            // Ablauf: eine Woche vorher und am letzten Tag, bei Sanifair-Bons zusätzlich 30 Tage vorher
            val exp = c.expiresAt
            if (prefs.expiryReminder && exp != null && exp > t) {
                val bon = Sanifair.isBon(c)
                // Bons laufen immer zum Jahresende ab: gleiche Fristen in einer Meldung zusammenfassen
                val group = if (bon) Sanifair.bons().filter { it.expiresAt == exp } else listOf(c)
                val stage = when {
                    exp - t <= DAY -> 0
                    exp - t <= 7 * DAY -> 1
                    bon && exp - t <= Sanifair.WARN_DAYS * DAY -> 2
                    else -> null
                }
                val keys = listOf("exp1", "exp7", "exp30")
                if (stage != null && "${keys[stage]}:${c.id}:$exp" !in notified) {
                    val title = if (bon) c.displayName + " · " + Sanifair.summary(group).subtitle else c.displayName
                    val text = str(if (stage == 0) R.string.notif_expires_today else R.string.notif_expires_soon, dOnly.format(Date(exp)))
                    Notifications.show(ctx, Notifications.CH_EXPIRY, "${keys[stage]}:${c.id}:$exp".hashCode(), title, text, c.id)
                    // Frühere Stufen gelten damit als erledigt
                    group.forEach { g -> for (i in stage until keys.size) notified += "${keys[i]}:${g.id}:$exp" }
                }
            }
        }
        // Sperrbildschirm: archivierte Karten abnehmen, angeheftete auffrischen
        cards.filter { (!it.active || it.locked) && it.id !in prefs.lockPinned }.forEach { LockTicket.hide(ctx, it.id) }
        LockTicket.refreshPinned(ctx)
        // Alte Einträge vergessen (Karten, die es nicht mehr gibt)
        val ids = cards.map { it.id }.toSet()
        val bucket = t / (6 * HOUR)
        notified.retainAll { k ->
            val p = k.split(":")
            (p.getOrNull(1)?.let { it in ids || it == Sanifair.STACK } ?: false) && !(p[0] == "near" && (p.getOrNull(2)?.toLongOrNull() ?: 0) < bucket - 1)
        }
        if (notified != before) prefs.notified = notified
        FileStore.removeUnused(ctx)
        // Automatische Widgets wechseln je nach Tageszeit (Ticket von heute, sonst Favorit)
        runCatching { CardWidget.refreshAll(ctx) }
        runCatching { FavoritesWidget.refreshAll(ctx) }
    }

    /** Ungültig gewordene Tickets und Karten, deren Termin bzw. Ablauf mehr als einen Tag zurückliegt. */
    fun shouldArchive(ctx: Context, c: Card, t: Long): Boolean {
        if (c.isPass && PassCache.get(ctx, c.pass)?.voided == true) return true
        c.expiresAt?.let { if (it < t - DAY) return true }
        val ev = c.eventAt ?: return false
        return Categories.isTicket(c.category) && ev < t - DAY && (c.expiresAt == null || c.expiresAt < t)
    }
}
