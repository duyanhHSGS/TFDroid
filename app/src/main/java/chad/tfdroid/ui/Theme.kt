package chad.tfdroid.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object UiDimensions {
    val compact = 8.dp
    val spacing = 12.dp
    val section = 20.dp
    val padding = 16.dp
    val touch = 56.dp
    val icon = 28.dp
    val wide = 600.dp
    val contentWidth = 720.dp
    val navWidth = 144.dp
    val navItem = 48.dp
    val navIcon = 24.dp
    val swatch = 22.dp
    val border = 1.dp
    val selectedBorder = 2.dp
    val paletteGridWidth = 320.dp
    val logMinHeight = 160.dp
    val fieldHeight = 64.dp
    val buttonPadding = PaddingValues(horizontal = section, vertical = spacing)
}

internal val LocalSystemDensity = staticCompositionLocalOf { Density(1f) }

object UiScale {
    const val MIN = 100
    const val MAX = 160
    const val STEP = 10
    const val DEFAULT = 100
    const val SLIDER_STEPS = (MAX - MIN) / STEP - 1

    fun normalize(percent: Int): Int =
        MIN + ((percent.coerceIn(MIN, MAX) - MIN + STEP / 2) / STEP) * STEP
}

enum class Appearance(val label: String) { Dark("Dark"), Light("Light") }

data class PaletteColors(
    val accent: Color, val soft: Color, val secondary: Color,
    val background: Color, val surface: Color, val raised: Color,
    val text: Color, val muted: Color, val outline: Color, val warning: Color,
)

enum class ThemePalette(val dark: PaletteColors, val light: PaletteColors) {
    Lagoon(
        PaletteColors(Color(0xFF5FB6FF), Color(0xFF132B40), Color(0xFF7CF5C4), Color(0xFF090F18), Color(0xFF101B29), Color(0xFF192738), Color(0xFFF2F6FB), Color(0xFFA6B4C9), Color(0xFF2B3B50), Color(0xFFFFD18A)),
        PaletteColors(Color(0xFF1166B5), Color(0xFFDEEDFF), Color(0xFF187556), Color(0xFFF3F7FC), Color(0xFFFFFFFF), Color(0xFFEAF1F9), Color(0xFF142334), Color(0xFF52647A), Color(0xFFD2DEEC), Color(0xFF895000))
    ),
    Aurora(
        PaletteColors(Color(0xFF9FD7C6), Color(0xFF243F3A), Color(0xFFA4BDEA), Color(0xFF121B1D), Color(0xFF1B282B), Color(0xFF29383C), Color(0xFFEDF4F1), Color(0xFFB0C1C1), Color(0xFF3A5053), Color(0xFFFFD18A)),
        PaletteColors(Color(0xFF28695D), Color(0xFFDBEFE7), Color(0xFF365F9E), Color(0xFFF3F8F5), Color(0xFFFFFFFF), Color(0xFFE9F1EC), Color(0xFF17352D), Color(0xFF536B63), Color(0xFFCDDED4), Color(0xFF895000))
    ),
    Ember(
        PaletteColors(Color(0xFFFFB089), Color(0xFF422B24), Color(0xFFFFD27D), Color(0xFF1B1412), Color(0xFF271D1A), Color(0xFF382925), Color(0xFFFFF3EC), Color(0xFFCEB7AA), Color(0xFF554037), Color(0xFFFFD18A)),
        PaletteColors(Color(0xFFA33D20), Color(0xFFFCE3D6), Color(0xFF85530C), Color(0xFFFCF5EF), Color(0xFFFFFFFF), Color(0xFFF5E9DF), Color(0xFF38251C), Color(0xFF765C4D), Color(0xFFE6D4C6), Color(0xFF895000))
    ),
    Graphite(
        PaletteColors(Color(0xFFD5DEF0), Color(0xFF303743), Color(0xFFA1E6C5), Color(0xFF101215), Color(0xFF1A1E24), Color(0xFF262C34), Color(0xFFF4F5F7), Color(0xFFB2BBC8), Color(0xFF3A424D), Color(0xFFFFD18A)),
        PaletteColors(Color(0xFF37475F), Color(0xFFE2E8F1), Color(0xFF1C7753), Color(0xFFF5F6F8), Color(0xFFFFFFFF), Color(0xFFEAECEF), Color(0xFF1C2330), Color(0xFF5C6678), Color(0xFFD5DAE3), Color(0xFF895000))
    );

    fun colors(appearance: Appearance): PaletteColors =
        if (appearance == Appearance.Dark) dark else light
}

private fun colorScheme(palette: ThemePalette, appearance: Appearance): ColorScheme {
    val c = palette.colors(appearance)
    val dark = appearance == Appearance.Dark
    val onAccent = if (dark) c.background else Color.White
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.accent, onPrimary = onAccent,
        primaryContainer = c.soft, onPrimaryContainer = c.text,
        secondary = c.secondary, onSecondary = onAccent,
        secondaryContainer = c.raised, onSecondaryContainer = c.text,
        background = c.background, onBackground = c.text,
        surface = c.surface, onSurface = c.text,
        surfaceVariant = c.raised, onSurfaceVariant = c.muted,
        surfaceContainer = c.raised, surfaceContainerLow = c.surface,
        surfaceContainerHigh = c.raised,
        outline = c.muted, outlineVariant = c.outline,
        tertiary = c.warning, onTertiary = onAccent,
    )
}

private fun typography(): Typography {
    fun style(sp: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontSize = sp.sp,
        lineHeight = (sp * 1.3f).sp,
        fontWeight = weight,
    )
    return Typography(
        displayLarge = style(34, FontWeight.Bold),
        displayMedium = style(32, FontWeight.Bold),
        displaySmall = style(30, FontWeight.Bold),
        headlineLarge = style(28, FontWeight.SemiBold),
        headlineMedium = style(26, FontWeight.SemiBold),
        headlineSmall = style(24, FontWeight.SemiBold),
        titleLarge = style(22, FontWeight.SemiBold),
        titleMedium = style(20, FontWeight.Medium),
        titleSmall = style(18, FontWeight.Medium),
        bodyLarge = style(18), bodyMedium = style(18), bodySmall = style(16),
        labelLarge = style(18, FontWeight.Medium),
        labelMedium = style(16, FontWeight.Medium),
        labelSmall = style(16, FontWeight.Medium),
    )
}

@Composable
fun TFDroidTheme(
    palette: ThemePalette,
    appearance: Appearance,
    percent: Int,
    content: @Composable () -> Unit,
) {
    val systemDensity = LocalDensity.current
    val density = remember(systemDensity, percent) {
        Density(systemDensity.density * UiScale.normalize(percent) / 100f, systemDensity.fontScale)
    }
    val colors = remember(palette, appearance) { colorScheme(palette, appearance) }
    val type = remember { typography() }
    CompositionLocalProvider(LocalSystemDensity provides systemDensity, LocalDensity provides density) {
        MaterialTheme(colorScheme = colors, typography = type, content = content)
    }
}
