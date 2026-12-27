/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import org.zeroone.support.expressive.FieldTone
import org.zeroone.support.expressive.LocalFieldTone
import org.zeroone.support.expressive.ZeroOneExpressiveTheme
import org.zeroone.support.expressive.rememberFieldColors
import org.zeroone.support.expressive.rememberGrounds
import org.zeroone.zerolog.data.LogLevel

/** The grounds of the log views, taken from the look all ZeroOne apps share, and the log colors. */
@Immutable
data class SerenePalette(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val well: Color,
    val tonalActive: Color,
    val okGreen: Color,
    val warnAmber: Color,
    val errRed: Color,
    val infoBlue: Color,
)

object SereneTheme {
    val palette: SerenePalette
        @Composable get() {
            val scheme = MaterialTheme.colorScheme
            val dark = isSystemInDarkTheme()
            val grounds = rememberGrounds()
            val active = rememberFieldColors(FieldTone.PRIMARY).container
            return remember(scheme, dark, grounds, active) {
                SerenePalette(
                    isDark = dark,
                    canvas = grounds.page,
                    card = grounds.row,
                    well = grounds.well,
                    tonalActive = if (dark) lerp(active, grounds.row, 0.35f) else active,
                    okGreen = if (dark) Color(0xFF34D399) else Color(0xFF059669),
                    warnAmber = if (dark) Color(0xFFFBBF24) else Color(0xFFD97706),
                    errRed = if (dark) Color(0xFFF87171) else Color(0xFFDC2626),
                    infoBlue = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB),
                )
            }
        }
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

@Composable
fun ZeroLogTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            // The icons of the status bar follow the page below them (ZeroOnePage)
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }
    ZeroOneExpressiveTheme(darkTheme = darkTheme) {
        // A log has no color of its own; its lines do
        CompositionLocalProvider(LocalFieldTone provides FieldTone.NEUTRAL, content = content)
    }
}
