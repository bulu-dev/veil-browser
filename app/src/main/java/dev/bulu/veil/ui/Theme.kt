package dev.bulu.veil.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.bulu.veil.data.Settings
import dev.bulu.veil.data.ThemeMode

private val Light = lightColorScheme(
    primary = Color(0xFF5546C8), onPrimary = Color.White,
    primaryContainer = Color(0xFFE4DFFF), onPrimaryContainer = Color(0xFF170A64),
    secondary = Color(0xFF5E5C71), secondaryContainer = Color(0xFFE4E0F9), onSecondaryContainer = Color(0xFF1B192C),
    tertiary = Color(0xFF7A5263),
    background = Color(0xFFFCF8FF), surface = Color(0xFFFCF8FF),
    surfaceVariant = Color(0xFFE5E0EC), onSurfaceVariant = Color(0xFF47464F),
    surfaceContainer = Color(0xFFF1ECF7), surfaceContainerHigh = Color(0xFFEBE6F1), surfaceContainerHighest = Color(0xFFE5E1EC),
    surfaceContainerLow = Color(0xFFF7F2FD), error = Color(0xFFBA1A1A),
    onSurface = Color(0xFF1C1B22), onBackground = Color(0xFF1C1B22),
    outline = Color(0xFF78767F), outlineVariant = Color(0xFFC9C5D0),
)

/** Soft dark: deep slate-violet surfaces instead of pitch black, with clear steps between layers. */
private val Dark = darkColorScheme(
    primary = Color(0xFFC6BFFF), onPrimary = Color(0xFF2A1A98),
    primaryContainer = Color(0xFF4436B4), onPrimaryContainer = Color(0xFFE6E1FF),
    secondary = Color(0xFFCAC5DE), onSecondary = Color(0xFF312F42),
    secondaryContainer = Color(0xFF484659), onSecondaryContainer = Color(0xFFE6E1FA),
    tertiary = Color(0xFFEDBACD),
    background = DarkSurface.base, onBackground = Color(0xFFECE9F4),
    surface = DarkSurface.base, onSurface = Color(0xFFECE9F4),
    surfaceVariant = Color(0xFF464554), onSurfaceVariant = Color(0xFFD0CDDB),
    surfaceContainerLowest = DarkSurface.lowest, surfaceContainerLow = DarkSurface.low,
    surfaceContainer = DarkSurface.mid, surfaceContainerHigh = DarkSurface.high,
    surfaceContainerHighest = DarkSurface.highest,
    surfaceBright = Color(0xFF423F50), surfaceDim = DarkSurface.base,
    outline = Color(0xFF9A96A8), outlineVariant = Color(0xFF4C4A5A),
    error = Color(0xFFFFB4AB),
)

private object DarkSurface {
    val lowest = Color(0xFF1A1922)
    val base = Color(0xFF1F1E28)
    val low = Color(0xFF24232E)
    val mid = Color(0xFF2A2934)
    val high = Color(0xFF33323F)
    val highest = Color(0xFF3D3B4A)
}

@Composable
fun isDark(s: Settings): Boolean = when (s.theme) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun VeilTheme(s: Settings, content: @Composable () -> Unit) {
    val dark = isDark(s)
    val ctx = LocalContext.current
    val scheme = when {
        // Wallpaper colors keep their accents, but dark surfaces stay soft instead of near-black.
        s.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx).copy(
            background = Dark.background, surface = Dark.surface, onSurface = Dark.onSurface, onBackground = Dark.onBackground,
            onSurfaceVariant = Dark.onSurfaceVariant, surfaceContainerLowest = Dark.surfaceContainerLowest,
            surfaceContainerLow = Dark.surfaceContainerLow, surfaceContainer = Dark.surfaceContainer,
            surfaceContainerHigh = Dark.surfaceContainerHigh, surfaceContainerHighest = Dark.surfaceContainerHighest,
            surfaceBright = Dark.surfaceBright, surfaceDim = Dark.surfaceDim,
        ) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
