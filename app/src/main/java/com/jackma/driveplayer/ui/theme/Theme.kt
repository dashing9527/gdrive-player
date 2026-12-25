package com.jackma.driveplayer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.settings.ThemeMode

// Studio Amber — single semantic accent across the entire app
val StudioAmberLight = Color(0xFFD96B1B)
val StudioAmberDark = Color(0xFFFF9A44)

private val LightColors = lightColorScheme(
    primary = StudioAmberLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFEAD9),
    onPrimaryContainer = Color(0xFF4A1E00),
    secondary = Color(0xFF5A5D66),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEBE8E1),
    onSecondaryContainer = Color(0xFF1F2127),
    tertiary = Color(0xFF2B7A58),
    onTertiary = Color.White,
    background = Color(0xFFF6F5F2),
    onBackground = Color(0xFF191A1E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF191A1E),
    surfaceVariant = Color(0xFFECEAE4),
    onSurfaceVariant = Color(0xFF63656E),
    outline = Color(0xFFDDDAD2),
    outlineVariant = Color(0xFFE7E4DC)
)

private val DarkColors = darkColorScheme(
    primary = StudioAmberDark,
    onPrimary = Color(0xFF261100),
    primaryContainer = Color(0xFF452408),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFA0A5B1),
    onSecondary = Color(0xFF161920),
    secondaryContainer = Color(0xFF232732),
    onSecondaryContainer = Color(0xFFEAECEF),
    tertiary = Color(0xFF52B788),
    onTertiary = Color(0xFF062518),
    background = Color(0xFF0E1014),
    onBackground = Color(0xFFF2F1ED),
    surface = Color(0xFF161920),
    onSurface = Color(0xFFF2F1ED),
    surfaceVariant = Color(0xFF222630),
    onSurfaceVariant = Color(0xFF9599A6),
    outline = Color(0xFF2E3340),
    outlineVariant = Color(0xFF232732)
)

private val StudioTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.1).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun GDriveTheme(
    content: @Composable () -> Unit
) {
    val settings by GDrivePlayerApp.instance.settingsStore.settings.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val useDark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        typography = StudioTypography,
        content = content
    )
}
