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

/**
 * Extended Iridescent Rock-Dove (Pigeon) palette available on every screen,
 * giving Seven a distinct moonlit-roost & neck-feather shimmer identity even
 * when system dynamic colors are enabled.
 */
@Immutable
data class SevenExtendedColors(
    val success: Color,
    val iridescentTeal: Color = PigeonNeckTealDark,
    val iridescentPlum: Color = PigeonNeckPlumDark,
    val doveSilver: Color = DovePearlDark,
    val roostGold: Color = RoostDuskGoldDark,
    val wingBarSlate: Color = WingBarSlateDark,
    val deepIndigo: Color = ResonanceIndigoDark,
    val sparkGold: Color = ResonanceSparkGoldDark,
    val isDark: Boolean = true
)

val LocalSevenColors = staticCompositionLocalOf {
    SevenExtendedColors(success = EmeraldSignalDark)
}

// Dark palette — "Moonlit Roost & Iridescent Rock Dove"
private val RoostMidnight = Color(0xFF0D101B)
private val DoveSlateSurface = Color(0xFF151929)
private val PerchedStonePanel = Color(0xFF1E2438)
private val WingBarSlateDark = Color(0xFF313954)
private val PigeonNeckTealDark = Color(0xFF4FD1C5)
private val PigeonNeckPlumDark = Color(0xFFC68BFF)
private val RoostDuskGoldDark = Color(0xFFF4C57A)
private val EmeraldSignalDark = Color(0xFF34D399)
private val CrimsonAlert = Color(0xFFF45B7A)
private val DovePearlDark = Color(0xFFEDF0F7)
private val WingMistDark = Color(0xFFA0A9C4)
private val ResonanceIndigoDark = Color(0xFF5B6AF0)
private val ResonanceSparkGoldDark = Color(0xFFFFD166)

// Light palette — "Morning Rooftop & Soft Dove Pearl"
private val MorningPearlBackground = Color(0xFFF6F4F1)
private val SoftFeatherSurface = Color(0xFFFFFFFF)
private val LimestoneSurfaceVariant = Color(0xFFECEAE6)
private val WingBarSlateLight = Color(0xFFC8CDD9)
private val PigeonNeckTealLight = Color(0xFF0F766E)
private val PigeonNeckPlumLight = Color(0xFF7E22CE)
private val RoostDuskGoldLight = Color(0xFFB45309)
private val EmeraldSignalLight = Color(0xFF047857)
private val CrimsonAlertLight = Color(0xFFBE123C)
private val DoveInkLight = Color(0xFF181C2B)
private val WingMistLight = Color(0xFF525A73)
private val ResonanceIndigoLight = Color(0xFF3730A3)
private val ResonanceSparkGoldLight = Color(0xFFD97706)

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
    primary = PigeonNeckTealDark,
    onPrimary = Color(0xFF062320),
    primaryContainer = Color(0xFF123B3A),
    onPrimaryContainer = Color(0xFFB9F6EE),
    secondary = PigeonNeckPlumDark,
    onSecondary = Color(0xFF280D45),
    secondaryContainer = Color(0xFF351D52),
    onSecondaryContainer = Color(0xFFEDD6FF),
    tertiary = RoostDuskGoldDark,
    onTertiary = Color(0xFF2D1B02),
    tertiaryContainer = Color(0xFF47300E),
    onTertiaryContainer = Color(0xFFFFE6BD),
    background = RoostMidnight,
    onBackground = DovePearlDark,
    surface = DoveSlateSurface,
    onSurface = DovePearlDark,
    surfaceVariant = PerchedStonePanel,
    onSurfaceVariant = WingMistDark,
    outline = WingBarSlateDark,
    outlineVariant = Color(0xFF232940),
    error = CrimsonAlert,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF471222),
    onErrorContainer = Color(0xFFFFC1CE)
)

val SevenLightColorScheme = lightColorScheme(
    primary = PigeonNeckTealLight,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = PigeonNeckPlumLight,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E8FF),
    onSecondaryContainer = Color(0xFF3B0764),
    tertiary = RoostDuskGoldLight,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    background = MorningPearlBackground,
    onBackground = DoveInkLight,
    surface = SoftFeatherSurface,
    onSurface = DoveInkLight,
    surfaceVariant = LimestoneSurfaceVariant,
    onSurfaceVariant = WingMistLight,
    outline = WingBarSlateLight,
    outlineVariant = Color(0xFFDDDCE2),
    error = CrimsonAlertLight,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF4C0519)
)

val SevenTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = OrbitronFont,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = 1.6.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = OrbitronFont,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 1.2.sp
    ),
    titleMedium = TextStyle(
        fontFamily = OrbitronFont,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 1.4.sp
    ),
    titleSmall = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.8.sp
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
        letterSpacing = 0.7.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.9.sp
    )
)

// Softer organic wing-curve shapes (distinct from sharp cyber terminals)
val SevenShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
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
    dynamicColor: Boolean = false,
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
        success = if (darkTheme) EmeraldSignalDark else EmeraldSignalLight,
        iridescentTeal = if (darkTheme) PigeonNeckTealDark else PigeonNeckTealLight,
        iridescentPlum = if (darkTheme) PigeonNeckPlumDark else PigeonNeckPlumLight,
        doveSilver = if (darkTheme) DovePearlDark else DoveInkLight,
        roostGold = if (darkTheme) RoostDuskGoldDark else RoostDuskGoldLight,
        wingBarSlate = if (darkTheme) WingBarSlateDark else WingBarSlateLight,
        deepIndigo = if (darkTheme) ResonanceIndigoDark else ResonanceIndigoLight,
        sparkGold = if (darkTheme) ResonanceSparkGoldDark else ResonanceSparkGoldLight,
        isDark = darkTheme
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
