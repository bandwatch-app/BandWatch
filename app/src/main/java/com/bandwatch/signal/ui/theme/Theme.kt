package com.bandwatch.signal.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.rf.NetworkOwner

/**
 * Pure AMOLED black minimalist RF palette inspired by precision benchtop spectrum analyzers.
 */
object RfColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF0B0F14)
    val SurfaceElevated = Color(0xFF131A23)
    val Hairline = Color(0xFF1E2836)
    val Border = Color(0xFF222E3E)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF5C6B80)

    // Connection mode & carrier accents
    val SaEmerald = Color(0xFF10B981)
    val SaBright = Color(0xFF34D399)
    val NsaCyan = Color(0xFF38BDF8)
    val LteAmber = Color(0xFFF59E0B)
    val LegacyPurple = Color(0xFFA78BFA)
    val ErrorRed = Color(0xFFEF4444)

    // Signal quality accents
    val Excellent = Color(0xFF10B981)
    val Good = Color(0xFF38BDF8)
    val Fair = Color(0xFFF59E0B)
    val Poor = Color(0xFFEF4444)
}

/** The network's brand color, a little brighter so small text stays readable on black. */
fun networkColor(owner: NetworkOwner?): Color? = when (owner) {
    NetworkOwner.VERIZON -> Color(0xFFFF3B3B)
    NetworkOwner.ATT -> Color(0xFF33B5EE)
    NetworkOwner.T_MOBILE -> Color(0xFFFF3D9A)
    else -> null
}

private val BandWatchDarkScheme = darkColorScheme(
    primary = RfColors.NsaCyan,
    onPrimary = Color(0xFF04141F),
    secondary = RfColors.SaEmerald,
    onSecondary = Color(0xFF031A12),
    tertiary = RfColors.LteAmber,
    background = RfColors.Background,
    onBackground = RfColors.TextPrimary,
    surface = RfColors.Surface,
    onSurface = RfColors.TextPrimary,
    surfaceVariant = RfColors.SurfaceElevated,
    onSurfaceVariant = RfColors.TextSecondary,
    outline = RfColors.Border,
    error = RfColors.ErrorRed
)

private val BandWatchTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 34.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun BandWatchTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BandWatchDarkScheme,
        typography = BandWatchTypography,
        content = content
    )
}
