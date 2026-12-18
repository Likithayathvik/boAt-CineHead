package com.boat.cinehead.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.boat.cinehead.R
import com.boat.cinehead.ui.theme.FigmaType
import com.boat.cinehead.ui.theme.Klarheit
import com.boat.cinehead.ui.theme.Book

// Shared pieces of the boAt-Projector Figma "Screens" board (components 3:1015 Header, 3:1144 Tab,
// 3:1604 Row, 3:1319 Section label, 3:1120 Button, 3:1690 Projector silhouette, Bottom sheet).

/** Klarheit Light 36/40 (Discover empty states) and 32/40 (Remote / Sound empty states). */
internal val EmptyTitle36 = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Light, fontSize = 36.sp, lineHeight = 40.sp)
internal val EmptyTitle32 = EmptyTitle36.copy(fontSize = 32.sp)

/** A Figma icon (fig_icon_*), tinted like the design (they are single-colour). */
@Composable
internal fun FigIcon(@DrawableRes res: Int, size: Int = 22, tint: Color = ColorTextPrimary, description: String? = null, modifier: Modifier = Modifier) {
    Icon(painterResource(res), contentDescription = description, tint = tint, modifier = modifier.size(size.dp))
}

/**
 * Figma "Header" (Type=Title): Light 32/56 title with up to two 44dp round actions on the right,
 * then an 8dp gap and the subtitle row (20dp). 24dp side padding, 64dp from the top of the frame
 * (the status bar is 44-54 of that, so 16dp below it here).
 */
@Composable
internal fun FigHeader(
    title: String,
    subtitle: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(
                title, style = FigmaType.PageTitle, color = ColorTextPrimary, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().height(20.dp),
            content = subtitle
        )
    }
}

/** Subtitle text (Book 15/22, secondary). */
@Composable
internal fun SubtitleText(text: String) {
    Text(text, style = FigmaType.BodyMedium, color = ColorTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** "● Connected · CineHead E1": green dot, secondary text, device name Medium 15 primary. */
@Composable
internal fun ConnectedSubtitle(deviceName: String, onChevron: (() -> Unit)? = null) {
    Box(Modifier.size(8.dp).background(ColorConnected, CircleShape))
    Text("Connected ·", style = FigmaType.BodyMedium, color = ColorTextSecondary, maxLines = 1)
    Text(deviceName, style = FigmaType.BodyMediumStrong, color = ColorTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    // Figma "Subtitle chevron" (Sound header): 16dp chevron-down after the name; opens Choose projector.
    if (onChevron != null) {
        Box(Modifier.size(16.dp).clickable(onClick = onChevron)) {
            FigIcon(com.boat.cinehead.R.drawable.fig_icon_chevron_down, size = 16, tint = ColorTextSecondary, description = "Choose projector")
        }
    }
}

/** Figma "Icon button" Style=Neutral: 44dp surface-raised circle, 20dp icon. */
@Composable
internal fun FigRoundAction(@DrawableRes icon: Int, description: String, enabled: Boolean = true, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .background(if (accent) ColorAccent else ColorSurfaceRaised, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        FigIcon(icon, size = 20, tint = if (!enabled) ColorTextDisabled else if (accent) Color.White else ColorTextPrimary, description = description)
    }
}

enum class FigTab(val label: String, @DrawableRes val icon: Int) {
    Projectors("Projectors", R.drawable.fig_icon_projector),
    Remote("Remote", R.drawable.fig_icon_remote),
    Sound("Sound", R.drawable.fig_icon_equalizer),
    Settings("Settings", R.drawable.fig_icon_sliders),
}

/**
 * Figma "Bottom nav": color/bg, 1dp color/line on top, padding 10/10/14/10, four 84x60 tabs.
 * Active tab: accent-wash pill (radius 24), icon and Medium 11 label in accent-soft; others:
 * primary icon, secondary label.
 */
@Composable
internal fun FigBottomNav(selected: FigTab, onSelect: (FigTab) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(ColorBg)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(ColorLine))
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 14.dp)
        ) {
            FigTab.entries.forEach { tab ->
                val on = tab == selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    modifier = Modifier
                        .widthIn(min = 72.dp)
                        .width(84.dp)
                        .height(60.dp)
                        .background(if (on) ColorAccentWash else Color.Transparent, RoundedCornerShape(24.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(tab) }
                ) {
                    FigIcon(tab.icon, size = 22, tint = if (on) ColorAccentSoft else ColorTextPrimary)
                    Text(tab.label, style = FigmaType.Micro, color = if (on) ColorAccentSoft else ColorTextSecondary, maxLines = 1)
                }
            }
        }
    }
}

