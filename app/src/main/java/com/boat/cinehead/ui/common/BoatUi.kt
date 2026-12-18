package com.boat.cinehead.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boat.cinehead.R
import com.boat.cinehead.ui.theme.FigmaType

// boAt-Projector Figma tokens (17 Dec 2026), by their Figma variable names. The Figma "Color"
// collection has two modes, Dark and Light; the app follows Settings > App > Appearance.
@androidx.compose.runtime.Immutable
internal data class FigPalette(
    val bg: Color, val surface: Color, val surfaceRaised: Color, val line: Color,
    val textPrimary: Color, val textSecondary: Color, val textDisabled: Color, val textInverse: Color,
    val accent: Color, val accentSoft: Color, val accentWash: Color, val connected: Color,
    val isDark: Boolean,
)

internal val DarkPalette = FigPalette(
    bg = Color(0xFF0B0B0C), surface = Color(0xFF17171A), surfaceRaised = Color(0xFF1C1C20), line = Color(0xFF26262B),
    textPrimary = Color(0xFFF4F2EE), textSecondary = Color(0xFF8C8C93), textDisabled = Color(0xFF4A4A50),
    textInverse = Color(0xFF0B0B0C), accent = Color(0xFFEE2831), accentSoft = Color(0xFFFF6A70),
    accentWash = Color(0xFF2B0F11), connected = Color(0xFF2EBD6B), isDark = true,
)

internal val LightPalette = FigPalette(
    bg = Color(0xFFEDEDEA), surface = Color(0xFFFFFFFF), surfaceRaised = Color(0xFFE2E2DE), line = Color(0xFFD4D4D0),
    textPrimary = Color(0xFF0B0B0C), textSecondary = Color(0xFF6B6B72), textDisabled = Color(0xFFB8B8BC),
    textInverse = Color(0xFFF4F2EE), accent = Color(0xFFEE2831), accentSoft = Color(0xFFC3161E),
    accentWash = Color(0xFFFDE0E1), connected = Color(0xFF2EBD6B), isDark = false,
)

internal val LocalFigPalette = androidx.compose.runtime.staticCompositionLocalOf { DarkPalette }

internal val ColorBg: Color @Composable get() = LocalFigPalette.current.bg                       // color/bg
internal val ColorSurface: Color @Composable get() = LocalFigPalette.current.surface             // color/surface
internal val ColorSurfaceRaised: Color @Composable get() = LocalFigPalette.current.surfaceRaised // color/surface-raised
internal val ColorLine: Color @Composable get() = LocalFigPalette.current.line                   // color/line
internal val ColorTextPrimary: Color @Composable get() = LocalFigPalette.current.textPrimary     // color/text/primary
internal val ColorTextSecondary: Color @Composable get() = LocalFigPalette.current.textSecondary // color/text/secondary
internal val ColorTextDisabled: Color @Composable get() = LocalFigPalette.current.textDisabled   // color/text/disabled
internal val ColorTextInverse: Color @Composable get() = LocalFigPalette.current.textInverse     // color/text/inverse
internal val ColorAccent: Color @Composable get() = LocalFigPalette.current.accent               // color/accent
internal val ColorAccentSoft: Color @Composable get() = LocalFigPalette.current.accentSoft       // color/accent-soft
internal val ColorAccentWash: Color @Composable get() = LocalFigPalette.current.accentWash       // color/accent-wash
internal val ColorConnected: Color @Composable get() = LocalFigPalette.current.connected         // color/status/connected
internal val Neutral300 = Color(0xFFB3B3B3)           // boAt Neutral/300
internal val Neutral700 = Color(0xFF1F1F20)           // boAt Neutral/700 (alert message)
internal val Grey24 = Color(0xFF242424)               // greys/grey-24 (round icon behind the pin)
internal val Grey5A = Color(0xFF5A5A5A)               // greys/grey-5a (phone number hint)

// Older names, still used by screens not yet redone to the Figma (Profile): now Figma tokens.
internal val Bg: Color @Composable get() = ColorBg
internal val Card: Color @Composable get() = ColorSurfaceRaised
internal val CardRaised: Color @Composable get() = ColorLine
internal val BoatRed: Color @Composable get() = ColorAccent
internal val TextWhite: Color @Composable get() = ColorTextPrimary
internal val TextSoft = Neutral300
internal val Hint: Color @Composable get() = ColorTextSecondary
internal val Divider = Color(0xFF666666)
internal val OutlineSoft: Color @Composable get() = ColorTextDisabled
internal val AvatarGrey = Color(0xFF5A5A5E)

internal const val TERMS_URL = "https://www.boat-lifestyle.com/policies/terms-of-service"
internal const val PRIVACY_URL = "https://www.boat-lifestyle.com/pages/privacy-policy"

/**
 * Figma "Title" row: 44dp round back button (surface-raised, back arrow) + Light 32 title,
 * 12dp apart, 16dp from the left and 16dp below the status bar.
 */
@Composable
internal fun TopBar(title: String, enabled: Boolean = true, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
    ) {
        BackButton(enabled, onBack)
        Spacer(Modifier.width(12.dp))
        Text(title, style = FigmaType.PageTitle, color = ColorTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Figma "Icon button" Back: 44dp circle, surface-raised, 20dp back arrow. */
@Composable
internal fun BackButton(enabled: Boolean = true, onBack: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .background(ColorSurfaceRaised, CircleShape)
            .clickable(enabled = enabled, onClick = onBack)
    ) {
        Icon(
            painterResource(R.drawable.fig_ic_back),
            contentDescription = "Back",
            tint = ColorTextPrimary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
internal fun RoundIcon(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    size: Int = 44,
    fill: Color = ColorSurfaceRaised,
    tint: Color = ColorTextPrimary,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size.dp)
            .background(fill, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/**
 * Figma "CTAs" pill (Continue, Verify OTP): white, 48dp tall, Medium 16 dark text; at 50 %
 * opacity while it can't be tapped yet. Shows a small spinner while [busy].
 */
@Composable
internal fun PrimaryButton(text: String, enabled: Boolean, busy: Boolean = false, onClick: () -> Unit, modifier: Modifier = Modifier, height: Int = 48) {
    val active = enabled || busy
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(height.dp)
            .alpha(if (active) 1f else 0.5f)
            .background(ColorTextPrimary, RoundedCornerShape(999.dp))
            .clickable(enabled = enabled && !busy, onClick = onClick)
            .padding(horizontal = 24.dp)
    ) {
        if (busy) {
            CircularProgressIndicator(color = ColorTextInverse, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        } else {
            Text(text, style = FigmaType.BodyLargeStrong, color = ColorTextInverse)
        }
    }
}

/** Figma "button" text-only (Skip): Book 16, Neutral/300, centred. */
@Composable
internal fun TextButtonFig(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Text(text, style = FigmaType.BodyLarge.copy(lineHeight = 22.sp), color = ColorTextSecondary)
    }
}

/** Kept for screens not yet redone (Profile): now the Figma primary pill. [icon] is no longer drawn. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ArrowPillButton(
    text: String,
    enabled: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) = PrimaryButton(text, enabled, busy, onClick)

/** Figma "Alert Message": Neutral/700 card, radius 16, warning triangle + Book 12 white text. */
@Composable
internal fun ErrorCard(error: String?) {
    if (error == null) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .background(Neutral700, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Icon(
            painterResource(R.drawable.fig_ic_alert),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(error, style = FigmaType.Caption.copy(fontSize = 12.sp, lineHeight = 16.8.sp), color = Color.White)
    }
}
