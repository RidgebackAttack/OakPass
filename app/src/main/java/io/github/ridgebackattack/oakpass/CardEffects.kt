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
 * Der Sensor läuft nur, solange die Karte zu sehen ist.
 */
@Composable
fun rememberTilt(): State<Offset> {
    val ctx = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val x = (-e.values[0] / 9.81f).coerceIn(-1f, 1f)
                // Handy hält man meist leicht gekippt: Ruhelage bei ca. 35°
                val y = ((e.values[1] / 9.81f) - 0.55f).coerceIn(-1f, 1f)
                val old = tilt.value
                tilt.value = Offset(old.x + (x - old.x) * 0.15f, old.y + (y - old.y) * 0.15f)
            }

            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        if (sensor != null) sm?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm?.unregisterListener(listener) }
    }
    return tilt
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
class TicketShape(private val corner: Float, private val notchY: Float?, private val notchRadius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val card = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), corner, corner)) }
        val y = notchY ?: return Outline.Generic(card)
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
