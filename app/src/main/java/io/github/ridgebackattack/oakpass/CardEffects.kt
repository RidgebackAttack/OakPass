package io.github.ridgebackattack.oakpass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Neigung des Handys (x: links/rechts, y: vor/zurück, jeweils etwa -1…1), geglättet.
 * Ein gemeinsamer Sensor für alle sichtbaren Karten (beim Blättern liegen mehrere übereinander);
 * er läuft nur, solange eine Karte zu sehen ist, und im Energiesparmodus gar nicht.
 */
private object Tilt {
    val state = mutableStateOf(Offset.Zero)
    private var users = 0
    private var sm: SensorManager? = null
    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val x = (-e.values[0] / 9.81f).coerceIn(-1f, 1f)
            // Handy hält man meist leicht gekippt: Ruhelage bei ca. 35°
            val y = ((e.values[1] / 9.81f) - 0.55f).coerceIn(-1f, 1f)
            val old = state.value
            val nx = old.x + (x - old.x) * 0.15f
            val ny = old.y + (y - old.y) * 0.15f
            // winzige Änderungen nicht weitergeben: spart Neuzeichnen, wenn das Handy ruhig liegt
            if (kotlin.math.abs(nx - old.x) + kotlin.math.abs(ny - old.y) > 0.002f) state.value = Offset(nx, ny)
        }

        override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
    }

    fun acquire(ctx: Context) {
        if (users++ > 0) return
        val power = ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        if (power?.isPowerSaveMode == true) return
        val m = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val sensor = m.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        m.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        sm = m
    }

    fun release() {
        if (--users > 0) return
        users = 0
        sm?.unregisterListener(listener)
        sm = null
    }
}

@Composable
fun rememberTilt(): State<Offset> {
    val ctx = LocalContext.current.applicationContext
    DisposableEffect(Unit) {
        Tilt.acquire(ctx)
        onDispose { Tilt.release() }
    }
    return Tilt.state
}

/**
 * Holo-Glanz: ein heller Lichtfleck und ein zarter Regenbogenschimmer, die beim Kippen über die Karte wandern.
 * Wird hinter den Inhalt gezeichnet – der weiße Code-Kasten bleibt unberührt und gut lesbar.
 */
fun Modifier.holoGlare(tilt: State<Offset>, light: Boolean): Modifier = drawBehind {
    val t = tilt.value
    val center = Offset(size.width * (0.5f + t.x * 0.6f), size.height * (0.35f - t.y * 0.6f))
    drawRect(
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = if (light) 0.22f else 0.30f), Color.Transparent),
            center = center, radius = size.maxDimension * 0.55f,
        ),
    )
    val shift = (t.x + t.y) * size.width * 0.4f
    drawRect(
        Brush.linearGradient(
            listOf(
                Color.Transparent, Color(0x22FF6EC7), Color(0x2266D9FF), Color(0x22B4FF6E), Color(0x22FFE36E), Color.Transparent,
            ),
            start = Offset(shift - size.width * 0.3f, 0f), end = Offset(shift + size.width * 1.1f, size.height),
        ),
        blendMode = BlendMode.Screen,
    )
}

/** Kartenform mit zwei halbrunden Abriss-Kerben am linken und rechten Rand auf Höhe [notchY] (in Pixeln). */
class TicketShape(private val corner: Float, private val notchY: Float?, private val notchRadius: Float, private val centered: Boolean = false) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val card = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), corner, corner)) }
        val y = (if (centered) size.height / 2f else notchY) ?: return Outline.Generic(card)
        val notches = Path().apply {
            addOval(Rect(Offset(0f, y), notchRadius))
            addOval(Rect(Offset(size.width, y), notchRadius))
        }
        return Outline.Generic(Path.combine(PathOperation.Difference, card, notches))
    }

    override fun equals(other: Any?) = other is TicketShape && other.corner == corner && other.notchY == notchY && other.notchRadius == notchRadius
    override fun hashCode() = (corner.hashCode() * 31 + (notchY?.hashCode() ?: 0)) * 31 + notchRadius.hashCode()
}

val NOTCH_RADIUS = 12.dp

