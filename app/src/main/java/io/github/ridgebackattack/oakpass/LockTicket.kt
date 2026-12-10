package io.github.ridgebackattack.oakpass

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date

/**
 * Ticket auf dem Sperrbildschirm: eine stehende Benachrichtigung mit dem Barcode als Bild – wie bei Google Wallet
 * am Reisetag. Erscheint automatisch rund um den Termin oder wird von Hand an eine Karte geheftet.
 */
object LockTicket {
    private const val ACTION_HIDE = "io.github.ridgebackattack.oakpass.LOCK_HIDE"
    const val ACTION_HIDE_NEARBY = "io.github.ridgebackattack.oakpass.NEARBY_HIDE"
    const val EXTRA_CARD = "card"
    const val EXTRA_KEY = "key"

    fun notificationId(cardId: String) = ("lock$cardId").hashCode()

    /** Barcode im Seitenverhältnis 2:1 auf Weiß (so schneidet Android das Bild nicht ab). */
    fun image(card: Card): Bitmap? {
        if (card.format == Barcodes.NONE || card.number.isEmpty()) return null
        val w = 1024
        val h = 512
        val code = if (Barcodes.isLinear(card.format)) Barcodes.renderScaled(card.number, card.format, card.encoding, 940, 300)
        else Barcodes.renderScaled(card.number, card.format, card.encoding, 940, 470)
        code ?: return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(code, (w - code.width) / 2f, (h - code.height) / 2f, null)
        return out
    }

    private fun summary(ctx: Context, card: Card): String {
        val pass = PassCache.get(ctx, card.pass)
        val parts = mutableListOf<String>()
        card.eventAt?.let { parts += DateFormat.getTimeInstance(DateFormat.SHORT, appLocale()).format(Date(it)) }
        if (pass != null) {
            if (pass.style == "boardingPass" && pass.primary.size >= 2) parts += pass.primary[0].value + " → " + pass.primary[1].value
            else pass.primary.firstOrNull()?.let { parts += it.value }
            pass.header.forEach { f -> parts += listOf(f.label, f.value).filter { it.isNotBlank() }.joinToString(" ") }
        }
        if (parts.isEmpty()) parts += card.altText.ifBlank { if (Barcodes.printable(card.number)) card.number else "" }
        return parts.filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** Zeigt bzw. aktualisiert die Benachrichtigung (ohne erneuten Ton). [key] merkt sich „ausgeblendet“. */
    fun show(ctx: Context, card: Card, key: String) {
        if (card.locked) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_CARD, card.id)
        val hide = Intent(ctx, LockTicketReceiver::class.java).setAction(ACTION_HIDE)
            .putExtra(EXTRA_CARD, card.id).putExtra(EXTRA_KEY, key)
        val id = notificationId(card.id)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val b = NotificationCompat.Builder(ctx, Notifications.CH_TICKETS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(card.displayName)
            .setContentText(summary(ctx, card))
            .setContentIntent(PendingIntent.getActivity(ctx, id, open, flags))
            .addAction(0, ctx.getString(R.string.lock_hide), PendingIntent.getBroadcast(ctx, id, hide, flags))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setColor(CardColors.of(card))
        card.eventAt?.let { b.setWhen(it).setShowWhen(true) }
        val logo = card.logo?.let { runCatching { BitmapFactory.decodeFile(FileStore.file(ctx, it).absolutePath) }.getOrNull() }
        b.setLargeIcon(logo ?: Shortcuts.icon(ctx, card))
        val img = image(card)
        if (img != null) {
            val style = NotificationCompat.BigPictureStyle().bigPicture(img)
            // Ab Android 12 schon im eingeklappten Zustand als Vorschau
            if (Build.VERSION.SDK_INT >= 31) style.showBigPictureWhenCollapsed(true)
            b.setStyle(style)
        }
        ctx.getSystemService(NotificationManager::class.java).notify(id, b.build())
    }

    /** Laden in der Nähe: Hinweis mit Barcode, auf dem Sperrbildschirm sichtbar; verschwindet beim Verlassen. */
    fun showNearby(ctx: Context, card: Card, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val id = nearbyId(card.id)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_CARD, card.id)
        val hide = Intent(ctx, LockTicketReceiver::class.java).setAction(ACTION_HIDE_NEARBY).putExtra(EXTRA_CARD, card.id)
        val openPi = PendingIntent.getActivity(ctx, id, open, flags)
        val b = NotificationCompat.Builder(ctx, Notifications.CH_NEARBY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(card.displayName)
            .setContentText(text)
            .setContentIntent(openPi)
            .addAction(0, ctx.getString(R.string.open), openPi)
            .addAction(0, ctx.getString(R.string.lock_hide), PendingIntent.getBroadcast(ctx, id, hide, flags))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setColor(CardColors.of(card))
        val logo = card.logo?.let { runCatching { BitmapFactory.decodeFile(FileStore.file(ctx, it).absolutePath) }.getOrNull() }
        b.setLargeIcon(logo ?: Shortcuts.icon(ctx, card))
        // Geschützte Karten: nur der Hinweis, kein Code und auf dem Sperrbildschirm ohne Inhalt
        val img = if (card.locked || !Prefs(ctx).nearbyBarcode) null else image(card)
        if (img != null) {
            val style = NotificationCompat.BigPictureStyle().bigPicture(img)
            if (Build.VERSION.SDK_INT >= 31) style.showBigPictureWhenCollapsed(true)
            b.setStyle(style).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        } else {
            b.setVisibility(if (card.locked) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
        }
        ctx.getSystemService(NotificationManager::class.java).notify(id, b.build())
    }

    fun hideNearby(ctx: Context, cardId: String) {
        ctx.getSystemService(NotificationManager::class.java).cancel(nearbyId(cardId))
    }

    private fun nearbyId(cardId: String) = ("near$cardId").hashCode()

    fun hide(ctx: Context, cardId: String) {
        ctx.getSystemService(NotificationManager::class.java).cancel(notificationId(cardId))
    }

    fun isPinned(ctx: Context, cardId: String) = cardId in Prefs(ctx).lockPinned

    /** Von Hand anheften – bleibt, bis man es wieder abnimmt. */
    fun pin(ctx: Context, card: Card) {
        val p = Prefs(ctx)
        p.lockPinned = p.lockPinned + card.id
        show(ctx, card, "pin:${card.id}")
    }

    fun unpin(ctx: Context, cardId: String) {
        val p = Prefs(ctx)
        p.lockPinned = p.lockPinned - cardId
        hide(ctx, cardId)
    }

    /** Für den Hintergrund-Lauf: angeheftete Karten zeigen, nicht mehr aktive abnehmen. */
    fun refreshPinned(ctx: Context) {
        val p = Prefs(ctx)
        for (id in p.lockPinned) {
            val c = CardStore.get(id)
            // Geschützte Karten nie offen auf dem Sperrbildschirm
            if (c == null || !c.active || c.locked) unpin(ctx, id) else show(ctx, c, "pin:$id")
        }
    }
}

/** „Ausblenden“ in der Benachrichtigung. */
class LockTicketReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(LockTicket.EXTRA_CARD) ?: return
        if (intent.action == LockTicket.ACTION_HIDE_NEARBY) {
            LockTicket.hideNearby(ctx, id)
            return
        }
        val key = intent.getStringExtra(LockTicket.EXTRA_KEY) ?: ""
        if (key.startsWith("pin:")) LockTicket.unpin(ctx, id)
        else {
            val p = Prefs(ctx)
            p.notified = p.notified + "lockoff:$id:${key.substringAfterLast(':')}"
            LockTicket.hide(ctx, id)
        }
    }
}
