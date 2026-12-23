package com.boat.cinehead.ui.remote

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.PressGestureScope
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boat.cinehead.R
import com.boat.cinehead.net.VolumeInfo
import com.boat.cinehead.ui.common.ColorAccent
import com.boat.cinehead.ui.common.ColorAccentSoft
import com.boat.cinehead.ui.common.ColorAccentWash
import com.boat.cinehead.ui.common.ColorBg
import com.boat.cinehead.ui.common.ColorConnected
import com.boat.cinehead.ui.common.ColorSurface
import com.boat.cinehead.ui.common.ColorSurfaceRaised
import com.boat.cinehead.ui.common.ColorTextDisabled
import com.boat.cinehead.ui.common.ColorTextInverse
import com.boat.cinehead.ui.common.ColorTextPrimary
import com.boat.cinehead.ui.common.ColorTextSecondary
import com.boat.cinehead.ui.common.FigIcon
import com.boat.cinehead.ui.common.LocalFigPalette
import com.boat.cinehead.ui.common.FigRoundAction
import com.boat.cinehead.ui.common.SectionLabel
import com.boat.cinehead.ui.theme.FigmaType
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Figma "Remote V1" (111:30471): the remote of the 4-tab app. Every button sends the same tool as
// the old RemoteControlPad / PlayControlRow / QuickLaunchRow; hold behaviour is copied from there.

private const val HOLD_DELAY_MS = 450L
/** Mouse mode: an arrow starts moving the pointer after this short wait, only there to rule out a scroll. */
private const val POINTER_DELAY_MS = 100L
/** Focus waits this long before it moves: a scroll that starts on it shows itself within ~60 ms. */
private const val FOCUS_DELAY_MS = 150L
/** How long a quick tap holds the focus key (the projector turns it into one small step). */
private const val FOCUS_TAP_MS = 60L
private const val DPAD_REPEAT_GAP_MS = 40L
private const val VOLUME_REPEAT_GAP_MS = 100L
/** Highlight of a pressed button. Follows the theme: white was invisible on light mode's white buttons. */
private val Pressed: Color
    @Composable get() = if (LocalFigPalette.current.isDark) Color(0x33FFFFFF) else Color(0x26000000)
/** OK is red in both themes: always the white highlight. */
private val PressedOnAccent = Color(0x33FFFFFF)

/** Tap = one press; held, repeats like the IR remote (each repeat waits for the previous reply). */
private fun Modifier.repeatPress(label: String, interval: Long, onPress: () -> Job?, setPressed: (Boolean) -> Unit): Modifier =
    this.semantics(mergeDescendants = true) { role = Role.Button; contentDescription = label; onClick { onPress(); true } }
        .pointerInput(Unit) {
            detectTapGestures(onPress = {
                setPressed(true)
                coroutineScope {
                    val repeater = launch {
                        var last = onPress()
                        delay(HOLD_DELAY_MS)
                        while (isActive) {
                            last?.join()
                            if (!isActive) break
                            last = onPress()
                            delay(interval)
                        }
                    }
                    tryAwaitRelease()
                    repeater.cancel()
                }
                setPressed(false)
            })
        }

/** Tap = one press; held longer than 450 ms the projector keeps the key down until release.
 *  [pointer] (mouse mode's arrows): the hold starts after [POINTER_DELAY_MS] instead - waiting 450 ms
 *  felt like lag. The projector moves one step at once and repeats only after 300 ms, so a normal
 *  tap is still one step. */
private fun Modifier.holdKey(label: String, holdable: () -> Boolean, onTap: () -> Unit, onHold: (Boolean) -> Unit, pointer: () -> Boolean = { false }, setPressed: (Boolean) -> Unit): Modifier =
    this.semantics(mergeDescendants = true) { role = Role.Button; contentDescription = label; onClick { onTap(); true } }
        .pointerInput(Unit) {
            detectTapGestures(onPress = {
                setPressed(true)
                if (!holdable()) {
                    if (tryAwaitRelease()) onTap()
                } else if (pointer()) {
                    // true = lifted, false = scrolled / slid off, null = still pressed.
                    when (withTimeoutOrNull(POINTER_DELAY_MS) { tryAwaitRelease() }) {
                        true -> onTap()
                        false -> {}
                        null -> {
                            onHold(true)
                            try { tryAwaitRelease() } finally { onHold(false) } // always, or the pointer keeps moving
                        }
                    }
                } else {
                    var holding = false
                    coroutineScope {
                        val timer = launch { delay(HOLD_DELAY_MS); holding = true; onHold(true) }
                        tryAwaitRelease()
                        timer.cancel()
                    }
                    if (holding) onHold(false) else onTap()
                }
                setPressed(false)
            })
        }

