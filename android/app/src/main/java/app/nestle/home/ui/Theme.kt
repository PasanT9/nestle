package app.nestle.home.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The colour of a plug that is on, the same in both themes. */
val Filament = Color(0xFFFFC857)
val OnFilament = Color(0xFF2B1D00)

private val Dark = darkColorScheme(
    primary = Color(0xFF8FC7D6), onPrimary = Color(0xFF06303A),
    secondaryContainer = Color(0xFF26404A), onSecondaryContainer = Color(0xFFD5ECF2),
    background = Color(0xFF10161D), onBackground = Color(0xFFE8EDF2),
    surface = Color(0xFF10161D), onSurface = Color(0xFFE8EDF2),
    surfaceContainer = Color(0xFF1B242E), surfaceContainerHigh = Color(0xFF232E3A),
    surfaceContainerHighest = Color(0xFF2C3845),
    onSurfaceVariant = Color(0xFF9DABB9), outline = Color(0xFF5B6B7B),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF5C1D18), onErrorContainer = Color(0xFFFFDAD6),
)

private val Light = lightColorScheme(
    primary = Color(0xFF24687A), onPrimary = Color.White,
    secondaryContainer = Color(0xFFD3E7ED), onSecondaryContainer = Color(0xFF0B333E),
    background = Color(0xFFE9EEF2), onBackground = Color(0xFF17202A),
    surface = Color(0xFFE9EEF2), onSurface = Color(0xFF17202A),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF5F8FA),
    surfaceContainerHighest = Color(0xFFDCE4EA),
    onSurfaceVariant = Color(0xFF52616F), outline = Color(0xFF8796A4),
)

@Composable
fun NestleTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