/**
 * OakTrails-Hintergrund: Himmel, blasse Sonne, zwei Hügelketten mit Tannen und ein Weg am unteren Rand.
 * Farben kommen aus dem aktuellen Farbschema (hell, dunkel, eigene Paletten), [tint] färbt leicht ein (Kartenansicht).
 */
@Composable
fun OakBackdrop(modifier: Modifier = Modifier, tint: Color? = null) {
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.4f
    // In der Kartenansicht übernehmen Himmel, Hügel und Bäume deutlich die Kartenfarbe
    val base = if (tint != null) androidx.compose.ui.graphics.lerp(cs.background, tint, if (dark) 0.16f else 0.14f) else cs.background
    val green = if (tint != null) androidx.compose.ui.graphics.lerp(cs.primary, tint, 0.7f) else cs.primary
    fun mix(c: Color, f: Float) = androidx.compose.ui.graphics.lerp(base, c, f)
    val sky = if (tint != null) mix(tint, if (dark) 0.18f else 0.30f) else mix(cs.primaryContainer, if (dark) 0.10f else 0.25f)
    val sun = mix(Oak.sun, if (dark) 0.16f else 0.38f)
    val farHill = mix(green, if (dark) 0.12f else 0.16f)
    val farTree = mix(green, if (dark) 0.18f else 0.24f)
    val nearHill = mix(green, if (dark) 0.26f else 0.34f)
    val nearTree = mix(green, if (dark) 0.34f else 0.46f)
    val trail = mix(Oak.path, if (dark) 0.22f else 0.70f)
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(base, base, sky), startY = 0f, endY = h))
        val top = h * 0.72f
        drawCircle(sun, radius = w * 0.10f, center = Offset(w * 0.78f, top - w * 0.02f))
        fun hill(y0: Float, amp: Float, phase: Float, color: Color) {
            val p = Path().apply {
                moveTo(0f, y0)
                var x = 0f
                while (x <= w) {
                    lineTo(x, y0 - amp * kotlin.math.sin((x / w) * 6.28f * 0.9f + phase))
                    x += w / 40
                }
                lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(p, color)
        }
        fun tree(x: Float, baseY: Float, height: Float, color: Color) {
            val half = height * 0.32f
            drawPath(Path().apply { moveTo(x, baseY - height); lineTo(x + half, baseY); lineTo(x - half, baseY); close() }, color)
            drawPath(Path().apply { moveTo(x, baseY - height * 0.72f); lineTo(x + half * 1.25f, baseY - height * 0.05f); lineTo(x - half * 1.25f, baseY - height * 0.05f); close() }, color)
        }
        val unit = minOf(w, h) / 10f
        hill(top + unit * 0.6f, unit * 0.35f, 0.4f, farHill)
        listOf(0.06f to 1.0f, 0.13f to 1.4f, 0.20f to 0.9f, 0.62f to 1.2f, 0.70f to 0.8f, 0.92f to 1.1f).forEach { (fx, s) ->
            tree(w * fx, top + unit * 0.75f, unit * 0.9f * s, farTree)
        }
        hill(top + unit * 1.6f, unit * 0.45f, 2.2f, nearHill)
        // Weg vom unteren Rand in die Hügel
        val path = Path().apply {
            moveTo(w * 0.36f, h)
            cubicTo(w * 0.46f, h - unit * 1.2f, w * 0.60f, h - unit * 1.0f, w * 0.56f, top + unit * 2.0f)
            cubicTo(w * 0.53f, top + unit * 1.6f, w * 0.62f, top + unit * 1.3f, w * 0.68f, top + unit * 1.15f)
        }
        drawPath(path, trail, style = androidx.compose.ui.graphics.drawscope.Stroke(width = unit * 0.32f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        listOf(0.03f to 1.6f, 0.11f to 1.1f, 0.24f to 1.3f, 0.80f to 1.7f, 0.88f to 1.2f, 0.97f to 1.4f).forEach { (fx, s) ->
            tree(w * fx, top + unit * 2.1f + unit * 0.3f * s, unit * 1.1f * s, nearTree)
        }
    }
}

/** Bildschirm mit OakTrails-Hintergrund; der Scaffold darin braucht containerColor = Transparent. */
@Composable
fun OakBackground(tint: Color? = null, content: @Composable () -> Unit) {
    // Farbwechsel (z. B. anderes Ticket im Stapel) sanft überblenden
    val animated = tint?.let { androidx.compose.animation.animateColorAsState(it, androidx.compose.animation.core.tween(450), label = "tint").value }
    Box(Modifier.fillMaxSize()) {
        OakBackdrop(Modifier.matchParentSize(), animated)
        content()
    }
}

/**
 * Hintergrund-Kunst einer Karte: eigenes Bild (leicht weich) oder das Logo stark vergrößert und verwischt,
 * sodass ein Farbverlauf in den Farben des Anbieters entsteht. Wallet-Pässe nur mit eigenem Bild.
 */
object CardArt {
    private val cache = android.util.LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(48)

    fun key(card: Card, pass: Pass?): String? = when {
        card.bgImage != null -> "bg:" + card.bgImage
        else -> null
    }

    fun cached(key: String) = cache.get(key)

    /** Im Hintergrund berechnen (Bild laden, verkleinern); Ergebnis wird zwischengespeichert. */
    fun build(ctx: Context, card: Card, key: String): androidx.compose.ui.graphics.ImageBitmap? {
        cache.get(key)?.let { return it }
        val out = runCatching {
            if (key.startsWith("bg:")) {
                val src = android.graphics.BitmapFactory.decodeFile(FileStore.file(ctx, card.bgImage!!).absolutePath) ?: return null
                // Etwas weich, damit Schrift darauf ruhig wirkt
                val s = 160f / maxOf(src.width, src.height)
                val small = android.graphics.Bitmap.createScaledBitmap(src, (src.width * s).toInt().coerceAtLeast(1), (src.height * s).toInt().coerceAtLeast(1), true)
                android.graphics.Bitmap.createScaledBitmap(small, small.width * 4, small.height * 4, true)
            } else {
                val logo = android.graphics.BitmapFactory.decodeFile(FileStore.file(ctx, card.logo!!).absolutePath) ?: return null
                // Logo groß auf die Kartenfarbe, dann auf wenige Pixel verkleinern → weicher Farbverlauf
                val w = 96
                val h = 60
                val canvasBmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(canvasBmp)
                c.drawColor(CardColors.of(card))
                val scale = maxOf(w / logo.width.toFloat(), h / logo.height.toFloat()) * 1.5f
                val lw = logo.width * scale
                val lh = logo.height * scale
                c.drawBitmap(logo, null, android.graphics.RectF((w - lw) / 2 - w * 0.12f, (h - lh) / 2, (w + lw) / 2 - w * 0.12f, (h + lh) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                val tiny = android.graphics.Bitmap.createScaledBitmap(canvasBmp, 8, 5, true)
                // Mehrstufig hochskalieren für einen glatten Verlauf
                val mid = android.graphics.Bitmap.createScaledBitmap(tiny, 32, 20, true)
                android.graphics.Bitmap.createScaledBitmap(mid, 192, 120, true)
            }
        }.getOrNull()?.asImageBitmap() ?: return null
        cache.put(key, out)
        return out
    }
}

/** Kunst der Karte laden (aus dem Zwischenspeicher sofort, sonst im Hintergrund). */
@Composable
fun rememberCardArt(card: Card, pass: Pass?): androidx.compose.ui.graphics.ImageBitmap? {
    val ctx = LocalContext.current
    val key = CardArt.key(card, pass) ?: return null
    val state = androidx.compose.runtime.produceState(CardArt.cached(key), key) {
        if (value == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { CardArt.build(ctx, card, key) }
    }
    return state.value
}

/** Bild über die ganze Fläche (mittig zugeschnitten) mit dunklem Schleier, damit weiße Schrift lesbar bleibt. */
fun Modifier.cardArt(art: androidx.compose.ui.graphics.ImageBitmap?): Modifier = if (art == null) this else drawBehind {
    val scale = maxOf(size.width / art.width, size.height / art.height)
    val dw = (art.width * scale).toInt()
    val dh = (art.height * scale).toInt()
    drawImage(
        art, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = androidx.compose.ui.unit.IntSize(art.width, art.height),
        dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - dw) / 2).toInt(), ((size.height - dh) / 2).toInt()),
        dstSize = androidx.compose.ui.unit.IntSize(dw, dh), filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
    )
    drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.12f), Color.Black.copy(alpha = 0.42f))))
}
