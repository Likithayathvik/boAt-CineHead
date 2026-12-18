package com.boat.cinehead.ui.remote

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsInputHdmi
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.boat.cinehead.BuildConfig
import com.boat.cinehead.net.VolumeInfo
import com.boat.cinehead.ui.theme.ProjectorRed
import com.boat.cinehead.ui.theme.RemoteBlack

private val ButtonSurface = Color(0xFF2E343C)
private val DPadTrack = Color(0xFF23282F)

/** Visual layout mirrors the physical IR remote photographed for this project: power + source
 *  selector share the top row, the D-pad and vertical volume rocker share the middle row (equal
 *  height, side by side), and back/menu/home/mute form the bottom row, evenly spaced - matching
 *  the reference layout mockup. */
@Composable
fun RemoteControlPad(volume: VolumeInfo?, isMuted: Boolean, usbSupported: Boolean = true, menuSupported: Boolean = true, projectorName: String? = null, mouseSupported: Boolean = false, mouseOn: Boolean = false, modifier: Modifier = Modifier, onHoldPress: (toolName: String, label: String) -> Job? = { _, _ -> null }, onHoldOk: ((down: Boolean) -> Unit)? = null, onHoldKey: ((key: String, down: Boolean) -> Unit)? = null, onPress: (toolName: String, label: String) -> Unit) {
    Surface(
        color = RemoteBlack,
        shape = RoundedCornerShape(32.dp),
        shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (BuildConfig.LITE) 8.dp else 12.dp)
    ) {
        // Lite fills the height it is given (the screen minus the rows below it), with the D-pad
        // and volume rocker taking whatever is left, so the whole remote fits one screen.
        Column(
            modifier = Modifier.fillMaxWidth().then(if (BuildConfig.LITE) Modifier.fillMaxHeight() else Modifier)
                .padding(if (BuildConfig.LITE) 20.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (BuildConfig.LITE) 18.dp else 22.dp)
        ) {
            // Lite has neither Power nor the HDMI/USB selector: its top row is one compact line
            // with the connected projector's name, so the D-pad keeps most of the height.
            if (BuildConfig.LITE) ProjectorLabel(projectorName, modifier = Modifier.fillMaxWidth().padding(start = 4.dp))
            else Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                RoundIconButton(Icons.Filled.PowerSettingsNew, "Power", ProjectorRed, Color.White, size = 60.dp) {
                    onPress("power", "Power")
                }
                SourceSelector(onPress, usbSupported, modifier = Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth().then(if (BuildConfig.LITE) Modifier.weight(1f) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if (BuildConfig.LITE) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        DPad(onPress, onHoldPress, onHoldOk, onHoldKey, modifier = Modifier.aspectRatio(1f))
                    }
                    VerticalVolumeRocker(volume, onHoldPress, modifier = Modifier.width(64.dp).fillMaxHeight())
                } else {
                    Box(modifier = Modifier.weight(1f).height(MiddleRowHeight), contentAlignment = Alignment.Center) {
                        DPad(onPress, onHoldPress, onHoldOk, onHoldKey, modifier = Modifier.fillMaxHeight().aspectRatio(1f))
                    }
                    VerticalVolumeRocker(volume, onHoldPress, modifier = Modifier.width(64.dp).height(MiddleRowHeight))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // With the Mouse button the full build has five buttons here, so they shrink a
                // little to still fit next to Mute on a narrow phone.
                val bottomSize = when {
                    BuildConfig.LITE -> 56.dp
                    mouseSupported -> 46.dp
                    else -> 52.dp
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    RoundIconButton(Icons.Filled.ArrowBack, "Back", ButtonSurface, Color.White, size = bottomSize) {
                        onPress("back", "Back")
                    }
                    // Some projector models (F1, F1 Pro) map Menu to a recents action their
                    // launcher has no surface for - hidden entirely rather than shown dead,
                    // driven once per connection by CineAgent's GET_DEVICE_INFO, same as USB.
                    if (menuSupported && !BuildConfig.LITE) {
                        RoundIconButton(Icons.Filled.Menu, "Menu", ButtonSurface, Color.White, size = bottomSize) {
                            onPress("menu", "Menu")
                        }
                    }
                    RoundIconButton(Icons.Filled.Home, "Home", ButtonSurface, Color.White, size = bottomSize) {
                        onPress("home", "Home")
                    }
                    if (mouseSupported) MouseButton(bottomSize, mouseOn, onPress)
                    if (!BuildConfig.LITE) {
                        RoundIconButton(Icons.Filled.Search, "Search", ButtonSurface, Color.White, size = bottomSize) {
                            onPress("search", "Search")
                        }
                    }
                }
                // Same 64.dp width as the volume rocker above so Mute lines up under it. Lite has no
                // Mute: Back/Menu/Home spread across the full width instead.
                if (!BuildConfig.LITE) Box(modifier = Modifier.width(64.dp), contentAlignment = Alignment.Center) {
                    RoundIconButton(
                        if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        "Mute",
                        if (isMuted) ProjectorRed else ButtonSurface,
                        Color.White,
                        size = 52.dp
                    ) {
                        onPress("mute", "Mute")
                    }
                }
            }
        }
    }
}

