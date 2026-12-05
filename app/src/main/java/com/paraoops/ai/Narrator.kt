package com.paraoops.ai

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Turns written text into a WAV voice-over using the phone's built-in text-to-speech engine. */
class Narrator(private val context: Context) {

    /** Writes the speech to [out] and returns its length in milliseconds. */
    suspend fun synthesize(text: String, out: File): Long = suspendCancellableCoroutine { cont ->
        var tts: TextToSpeech? = null

        fun fail(message: String) {
            tts?.shutdown()
            if (cont.isActive) cont.resumeWithException(IllegalStateException(message))
        }

        tts = TextToSpeech(context) { status ->
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null) {
                fail("Text-to-speech is not available on this device")
                return@TextToSpeech
            }

            val lang = engine.setLanguage(Locale.getDefault())
            if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.US)
            }

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    val ms = runCatching {
                        MediaMetadataRetriever().run {
                            setDataSource(out.absolutePath)
                            val d = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            release()
                            d?.toLongOrNull() ?: 0L
                        }
                    }.getOrDefault(0L)
                    engine.shutdown()
                    if (cont.isActive) cont.resume(ms)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = fail("Could not generate the voice")
            })

            out.delete()
            val result = engine.synthesizeToFile(text, Bundle(), out, "paraoops_narration")
            if (result != TextToSpeech.SUCCESS) fail("Could not generate the voice")
        }

        cont.invokeOnCancellation { tts?.shutdown() }
    }
}
