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
