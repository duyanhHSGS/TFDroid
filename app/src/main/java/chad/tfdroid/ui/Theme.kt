package chad.tfdroid.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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
    val navWidth = 96.dp
    val logMinHeight = 160.dp
    val fieldHeight = 64.dp
    val buttonPadding = PaddingValues(horizontal = section, vertical = spacing)
}

enum class FontSize(val label: String, val factor: Float) {
    Standard("Standard", 1f), Large("Large", 1.12f)
}

enum class Appearance(val label: String) { Dark("Dark"), Light("Light") }

private val LagoonDark = darkColorScheme(
    primary = Color(0xFF5FB6FF), onPrimary = Color(0xFF132B40),
    primaryContainer = Color(0xFF192F45), onPrimaryContainer = Color(0xFFF2F6FB),
    secondary = Color(0xFF7CF5C4), onSecondary = Color(0xFF132B40),
    secondaryContainer = Color(0xFF192738), onSecondaryContainer = Color(0xFF7CF5C4),
    background = Color(0xFF090F18), onBackground = Color(0xFFF2F6FB),
    surface = Color(0xFF101B29), onSurface = Color(0xFFF2F6FB),
    surfaceVariant = Color(0xFF192738), onSurfaceVariant = Color(0xFFA6B4C9),
    outline = Color(0xFF70849D), outlineVariant = Color(0xFF2B3B50),
    tertiary = Color(0xFFFFD18A), onTertiary = Color(0xFF39270F),
)
private val LagoonLight = lightColorScheme(
    primary = Color(0xFF1166B5), onPrimary = Color.White,
    primaryContainer = Color(0xFFDEEDFF), onPrimaryContainer = Color(0xFF142334),
    secondary = Color(0xFF187556), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAF1F9), onSecondaryContainer = Color(0xFF187556),
    background = Color(0xFFF3F7FC), onBackground = Color(0xFF142334),
    surface = Color.White, onSurface = Color(0xFF142334),
    surfaceVariant = Color(0xFFEAF1F9), onSurfaceVariant = Color(0xFF52647A),
    outline = Color(0xFF65788D), outlineVariant = Color(0xFFD2DEEC),
    tertiary = Color(0xFF895000), onTertiary = Color.White,
)

private fun typography(size: FontSize): Typography {
    fun style(sp: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontSize = (sp * size.factor).sp,
        lineHeight = (sp * size.factor * 1.3f).sp,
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
fun TFDroidTheme(appearance: Appearance, size: FontSize, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (appearance == Appearance.Dark) LagoonDark else LagoonLight,
        typography = typography(size),
        content = content,
    )
}
