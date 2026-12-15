package io.github.mario2712.serientracker.ui.theme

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
import io.github.mario2712.serientracker.BuildConfig

private val LightColors = lightColorScheme(
    primary = Color(0xFF3F51B5),
    secondary = Color(0xFF5C6BC0),
    tertiary = Color(0xFF00897B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB8C3FF),
    secondary = Color(0xFFC5CAE9),
    tertiary = Color(0xFF80CBC4),
)

/** Debug app ("Serientracker Debug"): orange, so it is never mistaken for the release app. */
private val DebugLightColors = lightColorScheme(
    primary = Color(0xFFE65100),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC8),
    onPrimaryContainer = Color(0xFF341100),
    secondary = Color(0xFFEF6C00),
    secondaryContainer = Color(0xFFFFE0B2),
    onSecondaryContainer = Color(0xFF3E2000),
    tertiary = Color(0xFF6D4C41),
    background = Color(0xFFFFF8F3),
    surface = Color(0xFFFFF8F3),
    surfaceVariant = Color(0xFFF7DED2),
)

private val DebugDarkColors = darkColorScheme(
    primary = Color(0xFFFFB68E),
    onPrimary = Color(0xFF552000),
    primaryContainer = Color(0xFF7A3000),
    onPrimaryContainer = Color(0xFFFFDBC8),
    secondary = Color(0xFFFFB74D),
    secondaryContainer = Color(0xFF6B3A00),
    onSecondaryContainer = Color(0xFFFFE0B2),
    tertiary = Color(0xFFD7CCC8),
    background = Color(0xFF1E140F),
    surface = Color(0xFF1E140F),
    surfaceVariant = Color(0xFF52443C),
)

/**
 * Uses Material You colours from the wallpaper on Android 12+ (e.g. Pixel phones).
 * The debug app always uses its own orange colours instead.
 */
@Composable
fun SerientrackerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    debugColors: Boolean = BuildConfig.DEBUG,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        debugColors -> if (darkTheme) DebugDarkColors else DebugLightColors
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
