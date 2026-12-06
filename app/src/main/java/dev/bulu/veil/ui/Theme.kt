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
)

private val Dark = darkColorScheme(
    primary = Color(0xFFC6BFFF), onPrimary = Color(0xFF2A1A98),
    primaryContainer = Color(0xFF3F31AF), onPrimaryContainer = Color(0xFFE4DFFF),
    secondary = Color(0xFFC8C3DC), secondaryContainer = Color(0xFF464559), onSecondaryContainer = Color(0xFFE4E0F9),
    tertiary = Color(0xFFEAB8CB),
    background = Color(0xFF131218), surface = Color(0xFF131218),
    surfaceVariant = Color(0xFF47464F), onSurfaceVariant = Color(0xFFC8C5D0),
    surfaceContainer = Color(0xFF1F1E25), surfaceContainerHigh = Color(0xFF2A2830), surfaceContainerHighest = Color(0xFF35333B),
    surfaceContainerLow = Color(0xFF1B1A21), error = Color(0xFFFFB4AB),
)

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
        s.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
