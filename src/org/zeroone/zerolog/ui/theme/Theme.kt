/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import org.zeroone.zerolog.data.LogLevel

@Immutable
data class SerenePalette(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val well: Color,
    val wellElevated: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val heroOnContent: Color,
    val heroPillBg: Color,
    val tonalActive: Color,
    val dockContainer: Color,
    val dockBorder: Color,
    val okGreen: Color,
    val warnAmber: Color,
    val errRed: Color,
    val infoBlue: Color,
)

private val LocalSerenePalette = staticCompositionLocalOf {
    SerenePalette(
        isDark = true,
        canvas = Color(0xFF0A0C0E),
        card = Color(0xFF121619),
        well = Color(0xFF181D21),
        wellElevated = Color(0xFF1F262B),
        heroStart = Color(0xFF1F3C42),
        heroEnd = Color(0xFF14262B),
        heroOnContent = Color(0xFFF0F4F5),
        heroPillBg = Color(0x520A0C0E),
        tonalActive = Color(0xFF1A2F35),
        dockContainer = Color(0xE8151A1D),
        dockBorder = Color(0x14FFFFFF),
        okGreen = Color(0xFF5EEAD4),
        warnAmber = Color(0xFFFBBF24),
        errRed = Color(0xFFF87171),
        infoBlue = Color(0xFF60A5FA),
    )
}

object SereneTheme {
    val palette: SerenePalette
        @Composable get() = LocalSerenePalette.current
}

fun logLevelColor(level: LogLevel, isDark: Boolean): Color = when (level) {
    LogLevel.VERBOSE -> if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
    LogLevel.DEBUG -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    LogLevel.INFO -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    LogLevel.WARN -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    LogLevel.ERROR -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    LogLevel.FATAL -> if (isDark) Color(0xFFFF4D6D) else Color(0xFF9F1239)
}

fun syslogLevelColor(level: Int, isDark: Boolean): Color = when (level) {
    in 0..2 -> if (isDark) Color(0xFFFF4D6D) else Color(0xFF9F1239)
    3 -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    4 -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    5, 6 -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    7 -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    else -> if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
}

private fun buildSerenePalette(scheme: ColorScheme, dark: Boolean): SerenePalette {
    return if (dark) {
        val canvas = lerp(Color(0xFF0A0C0E), scheme.surface, 0.25f)
        val card = lerp(Color(0xFF121619), scheme.surfaceContainerLow, 0.45f)
        val well = lerp(Color(0xFF181D21), scheme.surfaceContainerHigh, 0.45f)
        val wellElevated = lerp(Color(0xFF1F262B), scheme.surfaceContainerHighest, 0.45f)
        val heroStart = lerp(scheme.primaryContainer, canvas, 0.18f)
        val heroEnd = lerp(scheme.primaryContainer, canvas, 0.56f)
        val tonalActive = lerp(scheme.primaryContainer, card, 0.45f)
        SerenePalette(
            isDark = true,
            canvas = canvas,
            card = card,
            well = well,
            wellElevated = wellElevated,
            heroStart = heroStart,
            heroEnd = heroEnd,
            heroOnContent = Color(0xFFF0F4F5),
            heroPillBg = Color.Black.copy(alpha = 0.34f),
            tonalActive = tonalActive,
            dockContainer = lerp(card, well, 0.55f).copy(alpha = 0.94f),
            dockBorder = Color.White.copy(alpha = 0.08f),
            okGreen = Color(0xFF34D399),
            warnAmber = Color(0xFFFBBF24),
            errRed = Color(0xFFF87171),
            infoBlue = Color(0xFF60A5FA),
        )
    } else {
        val canvas = scheme.surfaceContainer
        val card = scheme.surfaceContainerLowest
        val well = scheme.surfaceContainerLow
        val wellElevated = scheme.surfaceContainerHigh
        val heroStart = lerp(scheme.primaryContainer, Color.White, 0.08f)
        val heroEnd = lerp(scheme.primaryContainer, scheme.surfaceContainerLow, 0.28f)
        val tonalActive = scheme.primaryContainer.copy(alpha = 0.56f)
        SerenePalette(
            isDark = false,
            canvas = canvas,
            card = card,
            well = well,
            wellElevated = wellElevated,
            heroStart = heroStart,
            heroEnd = heroEnd,
            heroOnContent = scheme.onPrimaryContainer,
            heroPillBg = Color.White.copy(alpha = 0.62f),
            tonalActive = tonalActive,
            dockContainer = scheme.surfaceContainerLowest.copy(alpha = 0.95f),
            dockBorder = scheme.outlineVariant.copy(alpha = 0.28f),
            okGreen = Color(0xFF059669),
            warnAmber = Color(0xFFD97706),
            errRed = Color(0xFFDC2626),
            infoBlue = Color(0xFF2563EB),
        )
    }
}

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val ZeroLogTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.15).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ZeroLogTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val serene = buildSerenePalette(colorScheme, darkTheme)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalSerenePalette provides serene) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = ExpressiveShapes,
            typography = ZeroLogTypography,
        ) {
            // Without this, text and icons outside a Surface are black, also in the dark theme.
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                content = content,
            )
        }
    }
}
