package com.boat.cinehead.ui.remote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boat.cinehead.ui.equalizer.EqualizerUiState
import com.boat.cinehead.ui.theme.ProjectorRed
import com.boat.cinehead.ui.theme.RemoteBlack

/** The lite edition's equalizer: three one-tap sound modes instead of the Equalizer tab's sliders.
 *  Normal is the projector's own sound ("default"); Classical and Pop are the engine presets. */
private val LITE_SOUND_MODES = listOf(
    EqualizerUiState.DEFAULT to "Normal",
    "classical" to "Classical",
    "pop" to "Pop",
)

/** Shown only when the projector offers these modes (GET_EQUALIZER) - WhaleOS projectors have
 *  their own sound modes and no Classical/Pop, and older CineAgent builds have no equalizer. */
@Composable
fun SoundModeRow(state: EqualizerUiState, onSelect: (modeId: String) -> Unit) {
    val offered = state.modes.map { it.id }.toSet()
    val modes = LITE_SOUND_MODES.filter { (id, _) -> id in offered }
    if (state.whaleOs || modes.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        Text("Equalizer", style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            modes.forEach { (id, label) ->
                val selected = state.mode == id
                Surface(
                    color = if (selected) ProjectorRed else RemoteBlack,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clickable(enabled = !state.busy) { onSelect(id) }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