/** Media transport row (previous / rewind / play-pause / fast-forward / next) - same dark card
 *  and round-button styling as [RemoteControlPad] so it reads as part of the same remote. */
@Composable
fun PlayControlRow(
    isPlaying: Boolean = true,
    canNext: Boolean = true,
    canPrevious: Boolean = true,
    canSeek: Boolean = true,
    onHoldSeek: (forward: Boolean, down: Boolean) -> Unit = { _, _ -> },
    onPress: (toolName: String, label: String) -> Unit
) {
    Surface(
        color = RemoteBlack,
        shape = RoundedCornerShape(32.dp),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (BuildConfig.LITE) 0.dp else 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = if (BuildConfig.LITE) 8.dp else 16.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            RoundIconButton(Icons.Filled.SkipPrevious, "Previous", ButtonSurface, Color.White, size = 52.dp, enabled = canPrevious) {
                onPress("media_previous", "Previous")
            }
            if (!BuildConfig.LITE) {
                SeekButton(Icons.Filled.FastRewind, "Rewind", holdable = !canSeek,
                    onHold = { down -> onHoldSeek(false, down) }) { onPress("media_rewind", "Rewind") }
            }
            PlayPauseButton(isPlaying, onPress)
            if (!BuildConfig.LITE) {
                SeekButton(Icons.Filled.FastForward, "Fast forward", holdable = !canSeek,
                    onHold = { down -> onHoldSeek(true, down) }) { onPress("media_fast_forward", "Fast forward") }
            }
            RoundIconButton(Icons.Filled.SkipNext, "Next", ButtonSurface, Color.White, size = 52.dp, enabled = canNext) {
                onPress("media_next", "Next")
            }
        }
    }
}

/** Shows the projector's real playback state ([isPlaying] from RemoteViewModel: flipped on tap,
 *  then kept in step by CineAgent's PLAYBACK_CHANGED push - 27 Nov 2026). */
@Composable
private fun PlayPauseButton(isPlaying: Boolean, onPress: (String, String) -> Unit) {
    RoundIconButton(
        icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
        contentDescription = if (isPlaying) "Pause" else "Play",
        background = ProjectorRed,
        iconTint = Color.White,
        size = 60.dp
    ) {
        onPress("media_play_pause", if (isPlaying) "Pause" else "Play")
    }
}

/** The projector's own mouse, on/off like the IR remote's mouse key; while on, the D-pad moves
 *  the cursor and OK clicks. Red while on. [mouseOn] is the projector's real state (RemoteViewModel:
 *  flipped on tap, kept in step by CineAgent's MOUSE_MODE_CHANGED push, so the IR remote's
 *  mouse key shows here too - 1 Dec 2026). */
