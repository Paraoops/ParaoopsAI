package com.paraoops.ai

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class NarrationMode { TEXT, MY_VOICE, CLONED }

data class UiState(
    val images: List<Uri> = emptyList(),
    val secondsPerImage: Float = 3f,
    val quality: VideoComposer.Quality = VideoComposer.Quality.QHD,
    val cinematicMotion: Boolean = true,

    // Story & characters (saved with the project and reused for every new scene)
    val style: VideoStyle = VideoStyle.MYTHICAL_2D,
    val characters: String = "",
    val storyNotes: String = "",
    val sceneText: String = "",
    val referenceImage: Uri? = null,
    val isGenerating: Boolean = false,
    val genStatus: String = "",

    // Animated video from a script: one short moving clip per scene
    val script: String = "",
    val clipSeconds: Int = 6,
    val clips: List<File> = emptyList(),
    val useAnimation: Boolean = false,

    // Narration: typed text (read by the phone's voice), the user's recording, or a cloned voice
    val narrationMode: NarrationMode = NarrationMode.TEXT,
    val narration: String = "",
    val voiceFile: File? = null,
    val voiceMs: Long = 0L,
    val isRecording: Boolean = false,
    val recordSeconds: Int = 0,

    // Voice clone (typed text read in the user's own voice)
    val cloneVoiceId: String? = null,
    val cloneConsent: Boolean = false,
    val isCloning: Boolean = false,

    // The user's own background audio / music
    val musicUri: Uri? = null,
    val musicName: String? = null,

    val isExporting: Boolean = false,
    val progress: Float = 0f,
    val status: String = "",
    val video: File? = null,
    val error: String? = null,
)

class VideoViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ProjectStore(app)
    private val prefs = app.getSharedPreferences("paraoops", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(restoreState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var transformer: Transformer? = null
    private val narrator = Narrator(app)
    private val recorder = VoiceRecorder(app)
    private val cloud = VoiceCloneClient()
    private var timerJob: Job? = null

    companion object {
        const val MAX_NARRATION_CHARS = 1000 // roughly 60 seconds of speech
        const val MAX_RECORD_SECONDS = 60
        const val MAX_SCENES_PER_RUN = 12
    }

    // ---- saving & restoring the project ----

    private fun restoreState(): UiState {
        val voiceId = prefs.getString("voice_id", null)
        val d = store.load() ?: return UiState(cloneVoiceId = voiceId)

        fun existing(dir: File, name: String?) = name?.let { File(dir, it) }?.takeIf { it.exists() }
        return UiState(
            images = d.imageFiles.mapNotNull { existing(store.imagesDir, it) }.map { Uri.fromFile(it) },
            secondsPerImage = d.seconds,
            quality = runCatching { VideoComposer.Quality.valueOf(d.quality) }.getOrDefault(VideoComposer.Quality.QHD),
            cinematicMotion = d.cinematic,
            style = runCatching { VideoStyle.valueOf(d.style) }.getOrDefault(VideoStyle.MYTHICAL_2D),
            characters = d.characters,
            storyNotes = d.storyNotes,
            sceneText = d.sceneText,
            referenceImage = existing(store.refDir, d.referenceFile)?.let { Uri.fromFile(it) },
            narrationMode = runCatching { NarrationMode.valueOf(d.narrationMode) }.getOrDefault(NarrationMode.TEXT),
            narration = d.narration,
            script = d.script,
            clipSeconds = d.clipSeconds,
            clips = d.clipFiles.mapNotNull { existing(store.clipsDir, it) },
            useAnimation = d.useAnimation,
            cloneVoiceId = voiceId,
            musicUri = existing(store.audioDir, d.musicFile)?.let { Uri.fromFile(it) },
            musicName = d.musicName,
            video = existing(store.videoDir, d.videoFile),
        )
    }

    private fun persist() {
        val s = _state.value
        store.save(
            ProjectData(
                style = s.style.name,
                characters = s.characters,
                storyNotes = s.storyNotes,
                sceneText = s.sceneText,
                imageFiles = s.images.mapNotNull { it.path?.let { p -> File(p).name } },
                referenceFile = s.referenceImage?.path?.let { File(it).name },
                seconds = s.secondsPerImage,
                quality = s.quality.name,
                cinematic = s.cinematicMotion,
                narrationMode = s.narrationMode.name,
                narration = s.narration,
                musicFile = s.musicUri?.path?.let { File(it).name },
                musicName = s.musicName,
                videoFile = s.video?.name,
                clipFiles = s.clips.map { it.name },
                script = s.script,
                useAnimation = s.useAnimation,
                clipSeconds = s.clipSeconds,
            )
        )
    }

    /** Update the state and save it. */
    private fun upd(block: (UiState) -> UiState) {
        _state.update(block)
        persist()
    }

    fun newProject() {
        val s = _state.value
        if (s.isExporting || s.isGenerating || s.isRecording) return
        store.clear()
        _state.value = UiState(cloneVoiceId = s.cloneVoiceId)
    }

    // ---- images & look ----

    /** Adds picked images to the project (copied into app storage so they are still there next time). */
    fun addImages(uris: List<Uri>) {
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) {
                uris.mapNotNull { runCatching { store.importImage(it) }.getOrNull() }
            }
            upd {
                it.copy(images = (it.images + imported).take(VideoComposer.MAX_IMAGES), video = null, error = null)
            }
        }
    }

    fun removeImage(uri: Uri) {
        uri.path?.let { p -> if (p.startsWith(store.imagesDir.path)) File(p).delete() }
        upd { it.copy(images = it.images - uri, video = null) }
    }

    fun setSeconds(value: Float) = upd { it.copy(secondsPerImage = value) }
    fun setQuality(q: VideoComposer.Quality) = upd { it.copy(quality = q) }
    fun setCinematic(on: Boolean) = upd { it.copy(cinematicMotion = on) }
    fun showError(message: String) = _state.update { it.copy(error = message) }

    // ---- story & characters ----

    fun setStyle(style: VideoStyle) = upd { it.copy(style = style) }
    fun setCharacters(text: String) = upd { it.copy(characters = text) }
    fun setStoryNotes(text: String) = upd { it.copy(storyNotes = text) }
    fun setSceneText(text: String) = upd { it.copy(sceneText = text) }

    private fun buildPrompt(s: UiState, scene: String): String = buildString {
        append(s.style.prompt).append(' ')
        if (s.characters.isNotBlank()) {
            append("Characters (identical look in every scene): ").append(s.characters.trim()).append(". ")
        }
        if (s.storyNotes.isNotBlank()) {
            append("Story so far: ").append(s.storyNotes.trim().takeLast(800)).append(". ")
        }
        append("Current scene: ").append(scene).append(". Vertical 9:16 composition, no text or captions in the image.")
    }

    /** Draws one reference picture of the characters; later scenes are generated from it to keep them consistent. */
    fun createCharacter() {
        val s = _state.value
        if (s.characters.isBlank() || s.isGenerating || s.isExporting) return
        _state.update { it.copy(isGenerating = true, genStatus = "Creating character…", error = null) }
        viewModelScope.launch {
            try {
                val out = store.newReferenceFile()
                val prompt = s.style.prompt +
                    " Character reference sheet, full body, front view, neutral standing pose, plain light background. " +
                    "Characters: " + s.characters.trim()
                cloud.generateImage(prompt, out)
                store.pruneReferences(out)
                upd { it.copy(isGenerating = false, genStatus = "", referenceImage = Uri.fromFile(out)) }
            } catch (e: Exception) {
                _state.update { it.copy(isGenerating = false, genStatus = "", error = e.message ?: "Could not create the character") }
            }
        }
    }

    /** Generates one image per line in the scenes box, then adds the scenes to "story so far". */
    fun generateScenes() {
        val s = _state.value
        val scenes = s.sceneText.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_SCENES_PER_RUN)
        if (scenes.isEmpty() || s.isGenerating || s.isExporting) return
        _state.update { it.copy(isGenerating = true, error = null) }

        viewModelScope.launch {
            try {
                scenes.forEachIndexed { i, scene ->
                    if (_state.value.images.size >= VideoComposer.MAX_IMAGES) return@forEachIndexed
                    _state.update { it.copy(genStatus = "Drawing scene ${i + 1} of ${scenes.size}…") }
                    val current = _state.value
                    val out = store.newImageFile("png")
                    val reference = current.referenceImage?.path?.let { File(it) }?.takeIf { it.exists() }
                    val prompt = buildPrompt(current, scene)
                    if (reference != null) cloud.editImage(reference, prompt, out) else cloud.generateImage(prompt, out)

                    val remaining = scenes.drop(i + 1).joinToString("\n")
                    upd {
                        it.copy(
                            images = it.images + Uri.fromFile(out),
                            storyNotes = (it.storyNotes + " " + scene).trim(),
                            sceneText = remaining,
                            video = null,
                        )
                    }
                }
                _state.update { it.copy(isGenerating = false, genStatus = "") }
            } catch (e: Exception) {
                _state.update { it.copy(isGenerating = false, genStatus = "", error = e.message ?: "Image generation failed") }
            }
        }
    }

    // ---- animated video from a script ----

    fun setScript(text: String) = upd { it.copy(script = text) }
    fun setClipSeconds(seconds: Int) = upd { it.copy(clipSeconds = seconds) }
    fun setUseAnimation(on: Boolean) = upd { it.copy(useAnimation = on, video = null) }

    fun clearClips() {
        val s = _state.value
        if (s.isGenerating || s.isExporting) return
        s.clips.forEach { it.delete() }
        upd { it.copy(clips = emptyList(), useAnimation = false, video = null) }
    }

    /** One animated clip per script line: draws the scene, then turns it into a short moving clip. */
    fun animateScript() {
        val s = _state.value
        if (s.script.isBlank() || s.isGenerating || s.isExporting) return
        _state.update { it.copy(isGenerating = true, error = null, genStatus = "Preparing…") }

        viewModelScope.launch {
            try {
                val existingMs = withContext(Dispatchers.IO) { s.clips.sumOf { VoiceRecorder.durationMs(it) } }
                val room = ((VideoComposer.MAX_SECONDS * 1000 - existingMs) / (s.clipSeconds * 1000L)).toInt()
                val scenes = s.script.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(room.coerceAtLeast(0))
                if (scenes.isEmpty()) {
                    _state.update { it.copy(isGenerating = false, genStatus = "", error = "The animation already fills 60 seconds") }
                    return@launch
                }

                scenes.forEachIndexed { i, scene ->
                    val label = "Scene ${i + 1} of ${scenes.size}"
                    val current = _state.value

                    // 1) Draw the first frame, using the character reference so the look stays the same
                    _state.update { it.copy(genStatus = "$label: drawing…") }
                    val still = File(store.clipsDir, "still_${System.nanoTime()}.png")
                    val reference = current.referenceImage?.path?.let { File(it) }?.takeIf { it.exists() }
                    val drawPrompt = buildPrompt(current, scene)
                    if (reference != null) cloud.editImage(reference, drawPrompt, still) else cloud.generateImage(drawPrompt, still)

                    // 2) Animate it (takes a few minutes), then wait for the clip
                    _state.update { it.copy(genStatus = "$label: animating, this takes a few minutes…") }
                    val motionPrompt = "Animate this scene: $scene. Smooth, gentle character and camera motion. " +
                        "Keep every character identical to the first frame. Style: ${current.style.prompt} " +
                        "No speech, no on-screen text."
                    val operation = cloud.startAnimation(still, motionPrompt, current.clipSeconds)

                    var videoUri: String? = null
                    var waited = 0
                    while (videoUri == null) {
                        if (waited >= 600) throw IllegalStateException("Video generation timed out")
                        delay(10_000)
                        waited += 10
                        val st = cloud.animationStatus(operation)
                        if (st.error != null) throw IllegalStateException(st.error)
                        if (st.done) videoUri = st.videoUri ?: throw IllegalStateException("No video was returned")
                    }

                    val clip = File(store.clipsDir, "clip_${System.nanoTime()}.mp4")
                    cloud.downloadAnimation(requireNotNull(videoUri), clip)
                    still.delete()

                    // Scenes are taken from the top of the script, so drop the one that just finished
                    val remaining = _state.value.script.lines().filter { it.isNotBlank() }.drop(1).joinToString("\n")
                    upd {
                        it.copy(
                            clips = it.clips + clip,
                            storyNotes = (it.storyNotes + " " + scene).trim(),
                            script = remaining,
                            useAnimation = true,
                            video = null,
                        )
                    }
                }
                _state.update { it.copy(isGenerating = false, genStatus = "") }
            } catch (e: Exception) {
                _state.update { it.copy(isGenerating = false, genStatus = "", error = e.message ?: "Animation failed") }
            }
        }
    }

    // ---- narration ----

    fun setNarrationMode(mode: NarrationMode) = upd { it.copy(narrationMode = mode) }
    fun setNarration(text: String) = upd { it.copy(narration = text.take(MAX_NARRATION_CHARS)) }

    fun startRecording() {
        if (_state.value.isRecording) return
        try {
            recorder.start()
        } catch (e: Exception) {
            showError("Could not start recording")
            return
        }
        _state.update {
            it.copy(isRecording = true, recordSeconds = 0, voiceFile = null, voiceMs = 0L, error = null, video = null)
        }
        timerJob = viewModelScope.launch {
            while (_state.value.recordSeconds < MAX_RECORD_SECONDS) {
                delay(1000)
                _state.update { it.copy(recordSeconds = it.recordSeconds + 1) }
            }
            stopRecording()
        }
    }

    fun stopRecording() {
        if (!_state.value.isRecording) return
        timerJob?.cancel()
        val ms = recorder.stop()
        _state.update {
            if (ms > 500) it.copy(isRecording = false, voiceFile = recorder.file, voiceMs = ms)
            else it.copy(isRecording = false, error = "Recording was too short, please try again")
        }
    }

    fun setCloneConsent(on: Boolean) = _state.update { it.copy(cloneConsent = on) }

    /** Uploads the recorded sample and keeps the resulting voice id on this phone. */
    fun createClone() {
        val s = _state.value
        val sample = s.voiceFile ?: return
        if (!s.cloneConsent || s.isCloning) return
        _state.update { it.copy(isCloning = true, error = null) }
        viewModelScope.launch {
            try {
                val id = cloud.cloneVoice(sample)
                prefs.edit().putString("voice_id", id).apply()
                sample.delete() // the sample is no longer needed on the phone
                _state.update { it.copy(isCloning = false, cloneVoiceId = id, voiceFile = null, voiceMs = 0L, cloneConsent = false) }
            } catch (e: Exception) {
                _state.update { it.copy(isCloning = false, error = e.message ?: "Could not create the voice clone") }
            }
        }
    }

    fun deleteClone() {
        val id = _state.value.cloneVoiceId ?: return
        viewModelScope.launch {
            try {
                cloud.deleteVoice(id)
                prefs.edit().remove("voice_id").apply()
                _state.update { it.copy(cloneVoiceId = null) }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Could not delete the voice clone") }
            }
        }
    }

    fun clearVoice() {
        recorder.file.delete()
        _state.update { it.copy(voiceFile = null, voiceMs = 0L) }
    }

    // ---- user's own audio ----

    fun setMusic(uri: Uri) {
        viewModelScope.launch {
            val name = getApplication<Application>().contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                ?: "Selected audio"
            val copy = withContext(Dispatchers.IO) { runCatching { store.importAudio(uri, name) }.getOrNull() }
            if (copy == null) {
                showError("Could not read that audio file")
            } else {
                upd { it.copy(musicUri = Uri.fromFile(copy), musicName = name, video = null) }
            }
        }
    }

    fun clearMusic() {
        _state.value.musicUri?.path?.let { File(it).delete() }
        upd { it.copy(musicUri = null, musicName = null) }
    }

    // ---- create ----

    fun create() {
        val s = _state.value
        val animated = s.useAnimation && s.clips.isNotEmpty()
        if ((s.images.isEmpty() && !animated) || s.isExporting || s.isRecording || s.isGenerating) return
        _state.update { it.copy(isExporting = true, progress = 0f, video = null, error = null, status = "") }

        viewModelScope.launch {
            var voiceFile: File? = null
            var voiceMs = 0L

            when (s.narrationMode) {
                NarrationMode.MY_VOICE -> {
                    voiceFile = s.voiceFile
                    voiceMs = s.voiceMs
                }
                NarrationMode.CLONED -> {
                    val text = s.narration.trim()
                    val id = s.cloneVoiceId
                    if (id == null) {
                        _state.update { it.copy(isExporting = false, error = "Create your voice clone first") }
                        return@launch
                    }
                    if (text.isNotEmpty()) {
                        _state.update { it.copy(status = "Generating your voice…") }
                        try {
                            val dir = File(getApplication<Application>().cacheDir, "audio").apply { mkdirs() }
                            val f = File(dir, "cloned_narration.mp3")
                            cloud.speak(id, text, f)
                            voiceMs = VoiceRecorder.durationMs(f)
                            voiceFile = f
                        } catch (e: Exception) {
                            _state.update { it.copy(isExporting = false, error = e.message ?: "Voice generation failed") }
                            return@launch
                        }
                    }
                }
                NarrationMode.TEXT -> {
                    val text = s.narration.trim()
                    if (text.isNotEmpty()) {
                        _state.update { it.copy(status = "Generating voice…") }
                        try {
                            val dir = File(getApplication<Application>().cacheDir, "audio").apply { mkdirs() }
                            val f = File(dir, "narration.wav")
                            voiceMs = narrator.synthesize(text, f)
                            voiceFile = f
                        } catch (e: Exception) {
                            _state.update { it.copy(isExporting = false, error = e.message ?: "Voice generation failed") }
                            return@launch
                        }
                    }
                }
            }

            // Stretch the slides so the video lasts at least as long as the voice-over (max 60 s).
            val requested = if (animated || s.images.isEmpty()) s.secondsPerImage
            else maxOf(s.secondsPerImage, (voiceMs / 1000f + 0.5f) / s.images.size)

            _state.update { it.copy(status = "Creating video…") }
            val t = VideoComposer.start(
                context = getApplication(),
                images = if (animated) emptyList() else s.images,
                clips = if (animated) s.clips else emptyList(),
                requestedSecondsPerImage = requested,
                quality = s.quality,
                cinematicMotion = s.cinematicMotion,
                narrationFile = voiceFile,
                narrationMs = voiceMs,
                musicUri = s.musicUri,
                // keep the user's music quiet underneath a voice-over
                musicGain = if (voiceFile != null) 0.25f else 1f,
                onDone = { file -> upd { it.copy(isExporting = false, video = file, progress = 1f) } },
                onError = { e -> _state.update { it.copy(isExporting = false, error = e.message ?: "Export failed") } },
            )
            transformer = t

            val holder = ProgressHolder()
            while (_state.value.isExporting) {
                if (t.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    _state.update { it.copy(progress = holder.progress / 100f) }
                }
                delay(200)
            }
        }
    }

    override fun onCleared() {
        timerJob?.cancel()
        recorder.release()
        transformer?.cancel()
    }
}