/** Figma "Illustration/Projector silhouette" (200x160), drawn from its shapes. */
@Composable
internal fun ProjectorSilhouette(modifier: Modifier = Modifier) {
    val raised = ColorSurfaceRaised
    val line = ColorLine
    val surface = ColorSurface
    Canvas(modifier.size(200.dp, 160.dp)) {
        val u = size.width / 200f
        fun rr(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color) =
            drawRoundRect(c, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))
        fun circle(x: Float, y: Float, d: Float, c: Color) =
            drawCircle(c, d / 2 * u, Offset((x + d / 2) * u, (y + d / 2) * u))
        rr(22f, 140f, 156f, 12f, 6f, raised)
        rr(26f, 74f, 12f, 72f, 6f, raised)
        rr(162f, 74f, 12f, 72f, 6f, raised)
        rr(36f, 18f, 128f, 104f, 26f, raised)
        circle(22f, 62f, 24f, line)
        circle(154f, 62f, 24f, line)
        circle(52f, 40f, 60f, line)
        circle(62f, 50f, 40f, surface)
        circle(72f, 58f, 10f, line)
        rr(126f, 46f, 24f, 4f, 2f, line)
        rr(126f, 56f, 24f, 4f, 2f, line)
        rr(126f, 66f, 24f, 4f, 2f, line)
    }
}

/** Figma "Empty card": 216dp surface card, 1dp 8 % white border, radius 16, silhouette centred. */
@Composable
internal fun EmptyCard(overlay: @Composable () -> Unit = {}) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(216.dp)
            .background(ColorSurface, RoundedCornerShape(16.dp))
            .border(1.dp, ColorTextPrimary.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
    ) {
        ProjectorSilhouette()
        overlay()
    }
}

/**
 * Figma empty states (Discover · No projector / Searching, Remote · Not connected, Sound · Not
 * connected): header, empty card at 180, title at 428, body at 520, a 56dp primary button 24dp
 * above the bottom nav.
 */
@Composable
internal fun EmptyStateScreen(
    header: @Composable () -> Unit,
    title: String,
    body: String,
    button: String,
    buttonEnabled: Boolean = true,
    onButton: () -> Unit,
    titleStyle: TextStyle = EmptyTitle32,
    cardOverlay: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding()) {
        header()
        Column(Modifier.weight(1f).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(32.dp))
            EmptyCard(cardOverlay)
            Spacer(Modifier.height(32.dp))
            Text(title, style = titleStyle, color = ColorTextPrimary)
            Spacer(Modifier.height(12.dp))
            Text(body, style = FigmaType.BodyMedium, color = ColorTextSecondary)
            Spacer(Modifier.weight(1f))
            PrimaryButton(button, enabled = buttonEnabled, onClick = onButton, height = 56)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Figma "Section label": Book 13/18 secondary, 4dp side padding, 8dp above its list group. */
@Composable
internal fun SectionLabel(text: String) {
    Text(
        text, style = FigmaType.Caption, color = ColorTextSecondary,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
    )
}

/** Figma "List group": surface, radius 32; rows inside are split by 1dp line dividers. */
@Composable
internal fun ListGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(ColorSurface, RoundedCornerShape(32.dp)), content = content)
}

/** Figma "Row" (Trailing=Chevron): 72dp, 20dp sides, 22dp icon, 16dp gap, Book 16 title, chevron. */
@Composable
internal fun ListRow(
    title: String,
    @DrawableRes icon: Int? = null,
    divider: Boolean = false,
    enabled: Boolean = true,
    chevron: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
                .padding(horizontal = 20.dp)
        ) {
            if (icon != null) FigIcon(icon, tint = if (enabled) ColorTextPrimary else ColorTextDisabled)
            Text(
                title, style = FigmaType.BodyLarge, color = if (enabled) ColorTextPrimary else ColorTextDisabled,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            when {
                trailing != null -> trailing()
                chevron -> FigIcon(R.drawable.fig_icon_chevron_right, size = 18, tint = ColorTextSecondary)
            }
        }
        if (divider) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp).fillMaxWidth()
                    .height(1.dp).background(ColorLine)
            )
        }
    }
}