@Composable
private fun MouseButton(size: Dp, mouseOn: Boolean, onPress: (String, String) -> Unit) {
    RoundIconButton(
        icon = Icons.Filled.Mouse,
        contentDescription = if (mouseOn) "Mouse off" else "Mouse on",
        background = if (mouseOn) ProjectorRed else ButtonSurface,
        iconTint = Color.White,
        size = size
    ) {
        onPress("mouse", if (mouseOn) "Mouse off" else "Mouse on")
    }
}

/** Lite's top line in the remote: which projector it is driving, with a green "Connected" dot. */
@Composable
private fun ProjectorLabel(name: String?, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier = Modifier.size(8.dp).background(ConnectedGreen, CircleShape))
        Text(
            name ?: "Projector",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            modifier = Modifier.weight(1f, fill = false)
        )
        Text("Connected", color = Color(0xFF9AA0A6), style = MaterialTheme.typography.bodyMedium)
    }
}

private val ConnectedGreen = Color(0xFF34C759)

/** Shared height for the D-pad and the vertical volume rocker so the two line up exactly. */
private val MiddleRowHeight = 240.dp

@Composable
private fun SourceSelector(onPress: (String, String) -> Unit, usbSupported: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = DPadTrack,
        modifier = modifier.height(56.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(4.dp)) {
            SourceButton(Icons.Filled.SettingsInputHdmi, "HDMI", Modifier.weight(1f)) {
                onPress("switch_to_hdmi", "Source: HDMI")
            }
            // Some projector models (F1, F1 Pro) have no working USB source - hidden entirely
            // rather than shown disabled, since CineAgent reports this once per connection via
            // GET_DEVICE_INFO, not something the user can toggle or unlock from here.
            if (usbSupported) {
                SourceButton(Icons.Filled.Usb, "USB", Modifier.weight(1f)) {
                    onPress("switch_to_usb", "Source: USB")
                }
            }
        }
    }
}

