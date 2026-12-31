package io.github.ridgebackattack.oakpass

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

class App : Application() {
    /** Für Arbeiten, die die aktuelle Ansicht überdauern (Speichern, Sync anstoßen …). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    companion object {
        lateinit var instance: App
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        DebugLog.install(this)
        CardStore.load(this)
        scope.launch {
            runCatching { Notifications.createChannels(this@App) }
            runCatching { SyncScheduler.schedulePeriodic(this@App) }
            runCatching { CheckWorker.schedule(this@App) }
            runCatching { Shortcuts.update(this@App) }
            runCatching { Nearby.register(this@App, force = false) }
            runCatching { Logos.ensureBonLogo(this@App) }
        }
        // Tickets schon einmal lesen, damit die Liste ohne Verzögerung erscheint
        scope.launch(Dispatchers.IO) {
            CardStore.visible().filter { it.isPass && !it.archived }.take(40).forEach { runCatching { PassCache.get(this@App, it.pass) } }
        }
    }
}

/** Übersetzter Text; funktioniert überall (auch außerhalb von Compose). */
fun str(@StringRes id: Int, vararg args: Any): String =
    if (args.isEmpty()) App.instance.getString(id) else App.instance.getString(id, *args)

/** Text mit Einzahl/Mehrzahl; ohne weitere Werte wird die Anzahl eingesetzt. */
fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String =
    App.instance.resources.getQuantityString(id, count, *(if (args.isEmpty()) arrayOf<Any>(count) else args))

/** Sprache der App (berücksichtigt die Sprachwahl pro App ab Android 13). */
fun appLocale(): Locale = App.instance.resources.configuration.locales[0] ?: Locale.getDefault()

fun now(): Long = System.currentTimeMillis()

object Notifications {
    const val CH_TICKETS = "tickets"
    const val CH_UPDATES = "updates"
    const val CH_NEARBY = "nearby"
    const val CH_EXPIRY = "expiry"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        listOf(
            NotificationChannel(CH_TICKETS, ctx.getString(R.string.ch_tickets), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_UPDATES, ctx.getString(R.string.ch_updates), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_NEARBY, ctx.getString(R.string.ch_nearby), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_EXPIRY, ctx.getString(R.string.ch_expiry), NotificationManager.IMPORTANCE_DEFAULT),
        ).forEach { nm.createNotificationChannel(it) }
    }

    fun allowed(ctx: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Benachrichtigung, die beim Antippen die Karte öffnet. */
    fun show(ctx: Context, channel: String, id: Int, title: String, text: String, cardId: String?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val intent = Intent(ctx, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (cardId != null) intent.putExtra(MainActivity.EXTRA_CARD, cardId)
        val pi = PendingIntent.getActivity(ctx, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setColor(0xFF2F5D43.toInt())
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(id, n)
    }
}