/** Figma "Watch Settings" card row (Help & Support, About): 56dp surface card, radius 16. */
@Composable
internal fun CardRow(title: String, detail: String? = null, value: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(ColorSurface, RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = FigmaType.BodyLarge, color = ColorTextPrimary)
            if (detail != null) Text(detail, style = FigmaType.Caption.copy(fontSize = 12.sp, lineHeight = 16.8.sp), color = ColorAccent)
        }
        if (value != null) {
            Text(value, style = FigmaType.BodyLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp), color = ColorTextPrimary)
        } else if (onClick != null) {
            FigIcon(R.drawable.fig_icon_chevron_right, size = 24, tint = ColorTextSecondary)
        }
    }
}

/**
 * Figma "Bottom sheet" confirmation (Disconnect Confirmation 104:17146): 60 % black scrim, surface
 * sheet with 32dp top corners, grabber, 56dp accent-wash icon circle, Medium 22/28 title and
 * 15/21 body centred, then the primary and Cancel 56dp pills.
 */
@Composable
internal fun ConfirmSheet(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    FigWindowDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ColorSurface, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .navigationBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 34.dp)
            ) {
                Box(Modifier.size(36.dp, 4.dp).background(Color(0xFF3A3A40), RoundedCornerShape(2.dp)))
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(56.dp).background(ColorAccentWash, CircleShape)) {
                    FigIcon(icon, size = 26, tint = ColorAccentSoft)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        title, color = ColorTextPrimary, textAlign = TextAlign.Center,
                        style = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp)
                    )
                    Text(
                        body, color = ColorTextSecondary, textAlign = TextAlign.Center,
                        style = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Book, fontSize = 15.sp, lineHeight = 21.sp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    PrimaryButton(confirm, enabled = true, onClick = onConfirm, height = 56)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(if (LocalFigPalette.current.isDark) Color(0xFF232327) else ColorSurfaceRaised, RoundedCornerShape(28.dp))
                            .clickable(onClick = onDismiss)
                    ) {
                        Text("Cancel", style = FigmaType.BodyLargeStrong, color = ColorTextPrimary)
                    }
                }
            }
        }
    }
}

/** Accent gradient of a selected projector tile (#FF5C63 → #EE2831 → #B5141C). */
internal val SelectedTileBrush = Brush.linearGradient(
    0f to Color(0xFFFF5C63), 0.55f to Color(0xFFEE2831), 1f to Color(0xFFB5141C)
)

/**
 * Figma "Dialog" (Type=Confirm, 3:1926): surface-raised card, radius 32, padding 24, gap 16;
 * Book 18 title (-1 %), Book 14/19.6 message, Cancel (line) + Confirm (primary) 56dp pills.
 * [cancel] null = one full-width button.
 */
@Composable
internal fun FigDialog(
    title: String,
    message: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    cancel: String? = "Cancel",
    onCancel: () -> Unit = onDismiss,
) {
    // Figma dialogs are 345 wide: the 393 frame minus 24 each side (not Android's default width).
    FigWindowDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(ColorSurfaceRaised, RoundedCornerShape(32.dp))
                .padding(24.dp)
        ) {
            Text(
                title, color = ColorTextPrimary,
                style = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Book, fontSize = 18.sp, lineHeight = 21.6.sp, letterSpacing = (-0.01).em)
            )
            Text(
                message, color = ColorTextPrimary,
                style = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Book, fontSize = 14.sp, lineHeight = 19.6.sp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                if (cancel != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .background(ColorLine, RoundedCornerShape(999.dp))
                            .clickable(onClick = onCancel)
                    ) { Text(cancel, style = FigmaType.BodyLargeStrong, color = ColorTextPrimary, maxLines = 1) }
                }
                PrimaryButton(confirm, enabled = true, onClick = onConfirm, height = 56, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Figma Light 28/32 (-2 %) dialog / sheet title. */
internal val SheetTitle = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Light, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.02).em)

