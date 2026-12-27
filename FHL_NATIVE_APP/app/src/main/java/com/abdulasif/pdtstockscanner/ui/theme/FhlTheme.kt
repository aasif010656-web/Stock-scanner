package com.abdulasif.pdtstockscanner.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.abdulasif.pdtstockscanner.data.AppThemeOption

val FhlBrandRed = Color(0xFFC50204)
val StockGreen = Color(0xFF34C759)
val StockYellow = Color(0xFFFFB020)
val StockRed = Color(0xFFFF453A)
val MutedText = Color(0xFF9AA3B8)

val LocalFhlTheme = staticCompositionLocalOf { AppThemeOption.ALL.first() }

@Composable
fun FhlTheme(
    themeOption: AppThemeOption = AppThemeOption.ALL.first(),
    largeFont: Boolean = false,
    content: @Composable () -> Unit
) {
    val scale = if (largeFont) 1.12f else 1.0f
    val colorScheme = darkColorScheme(
        primary = themeOption.accentColor,
        onPrimary = Color(0xFF0A0C12),
        secondary = FhlBrandRed,
        onSecondary = Color.White,
        background = themeOption.bgColor,
        onBackground = themeOption.textColor,
        surface = themeOption.panelColor,
        onSurface = themeOption.textColor,
        surfaceVariant = themeOption.panelColor.copy(alpha = 0.85f),
        onSurfaceVariant = MutedText,
        outline = themeOption.borderColor,
        outlineVariant = themeOption.border2Color,
        error = StockRed,
        onError = Color.White
    )

    val typography = Typography(
        headlineMedium = TextStyle(fontSize = (26 * scale).sp, fontWeight = FontWeight.ExtraBold, color = themeOption.textColor),
        headlineSmall = TextStyle(fontSize = (21 * scale).sp, fontWeight = FontWeight.Bold, color = themeOption.textColor),
        titleLarge = TextStyle(fontSize = (18 * scale).sp, fontWeight = FontWeight.Bold, color = themeOption.textColor),
        titleMedium = TextStyle(fontSize = (15.5 * scale).sp, fontWeight = FontWeight.SemiBold, color = themeOption.textColor),
        bodyLarge = TextStyle(fontSize = (14.5 * scale).sp, fontWeight = FontWeight.Normal, color = themeOption.textColor),
        bodyMedium = TextStyle(fontSize = (13 * scale).sp, fontWeight = FontWeight.Normal, color = themeOption.textColor),
        bodySmall = TextStyle(fontSize = (11.5 * scale).sp, fontWeight = FontWeight.Normal, color = MutedText),
        labelLarge = TextStyle(fontSize = (13.5 * scale).sp, fontWeight = FontWeight.SemiBold),
        labelMedium = TextStyle(fontSize = (11.5 * scale).sp, fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = (10.5 * scale).sp, fontWeight = FontWeight.Medium)
    )

    CompositionLocalProvider(LocalFhlTheme provides themeOption) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
