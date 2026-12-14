package app.epoch.budget.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Epoch design tokens (mirrors web/src/styles.css :root). */
object EpochColors {
    val Bg = Color(0xFF0B0D12)
    val Bg2 = Color(0xFF0E1117)
    val Surface = Color(0xFF141821)
    val Surface2 = Color(0xFF1A1F2B)
    val Surface3 = Color(0xFF232937)
    val Border = Color(0xFF222836)
    val BorderStrong = Color(0xFF2F3647)
    val Text = Color(0xFFECEEF4)
    val Muted = Color(0xFF8B93A7)
    val Faint = Color(0xFF5E6578)
    val Accent = Color(0xFF7C8CFF)
    val Accent2 = Color(0xFFA78BFA)
    val Green = Color(0xFF34D399)
    val Amber = Color(0xFFFBBF24)
    val Red = Color(0xFFF87171)
    val Track = Color(0xFF1E2330)
    val Primary: Brush get() = Brush.linearGradient(listOf(Accent, Accent2))
}

private val DarkScheme = darkColorScheme(
    primary = EpochColors.Accent,
    onPrimary = Color.White,
    primaryContainer = EpochColors.Surface3,
    onPrimaryContainer = EpochColors.Text,
    secondary = EpochColors.Accent2,
    onSecondary = Color.White,
    secondaryContainer = EpochColors.Surface3,
    onSecondaryContainer = EpochColors.Text,
    background = EpochColors.Bg,
    onBackground = EpochColors.Text,
    surface = EpochColors.Surface,
    onSurface = EpochColors.Text,
    surfaceVariant = EpochColors.Surface2,
    onSurfaceVariant = EpochColors.Muted,
    surfaceContainer = EpochColors.Surface,
    surfaceContainerHigh = EpochColors.Surface2,
    surfaceContainerHighest = EpochColors.Surface3,
    surfaceContainerLow = EpochColors.Surface,
    surfaceContainerLowest = EpochColors.Bg,
    outline = EpochColors.BorderStrong,
    outlineVariant = EpochColors.Border,
    error = EpochColors.Red,
    onError = Color.White,
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 36.sp, letterSpacing = (-1).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 11.sp),
)

/** Dark-first: Epoch always renders its dark palette. */
@Composable
fun EpochTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, typography = AppTypography, content = content)
}
