package com.paraoops.ai

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Everything about the current project that is saved between app launches. */
data class ProjectData(
    val style: String,
    val characters: String,
    val storyNotes: String,
    val sceneText: String,
    val imageFiles: List<String>,
    val referenceFile: String?,
    val seconds: Float,
    val quality: String,
    val cinematic: Boolean,
    val narrationMode: String,
    val narration: String,
    val musicFile: String?,
    val musicName: String?,
    val videoFile: String?,
    val clipFiles: List<String> = emptyList(),
    val script: String = "",
    val useAnimation: Boolean = false,
    val clipSeconds: Int = 6,
)

/** Keeps images, audio, character reference, last video and settings in the app's private storage. */
class ProjectStore(private val context: Context) {

    private val root = File(context.filesDir, "project")
    val imagesDir = File(root, "images")
    val audioDir = File(root, "audio")
    val refDir = File(root, "ref")
    val videoDir = File(root, "video")
    val clipsDir = File(root, "clips")
    private val manifest = File(root, "project.json")

    init { ensureDirs() }

    private fun ensureDirs() = listOf(imagesDir, audioDir, refDir, videoDir, clipsDir).forEach { it.mkdirs() }

    fun newImageFile(ext: String = "png") = File(imagesDir, "img_${System.nanoTime()}.$ext")
    fun newReferenceFile() = File(refDir, "ref_${System.nanoTime()}.png")

    /** Deletes every reference image except [keep]. */
    fun pruneReferences(keep: File) = refDir.listFiles()?.filter { it != keep }?.forEach { it.delete() }

    /** Copies a picked image into the project so it is still there next time. */
    fun importImage(uri: Uri): Uri {
        val out = newImageFile("jpg")
        context.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(out)
    }

    fun importAudio(uri: Uri, displayName: String): File {
        audioDir.listFiles()?.forEach { it.delete() }
        val safe = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "audio" }
        val out = File(audioDir, safe)
        context.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        return out
    }

    @Synchronized
    fun save(d: ProjectData) {
        val json = JSONObject()
            .put("style", d.style).put("characters", d.characters)
            .put("storyNotes", d.storyNotes).put("sceneText", d.sceneText)
            .put("imageFiles", JSONArray(d.imageFiles))
            .put("referenceFile", d.referenceFile ?: JSONObject.NULL)
            .put("seconds", d.seconds.toDouble()).put("quality", d.quality)
            .put("cinematic", d.cinematic).put("narrationMode", d.narrationMode)
            .put("narration", d.narration)
            .put("musicFile", d.musicFile ?: JSONObject.NULL)
            .put("musicName", d.musicName ?: JSONObject.NULL)
            .put("videoFile", d.videoFile ?: JSONObject.NULL)
            .put("clipFiles", JSONArray(d.clipFiles)).put("script", d.script)
            .put("useAnimation", d.useAnimation).put("clipSeconds", d.clipSeconds)
        manifest.writeText(json.toString())
    }

    @Synchronized
    fun load(): ProjectData? {
        if (!manifest.exists()) return null
        return runCatching {
            val j = JSONObject(manifest.readText())
            fun str(key: String) = if (j.isNull(key)) null else j.getString(key)
            val files = j.getJSONArray("imageFiles")
            ProjectData(
                style = j.getString("style"), characters = j.getString("characters"),
                storyNotes = j.getString("storyNotes"), sceneText = j.getString("sceneText"),
                imageFiles = (0 until files.length()).map { files.getString(it) },
                referenceFile = str("referenceFile"),
                seconds = j.getDouble("seconds").toFloat(), quality = j.getString("quality"),
                cinematic = j.getBoolean("cinematic"), narrationMode = j.getString("narrationMode"),
                narration = j.getString("narration"),
                musicFile = str("musicFile"), musicName = str("musicName"), videoFile = str("videoFile"),
                clipFiles = j.optJSONArray("clipFiles")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                script = j.optString("script", ""),
                useAnimation = j.optBoolean("useAnimation", false),
                clipSeconds = j.optInt("clipSeconds", 6),
            )
        }.getOrNull()
    }

    @Synchronized
    fun clear() {
        root.deleteRecursively()
        ensureDirs()
    }
}
