package io.github.kkkhs.pocketrun.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import io.github.kkkhs.pocketrun.ThemePreference

@Immutable
data class PocketRunColors(
    val dark: Boolean,
    val background: Color,
    val welcomeMistTop: Color,
    val welcomeMistBottom: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val cardElevated: Color,
    val text: Color,
    val textSecondary: Color,
    val muted: Color,
    val border: Color,
    val hairline: Color,
    val accent: Color,
    val accentSoft: Color,
    val online: Color,
    val onlineSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val userBubble: Color,
    val codeBg: Color,
)

private val LightPocketColors = PocketRunColors(
    dark = false,
    background = Color(0xFFFFFFFF),
    welcomeMistTop = Color(0xFFFFFFFF),
    welcomeMistBottom = Color(0xFFEDF4FF),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFF3F5F9),
    cardElevated = Color(0xFFFFFFFF),
    text = Color(0xFF14171F),
    textSecondary = Color(0xFF3E4554),
    muted = Color(0xFF6B7280),
    border = Color(0xFFD2DBE8),
    hairline = Color(0xFFE8EDF5),
    accent = Color(0xFF1967D2),
    accentSoft = Color(0xFFE4EFFD),
    online = Color(0xFF16A34A),
    onlineSoft = Color(0xFFEAF8EF),
    danger = Color(0xFFDC2626),
    dangerSoft = Color(0xFFFEF2F2),
    userBubble = Color(0xFFF2F4F8),
    codeBg = Color(0xFFF6F8FB),
)

private val DarkPocketColors = PocketRunColors(
    dark = true,
    background = Color(0xFF121316),
    welcomeMistTop = Color(0xFF121316),
    welcomeMistBottom = Color(0xFF172033),
    surface = Color(0xFF1A1D24),
    surfaceAlt = Color(0xFF232732),
    cardElevated = Color(0xFF1E222B),
    text = Color(0xFFF3F5F9),
    textSecondary = Color(0xFFC8D0DE),
    muted = Color(0xFF949EB0),
    border = Color(0xFF343C4E),
    hairline = Color(0xFF262B36),
    accent = Color(0xFF60A5FA),
    accentSoft = Color(0xFF1D2D49),
    online = Color(0xFF22C55E),
    onlineSoft = Color(0xFF132C1E),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF311B1D),
    userBubble = Color(0xFF232833),
    codeBg = Color(0xFF191C22),
)

val LocalPocketColors = staticCompositionLocalOf { LightPocketColors }

@Composable
fun PocketRunTheme(
    preference: ThemePreference,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (preference) {
        ThemePreference.SYSTEM -> systemDark
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val colors = if (useDark) DarkPocketColors else LightPocketColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                @Suppress("DEPRECATION")
                run {
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                }
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }
    val m3Scheme = if (useDark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = Color(0xFF0A1628),
            background = colors.background,
            onBackground = colors.text,
            surface = colors.surface,
            onSurface = colors.text,
            surfaceVariant = colors.surfaceAlt,
            onSurfaceVariant = colors.muted,
            error = colors.danger,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = Color.White,
            background = colors.background,
            onBackground = colors.text,
            surface = colors.surface,
            onSurface = colors.text,
            surfaceVariant = colors.surfaceAlt,
            onSurfaceVariant = colors.muted,
            error = colors.danger,
        )
    }

    CompositionLocalProvider(LocalPocketColors provides colors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content,
        )
    }
}
