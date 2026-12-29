package com.cctomato.tv.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 品牌与语义色（取自鸿蒙版 resources/base/element/color.json 与深色 token） */
object BrandColors {
    val Brand = Color(0xFFE54835)
    val BrandSoft = Color(0xFFFBE9E5)
    val BrandSoftDark = Color(0xFF3A211C)
    val Surface = Color(0xFFFFFBF8)
    val SurfaceCard = Color(0xFFFFFFFF)
    val SurfaceDark = Color(0xFF1C1512)
    val SurfaceCardDark = Color(0xFF2A211D)
    val TextPrimary = Color(0xFF241B18)
    val TextSecondary = Color(0xFF7A6A63)
    val TextTertiary = Color(0xFFA89790)
    val Divider = Color(0xFFEFE1DA)
    val DividerDark = Color(0xFF3A2E29)
    val FocusStroke = Color(0xFFE54835)
    val OnBrand = Color(0xFFFFFFFF)
    val Scrim = Color(0x99000000)
}

private val LightColors = lightColorScheme(
    primary = BrandColors.Brand,
    onPrimary = Color.White,
    primaryContainer = BrandColors.BrandSoft,
    onPrimaryContainer = Color(0xFF7A1E12),
    secondary = Color(0xFF8C4A3C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFBE9E5),
    onSecondaryContainer = Color(0xFF3A1A13),
    tertiary = Color(0xFFB8862F),
    onTertiary = Color.White,
    background = BrandColors.Surface,
    onBackground = BrandColors.TextPrimary,
    surface = BrandColors.Surface,
    onSurface = BrandColors.TextPrimary,
    surfaceVariant = Color(0xFFF6ECE6),
    onSurfaceVariant = BrandColors.TextSecondary,
    surfaceContainer = Color(0xFFFFF4EE),
    surfaceContainerHigh = Color(0xFFFCEBE4),
    surfaceContainerHighest = Color(0xFFF8E3DB),
    outline = Color(0xFFB8A39B),
    outlineVariant = BrandColors.Divider,
    error = Color(0xFFBA1A1A),
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF8A78),
    onPrimary = Color(0xFF5F1409),
    primaryContainer = Color(0xFF8C2A1B),
    onPrimaryContainer = Color(0xFFFFDAD3),
    secondary = Color(0xFFFFB4A3),
    onSecondary = Color(0xFF561F15),
    secondaryContainer = Color(0xFF5A2E25),
    onSecondaryContainer = Color(0xFFFFDAD3),
    tertiary = Color(0xFFE8BE6F),
    onTertiary = Color(0xFF412D00),
    background = BrandColors.SurfaceDark,
    onBackground = Color(0xFFF2E3DC),
    surface = BrandColors.SurfaceDark,
    onSurface = Color(0xFFF2E3DC),
    surfaceVariant = Color(0xFF3A2E29),
    onSurfaceVariant = Color(0xFFD4C2BA),
    surfaceContainer = Color(0xFF241B18),
    surfaceContainerHigh = Color(0xFF2E2420),
    surfaceContainerHighest = Color(0xFF3A2E29),
    outline = Color(0xFF9C8A82),
    outlineVariant = BrandColors.DividerDark,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

private val TomatoTypography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 30.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 24.sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
)

@Composable
fun TomatoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = TomatoTypography,
        content = content
    )
}
