package com.boat.cinehead.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.boat.cinehead.BuildConfig

private data class QuickLaunchApp(val label: String, val toolName: String, val icon: ImageVector, val color: Color)

private val quickLaunchApps = listOf(
    QuickLaunchApp("Netflix", "launch_netflix", Icons.Filled.Movie, Color(0xFFB71C1C)),
    QuickLaunchApp("YouTube", "launch_youtube", Icons.Filled.SmartDisplay, Color(0xFFCC0000))
) + if (BuildConfig.LITE) emptyList() else listOf(
    QuickLaunchApp("Prime Video", "launch_prime_video", Icons.Filled.PlayCircle, Color(0xFF1565C0)),
    QuickLaunchApp("Hotstar", "launch_hotstar", Icons.Filled.LiveTv, Color(0xFF0D2B4E))
)

@Composable
fun QuickLaunchRow(
    focusSupported: Boolean = false,
    onFocus: (plus: Boolean, down: Boolean) -> Unit = { _, _ -> },
    onLaunch: (toolName: String, label: String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = if (BuildConfig.LITE) 14.dp else 0.dp)) {
        // Lite: 20sp, matching its other section titles.
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Quick Launch",
                style = if (BuildConfig.LITE) MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp) else MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            // Lens focus, the IR remote's F+ / F- rocker laid flat (27 Nov 2026).
            if (focusSupported) FocusRocker(onFocus)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            quickLaunchApps.forEach { app ->
                Surface(
                    color = app.color,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(if (BuildConfig.LITE) 64.dp else 84.dp)
                        .clickable { onLaunch(app.toolName, app.label) }
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(app.icon, contentDescription = app.label, tint = Color.White)
                        Text(app.label, color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

/** F- | F+, one flat pill (the IR remote's rocker on its side). Each half holds the projector's
 *  focus key while pressed: a tap is a short step, holding keeps the lens motor turning. */
@Composable
private fun FocusRocker(onFocus: (plus: Boolean, down: Boolean) -> Unit) {
    Surface(
        color = Color(0xFF2A2A2A),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.width(112.dp).height(40.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            FocusHalf("F\u2212", Modifier.weight(1f)) { down -> onFocus(false, down) }
            FocusHalf("F+", Modifier.weight(1f)) { down -> onFocus(true, down) }
        }
    }
}

@Composable
private fun FocusHalf(label: String, modifier: Modifier, onPress: (down: Boolean) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(onPress)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxHeight()
            .background(if (pressed) Color(0x33FFFFFF) else Color.Transparent)
            .semantics { role = Role.Button; contentDescription = if (label == "F+") "Focus plus" else "Focus minus" }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    latest(true)
                    tryAwaitRelease()
                    latest(false)
                    pressed = false
                })
            }
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}
