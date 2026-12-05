package com.paraoops.ai.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.paraoops.ai.Platform
import com.paraoops.ai.ShareHelper
import com.paraoops.ai.VideoComposer
import com.paraoops.ai.VideoViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParaoopsApp(vm: VideoViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmNew by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(VideoComposer.MAX_IMAGES)
    ) { uris -> if (uris.isNotEmpty()) vm.addImages(uris) }

    MaterialTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("Paraoops Ai") }) }) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TextButton(
                    onClick = { confirmNew = true },
                    enabled = !state.isExporting && !state.isGenerating,
                ) { Text("Start new project") }
                if (confirmNew) {
                    AlertDialog(
                        onDismissRequest = { confirmNew = false },
                        title = { Text("Start a new project?") },
                        text = { Text("This removes the saved images, characters, story and last video.") },
                        confirmButton = {
                            TextButton(onClick = { vm.newProject(); confirmNew = false }) { Text("Start new") }
                        },
                        dismissButton = { TextButton(onClick = { confirmNew = false }) { Text("Cancel") } },
                    )
                }

                StorySection(state, vm)

                AnimationSection(state, vm)

                // 1. Pick images
                Button(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.PhotoLibrary, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.images.isEmpty()) "Add images" else "Add more images (${state.images.size})")
                }

                if (state.images.isNotEmpty() || state.clips.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.images, key = { it.toString() }) { uri -> Thumb(uri) { vm.removeImage(uri) } }
                    }

                    // 2. Timing
                    val per = VideoComposer.secondsPerImage(state.images.size, state.secondsPerImage)
                    val total = VideoComposer.totalSeconds(state.images.size, state.secondsPerImage)
                    Text("Seconds per image: %.1f".format(per))
                    Slider(
                        value = state.secondsPerImage,
                        onValueChange = vm::setSeconds,
                        valueRange = 1f..10f,
                    )
                    Text(
                        if (state.useAnimation && state.clips.isNotEmpty()) "Using ${state.clips.size} animated clips (slideshow timing is ignored)"
                        else "Video length: %.0fs (max 60s)".format(total),
                        style = MaterialTheme.typography.bodySmall,
                    )

                    VoiceSection(state, vm)

                    // Quality + motion
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        VideoComposer.Quality.entries.forEach { q ->
                            FilterChip(
                                selected = state.quality == q,
                                onClick = { vm.setQuality(q) },
                                label = { Text(q.label) },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text("Cinematic motion")
                        Switch(checked = state.cinematicMotion, onCheckedChange = vm::setCinematic)
                    }

                    // 3. Create
                    Button(
                        onClick = vm::create,
                        enabled = !state.isExporting && !state.isGenerating,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Movie, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Create video")
                    }
                }

                if (state.isExporting) {
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                    Text("${state.status.ifEmpty { "Working…" }} ${(state.progress * 100).toInt()}%")
                }

                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }

                // 4. Preview + share
                state.video?.let { file ->
                    VideoPreview(file)
                    Text("Share directly to", style = MaterialTheme.typography.titleMedium)
                    Platform.entries.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            row.forEach { p ->
                                FilledTonalButton(
                                    onClick = { ShareHelper.share(context, file, p) },
                                    modifier = Modifier.weight(1f),
                                ) { Text(p.label) }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { ShareHelper.share(context, file, null) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("More apps…") }
                }
            }
        }
    }
}

@Composable
private fun Thumb(uri: Uri, onRemove: () -> Unit) {
    Box {
        AsyncImage(
            model = uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(88.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        IconButton(
            onClick = onRemove,
            modifier = Modifier
                .size(28.dp)
                .align(Alignment.TopEnd),
        ) { Icon(Icons.Default.Close, "Remove", tint = MaterialTheme.colorScheme.onPrimary) }
    }
}

@Composable
private fun VideoPreview(file: File) {
    val context = LocalContext.current
    val player = remember(file) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { PlayerView(it).apply { this.player = player } },
        modifier = Modifier
            .fillMaxWidth()
            .height(420.dp)
            .clip(RoundedCornerShape(12.dp)),
    )
}
