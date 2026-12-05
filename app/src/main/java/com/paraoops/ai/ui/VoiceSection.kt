package com.paraoops.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.paraoops.ai.NarrationMode
import com.paraoops.ai.UiState
import com.paraoops.ai.VideoViewModel

@Composable
fun VoiceSection(state: UiState, vm: VideoViewModel) {
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startRecording() else vm.showError("Microphone permission is needed to record your voice")
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.setMusic(uri)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Narration", style = MaterialTheme.typography.titleMedium)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.narrationMode == NarrationMode.TEXT,
                onClick = { vm.setNarrationMode(NarrationMode.TEXT) },
                label = { Text("Type text") },
            )
            FilterChip(
                selected = state.narrationMode == NarrationMode.MY_VOICE,
                onClick = { vm.setNarrationMode(NarrationMode.MY_VOICE) },
                label = { Text("Record") },
            )
            FilterChip(
                selected = state.narrationMode == NarrationMode.CLONED,
                onClick = { vm.setNarrationMode(NarrationMode.CLONED) },
                label = { Text("My cloned voice") },
            )
        }

        when (state.narrationMode) {
            NarrationMode.TEXT -> NarrationField(state, vm)

            NarrationMode.MY_VOICE -> RecordControls(state, vm, micPermission::launch, "Record my voice")

            NarrationMode.CLONED -> {
                if (state.cloneVoiceId != null) {
                    Text("Your voice clone is ready. Type what it should say:")
                    NarrationField(state, vm)
                    TextButton(onClick = vm::deleteClone) { Text("Delete my voice clone") }
                } else {
                    Text(
                        "One-time setup: record 30–60 seconds of clear speech in a quiet room " +
                            "(read anything aloud), then create your clone.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    RecordControls(state, vm, micPermission::launch, "Record voice sample")
                    if (state.voiceFile != null && !state.isRecording) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = state.cloneConsent, onCheckedChange = vm::setCloneConsent)
                            Text(
                                "This is my own voice, and I agree to upload this sample to the voice service to create a clone.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Button(
                            onClick = vm::createClone,
                            enabled = state.cloneConsent && !state.isCloning,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.isCloning) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Creating clone…")
                            } else {
                                Text("Create my voice clone")
                            }
                        }
                    }
                }
            }
        }

        // The user's own audio file (music, sound effects, a pre-recorded voice-over...)
        OutlinedButton(
            onClick = { audioPicker.launch(arrayOf("audio/*")) },
            enabled = !state.isExporting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.MusicNote, null)
            Spacer(Modifier.width(8.dp))
            Text(if (state.musicName == null) "Add my own audio / music" else "Change audio")
        }
        state.musicName?.let { name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = vm::clearMusic) { Icon(Icons.Default.Close, "Remove audio") }
            }
        }
    }
}

@Composable
private fun NarrationField(state: UiState, vm: VideoViewModel) {
    OutlinedTextField(
        value = state.narration,
        onValueChange = vm::setNarration,
        label = { Text("Narration (optional)") },
        supportingText = {
            Text("${state.narration.length}/${VideoViewModel.MAX_NARRATION_CHARS} characters · about 150 words fits in 60s")
        },
        minLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Record / stop / re-record / delete controls, shared by "Record" and the clone sample. */
@Composable
private fun RecordControls(
    state: UiState,
    vm: VideoViewModel,
    requestMic: (String) -> Unit,
    startLabel: String,
) {
    val context = LocalContext.current

    if (state.isRecording) {
        Text("Recording… ${formatTime(state.recordSeconds)} / 1:00")
        Button(onClick = vm::stopRecording, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Stop, null)
            Spacer(Modifier.width(8.dp))
            Text("Stop recording")
        }
    } else {
        Button(
            onClick = {
                val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) vm.startRecording() else requestMic(Manifest.permission.RECORD_AUDIO)
            },
            enabled = !state.isExporting && !state.isCloning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Mic, null)
            Spacer(Modifier.width(8.dp))
            Text(if (state.voiceFile == null) startLabel else "Record again")
        }
        if (state.voiceFile != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Recording ready (${formatTime((state.voiceMs / 1000).toInt())})",
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = vm::clearVoice) { Text("Delete") }
            }
        }
    }
}

private fun formatTime(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)