@Composable
private fun SourceButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.Transparent,
        modifier = modifier.fillMaxWidth()
    ) {
        IconButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = label, tint = Color.White)
                Text(label, color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun DPad(onPress: (String, String) -> Unit, onHoldPress: (String, String) -> Job?, onHoldOk: ((down: Boolean) -> Unit)?, onHoldKey: ((key: String, down: Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(DPadTrack, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (onHoldKey != null) HoldKeyButton(
            Modifier.size(56.dp).align(Alignment.TopCenter),
            onTap = { onPress("up", "Up") },
            onHold = { down -> onHoldKey("DPAD_UP", down) }
        ) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Up", tint = Color.White) }
        else RepeatingIconButton(
            icon = Icons.Filled.KeyboardArrowUp,
            contentDescription = "Up",
            background = Color.Transparent,
            iconTint = Color.White,
            size = 56.dp,
            modifier = Modifier.align(Alignment.TopCenter),
            repeatIntervalMs = DPAD_REPEAT_GAP_MS
        ) { onHoldPress("up", "Up") }

        if (onHoldKey != null) HoldKeyButton(
            Modifier.size(56.dp).align(Alignment.BottomCenter),
            onTap = { onPress("down", "Down") },
            onHold = { down -> onHoldKey("DPAD_DOWN", down) }
        ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Down", tint = Color.White) }
        else RepeatingIconButton(
            icon = Icons.Filled.KeyboardArrowDown,
            contentDescription = "Down",
            background = Color.Transparent,
            iconTint = Color.White,
            size = 56.dp,
            modifier = Modifier.align(Alignment.BottomCenter),
            repeatIntervalMs = DPAD_REPEAT_GAP_MS
        ) { onHoldPress("down", "Down") }

        if (onHoldKey != null) HoldKeyButton(
            Modifier.size(56.dp).align(Alignment.CenterStart),
            onTap = { onPress("left", "Left") },
            onHold = { down -> onHoldKey("DPAD_LEFT", down) }
        ) { Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "Left", tint = Color.White) }
        else RepeatingIconButton(
            icon = Icons.Filled.KeyboardArrowLeft,
            contentDescription = "Left",
            background = Color.Transparent,
            iconTint = Color.White,
            size = 56.dp,
            modifier = Modifier.align(Alignment.CenterStart),
            repeatIntervalMs = DPAD_REPEAT_GAP_MS
        ) { onHoldPress("left", "Left") }

        if (onHoldKey != null) HoldKeyButton(
            Modifier.size(56.dp).align(Alignment.CenterEnd),
            onTap = { onPress("right", "Right") },
            onHold = { down -> onHoldKey("DPAD_RIGHT", down) }
        ) { Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Right", tint = Color.White) }
        else RepeatingIconButton(
            icon = Icons.Filled.KeyboardArrowRight,
            contentDescription = "Right",
            background = Color.Transparent,
            iconTint = Color.White,
            size = 56.dp,
            modifier = Modifier.align(Alignment.CenterEnd),
            repeatIntervalMs = DPAD_REPEAT_GAP_MS
        ) { onHoldPress("right", "Right") }

        Surface(
            shape = CircleShape,
            color = ProjectorRed,
            shadowElevation = 4.dp,
            modifier = Modifier.size(72.dp).align(Alignment.Center)
        ) {
            if (onHoldOk != null) {
                OkHoldButton(onTap = { onPress("ok", "OK") }, onHold = onHoldOk)
            } else Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { onPress("ok", "OK") }, modifier = Modifier.fillMaxWidth()) {
                    Text("OK", color = Color.White, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

@Composable
private fun VerticalVolumeRocker(volume: VolumeInfo?, onHoldPress: (String, String) -> Job?, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(50),
        color = DPadTrack,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            RepeatingIconButton(
                icon = Icons.Filled.Add,
                contentDescription = "Volume up",
                background = Color.Transparent,
                iconTint = Color.White,
                size = 48.dp,
                repeatIntervalMs = VOLUME_REPEAT_GAP_MS
            ) { onHoldPress("volume_up", "Volume +") }
            Text(
                volume?.current?.toString() ?: "-",
                color = Color(0xFF9AA0A6),
                style = MaterialTheme.typography.bodyLarge
            )
            RepeatingIconButton(
                icon = Icons.Filled.Remove,
                contentDescription = "Volume down",
                background = Color.Transparent,
                iconTint = Color.White,
                size = 48.dp,
                repeatIntervalMs = VOLUME_REPEAT_GAP_MS
            ) { onHoldPress("volume_down", "Volume -") }
        }
    }
}

@Composable
private fun RoundIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    background: Color,
    iconTint: Color,
    size: Dp = 56.dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = background,
        modifier = modifier.size(size)
    ) {
        // Greyed out (27 Nov 2026): the app on the projector can't do this (e.g. Next in Prime).
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(icon, contentDescription = contentDescription, tint = if (enabled) iconTint else iconTint.copy(alpha = 0.3f))
        }
    }
}

// Hold-to-repeat, like the IR remote (measured on M1 20 Nov: first step at press, repeat after
// ~0.43-0.5 s, then volume every ~0.15 s / D-pad ~0.05 s). Over Bluetooth each repeat waits
// for the previous command's reply first, so the projector stays in step with the finger:
// lifting stops at once, at most the one command already on its way still lands.
private const val HOLD_REPEAT_DELAY_MS = 450L
private const val DPAD_REPEAT_GAP_MS = 40L
private const val VOLUME_REPEAT_GAP_MS = 100L

@Composable
private fun RepeatingIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    background: Color,
    iconTint: Color,
    size: Dp = 56.dp,
    modifier: Modifier = Modifier,
    repeatIntervalMs: Long,
    onPress: () -> Job?
) {
    var pressed by remember { mutableStateOf(false) }
    val latestOnPress by rememberUpdatedState(onPress)
    Surface(
        shape = CircleShape,
        color = if (pressed) PressedOverlay else background,
        modifier = modifier
            .size(size)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { latestOnPress(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    coroutineScope {
                        val repeater = launch {
                            var last = latestOnPress()
                            delay(HOLD_REPEAT_DELAY_MS)
                            while (isActive) {
                                last?.join()
                                if (!isActive) break
                                last = latestOnPress()
                                delay(repeatIntervalMs)
                            }
                        }
                        tryAwaitRelease()
                        repeater.cancel()
                    }
                    pressed = false
                })
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, tint = iconTint)
        }
    }
}