/**
 * The focus rocker's press. The page scrolls under the thumb right where Focus sits, so nothing is
 * sent until [FOCUS_DELAY_MS] has shown it is no scroll (23 Dec 2026: 6 scrolls moved the lens).
 * Scroll or slide-off before that = nothing; quick tap = one small step; hold = down until release.
 */
internal suspend fun PressGestureScope.focusPress(onPress: (down: Boolean) -> Unit) {
    // true = lifted on the button, false = scrolled / slid off, null = still pressed.
    val released = withTimeoutOrNull(FOCUS_DELAY_MS) { tryAwaitRelease() }
    if (released == false) return
    onPress(true)
    try {
        if (released == true) delay(FOCUS_TAP_MS) else tryAwaitRelease()
    } finally {
        onPress(false) // always, or the lens motor would keep turning
    }
}

/** Press-and-hold that ignores scrolling ([focusPress]): the focus rocker. */
private fun Modifier.downUp(label: String, onPress: (Boolean) -> Unit, setPressed: (Boolean) -> Unit): Modifier =
    this.semantics { role = Role.Button; contentDescription = label }
        .pointerInput(Unit) {
            detectTapGestures(onPress = {
                setPressed(true)
                try { focusPress(onPress) } finally { setPressed(false) }
            })
        }

@Composable
private fun Key(
    @DrawableRes icon: Int,
    label: String,
    width: Dp,
    height: Dp,
    shape: Shape = CircleShape,
    fill: Color = ColorSurface,
    tint: Color = ColorTextPrimary,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width, height)
            .clip(shape)
            .background(fill)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        FigIcon(icon, size = 22, tint = if (enabled) tint else ColorTextDisabled, description = label)
    }
}

/** Figma "Header" Type=Device: projector name + chevron (→ Projectors), Wi-Fi and Power actions. */
@Composable
fun FigRemoteHeader(
    name: String,
    wifiOff: Boolean,
    onSwitchProjector: () -> Unit,
    onWifi: () -> Unit,
    onPower: () -> Unit,
    connected: Boolean = true,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).clickable(onClick = onSwitchProjector)
            ) {
                Text(
                    name, style = FigmaType.PageTitle, color = ColorTextPrimary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                )
                FigIcon(R.drawable.fig_icon_chevron_down, size = 24, tint = ColorTextSecondary)
            }
            Spacer(Modifier.width(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FigRoundAction(if (wifiOff) R.drawable.fig_icon_wifi_off else R.drawable.fig_icon_wifi, "Projector Wi-Fi", onClick = onWifi)
                FigRoundAction(R.drawable.fig_icon_power, "Power", accent = true, onClick = onPower)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(20.dp)) {
            // 18 Dec 2026: follows the real link. Was always "Connected", even while the link was
            // down (Bluetooth off) and the Connecting popup was showing. Figma has only the
            // connected state here; grey dot + "Disconnected" otherwise.
            Box(Modifier.size(8.dp).background(if (connected) ColorConnected else ColorTextDisabled, CircleShape))
            Text(if (connected) "Connected" else "Disconnected", style = FigmaType.BodyMedium, color = ColorTextSecondary)
        }
    }
}

/** Figma "Touch pad": 272dp surface circle, chevrons 30dp in from the edge, 76dp accent OK. */
@Composable
private fun TouchPad(
    onPress: (String, String) -> Unit,
    onHoldPress: (String, String) -> Job?,
    onHoldOk: ((Boolean) -> Unit)?,
    onHoldKey: ((String, Boolean) -> Unit)?,
    mouseOn: Boolean,
) {
    val pointer by rememberUpdatedState(mouseOn)
    Box(Modifier.size(272.dp).background(ColorSurface, CircleShape)) {
        data class Dir(val tool: String, val label: String, val key: String, val align: Alignment, val rot: Float)
        listOf(
            Dir("up", "Up", "DPAD_UP", Alignment.TopCenter, -90f),
            Dir("down", "Down", "DPAD_DOWN", Alignment.BottomCenter, 90f),
            Dir("left", "Left", "DPAD_LEFT", Alignment.CenterStart, 180f),
            Dir("right", "Right", "DPAD_RIGHT", Alignment.CenterEnd, 0f),
        ).forEach { d ->
            var pressed by remember { mutableStateOf(false) }
            val press by rememberUpdatedState(onPress)
            val holdPress by rememberUpdatedState(onHoldPress)
            val hold by rememberUpdatedState(onHoldKey)
            val gesture = if (onHoldKey != null) {
                Modifier.holdKey(d.label, { true }, { press(d.tool, d.label) }, { down -> hold?.invoke(d.key, down) }, { pointer }) { pressed = it }
            } else {
                Modifier.repeatPress(d.label, DPAD_REPEAT_GAP_MS, { holdPress(d.tool, d.label) }) { pressed = it }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(d.align)
                    .padding(6.dp)
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(if (pressed) Pressed else Color.Transparent)
                    .then(gesture)
            ) {
                FigIcon(R.drawable.fig_icon_chevron_right, size = 18, modifier = Modifier.rotate(d.rot))
            }
        }
        var okPressed by remember { mutableStateOf(false) }
        val press by rememberUpdatedState(onPress)
        val holdOk by rememberUpdatedState(onHoldOk)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .size(76.dp)
                .clip(CircleShape)
                .background(ColorAccent)
                .background(if (okPressed) PressedOnAccent else Color.Transparent)
                .holdKey("OK", { holdOk != null }, { press("ok", "OK") }, { down -> holdOk?.invoke(down) }) { okPressed = it }
        ) {
            Text("OK", style = FigmaType.Title, color = Color.White)
        }
    }
}

