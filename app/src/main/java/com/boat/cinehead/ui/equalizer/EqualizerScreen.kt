package com.boat.cinehead.ui.equalizer

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.boat.cinehead.R
import com.boat.cinehead.ui.common.ColorAccent
import com.boat.cinehead.ui.common.ColorAccentSoft
import com.boat.cinehead.ui.common.ColorLine
import com.boat.cinehead.ui.common.ColorSurface
import com.boat.cinehead.ui.common.ColorSurfaceRaised
import com.boat.cinehead.ui.common.ColorTextInverse
import com.boat.cinehead.ui.common.ColorTextPrimary
import com.boat.cinehead.ui.common.ColorTextSecondary
import com.boat.cinehead.ui.common.FigIcon
import com.boat.cinehead.ui.theme.FigmaType
import kotlinx.coroutines.delay
import kotlin.math.abs

// Figma "Sound" (98:29404): "Equalizer · Sound" card (surface, radius 32, padding 24, gap 24) with
// 5 vertical band sliders and the preset switch. The Dolby card (not drawn in the Figma) uses the
// same card style. Logic unchanged (EqualizerViewModel).

@Composable
fun EqualizerScreen(viewModel: EqualizerViewModel) {
    val s by viewModel.state.collectAsState()

    LaunchedEffect(s.notice) {
        if (s.notice != null) {
            delay(3500)
            viewModel.consumeNotice()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when {
            s.loading -> Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ColorAccent)
            }
            s.unsupported -> MessageCard(
                "Update CineAgent on the projector to use Dolby Audio and the equalizer.", viewModel::refresh
            )
            s.error != null && s.bandsHz.isEmpty() -> MessageCard(s.error!!, viewModel::refresh)
            else -> {
                EqualizerCard(s, viewModel)
                s.dolby?.let { DolbyCard(on = it, enabled = !s.busy, onToggle = viewModel::setDolby) }
                s.notice?.let { Text(it, style = FigmaType.Caption, color = ColorTextSecondary, modifier = Modifier.padding(horizontal = 4.dp)) }
                s.error?.let { Text(it, style = FigmaType.Caption, color = ColorAccentSoft, modifier = Modifier.padding(horizontal = 4.dp)) }
            }
        }
    }
}

private val CardShape = RoundedCornerShape(32.dp)

@Composable
private fun MessageCard(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(ColorSurface).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(message, style = FigmaType.BodyMedium, color = ColorTextPrimary)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.height(44.dp).clip(RoundedCornerShape(999.dp)).background(ColorTextPrimary)
                .clickable(onClick = onRetry).padding(horizontal = 24.dp)
        ) { Text("Retry", style = FigmaType.BodyLargeStrong, color = ColorTextInverse) }
    }
}

/** Figma "Card header": Medium 16 title, 20dp icon at the end. */
@Composable
private fun CardHeader(title: String, icon: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(20.dp)) {
        Text(title, style = FigmaType.BodyLargeStrong, color = ColorTextPrimary, modifier = Modifier.weight(1f))
        FigIcon(icon, size = 20, tint = ColorTextSecondary)
    }
}

@Composable
private fun DolbyCard(on: Boolean, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(ColorSurface).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        CardHeader("Dolby Audio", R.drawable.fig_icon_volume)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Dive into audio with an added dimension for an immersive experience.",
                style = FigmaType.Caption, color = ColorTextSecondary, modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(16.dp))
            Toggle(on, enabled) { onToggle(!on) }
        }
    }
}

/** On/off pill in the Figma switch style: surface-raised track, primary thumb; accent when on. */
@Composable
private fun Toggle(on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val x by animateDpAsState(if (on) 28.dp else 4.dp, label = "thumb")
    Box(
        Modifier
            .size(60.dp, 36.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) ColorAccent else ColorSurfaceRaised)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Box(
            Modifier.offset(x = x).align(Alignment.CenterStart).size(28.dp)
                .clip(CircleShape).background(if (on) Color.White else ColorTextPrimary)
        )
    }
}

@Composable
private fun EqualizerCard(s: EqualizerUiState, viewModel: EqualizerViewModel) {
    Box(Modifier.fillMaxWidth().clip(CardShape).background(ColorSurface)) {
        Column(
            Modifier.fillMaxWidth().alpha(if (s.busy) 0.45f else 1f).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            CardHeader("boAt Equalizer", R.drawable.fig_icon_equalizer)
            Bands(s, enabled = !s.busy, onDrag = viewModel::dragBand, onDragEnd = viewModel::commitCustom)
            PresetSwitch(s, enabled = !s.busy) { viewModel.selectMode(it) }
        }
        if (s.busy) CircularProgressIndicator(color = ColorAccent, modifier = Modifier.align(Alignment.Center).size(32.dp), strokeWidth = 3.dp)
    }
}

