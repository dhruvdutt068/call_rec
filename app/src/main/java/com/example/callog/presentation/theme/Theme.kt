package com.example.callog.presentation.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = AllSetIndigoDark,
    onPrimary = Color(0xFF151854),
    primaryContainer = Color(0xFF2D328C),
    onPrimaryContainer = Color(0xFFE3E5FF),
    secondary = Color(0xFFBDC2E8),
    onSecondary = Color(0xFF25294C),
    secondaryContainer = Color(0xFF313554),
    onSecondaryContainer = Color(0xFFDFE2FB),
    tertiary = AllSetTealBright,
    onTertiary = Color(0xFF04261B),
    tertiaryContainer = Color(0xFF0F4C38),
    onTertiaryContainer = Color(0xFFA8F0D4),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = AllSetDarkBg,
    onBackground = Color(0xFFEAEBF2),
    surface = Color(0xFF1B1C22),
    onSurface = Color(0xFFEAEBF2),
    surfaceVariant = Color(0xFF262831),
    onSurfaceVariant = Color(0xFFB5B9CB),
    surfaceContainerLowest = Color(0xFF0D0E12),
    surfaceContainerLow = Color(0xFF17181E),
    surfaceContainer = Color(0xFF1B1C22),
    surfaceContainerHigh = Color(0xFF24262F),
    surfaceContainerHighest = Color(0xFF2E303C),
    outline = Color(0xFF444757),
    outlineVariant = Color(0xFF2E303C),
    inverseSurface = Color(0xFFEAEBF2),
    inverseOnSurface = Color(0xFF1B1C22),
    inversePrimary = AllSetBlue,
    scrim = Color(0xFF000000)
)

private val LightColorScheme = lightColorScheme(
    primary = AllSetBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E8FF),
    onPrimaryContainer = Color(0xFF1F2487),
    secondary = Color(0xFF535886),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAECFA),
    onSecondaryContainer = Color(0xFF232752),
    tertiary = AllSetEmerald,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD7F5E9),
    onTertiaryContainer = Color(0xFF074D37),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF690005),
    background = AllSetLightBg,
    onBackground = Color(0xFF141620),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141620),
    surfaceVariant = Color(0xFFEAECEF),
    onSurfaceVariant = Color(0xFF4D5166),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F9FC),
    surfaceContainer = Color(0xFFF0F2F7),
    surfaceContainerHigh = Color(0xFFE7EAF2),
    surfaceContainerHighest = Color(0xFFDDE1EC),
    outline = AllSetBorder,
    outlineVariant = Color(0xFFE1E4EE),
    inverseSurface = Color(0xFF282B36),
    inverseOnSurface = Color(0xFFF2F3F8),
    inversePrimary = AllSetIndigoDark,
    scrim = Color(0xFF000000)
)

/**
 * Convenience accessor for AllSet UI System 2.0 extended tokens.
 */
object AllSetTheme {
    val colors: AllSetExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAllSetColors.current
}

@Composable
fun CallogTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalAllSetColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AllSetMaterialShapes,
            content = content
        )
    }
}