/** Figma "Volume" (Type=Volume) / "Source rocker" (focus F+ / F-): 72x132, radius 32, two halves. */
@Composable
private fun Rocker(
    @DrawableRes top: Int,
    @DrawableRes bottom: Int,
    topLabel: String,
    bottomLabel: String,
    middle: @Composable () -> Unit,
    topGesture: Modifier,
    bottomGesture: Modifier,
    enabled: Boolean = true,
) {
    Box(
        Modifier
            .size(72.dp, 132.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(ColorSurface)
            .alpha(if (enabled) 1f else 0.4f)
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().then(topGesture))
            Box(Modifier.weight(1f).fillMaxWidth().then(bottomGesture))
        }
        FigIcon(top, size = 22, description = topLabel, modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp))
        Box(Modifier.align(Alignment.Center)) { middle() }
        FigIcon(bottom, size = 22, description = bottomLabel, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}

/** Figma "Source switch" HDMI | USB: 177x60 pill, 83x50 thumb on the source last chosen here. */
@Composable
private fun SourceSwitch(usbSupported: Boolean, onPress: (String, String) -> Unit) {
    var usb by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.size(177.dp, 60.dp).background(ColorSurface, RoundedCornerShape(30.dp)).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        listOf(false to "HDMI", true to "USB").forEach { (isUsb, label) ->
            val selected = usb == isUsb
            val enabled = !isUsb || usbSupported
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(83.dp, 50.dp)
                    .clip(RoundedCornerShape(25.dp))
                    .background(if (selected) ColorTextPrimary else Color.Transparent)
                    .clickable(enabled = enabled) {
                        usb = isUsb
                        if (isUsb) onPress("switch_to_usb", "Source: USB") else onPress("switch_to_hdmi", "Source: HDMI")
                    }
            ) {
                Text(
                    label, style = FigmaType.BodyMediumStrong,
                    color = when { selected -> ColorTextInverse; enabled -> ColorTextSecondary; else -> ColorTextDisabled }
                )
            }
        }
    }
}

private data class AppTile(val label: String, val tool: String, @DrawableRes val logo: Int, val vector: Boolean, val w: Dp, val h: Dp)

private val appTiles = listOf(
    AppTile("Netflix", "launch_netflix", R.drawable.fig_logo_netflix, true, 15.4.dp, 28.dp),
    AppTile("YouTube", "launch_youtube", R.drawable.fig_logo_youtube, true, 34.dp, 24.dp),
    AppTile("Prime Video", "launch_prime_video", R.drawable.fig_logo_prime, true, 54.dp, 16.6.dp),
    AppTile("Hotstar", "launch_hotstar", R.drawable.fig_logo_hotstar, false, 40.dp, 30.dp),
)

