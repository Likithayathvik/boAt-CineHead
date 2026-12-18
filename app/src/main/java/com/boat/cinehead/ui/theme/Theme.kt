package com.boat.cinehead.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.boat.cinehead.ui.common.DarkPalette
import com.boat.cinehead.ui.common.FigPalette
import com.boat.cinehead.ui.common.LightPalette
import com.boat.cinehead.ui.common.LocalFigPalette

private fun FigPalette.scheme() = if (isDark) darkColorScheme(
    primary = accent, onPrimary = textPrimary, secondary = accentSoft,
    background = bg, onBackground = textPrimary, surface = surface, onSurface = textPrimary,
    surfaceVariant = surfaceRaised, onSurfaceVariant = textSecondary, outline = line,
    surfaceContainerHigh = surface, surfaceContainer = surface, surfaceContainerLow = surface,
    error = accentSoft,
) else lightColorScheme(
    primary = accent, onPrimary = textInverse, secondary = accentSoft,
    background = bg, onBackground = textPrimary, surface = surface, onSurface = textPrimary,
    surfaceVariant = surfaceRaised, onSurfaceVariant = textSecondary, outline = line,
    surfaceContainerHigh = surface, surfaceContainer = surface, surfaceContainerLow = surface,
    error = accentSoft,
)

/** Width of the Figma phone frames (393 x 852). */
const val FIGMA_WIDTH_DP = 393f

/** Figma "Color" collection, Dark or Light mode (Settings > App > Appearance; dark by default). */
@Composable
fun AiProjectorRemoteTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    val palette = if (dark) DarkPalette else LightPalette
    // Figma frames are 393 dp wide. Scale the whole UI so the screen width is exactly 393 Figma
    // units: every size, gap and font keeps the Figma proportions on any phone width and font setting (A53 411 dp ->
    // x1.046). Tablets / landscape (wider than 480 dp) keep normal density.
    val config = LocalConfiguration.current
    val base = LocalDensity.current
    val widthDp = config.screenWidthDp
    // Text is always the Figma size: the phone's font-size setting is ignored (user, 17 Dec).
    val density = if (widthDp in 300..480) Density(base.density * widthDp / FIGMA_WIDTH_DP, 1f) else Density(base.density, 1f)
    CompositionLocalProvider(LocalFigPalette provides palette, LocalDensity provides density) {
        MaterialTheme(
            colorScheme = palette.scheme(),
            typography = Typography,
            content = content
        )
    }
}
