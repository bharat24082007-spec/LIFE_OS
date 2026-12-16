package app.lifeos.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.lifeos.data.Appearance
import app.lifeos.data.DisplayPreferences

private val Light = lightColorScheme(
    primary = Color(0xFF5941A6), onPrimary = Color.White,
    primaryContainer = Color(0xFFECE4FF), onPrimaryContainer = Color(0xFF301C6A),
    secondary = Color(0xFF62577E), surface = Color(0xFFFBF8FF),
    background = Color(0xFFFBF8FF), onSurface = Color(0xFF211A2D),
    onBackground = Color(0xFF211A2D), onSurfaceVariant = Color(0xFF62596E),
    outlineVariant = Color(0xFFE4DDEC), surfaceContainer = Color(0xFFF1EBF7),
    surfaceContainerLow = Color.White, surfaceContainerHigh = Color(0xFFECE5F4)
)

private val Dark = darkColorScheme(
    primary = Color(0xFFC9B7FF), onPrimary = Color(0xFF311C69),
    primaryContainer = Color(0xFF443176), onPrimaryContainer = Color(0xFFECE4FF),
    secondary = Color(0xFFCDC0E7), surface = Color(0xFF15131D),
    background = Color(0xFF15131D), onSurface = Color(0xFFF1EAF8),
    onBackground = Color(0xFFF1EAF8), onSurfaceVariant = Color(0xFFC3B9CF),
    outlineVariant = Color(0xFF3B334A), surfaceContainer = Color(0xFF211C2C),
    surfaceContainerLow = Color(0xFF1B1724), surfaceContainerHigh = Color(0xFF2A2338)
)

private val Type = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal,
        fontSize = 39.sp, lineHeight = 45.sp, letterSpacing = (-0.9).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif, fontSize = 32.sp, lineHeight = 38.sp,
        letterSpacing = (-0.45).sp
    ),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 27.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp)
)

@Composable
fun LifeTheme(display: DisplayPreferences, content: @Composable () -> Unit) {
    val dark = when (display.appearance) {
        Appearance.SYSTEM -> isSystemInDarkTheme()
        Appearance.LIGHT -> false
        Appearance.DARK -> true
    }
    val context = LocalContext.current
    val colors = when {
        display.dynamic && Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        display.dynamic && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    InterfaceStrings(display.language) { MaterialTheme(colorScheme = colors, typography = Type, content = content) }
}
