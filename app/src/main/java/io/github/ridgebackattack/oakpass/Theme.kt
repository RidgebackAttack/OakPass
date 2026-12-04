package io.github.ridgebackattack.oakpass

import android.content.Context
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow

/** Darstellungs-Einstellungen; wirken sofort. */
data class ThemeConfig(val mode: String = "system", val palette: String = "oak", val amoled: Boolean = false)

object ThemeSettings {
    val state = MutableStateFlow(ThemeConfig())

    fun load(ctx: Context) {
        val p = Prefs(ctx)
        state.value = ThemeConfig(p.themeMode, p.palette, p.amoled)
    }

    fun update(ctx: Context, cfg: ThemeConfig) {
        state.value = cfg
        val p = Prefs(ctx)
        p.themeMode = cfg.mode
        p.palette = cfg.palette
        p.amoled = cfg.amoled
    }
}

/** Farben aus dem OakTrails-Logo: Waldgrün, Salbei, Eichel, Weg. */
object Oak {
    val forest = Color(0xFF1F3A2E)
    val canopy = Color(0xFF2F5D43)
    val moss = Color(0xFF46624F)
    val sage = Color(0xFFCFE3D3)
    val mist = Color(0xFFE6EEE7)
    val leaf = Color(0xFFB9CDB9)
    val acorn = Color(0xFFA86A35)
    val acornDark = Color(0xFF6B4423)
    val sun = Color(0xFFF2C46B)
    val path = Color(0xFFD9C29A)
}

private val lightOak = lightColorScheme(
    primary = Oak.canopy, onPrimary = Color.White,
    primaryContainer = Oak.sage, onPrimaryContainer = Color(0xFF0E2318),
    secondary = Oak.moss, onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9E6DA), onSecondaryContainer = Color(0xFF14261B),
    tertiary = Oak.acorn, onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6DEC4), onTertiaryContainer = Color(0xFF3A1F08),
    background = Color(0xFFF4F7F2), onBackground = Color(0xFF17211B),
    surface = Color(0xFFF4F7F2), onSurface = Color(0xFF17211B),
    surfaceVariant = Oak.mist, onSurfaceVariant = Color(0xFF3B5446),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEEF3EC),
    surfaceContainer = Color(0xFFE8EFE6),
    surfaceContainerHigh = Color(0xFFE2EAE0),
    surfaceContainerHighest = Color(0xFFDCE5DA),
    outline = Color(0xFF71857A), outlineVariant = Oak.leaf,
)

private val darkOak = darkColorScheme(
    primary = Color(0xFFA6D2B1), onPrimary = Color(0xFF0E3320),
    primaryContainer = Oak.canopy, onPrimaryContainer = Oak.sage,
    secondary = Color(0xFFB9CDB9), onSecondary = Color(0xFF203528),
    secondaryContainer = Color(0xFF34493B), onSecondaryContainer = Color(0xFFD5E8D6),
    tertiary = Color(0xFFE9B27C), onTertiary = Color(0xFF472A0C),
    tertiaryContainer = Oak.acornDark, onTertiaryContainer = Color(0xFFF6DEC4),
    background = Color(0xFF0F1A14), onBackground = Color(0xFFDDE6DE),
    surface = Color(0xFF0F1A14), onSurface = Color(0xFFDDE6DE),
    surfaceVariant = Color(0xFF26352C), onSurfaceVariant = Color(0xFFB9CDB9),
    surfaceContainerLowest = Color(0xFF0A130E),
    surfaceContainerLow = Color(0xFF15221A),
    surfaceContainer = Color(0xFF19271F),
    surfaceContainerHigh = Color(0xFF203128),
    surfaceContainerHighest = Color(0xFF2A3B31),
    outline = Color(0xFF8A9E90), outlineVariant = Color(0xFF34493B),
)

private fun ColorScheme.amoled() = copy(
    background = Color.Black, surface = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0A0F0C),
    surfaceContainer = Color(0xFF101713), surfaceContainerHigh = Color(0xFF17201A),
    surfaceContainerHighest = Color(0xFF1F2922),
)

val Fraunces = FontFamily(
    Font(R.font.fraunces_semibold, FontWeight.SemiBold),
    Font(R.font.fraunces_bold, FontWeight.Bold),
)

val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
)

private val appTypography: Typography = Typography().let { t ->
    fun TextStyle.serif(w: FontWeight = FontWeight.Bold) = copy(fontFamily = Fraunces, fontWeight = w)
    fun TextStyle.sans(w: FontWeight? = null) = copy(fontFamily = Manrope, fontWeight = w ?: fontWeight)
    Typography(
        displayLarge = t.displayLarge.serif(), displayMedium = t.displayMedium.serif(), displaySmall = t.displaySmall.serif(),
        headlineLarge = t.headlineLarge.serif(), headlineMedium = t.headlineMedium.serif(), headlineSmall = t.headlineSmall.serif(),
        titleLarge = t.titleLarge.serif(FontWeight.SemiBold).copy(fontSize = 23.sp),
        titleMedium = t.titleMedium.sans(FontWeight.SemiBold), titleSmall = t.titleSmall.sans(FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.sans(), bodyMedium = t.bodyMedium.sans(), bodySmall = t.bodySmall.sans(),
        labelLarge = t.labelLarge.sans(FontWeight.SemiBold), labelMedium = t.labelMedium.sans(FontWeight.SemiBold),
        labelSmall = t.labelSmall.sans(FontWeight.SemiBold),
    )
}

private val appShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val cfg by ThemeSettings.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val dark = when (cfg.mode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    var scheme = if (cfg.palette == "dynamic" && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (dark) darkOak else lightOak
    if (dark && cfg.amoled) scheme = scheme.amoled()

    val activity = ctx as? ComponentActivity
    LaunchedEffect(dark) {
        val transparent = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    MaterialTheme(colorScheme = scheme, typography = appTypography, shapes = appShapes, content = content)
}
