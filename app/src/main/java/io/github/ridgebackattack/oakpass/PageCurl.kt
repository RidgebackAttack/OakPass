package io.github.ridgebackattack.oakpass

import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay

/**
 * Umblättern wie bei einer Buchseite: Die Seite wölbt sich um einen Zylinder, die Rückseite
 * (die andere Seite des Tickets) wird sichtbar, auf die Seite darunter fällt ein weicher Schatten.
 * Läuft ab Android 13 (RuntimeShader); darunter bleibt die bisherige Animation.
 */
object PageCurl {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 33

    /** t = 0: Seite liegt flach, t = 1: ganz umgeblättert. y = Griffhöhe (0 oben … 1 unten). */
    data class Frame(val t: Float, val y: Float)

    internal const val SHADER = """
uniform shader content;
uniform shader back;
uniform float2 res;
uniform float2 a;
uniform float2 n;
uniform float r;
uniform float hasBack;
const float PI = 3.14159265;

bool ins(float2 q) { return q.x >= 0.0 && q.y >= 0.0 && q.x <= res.x && q.y <= res.y; }

half4 main(float2 p) {
    float s = dot(p - a, n);
    float2 b = p - n * s;
    float sb = -1.0;
    if (s <= r) { sb = s > 0.0 ? (PI - asin(s / r)) * r : PI * r - s; }
    float2 qb = b + n * sb;
    if (sb > 0.0 && ins(qb)) {
        half mask = content.eval(qb).a;
        if (mask > 0.0) {
            half4 c = hasBack > 0.5 ? back.eval(float2(res.x - qb.x, qb.y)) : half4(0.0);
            half3 paper = half3(0.94, 0.92, 0.87);
            half3 rgb = c.rgb + paper * (1.0 - c.a) * mask;
            half alpha = max(c.a, mask);
            float l = s > 0.0 ? 0.80 + 0.20 * sqrt(max(0.0, 1.0 - s / r)) : 0.97 - 0.12 * exp(s / (r * 0.7));
            return half4(rgb * half(l), alpha);
        }
    }
    if (s > 0.0 && s <= r) {
        float2 qf = b + n * asin(s / r) * r;
        if (ins(qf)) {
            half4 c = content.eval(qf);
            float d = 1.0 - 0.45 * (s / r) * (s / r);
            return half4(c.rgb * half(d), c.a);
        }
        return half4(0.0, 0.0, 0.0, 0.40);
    }
    if (s <= 0.0) { return content.eval(p); }
    // Schatten der gewölbten Seite auf der Seite darunter
    return half4(0.0, 0.0, 0.0, half(0.45 * exp(-(s - r) / (r * 0.9))));
}
"""
}

/** Wölbt den Inhalt als Buchseite. [frame] liefert den aktuellen Stand (null = flach, ohne Effekt). */
@Composable
fun Modifier.pageCurl(frame: () -> PageCurl.Frame?, back: ImageBitmap?): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    return pageCurl33(frame, back)
}

@RequiresApi(33)
@Composable
private fun Modifier.pageCurl33(frame: () -> PageCurl.Frame?, back: ImageBitmap?): Modifier {
    val shader = remember { RuntimeShader(PageCurl.SHADER) }
    val backShader = remember(back) {
        back?.let {
            var bmp = it.asAndroidBitmap()
            if (bmp.config == android.graphics.Bitmap.Config.HARDWARE) bmp = bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
            BitmapShader(bmp, Shader.TileMode.DECAL, Shader.TileMode.DECAL)
        }
    }
    val empty = remember { BitmapShader(android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888), Shader.TileMode.DECAL, Shader.TileMode.DECAL) }
    return graphicsLayer {
        val f = frame()
        if (f == null || f.t <= 0f) {
            renderEffect = null
            return@graphicsLayer
        }
        val w = size.width
        val h = size.height
        val r = w * 0.13f
        val rest = w * 1.2f
        val end = -w - Math.PI.toFloat() * r * 1.4f
        val ax = rest + (end - rest) * f.t
        val ay = f.y * h
        // Griff unten: die untere Ecke löst sich zuerst
        val tilt = (f.y - 0.5f) * 0.7f
        val len = kotlin.math.sqrt(1f + tilt * tilt)
        shader.setFloatUniform("res", w, h)
        shader.setFloatUniform("a", ax, ay)
        shader.setFloatUniform("n", 1f / len, tilt / len)
        shader.setFloatUniform("r", r)
        shader.setFloatUniform("hasBack", if (backShader != null) 1f else 0f)
        shader.setInputShader("back", backShader ?: empty)
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}

/**
 * Zeichnet [content] unsichtbar und liefert ein Bild davon (für die Rückseite beim Umblättern).
 * Beeinflusst weder die Größe des Elternelements noch nimmt es Berührungen an.
 */
@Composable
fun BoxScope.HiddenCapture(key: Any, onImage: (ImageBitmap) -> Unit, content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer()
    // Nach dem Abbilden wieder entfernen: spart Neuaufbau und Zeichnen im Hintergrund
    var done by remember(key) { mutableStateOf(false) }
    if (!done) Box(Modifier.matchParentSize()) {
        Box(
            Modifier.wrapContentHeight(align = Alignment.Top, unbounded = true)
                .drawWithContent { layer.record { this@drawWithContent.drawContent() } }
                .pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                },
        ) { content() }
    }
    LaunchedEffect(key) {
        delay(450)
        runCatching { onImage(layer.toImageBitmap()) }
        done = true
    }
}
