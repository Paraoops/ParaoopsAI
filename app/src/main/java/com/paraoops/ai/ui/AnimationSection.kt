package com.paraoops.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.paraoops.ai.UiState
import com.paraoops.ai.VideoViewModel

/** Turns a written script into animated clips, one per line. */
@Composable
fun AnimationSection(state: UiState, vm: VideoViewModel) {
    val busy = state.isGenerating || state.isExporting

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Animated video from a script", style = MaterialTheme.typography.titleMedium)

        OutlinedTextField(
            value = state.script,
            onValueChange = vm::setScript,
            label = { Text("Script (one scene per line)") },
            placeholder = { Text("Mira runs through a glowing forest\nA golden dragon lands beside her") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Clip length")
            listOf(4, 6, 8).forEach { seconds ->
                FilterChip(
                    selected = state.clipSeconds == seconds,
                    onClick = { vm.setClipSeconds(seconds) },
                    label = { Text("${seconds}s") },
                )
            }
        }

        Button(
            onClick = vm::animateScript,
            enabled = state.script.isNotBlank() && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.isGenerating) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(state.genStatus.ifEmpty { "Working…" })
            } else {
                Text("Animate script")
            }
        }

        if (state.clips.isNotEmpty()) {
            Text("${state.clips.size} animated clips saved in this project")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Use animated clips in the video", modifier = Modifier.weight(1f))
                Switch(checked = state.useAnimation, onCheckedChange = vm::setUseAnimation)
            }
            TextButton(onClick = vm::clearClips, enabled = !busy) { Text("Delete animated clips") }
        }

        Text(
            "Each scene is drawn, then animated by a cloud video model. Clips are billed per second and take a few " +
                "minutes each. The clip's own sound is removed, so your narration and music are used instead.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