private val PressedOverlay = Color(0x33FFFFFF)
/**
 * 10 Dec 2026: OK like the IR remote's OK. A tap is one OK, as before. Held longer than
 * HOLD_REPEAT_DELAY_MS, the projector holds OK down until the finger lifts ([onHold] true /
 * false), so the app on screen sees a long press (options menu etc.); the tap is then not sent.
 */
@Composable
private fun OkHoldButton(onTap: () -> Unit, onHold: (down: Boolean) -> Unit) =
    HoldKeyButton(Modifier.fillMaxSize(), onTap, onHold) {
        Text("OK", color = Color.White, style = MaterialTheme.typography.titleLarge)
    }

/** 10 Dec 2026: a key like on the IR remote - a tap is one press; held longer than
 *  HOLD_REPEAT_DELAY_MS the projector keeps the key down until the finger lifts ([onHold] true /
 *  false; a game then sees the key held, e.g. Red Ball 4 keeps rolling). Used for OK and,
 *  when the screen passes onHoldKey, the D-pad arrows. */
@Composable
private fun HoldKeyButton(modifier: Modifier, onTap: () -> Unit, onHold: (down: Boolean) -> Unit, content: @Composable () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val latestTap by rememberUpdatedState(onTap)
    val latestHold by rememberUpdatedState(onHold)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(if (pressed) PressedOverlay else Color.Transparent, CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { latestTap(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    var holding = false
                    coroutineScope {
                        val timer = launch {
                            delay(HOLD_REPEAT_DELAY_MS)
                            holding = true
                            latestHold(true)
                        }
                        tryAwaitRelease()
                        timer.cancel()
                    }
                    if (holding) latestHold(false) else latestTap()
                    pressed = false
                })
            }
    ) {
        content()
    }
}

/**
 * Fast forward / Rewind (27 Nov 2026). A tap is one press, as before. In an app without seek
 * ([holdable], e.g. Prime Video) a press longer than HOLD_REPEAT_DELAY_MS holds the IR key on
 * the projector until the finger lifts ([onHold] true / false), so the app speeds its scrubbing
 * up like with a held IR remote key; the tap is then not sent.
 */
@Composable
private fun SeekButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    holdable: Boolean,
    onHold: (down: Boolean) -> Unit,
    onTap: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val latestTap by rememberUpdatedState(onTap)
    val latestHold by rememberUpdatedState(onHold)
    val latestHoldable by rememberUpdatedState(holdable)
    Surface(
        shape = CircleShape,
        color = if (pressed) PressedOverlay else ButtonSurface,
        modifier = Modifier
            .size(52.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { latestTap(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    if (!latestHoldable) {
                        if (tryAwaitRelease()) latestTap()
                    } else {
                        var holding = false
                        coroutineScope {
                            val timer = launch {
                                delay(HOLD_REPEAT_DELAY_MS)
                                holding = true
                                latestHold(true)
                            }
                            tryAwaitRelease()
                            timer.cancel()
                        }
                        if (holding) latestHold(false) else latestTap()
                    }
                    pressed = false
                })
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, tint = Color.White)
        }
    }
}
