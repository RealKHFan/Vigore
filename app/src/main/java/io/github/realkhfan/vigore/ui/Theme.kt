package io.github.realkhfan.vigore.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** The fixed macro colours, the same everywhere so charts always read the same; [over] is the gentle over-target tint. */
data class MacroColors(val kcal: Color, val protein: Color, val fat: Color, val carbs: Color, val over: Color, val overText: Color)

private val LightMacros = MacroColors(
    kcal = Color(0xFF2B6BD6), protein = Color(0xFFE0533F), fat = Color(0xFFD9A400), carbs = Color(0xFF2E9A57),
    over = Color(0xFFFFE6C2), overText = Color(0xFF7A4500),
)
private val DarkMacros = MacroColors(
    kcal = Color(0xFF8AB4FF), protein = Color(0xFFFF8A78), fat = Color(0xFFF2C94C), carbs = Color(0xFF6FD39A),
    over = Color(0xFF4A3412), overText = Color(0xFFFFCC80),
)

val LocalMacroColors = staticCompositionLocalOf { LightMacros }

// Used before Android 12 (no wallpaper colours), built around the calories blue.
private val LightColors = lightColorScheme(
    primary = Color(0xFF2B5EA7), onPrimary = Color.White, primaryContainer = Color(0xFFD6E3FF), onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF555F71), secondaryContainer = Color(0xFFD9E3F8), onSecondaryContainer = Color(0xFF121C2B),
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFFA9C7FF), onPrimary = Color(0xFF003063), primaryContainer = Color(0xFF07458C), onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFFBDC7DC), secondaryContainer = Color(0xFF3E4758), onSecondaryContainer = Color(0xFFD9E3F8),
)

@Composable
fun VigoreTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        dark -> DarkColors
        else -> LightColors
    }
    CompositionLocalProvider(LocalMacroColors provides if (dark) DarkMacros else LightMacros) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