/**
 * Figma status dialogs (Connecting, Scanning, Projector is online, Projector isn't on Wi-Fi,
 * network details, Turn off, Opening…): surface-raised card, radius 32, padding 24, gap 16; Light 28
 * title, optional accent check badge, optional spinner beside the Book 15/22 message, then buttons.
 * No buttons and no [onDismiss] = a progress dialog the user can't close.
 */
@Composable
internal fun FigStatusDialog(
    title: String,
    message: String,
    spinner: Boolean = false,
    badge: Boolean = false,
    confirm: String? = null,
    onConfirm: () -> Unit = {},
    cancel: String? = null,
    onCancel: () -> Unit = {},
    onDismiss: (() -> Unit)? = null,
) {
    FigWindowDialog(
        onDismissRequest = { onDismiss?.invoke() },
        properties = DialogProperties(dismissOnBackPress = onDismiss != null, dismissOnClickOutside = onDismiss != null, usePlatformDefaultWidth = false)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(ColorSurfaceRaised, RoundedCornerShape(32.dp))
                .padding(24.dp)
        ) {
            if (badge) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).background(ColorAccent, CircleShape)) {
                    FigIcon(R.drawable.fig_icon_check, size = 24, tint = Color.White)
                }
            }
            Text(title, style = SheetTitle, color = ColorTextPrimary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (spinner) androidx.compose.material3.CircularProgressIndicator(
                    color = ColorTextPrimary, strokeWidth = 2.dp, modifier = Modifier.size(32.dp) /* Figma Icon/spinner 32 */
                )
                Text(message, style = FigmaType.BodyMedium, color = ColorTextSecondary)
            }
            if (confirm != null || cancel != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    if (cancel != null) SecondaryPill(cancel, Modifier.weight(1f), onClick = onCancel)
                    if (confirm != null) PrimaryButton(confirm, enabled = true, onClick = onConfirm, height = 56, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** Figma Button Style=Secondary: color/line pill, Medium 16 primary text. */
@Composable
internal fun SecondaryPill(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(ColorLine, RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp)
    ) { Text(text, style = FigmaType.BodyLargeStrong, color = if (enabled) ColorTextPrimary else ColorTextDisabled, maxLines = 1) }
}

/**
 * Figma bottom sheet (Wi-Fi password, Add network, Keyboard): 60 % scrim, surface sheet with 32dp
 * top corners, 40x4 text-disabled grabber, Light 28 title, content 16dp apart, 24dp sides.
 * [secure] = FLAG_SECURE on the sheet's window (passwords).
 */
@Composable
internal fun FigSheet(title: String, onDismiss: () -> Unit, secure: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    FigWindowDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            securePolicy = if (secure) androidx.compose.ui.window.SecureFlagPolicy.SecureOn else androidx.compose.ui.window.SecureFlagPolicy.Inherit
        )
    ) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ColorSurface, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp)
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(40.dp, 4.dp).background(ColorTextDisabled, RoundedCornerShape(2.dp)))
                }
                Text(title, style = SheetTitle, color = ColorTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                content()
            }
        }
    }
}

/**
 * Figma "Text field" (Password / Network name): 64dp, color/text/inverse fill, 1dp border (accent
 * while focused, else line), radius 16, Medium 11 label above the Book 16 value, optional trailing.
 */
@Composable
internal fun FigTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
    singleLine: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    var focused by remember { androidx.compose.runtime.mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(ColorTextInverse, RoundedCornerShape(16.dp))
            .border(1.dp, if (focused) ColorAccent else ColorLine, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = FigmaType.Micro, color = if (focused) ColorAccentSoft else ColorTextSecondary)
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = FigmaType.BodyLarge.copy(color = ColorTextPrimary),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(ColorAccent),
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            )
        }
        trailing?.invoke()
    }
}

/**
 * A Dialog whose window keeps the Figma scaling. A Dialog is a separate window and Android gives
 * it the phone's own density and font size, so the Figma-width scaling from AiProjectorRemoteTheme
 * is passed in again here (otherwise popups come out larger than the Figma).
 */
@Composable
fun FigWindowDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides density) { content() }
    }
}
