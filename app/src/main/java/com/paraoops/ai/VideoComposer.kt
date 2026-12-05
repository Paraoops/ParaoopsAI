package com.paraoops.ai

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import android.graphics.Matrix
import java.io.File

/** Turns a list of images into a vertical (9:16) MP4 slideshow of at most 60 seconds. */
object VideoComposer {

    const val MAX_SECONDS = 60f
    const val MAX_IMAGES = 60

    /** Vertical (9:16) output sizes. 2K = 1440x2560 (QHD). */
    enum class Quality(val label: String, val width: Int, val height: Int) {
        HD("1080p", 1080, 1920),
        QHD("2K", 1440, 2560),
    }

    /** Slow push-in over each image: gives a cinematic, camera-move feel. */
    private fun slowZoom(durationUs: Long, maxScale: Float = 1.18f) =
        MatrixTransformation { timeUs ->
            val t = (timeUs.toFloat() / durationUs).coerceIn(0f, 1f)
            val scale = 1f + (maxScale - 1f) * t
            Matrix().apply { postScale(scale, scale) }
        }

    /** Seconds each image is shown, shrunk if needed so the total never exceeds 60s. */
    fun secondsPerImage(count: Int, requested: Float): Float =
        if (count == 0) requested else minOf(requested, MAX_SECONDS / count)

    fun totalSeconds(count: Int, requested: Float): Float =
        count * secondsPerImage(count, requested)

    /** Must be called on the main thread. Returns the running Transformer so callers can poll progress. */
    fun start(
        context: Context,
        images: List<Uri>,
        requestedSecondsPerImage: Float,
        quality: Quality,
        cinematicMotion: Boolean,
        narrationFile: File? = null,
        narrationMs: Long = 0L,
        musicUri: Uri? = null,
        musicGain: Float = 1f,
        clips: List<File> = emptyList(),
        onDone: (File) -> Unit,
        onError: (Throwable) -> Unit,
    ): Transformer {
        val durationUs = (secondsPerImage(images.size, requestedSecondsPerImage) * 1_000_000).toLong()

        val videoEffects = buildList<androidx.media3.common.Effect> {
            add(
                Presentation.createForWidthAndHeight(
                    quality.width, quality.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            )
            if (cinematicMotion) add(slowZoom(durationUs))
        }
        val fitToFrame = Effects(emptyList(), videoEffects)

        // Animated clips (from a script) replace the still-image slideshow
        val useClips = clips.isNotEmpty()
        val totalMs = if (useClips) clips.sumOf { VoiceRecorder.durationMs(it) } else durationUs * images.size / 1000

        val items = if (useClips) {
            val clipEffects = Effects(
                emptyList(),
                listOf(
                    Presentation.createForWidthAndHeight(
                        quality.width, quality.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                ),
            )
            clips.map { file ->
                EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file)))
                    .setRemoveAudio(true) // the user's narration and music replace the clip's own sound
                    .setEffects(clipEffects)
                    .build()
            }
        } else {
            images.map { uri ->
                EditedMediaItem.Builder(MediaItem.fromUri(uri))
                    .setDurationUs(durationUs)
                    .setFrameRate(30)
                    .setEffects(fitToFrame)
                    .build()
            }
        }

        val sequences = buildList {
            add(EditedMediaItemSequence.Builder(items).build())

            // Voice-over track, trimmed so it never runs past the video
            if (narrationFile != null && narrationMs > 0) {
                val voice = EditedMediaItem.Builder(
                    MediaItem.Builder()
                        .setUri(Uri.fromFile(narrationFile))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setEndPositionMs(minOf(narrationMs, totalMs))
                                .build()
                        )
                        .build()
                ).build()
                add(EditedMediaItemSequence.Builder(voice).build())
            }

            // The user's own audio/music: looped to fill the video, volume lowered via musicGain
            if (musicUri != null) {
                val gain = ChannelMixingAudioProcessor().apply {
                    putChannelMixingMatrix(ChannelMixingMatrix.create(1, 2).scaleBy(musicGain))
                    putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2).scaleBy(musicGain))
                }
                val music = EditedMediaItem.Builder(MediaItem.fromUri(musicUri))
                    .setRemoveVideo(true)
                    .setEffects(Effects(listOf(gain), emptyList()))
                    .build()
                add(EditedMediaItemSequence.Builder(music).setIsLooping(true).build())
            }
        }
        val composition = Composition.Builder(sequences).build()

        val dir = File(context.filesDir, "project/video").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // keep only the latest video
        val output = File(dir, "paraoops_${System.currentTimeMillis()}.mp4")

        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    onDone(output)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    onError(exportException)
                }
            })
            .build()

        transformer.start(composition, output.absolutePath)
        return transformer
    }
}
