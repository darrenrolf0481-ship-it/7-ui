package com.seven.companion.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seven.companion.R

enum class AppThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

@Immutable
data class SevenExtendedColors(
    val success: Color
)

val LocalSevenColors = staticCompositionLocalOf {
    SevenExtendedColors(success = EmeraldSignalDark)
}

// Dark fallback palette (Obsidian deep-space aesthetic)
private val ObsidianVoid = Color(0xFF000008)
private val DeepSpacePanel = Color(0xFF0B0B1A)
private val ElevatedPanel = Color(0xFF121228)
private val PanelBorder = Color(0xFF23254A)
private val NeonCyan = Color(0xFF00F3FF)
private val NeonViolet = Color(0xFF9D00FF)
private val AmberPulse = Color(0xFFFFB300)
private val EmeraldSignalDark = Color(0xFF00FF99)
private val CrimsonAlert = Color(0xFFFF2A6D)
private val TextBright = Color(0xFFEAEBFF)
private val TextDim = Color(0xFF969AC0)

// Light fallback palette (Crisp lunar daylight with accessible contrast)
private val LunarBackground = Color(0xFFF4F6FC)
private val LunarSurface = Color(0xFFFFFFFF)
private val LunarSurfaceVariant = Color(0xFFE7ECF8)
private val LunarOutline = Color(0xFFC2CAE0)
private val DeepCyanLight = Color(0xFF006978)
private val DeepVioletLight = Color(0xFF6B21A8)
private val DeepAmberLight = Color(0xFF9A5B00)
private val EmeraldSignalLight = Color(0xFF007A4B)
private val CrimsonAlertLight = Color(0xFFC6164E)
private val TextInkLight = Color(0xFF0F1326)
private val TextMutedLight = Color(0xFF474E6B)

val OrbitronFont = FontFamily(
    Font(R.font.orbitron, FontWeight.Normal),
    Font(R.font.orbitron, FontWeight.Bold)
)

val RajdhaniFont = FontFamily(
    Font(R.font.rajdhani, FontWeight.Normal),
    Font(R.font.rajdhani, FontWeight.Medium),
    Font(R.font.rajdhani, FontWeight.SemiBold),
    Font(R.font.rajdhani, FontWeight.Bold)
)

val JetBrainsMonoFont = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

val SevenDarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color(0xFF001A1E),
    primaryContainer = Color(0xFF00363D),
    onPrimaryContainer = Color(0xFFA6F8FF),
    secondary = NeonViolet,
    onSecondary = Color(0xFFF6EAFF),
    secondaryContainer = Color(0xFF2B0D4D),
    onSecondaryContainer = Color(0xFFE4C6FF),
    tertiary = AmberPulse,
    onTertiary = Color(0xFF241600),
    tertiaryContainer = Color(0xFF3E2900),
    onTertiaryContainer = Color(0xFFFFE09E),
    background = ObsidianVoid,
    onBackground = TextBright,
    surface = DeepSpacePanel,
    onSurface = TextBright,
    surfaceVariant = ElevatedPanel,
    onSurfaceVariant = TextDim,
    outline = PanelBorder,
    outlineVariant = Color(0xFF191B36),
    error = CrimsonAlert,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF420A1E),
    onErrorContainer = Color(0xFFFFB4C8)
)

val SevenLightColorScheme = lightColorScheme(
    primary = DeepCyanLight,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB3F3FF),
    onPrimaryContainer = Color(0xFF001F24),
    secondary = DeepVioletLight,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDD9FF),
    onSecondaryContainer = Color(0xFF26004D),
    tertiary = DeepAmberLight,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE1B3),
    onTertiaryContainer = Color(0xFF331B00),
    background = LunarBackground,
    onBackground = TextInkLight,
    surface = LunarSurface,
    onSurface = TextInkLight,
    surfaceVariant = LunarSurfaceVariant,
    onSurfaceVariant = TextMutedLight,
    outline = LunarOutline,
    outlineVariant = Color(0xFFD9DFF0),
    error = CrimsonAlertLight,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFD9E2),
    onErrorContainer = Color(0xFF3F0014)
)

val SevenTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = OrbitronFont,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = 2.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = OrbitronFont,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 1.5.sp
    ),
    titleMedium = TextStyle(
        fontFamily = OrbitronFont,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 1.6.sp
    ),
    titleSmall = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.8.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 1.sp
    )
)

val SevenShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp)
)

@Composable
fun isDarkThemeResolved(themeMode: AppThemeMode): Boolean = when (themeMode) {
    AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    AppThemeMode.DARK -> true
    AppThemeMode.LIGHT -> false
}

@Composable
fun SevenTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val darkTheme = isDarkThemeResolved(themeMode)
    val context = LocalContext.current

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> SevenDarkColorScheme
        else -> SevenLightColorScheme
    }

    val extendedColors = SevenExtendedColors(
        success = if (darkTheme) EmeraldSignalDark else EmeraldSignalLight
    )

    CompositionLocalProvider(LocalSevenColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SevenTypography,
            shapes = SevenShapes,
            content = content
        )
    }
}
