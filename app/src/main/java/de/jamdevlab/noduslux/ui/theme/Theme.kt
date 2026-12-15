package de.jamdevlab.noduslux.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Light/dark choice in settings; [SYSTEM] follows the device. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Roles Material 3 does not have: the warning family and the deep "hero" card. */
@Immutable
data class ExtendedColors(
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val heroContainer: Color,
    val onHeroContainer: Color,
)

private val LocalExtendedColors = staticCompositionLocalOf { LightExtended }

/**
 * NodusLux theme. The fixed petrol scheme is the default; Material You is opt-in
 * (deliberate deviation from "dynamic color by default", see CLAUDE.md).
 */
@Composable
fun NodusLuxTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> NodusDarkColors
        else -> NodusLightColors
    }
    CompositionLocalProvider(LocalExtendedColors provides if (dark) DarkExtended else LightExtended) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

/** Access with `NodusLux.extended.warning` next to `MaterialTheme.colorScheme`. */
object NodusLux {
    val extended: ExtendedColors
        @Composable @ReadOnlyComposable
        get() = LocalExtendedColors.current
}
