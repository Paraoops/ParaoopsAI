package com.paraoops.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.paraoops.ai.UiState
import com.paraoops.ai.VideoStyle
import com.paraoops.ai.VideoViewModel

/** AI scene generator: style, recurring characters, and the story so far. Everything here is saved. */
@Composable
fun StorySection(state: UiState, vm: VideoViewModel) {
    val busy = state.isGenerating || state.isExporting

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Story & characters", style = MaterialTheme.typography.titleMedium)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VideoStyle.entries.forEach { style ->
                FilterChip(
                    selected = state.style == style,
                    onClick = { vm.setStyle(style) },
                    label = { Text(style.label) },
                )
            }
        }

        OutlinedTextField(
            value = state.characters,
            onValueChange = vm::setCharacters,
            label = { Text("Characters (name, look, clothes…)") },
            placeholder = { Text("Mira: a toddler girl with curly pigtails, yellow raincoat, red boots") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = vm::createCharacter,
                enabled = state.characters.isNotBlank() && !busy,
                modifier = Modifier.weight(1f),
            ) { Text(if (state.referenceImage == null) "Create character" else "Redraw character") }

            state.referenceImage?.let { ref ->
                AsyncImage(
                    model = ref,
                    contentDescription = "Character reference",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
            }
        }

        OutlinedTextField(
            value = state.sceneText,
            onValueChange = vm::setSceneText,
            label = { Text("New scenes (one per line)") },
            placeholder = { Text("Mira finds a glowing dragon egg in the garden\nThe egg hatches into a tiny golden dragon") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = vm::generateScenes,
            enabled = state.sceneText.isNotBlank() && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.isGenerating) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(state.genStatus.ifEmpty { "Working…" })
            } else {
                Text("Generate scene images")
            }
        }

        if (state.storyNotes.isNotBlank()) {
            OutlinedTextField(
                value = state.storyNotes,
                onValueChange = vm::setStoryNotes,
                label = { Text("Story so far (used to continue the story)") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Text(
            "Scenes are drawn by a cloud AI image service through your backend. " +
                "Your project is saved, so you can come back and add the next scenes.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