/** Figma "App tile": 166x104 surface, radius 32, logo at 20,24, Book 13 label at 20,64. */
@Composable
private fun AppTileView(tile: AppTile, modifier: Modifier, onLaunch: (String, String) -> Unit) {
    Box(
        modifier
            .height(104.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(ColorSurface)
            .clickable { onLaunch(tile.tool, tile.label) }
            .padding(start = 20.dp)
    ) {
        Box(Modifier.padding(top = 24.dp).height(28.dp), contentAlignment = Alignment.CenterStart) {
            Image(
                painterResource(tile.logo), contentDescription = tile.label,
                contentScale = ContentScale.Fit, modifier = Modifier.size(tile.w, tile.h)
            )
        }
        Text(tile.label, style = FigmaType.Caption, color = ColorTextSecondary, modifier = Modifier.padding(top = 64.dp))
    }
}

/** The whole Figma remote body (scroll content of "Remote V1"). */
@Composable
fun FigRemoteBody(
    volume: VolumeInfo?,
    isMuted: Boolean,
    usbSupported: Boolean,
    menuSupported: Boolean,
    mouseSupported: Boolean,
    mouseOn: Boolean,
    isPlaying: Boolean,
    canNext: Boolean,
    canPrevious: Boolean,
    canSeek: Boolean,
    focusSupported: Boolean,
    onPress: (String, String) -> Unit,
    onHoldPress: (String, String) -> Job?,
    onHoldOk: ((Boolean) -> Unit)?,
    onHoldKey: ((String, Boolean) -> Unit)?,
    onHoldSeek: (forward: Boolean, down: Boolean) -> Unit,
    onFocus: (plus: Boolean, down: Boolean) -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
    ) {
        TouchPad(onPress, onHoldPress, onHoldOk, onHoldKey, mouseOn)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Key(R.drawable.fig_icon_home, "Home", 72.dp, 56.dp) { onPress("home", "Home") }
            // Hidden on models whose Menu key does nothing (GET_DEVICE_INFO), as before.
            if (menuSupported) Key(R.drawable.fig_icon_menu, "Menu", 72.dp, 56.dp) { onPress("menu", "Menu") }
            Key(R.drawable.fig_icon_search, "Search", 72.dp, 56.dp) { onPress("search", "Search") }
            Key(R.drawable.fig_icon_arrow_left, "Back", 72.dp, 56.dp) { onPress("back", "Back") }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            var upPressed by remember { mutableStateOf(false) }
            var downPressed by remember { mutableStateOf(false) }
            val hold by rememberUpdatedState(onHoldPress)
            Rocker(
                R.drawable.fig_icon_plus, R.drawable.fig_icon_minus, "Volume up", "Volume down",
                middle = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FigIcon(if (isMuted) R.drawable.fig_icon_volume_mute else R.drawable.fig_icon_volume, size = 22, tint = ColorTextSecondary)
                    }
                },
                topGesture = Modifier.background(if (upPressed) Pressed else Color.Transparent)
                    .repeatPress("Volume up", VOLUME_REPEAT_GAP_MS, { hold("volume_up", "Volume +") }) { upPressed = it },
                bottomGesture = Modifier.background(if (downPressed) Pressed else Color.Transparent)
                    .repeatPress("Volume down", VOLUME_REPEAT_GAP_MS, { hold("volume_down", "Volume -") }) { downPressed = it },
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SourceSwitch(usbSupported, onPress)
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Key(
                        if (isMuted) R.drawable.fig_icon_volume_mute else R.drawable.fig_icon_volume, if (isMuted) "Unmute" else "Mute",
                        84.dp, 60.dp, RoundedCornerShape(30.dp),
                        // 18 Dec 2026 Figma 162:6609: "on" = solid accent #EE2831 with a white icon (was soft red).
                        fill = if (isMuted) ColorAccent else ColorSurface,
                        tint = if (isMuted) Color.White else ColorTextPrimary
                    ) { onPress("mute", "Mute") }
                    Key(
                        R.drawable.fig_icon_mouse, if (mouseOn) "Mouse off" else "Mouse on",
                        84.dp, 60.dp, RoundedCornerShape(30.dp),
                        // 18 Dec 2026 Figma 220:24021: "on" = solid accent with a white icon.
                        fill = if (mouseOn) ColorAccent else ColorSurface,
                        tint = if (mouseOn) Color.White else ColorTextPrimary,
                        enabled = mouseSupported
                    ) { onPress("mouse", if (mouseOn) "Mouse off" else "Mouse on") }
                }
            }
            var fPlus by remember { mutableStateOf(false) }
            var fMinus by remember { mutableStateOf(false) }
            val focus by rememberUpdatedState(onFocus)
            Rocker(
                R.drawable.fig_icon_chevron_up, R.drawable.fig_icon_chevron_down, "Focus plus", "Focus minus",
                middle = { Text("F", style = FigmaType.Overline, color = ColorTextDisabled) },
                topGesture = if (focusSupported) Modifier.background(if (fPlus) Pressed else Color.Transparent)
                    .downUp("Focus plus", { focus(true, it) }) { fPlus = it } else Modifier,
                bottomGesture = if (focusSupported) Modifier.background(if (fMinus) Pressed else Color.Transparent)
                    .downUp("Focus minus", { focus(false, it) }) { fMinus = it } else Modifier,
                enabled = focusSupported,
            )
        }

        Spacer(Modifier.height(24.dp))
        Box(Modifier.fillMaxWidth()) { SectionLabel("Playback") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Key(R.drawable.fig_icon_previous, "Previous", 60.dp, 60.dp, enabled = canPrevious) { onPress("media_previous", "Previous") }
            SeekKey(R.drawable.fig_icon_rewind, "Rewind", holdable = !canSeek, onHold = { onHoldSeek(false, it) }) { onPress("media_rewind", "Rewind") }
            Key(
                R.drawable.fig_icon_play_pause, if (isPlaying) "Pause" else "Play", 72.dp, 72.dp,
                fill = ColorTextPrimary, tint = ColorTextInverse
            ) { onPress("media_play_pause", if (isPlaying) "Pause" else "Play") }
            SeekKey(R.drawable.fig_icon_forward, "Fast forward", holdable = !canSeek, onHold = { onHoldSeek(true, it) }) { onPress("media_fast_forward", "Fast forward") }
            Key(R.drawable.fig_icon_next, "Next", 60.dp, 60.dp, enabled = canNext) { onPress("media_next", "Next") }
        }

        // Figma V1: apps start 22dp under the Play button.
        Spacer(Modifier.height(22.dp))
        appTiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                row.forEach { AppTileView(it, Modifier.weight(1f), onPress) }
            }
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun SeekKey(@DrawableRes icon: Int, label: String, holdable: Boolean, onHold: (Boolean) -> Unit, onTap: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val h by rememberUpdatedState(holdable)
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(60.dp)
            .clip(CircleShape)
            .background(ColorSurface)
            .background(if (pressed) Pressed else Color.Transparent)
            .holdKey(label, { h }, { tap() }, { hold(it) }) { pressed = it }
    ) { FigIcon(icon, size = 22) }
}

