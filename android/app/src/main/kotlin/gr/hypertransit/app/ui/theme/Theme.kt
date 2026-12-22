package gr.hypertransit.app.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** The iOS 26 system colors the design uses, plus the solid stand-ins for Liquid Glass. */
@Immutable
data class HTColors(
    val isDark: Boolean,
    /** Sheet and full-screen window background. */
    val background: Color,
    /** `Card` background inside the sheet (iOS `.background.secondary`). */
    val card: Color,
    /** Rows of an inset-grouped list (iOS `secondarySystemGroupedBackground` in a sheet). */
    val groupedRow: Color,
    /** Floating controls over the map: top bar, location button, vehicle card. */
    val floating: Color,
    /** Round buttons, chips and the search field inside the sheet. */
    val control: Color,
    val controlPressed: Color,
    /** Selected thumb of a segmented control, and the track it moves in. */
    val segment: Color,
    val track: Color,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val separator: Color,
    val accent: Color,
    val onAccent: Color,
    val red: Color,
    val orange: Color,
    val yellow: Color,
    val green: Color,
    /** Hairline that keeps white floating controls readable on a pale map. */
    val outline: Color,
)

private val Light = HTColors(
    isDark = false,
    background = Color.White,
    card = Color(0xFFF2F2F7),
    groupedRow = Color.White,
    floating = Color.White,
    control = Color(0xFFF2F3F4),
    controlPressed = Color(0xFFE4E5E8),
    segment = Color.White,
    track = Color(0xFFEDEDEE),
    primary = Color.Black,
    secondary = Color(0x993C3C43),
    tertiary = Color(0x4D3C3C43),
    separator = Color(0x293C3C43),
    accent = Color(0xFF0088FF),
    onAccent = Color.White,
    red = Color(0xFFFF383C),
    orange = Color(0xFFFF8D28),
    yellow = Color(0xFFFFCC00),
    green = Color(0xFF34C759),
    outline = Color(0x14000000),
)

private val Dark = HTColors(
    isDark = true,
    background = Color(0xFF1C1C1E),
    card = Color(0xFF2C2C2E),
    groupedRow = Color(0xFF2C2C2E),
    floating = Color(0xFF242426),
    control = Color(0xFF323234),
    controlPressed = Color(0xFF424245),
    segment = Color(0xFF636366),
    track = Color(0xFF38383A),
    primary = Color.White,
    secondary = Color(0x99EBEBF5),
    tertiary = Color(0x4DEBEBF5),
    separator = Color(0x33EBEBF5),
    accent = Color(0xFF0091FF),
    onAccent = Color.White,
    red = Color(0xFFFF4245),
    orange = Color(0xFFFF9230),
    yellow = Color(0xFFFFD600),
    green = Color(0xFF30D158),
    outline = Color(0x1FFFFFFF),
)

private val LocalColors = staticCompositionLocalOf { Light }

/** True when the phone has animations turned off (Accessibility → Remove animations). */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** `HT.colors.accent`, `HT.type.headline`. */
object HT {
    val colors: HTColors @Composable @ReadOnlyComposable get() = LocalColors.current
    val type = HTType
}

@Composable
fun HyperTransitTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) Dark else Light
    val resolver = LocalContext.current.contentResolver
    val reduceMotion = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    // Material only styles its own pieces: text fields, date and time pickers, menus.
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent, onPrimary = c.onAccent, background = c.background, onBackground = c.primary,
        surface = c.background, onSurface = c.primary, onSurfaceVariant = c.secondary, error = c.red,
        surfaceContainer = c.floating, surfaceContainerHigh = c.floating, surfaceContainerHighest = c.control,
        surfaceContainerLow = c.floating, surfaceContainerLowest = c.floating, outline = c.separator, outlineVariant = c.separator,
    )
    CompositionLocalProvider(LocalColors provides c, LocalReduceMotion provides reduceMotion) {
        MaterialTheme(colorScheme = scheme, typography = HTType.material, content = content)
    }
}

/** "#rrggbb" → Color; gray when it is anything else. */
fun hexColor(hex: String?): Color {
    val v = hex?.trim()?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16) ?: return Color(0xFF8E8E93)
    return Color(0xFF000000 or v)
}
