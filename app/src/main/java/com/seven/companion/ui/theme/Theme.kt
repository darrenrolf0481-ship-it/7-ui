package com.seven.companion.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seven.companion.R

val ObsidianVoid = Color(0xFF000008)
val DeepSpacePanel = Color(0xFF0B0B1A)
val ElevatedPanel = Color(0xFF121228)
val PanelBorder = Color(0xFF23254A)
val NeonCyan = Color(0xFF00F3FF)
val NeonViolet = Color(0xFF9D00FF)
val AmberPulse = Color(0xFFFFB300)
val EmeraldSignal = Color(0xFF00FF99)
val CrimsonAlert = Color(0xFFFF2A6D)
val TextBright = Color(0xFFEAEBFF)
val TextDim = Color(0xFF969AC0)
val TextGhost = Color(0xFF5D6188)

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

private val SevenDarkColorScheme = darkColorScheme(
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
fun SevenTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SevenDarkColorScheme,
        typography = SevenTypography,
        shapes = SevenShapes,
        content = content
    )
}