/**
 * Figma "Command bar": 361x64 surface pill; 44dp input (color/bg) with "Ask or type a command",
 * Voice (surface-raised, accent while listening) and Send (accent) 44dp circles.
 */
@Composable
fun FigCommandBar(
    isSending: Boolean,
    onSend: (String) -> Unit,
    onMicClick: () -> Unit,
    isListening: Boolean,
    liveTranscript: String,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    var isFocused by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeWasVisible && !imeVisible && isFocused) focusManager.clearFocus()
        imeWasVisible = imeVisible
    }
    BackHandler(enabled = isFocused) { focusManager.clearFocus() }
    val send = { if (text.isNotBlank() && !isSending) { onSend(text); text = "" } }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(ColorSurface, RoundedCornerShape(999.dp))
            .padding(10.dp)
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .background(ColorBg, RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp)
        ) {
            val shown = if (isListening) liveTranscript else text
            if (shown.isEmpty()) {
                Text(if (isListening) "Listening…" else "Ask or type a command", style = FigmaType.BodyMedium, color = ColorTextSecondary, maxLines = 1)
            }
            BasicTextField(
                value = shown,
                onValueChange = { if (!isListening) text = it },
                readOnly = isListening,
                singleLine = true,
                textStyle = FigmaType.BodyMedium.copy(color = ColorTextPrimary),
                cursorBrush = SolidColor(ColorAccent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { isFocused = it.isFocused }
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .background(if (isListening) ColorAccentWash else ColorSurfaceRaised, CircleShape)
                .clickable(onClick = onMicClick)
        ) {
            // Figma Command bar "Voice": 20dp crossed-out mic, secondary grey; while listening the live mic.
            if (isListening) FigIcon(R.drawable.fig_icon_mic, size = 30, tint = ColorAccentSoft, description = "Stop listening")
            else FigIcon(R.drawable.fig_icon_mic_off, size = 20, tint = ColorTextSecondary, description = "Speak a command")
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .background(ColorAccent, CircleShape)
                .clickable(enabled = !isSending) { send() }
        ) {
            if (isSending) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            else FigIcon(R.drawable.fig_icon_send, size = 20, tint = Color.White, description = "Send")
        }
    }
}

/** Figma "Toast" (Overlay · Toast): surface-raised pill near the top, Book 15, soft shadow. */
@Composable
fun FigToast(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .shadow(20.dp, RoundedCornerShape(999.dp), ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
            .background(ColorSurfaceRaised, RoundedCornerShape(999.dp))
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Text(message, style = FigmaType.BodyMedium.copy(lineHeight = 20.sp), color = ColorTextPrimary)
    }
}
