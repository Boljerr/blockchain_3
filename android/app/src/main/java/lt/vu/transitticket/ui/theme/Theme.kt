package lt.vu.transitticket.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// One primary colour; dynamic colour stays off so screenshots match on every phone.
private val Light = lightColorScheme(
    primary = Color(0xFF1F5FA8), onPrimary = Color.White,
    primaryContainer = Color(0xFFD5E3FF), onPrimaryContainer = Color(0xFF001B3C),
    secondary = Color(0xFF555F71), secondaryContainer = Color(0xFFD9E3F8), onSecondaryContainer = Color(0xFF121C2B),
    tertiary = Color(0xFF6E5676),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFA7C8FF), onPrimary = Color(0xFF003061),
    primaryContainer = Color(0xFF00468A), onPrimaryContainer = Color(0xFFD5E3FF),
    secondary = Color(0xFFBDC7DC), secondaryContainer = Color(0xFF3E4759), onSecondaryContainer = Color(0xFFD9E3F8),
    tertiary = Color(0xFFDABDE2),
)

@Composable
fun TransitTicketTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)

/** Material has no "success" role; the Inspect result card needs one. Container to content colour. */
@Composable
fun successColors(): Pair<Color, Color> =
    if (isSystemInDarkTheme()) Color(0xFF1B5E20) to Color(0xFFC8E6C9) else Color(0xFFC8E6C9) to Color(0xFF0D3B12)
