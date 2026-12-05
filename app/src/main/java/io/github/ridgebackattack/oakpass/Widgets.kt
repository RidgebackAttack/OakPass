package io.github.ridgebackattack.oakpass

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.text.TextUtils
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.content.res.ResourcesCompat

/** Widget für den Startbildschirm: eine Karte mit Barcode, Antippen öffnet sie. */
class CardWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(ctx, mgr, it) }
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle?) {
        update(ctx, mgr, id)
    }

    override fun onDeleted(ctx: Context, ids: IntArray) {
        val p = Prefs(ctx)
        ids.forEach { p.setWidgetCard(it, null) }
    }

    companion object {
        fun refreshAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            mgr.getAppWidgetIds(ComponentName(ctx, CardWidget::class.java)).forEach { update(ctx, mgr, it) }
        }

        fun update(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val cardId = Prefs(ctx).widgetCard(id)
            val auto = cardId == AUTO
            val card = if (auto) SmartPick.card(ctx) else cardId?.let { CardStore.get(it) }
            val opts = mgr.getAppWidgetOptions(id)
            val density = ctx.resources.displayMetrics.density
            val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250).coerceIn(110, 600)
            val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 150).coerceIn(80, 600)
            val w = (wDp * density).toInt().coerceAtMost(900)
            val h = (hDp * density).toInt().coerceAtMost(900)
            val views = RemoteViews(ctx.packageName, R.layout.widget_card)
            views.setImageViewBitmap(R.id.widget_image, draw(ctx, card, w, h, emptyText = if (auto) ctx.getString(R.string.widget_auto_empty) else null))
            views.setContentDescription(R.id.widget_image, card?.displayName ?: ctx.getString(R.string.widget_pick))
            val open = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (card != null) open.putExtra(MainActivity.EXTRA_CARD, card.id)
            views.setOnClickPendingIntent(
                R.id.widget_image,
                PendingIntent.getActivity(ctx, 9000 + id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            mgr.updateAppWidget(id, views)
        }

        /** Gespeicherter Wert für „Automatisch“ (Ticket von heute, sonst Favorit). */
        const val AUTO = "auto"

        /** Karte als Bild zeichnen (Farbe, Name, Barcode auf Weiß). Geschützte Karten ohne Barcode. */
        fun draw(ctx: Context, card: Card?, w: Int, h: Int, emptyText: String? = null): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val d = ctx.resources.displayMetrics.density
            val bg = card?.let { CardColors.of(it) } ?: 0xFF2F5D43.toInt()
            val fg = CardColors.onColor(bg)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = bg
            c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 20 * d, 20 * d, p)
            val font = runCatching { ResourcesCompat.getFont(ctx, R.font.manrope_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; textSize = 15 * d; typeface = font }
            val pad = 12 * d
            val title = card?.displayName ?: emptyText ?: ctx.getString(R.string.widget_pick)
            // Kleines Logo vor dem Namen
            val logo = card?.logo?.let { runCatching { BitmapFactory.decodeFile(FileStore.file(ctx, it).absolutePath) }.getOrNull() }
            var textX = pad
            if (logo != null) {
                val ls = 20 * d
                p.color = 0xFFFFFFFF.toInt()
                c.drawRoundRect(RectF(pad, pad, pad + ls, pad + ls), 4 * d, 4 * d, p)
                val sc = minOf((ls - 4 * d) / logo.width, (ls - 4 * d) / logo.height)
                val lw = logo.width * sc
                val lh = logo.height * sc
                c.drawBitmap(logo, null, RectF(pad + (ls - lw) / 2, pad + (ls - lh) / 2, pad + (ls + lw) / 2, pad + (ls + lh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                textX = pad + ls + 8 * d
            }
            val ellipsized = TextUtils.ellipsize(title, android.text.TextPaint(tp), w - textX - pad, TextUtils.TruncateAt.END).toString()
            c.drawText(ellipsized, textX, pad + 15 * d, tp)
            if (card == null) return bmp
            val top = pad + 24 * d
            val boxW = w - 2 * pad
            val boxH = h - top - pad
            if (boxH < 30 * d) return bmp
            if (card.locked) {
                val lp = Paint(tp).apply { textSize = 14 * d; typeface = Typeface.DEFAULT; alpha = 210 }
                c.drawText("🔒 " + ctx.getString(R.string.card_locked_hint), pad, top + boxH / 2, lp)
                return bmp
            }
            val code = Barcodes.renderScaled(card.number, card.format, card.encoding, (boxW - 16 * d).toInt(), (boxH - 16 * d).toInt())
            if (code != null) {
                p.color = 0xFFFFFFFF.toInt()
                c.drawRoundRect(RectF(pad, top, pad + boxW, top + boxH), 10 * d, 10 * d, p)
                c.drawBitmap(code, pad + (boxW - code.width) / 2, top + (boxH - code.height) / 2, null)
            } else {
                val np = Paint(tp).apply { textSize = 18 * d; typeface = Typeface.MONOSPACE }
                c.drawText(card.number.take(32), pad, top + boxH / 2, np)
            }
            return bmp
        }
    }
}

/** Auswahl der Karte beim Anlegen des Widgets. */
class WidgetConfigActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val cards = CardStore.visible().filter { it.active }.sortedBy { it.displayName.lowercase() }
        setContent {
            AppTheme {
                Scaffold(topBar = { TopAppBar(title = { Text(str(R.string.widget_pick)) }) }) { pad ->
                    run {
                        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                            item(key = "auto") {
                                androidx.compose.material3.ListItem(
                                    headlineContent = { Text(str(R.string.widget_auto)) },
                                    supportingContent = { Text(str(R.string.widget_auto_info)) },
                                    leadingContent = {
                                        androidx.compose.material3.Icon(
                                            androidx.compose.material.icons.Icons.Default.AutoAwesome, contentDescription = null,
                                            tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                                        )
                                    },
                                    modifier = Modifier.clickable { pick(widgetId, CardWidget.AUTO) }.padding(horizontal = 4.dp),
                                )
                            }
                            items(cards, key = { it.id }) { card ->
                                Column(Modifier.clickable { pick(widgetId, card.id) }.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                    CardTile(card, compact = true, onClick = { pick(widgetId, card.id) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun pick(widgetId: Int, cardId: String) {
        Prefs(this).setWidgetCard(widgetId, cardId)
        CardWidget.update(this, AppWidgetManager.getInstance(this), widgetId)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }
}

/** Welche Karte gerade passt: Ticket von heute (mit Barcode), sonst der meistgenutzte Favorit, sonst die meistgenutzte Karte. */
object SmartPick {
    private const val HOUR = 3600_000L

    fun card(ctx: Context, t: Long = now()): Card? {
        val cards = CardStore.visible().filter { it.active }
        return ticketNow(cards, t) ?: ranked(ctx, cards).firstOrNull()
    }

    /** Termin von 2 Stunden vor jetzt bis Ende des Tages (mindestens 12 Stunden voraus). */
    fun ticketNow(cards: List<Card>, t: Long): Card? {
        val endOfDay = java.util.Calendar.getInstance().apply {
            timeInMillis = t
            set(java.util.Calendar.HOUR_OF_DAY, 23); set(java.util.Calendar.MINUTE, 59); set(java.util.Calendar.SECOND, 59)
        }.timeInMillis
        val until = maxOf(endOfDay, t + 12 * HOUR)
        return cards.filter { c ->
            c.format != Barcodes.NONE && c.number.isNotEmpty() && c.eventAt?.let { it >= t - 2 * HOUR && it <= until } == true
        }.minByOrNull { it.eventAt ?: Long.MAX_VALUE }
    }

    /** Favoriten zuerst (eigene Reihenfolge bzw. Nutzung), dann die übrigen nach Nutzung; Stapel nur einmal. */
    fun ranked(ctx: Context, cards: List<Card>): List<Card> {
        val prefs = Prefs(ctx)
        val usage = prefs.usage()
        val custom = prefs.sortMode == "custom"
        val byUse = compareByDescending<Card> { usage[it.id]?.count ?: 0 }.thenBy { it.displayName.lowercase() }
        val favCmp = if (custom) compareBy<Card> { if (it.order > 0) it.order else Long.MAX_VALUE }.then(byUse) else byUse
        val fav = cards.filter { it.favorite }.sortedWith(favCmp)
        val other = cards.filter { !it.favorite }.sortedWith(byUse)
        return (fav + other).distinctBy { it.stack.ifBlank { "#" + it.id } }
    }
}

/** Widget mit vier Karten (Favoriten), Antippen öffnet die jeweilige Karte. */
class FavoritesWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(ctx, mgr, it) }
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle?) {
        update(ctx, mgr, id)
    }

    companion object {
        private val SLOTS = intArrayOf(R.id.fav_0, R.id.fav_1, R.id.fav_2, R.id.fav_3)

        fun refreshAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            mgr.getAppWidgetIds(ComponentName(ctx, FavoritesWidget::class.java)).forEach { update(ctx, mgr, it) }
        }

        fun update(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val cards = SmartPick.ranked(ctx, CardStore.visible().filter { it.active }).take(4)
            val opts = mgr.getAppWidgetOptions(id)
            val density = ctx.resources.displayMetrics.density
            val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250).coerceIn(110, 600)
            val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 150).coerceIn(80, 600)
            val w = ((wDp / 2 - 6) * density).toInt().coerceIn(40, 600)
            val h = ((hDp / 2 - 6) * density).toInt().coerceIn(30, 400)
            val views = RemoteViews(ctx.packageName, R.layout.widget_favorites)
            SLOTS.forEachIndexed { i, slot ->
                val c = cards.getOrNull(i)
                if (c == null) {
                    views.setViewVisibility(slot, android.view.View.INVISIBLE)
                    return@forEachIndexed
                }
                views.setViewVisibility(slot, android.view.View.VISIBLE)
                views.setImageViewBitmap(slot, tile(ctx, c, w, h))
                views.setContentDescription(slot, c.displayName)
                val open = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_CARD, c.id)
                views.setOnClickPendingIntent(
                    slot,
                    PendingIntent.getActivity(ctx, 20000 + id * 4 + i, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
                )
            }
            mgr.updateAppWidget(id, views)
        }

        /** Kleine Karte: Farbe, Logo bzw. Initialen, Name. */
        private fun tile(ctx: Context, card: Card, w: Int, h: Int): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val d = ctx.resources.displayMetrics.density
            val bg = CardColors.of(card)
            val fg = CardColors.onColor(bg)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
            c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 16 * d, 16 * d, p)
            val pad = 10 * d
            val nameSize = 13 * d
            val iconBox = minOf(h - 2 * pad - nameSize - 6 * d, w - 2 * pad, 44 * d)
            val logo = card.logo?.let { runCatching { BitmapFactory.decodeFile(FileStore.file(ctx, it).absolutePath) }.getOrNull() }
            if (iconBox > 16 * d) {
                val r = RectF(pad, pad, pad + iconBox, pad + iconBox)
                if (logo != null) {
                    p.color = 0xFFFFFFFF.toInt()
                    c.drawRoundRect(r, 8 * d, 8 * d, p)
                    val inner = iconBox - 8 * d
                    val sc = minOf(inner / logo.width, inner / logo.height)
                    val lw = logo.width * sc
                    val lh = logo.height * sc
                    c.drawBitmap(logo, null, RectF(r.centerX() - lw / 2, r.centerY() - lh / 2, r.centerX() + lw / 2, r.centerY() + lh / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                } else {
                    p.color = (fg and 0x00FFFFFF) or 0x2A000000
                    c.drawOval(r, p)
                    val font = runCatching { ResourcesCompat.getFont(ctx, R.font.fraunces_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
                    val ip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; textSize = iconBox * 0.4f; typeface = font; textAlign = Paint.Align.CENTER }
                    c.drawText(Shortcuts.initials(card.displayName), r.centerX(), r.centerY() - (ip.descent() + ip.ascent()) / 2, ip)
                }
            }
            val font = runCatching { ResourcesCompat.getFont(ctx, R.font.manrope_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
            val tp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; textSize = nameSize; typeface = font }
            val name = (if (card.locked) "🔒 " else "") + card.displayName
            val text = TextUtils.ellipsize(name, tp, w - 2 * pad, TextUtils.TruncateAt.END).toString()
            c.drawText(text, pad, h - pad, tp)
            return bmp
        }
    }
}

/** Verknüpfungen am App-Icon (lange drücken): die meistgenutzten Karten. */
object Shortcuts {
    fun update(ctx: Context) {
        val usage = Prefs(ctx).usage()
        val top = CardStore.visible().filter { it.active }
            .sortedWith(compareByDescending<Card> { it.favorite }.thenByDescending { usage[it.id]?.count ?: 0 })
            .take(4)
        val list = top.mapIndexed { i, c -> build(ctx, c).setRank(i).build() }
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(ctx, list) }
    }

    private fun build(ctx: Context, c: Card): ShortcutInfoCompat.Builder {
        val intent = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(MainActivity.EXTRA_CARD, c.id)
        return ShortcutInfoCompat.Builder(ctx, "card_" + c.id)
            .setShortLabel(c.displayName.take(24).ifBlank { "OakPass" })
            .setLongLabel(c.displayName.take(48).ifBlank { "OakPass" })
            .setIcon(IconCompat.createWithAdaptiveBitmap(icon(ctx, c)))
            .setIntent(intent)
    }

    /** Farbiger Kreis mit Anfangsbuchstaben (adaptives Icon, 108 dp mit Rand). */
    fun icon(ctx: Context, c: Card): Bitmap {
        val size = (108 * ctx.resources.displayMetrics.density).toInt().coerceAtMost(432)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = CardColors.of(c)
        // Mit Logo: Logo mittig auf Weiß (sichtbar ist nur der innere Teil des adaptiven Icons)
        val logo = c.logo?.let { runCatching { BitmapFactory.decodeFile(FileStore.file(ctx, it).absolutePath) }.getOrNull() }
        if (logo != null) {
            canvas.drawColor(0xFFFFFFFF.toInt())
            val box = size * 0.5f
            val sc = minOf(box / logo.width, box / logo.height)
            val w = logo.width * sc
            val h = logo.height * sc
            canvas.drawBitmap(logo, null, RectF((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            return bmp
        }
        canvas.drawColor(bg)
        val font = runCatching { ResourcesCompat.getFont(ctx, R.font.fraunces_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = CardColors.onColor(bg); textSize = size * 0.34f; typeface = font; textAlign = Paint.Align.CENTER
        }
        val letters = initials(c.displayName)
        canvas.drawText(letters, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2, p)
        return bmp
    }

    fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            words.isEmpty() -> "?"
            words.size == 1 -> words[0].take(2).replaceFirstChar { it.uppercase() }
            else -> (words[0].take(1) + words[1].take(1)).uppercase()
        }
    }

    /** Einzelne Karte direkt auf den Startbildschirm legen. */
    fun pin(ctx: Context, c: Card): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) return false
        return ShortcutManagerCompat.requestPinShortcut(ctx, build(ctx, c).build(), null)
    }
}

/** Kachel in den Schnelleinstellungen: öffnet OakPass (auch vom Sperrbildschirm aus nach dem Entsperren). */
class QuickTile : TileService() {
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        Prefs(this).usage().maxByOrNull { it.value.count }?.let { (id, _) ->
            if (CardStore.get(id)?.favorite == true) intent.putExtra(MainActivity.EXTRA_CARD, id)
        }
        val run = Runnable {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
        if (isLocked) unlockAndRun(run) else run.run()
    }
}
