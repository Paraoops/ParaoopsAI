package com.paraoops.ai

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records the user's own voice from the microphone to an AAC (.m4a) file. */
class VoiceRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null

    val file: File = File(File(context.cacheDir, "audio").apply { mkdirs() }, "my_voice.m4a")

    fun start() {
        file.delete()
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioSamplingRate(44_100)
        r.setAudioEncodingBitRate(128_000)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        r.start()
        recorder = r
    }

    /** Stops recording and returns the length in ms (0 if the recording was too short to save). */
    fun stop(): Long {
        val r = recorder ?: return 0L
        recorder = null
        try {
            r.stop()
        } catch (e: RuntimeException) {
            file.delete()
            r.release()
            return 0L
        }
        r.release()
        return durationMs(file)
    }

    fun release() {
        recorder?.runCatching { stop() }
        recorder?.release()
        recorder = null
    }

    companion object {
        fun durationMs(file: File): Long = runCatching {
            MediaMetadataRetriever().run {
                setDataSource(file.absolutePath)
                val d = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                release()
                d?.toLongOrNull() ?: 0L
            }
        }.getOrDefault(0L)
    }
}