/**
 * Figma "Bands": one 44dp column per band - 4dp color/line track, a 36dp accent level (42 % → 0 %)
 * from the knob down, 28dp primary knob; Book 13 frequency under it. Drag any band to make Custom.
 */
@Composable
private fun Bands(s: EqualizerUiState, enabled: Boolean, onDrag: (Int, Float) -> Unit, onDragEnd: () -> Unit) {
    val n = s.gains.size
    if (n == 0) return
    var active by remember { mutableStateOf(-1) }
    val range = (s.maxDb - s.minDb).toFloat()
    val track = ColorLine
    val knob = ColorTextPrimary
    val accent = ColorAccent
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(320.dp)
                .pointerInput(n, enabled, s.minDb, s.maxDb) {
                    if (!enabled) return@pointerInput
                    val pad = 14.dp.toPx()
                    fun x(i: Int) = size.width * (i + 0.5f) / n
                    fun db(y: Float) = s.maxDb - ((y - pad) / (size.height - 2 * pad)).coerceIn(0f, 1f) * range
                    detectDragGestures(
                        onDragStart = { p ->
                            active = (0 until n).minBy { abs(x(it) - p.x) }
                            onDrag(active, db(p.y))
                        },
                        onDragEnd = { active = -1; onDragEnd() },
                        onDragCancel = { active = -1; onDragEnd() },
                    ) { change, _ -> if (active >= 0) onDrag(active, db(change.position.y)) }
                }
        ) {
            val pad = 14.dp.toPx()
            val top = pad
            val bottom = size.height - pad
            fun x(i: Int) = size.width * (i + 0.5f) / n
            fun y(db: Float) = top + (s.maxDb - db) / range * (bottom - top)
            val levelW = 36.dp.toPx()
            s.gains.forEachIndexed { i, g ->
                val cx = x(i)
                val cy = y(g)
                drawLine(track, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                drawRect(
                    Brush.verticalGradient(listOf(accent.copy(alpha = 0.42f), accent.copy(alpha = 0f)), startY = cy, endY = size.height),
                    topLeft = Offset(cx - levelW / 2, cy), size = Size(levelW, size.height - cy)
                )
                drawCircle(knob, radius = 14.dp.toPx(), center = Offset(cx, cy))
                if (i == active) drawCircle(accent, radius = 6.dp.toPx(), center = Offset(cx, cy))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            s.bandsHz.forEach { hz ->
                Text(hzLabel(hz), style = FigmaType.Caption, color = ColorTextSecondary, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            }
        }
    }
}

/** Figma "Preset switch": 48dp surface-raised pill, primary thumb, SemiBold 12 caps (+6 %). Scrolls when long. */
@Composable
private fun PresetSwitch(s: EqualizerUiState, enabled: Boolean, onSelect: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(ColorSurfaceRaised)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 3.dp, vertical = 4.dp)
    ) {
        s.modes.forEach { mode ->
            // WhaleOS "Standard" is the projector's flat sound and "User" its slider-edited
            // mode: shown as DEFAULT and CUSTOM, matching the NXP equalizer's names.
            val label = when {
                mode.id == EqualizerUiState.DEFAULT || (s.whaleOs && mode.id == "standard") -> "DEFAULT"
                s.whaleOs && mode.id == EqualizerUiState.WHALEOS_USER -> "CUSTOM"
                else -> mode.name.uppercase()
            }
            val selected = mode.id == s.mode
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .widthIn(min = 97.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (selected) ColorTextPrimary else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(mode.id) }
                    .padding(horizontal = 14.dp)
            ) {
                Text(label, style = FigmaType.Overline, color = if (selected) ColorTextInverse else ColorTextSecondary, maxLines = 1)
            }
        }
    }
}

/** 60 -> "60", 230 -> "230", 3600 -> "3.6K", 14000 -> "14K". */
private fun hzLabel(hz: Int): String = when {
    hz < 1000 -> "$hz"
    hz % 1000 == 0 -> "${hz / 1000}K"
    else -> "%.1fK".format(hz / 1000.0).replace(".0K", "K")
}
