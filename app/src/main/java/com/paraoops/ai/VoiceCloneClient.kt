package com.paraoops.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

object CloudConfig {
    /** 10.0.2.2 reaches your computer from the Android emulator. Use your server's https URL in production. */
    const val BACKEND_URL = "http://10.0.2.2:3000"

    /** Must match APP_TOKEN on the backend. */
    const val APP_TOKEN = "change-me"
}

/** Talks to the Paraoops backend, which holds the voice-service API key. */
class VoiceCloneClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private fun request(path: String) =
        Request.Builder().url("${CloudConfig.BACKEND_URL}$path").header("x-app-token", CloudConfig.APP_TOKEN)

    private fun Response.failure(body: String): IOException {
        val msg = runCatching { JSONObject(body).optString("error") }.getOrDefault("")
        return IOException(msg.ifBlank { "Server error ($code)" })
    }

    /** Uploads the recorded sample and returns the new voice id. */
    suspend fun cloneVoice(sample: File, name: String = "My Paraoops voice"): String = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("name", name)
            .addFormDataPart("sample", sample.name, sample.asRequestBody("audio/mp4".toMediaType()))
            .build()
        http.newCall(request("/clone").post(body).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw r.failure(text)
            JSONObject(text).getString("voiceId")
        }
    }

    /** Reads [text] aloud in the cloned voice and saves the MP3 to [out]. */
    suspend fun speak(voiceId: String, text: String, out: File) = withContext(Dispatchers.IO) {
        val json = JSONObject().put("voiceId", voiceId).put("text", text).toString()
        val body = json.toRequestBody("application/json".toMediaType())
        http.newCall(request("/speak").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw r.failure(r.body?.string().orEmpty())
            out.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }
        }
    }

    suspend fun deleteVoice(voiceId: String) = withContext(Dispatchers.IO) {
        http.newCall(request("/voice/$voiceId").delete().build()).execute().use { r ->
            if (!r.isSuccessful) throw r.failure(r.body?.string().orEmpty())
        }
    }

    /** Generates a new picture from a text prompt and saves it to [out]. */
    suspend fun generateImage(prompt: String, out: File) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("prompt", prompt).toString().toRequestBody("application/json".toMediaType())
        http.newCall(request("/image").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw r.failure(r.body?.string().orEmpty())
            out.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }
        }
    }

    /** Draws a new scene using [reference] so the same character keeps the same look. */
    suspend fun editImage(reference: File, prompt: String, out: File) = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("prompt", prompt)
            .addFormDataPart("image", reference.name, reference.asRequestBody("image/png".toMediaType()))
            .build()
        http.newCall(request("/image/edit").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw r.failure(r.body?.string().orEmpty())
            out.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }
        }
    }

    /** Starts turning [image] into a short moving clip. Returns a job id to poll with [animationStatus]. */
    suspend fun startAnimation(image: File, prompt: String, seconds: Int): String = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("prompt", prompt)
            .addFormDataPart("seconds", seconds.toString())
            .addFormDataPart("image", image.name, image.asRequestBody("image/png".toMediaType()))
            .build()
        http.newCall(request("/animate").post(body).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw r.failure(text)
            JSONObject(text).getString("operation")
        }
    }

    suspend fun animationStatus(operation: String): AnimationStatus = withContext(Dispatchers.IO) {
        val url = "${CloudConfig.BACKEND_URL}/animate/status".toHttpUrl().newBuilder()
            .addQueryParameter("op", operation).build()
        val req = Request.Builder().url(url).header("x-app-token", CloudConfig.APP_TOKEN).build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw r.failure(text)
            val j = JSONObject(text)
            AnimationStatus(
                done = j.getBoolean("done"),
                error = if (j.has("error")) j.getString("error") else null,
                videoUri = if (j.has("videoUri")) j.getString("videoUri") else null,
            )
        }
    }

    suspend fun downloadAnimation(videoUri: String, out: File) = withContext(Dispatchers.IO) {
        val url = "${CloudConfig.BACKEND_URL}/animate/video".toHttpUrl().newBuilder()
            .addQueryParameter("uri", videoUri).build()
        val req = Request.Builder().url(url).header("x-app-token", CloudConfig.APP_TOKEN).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw r.failure(r.body?.string().orEmpty())
            out.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }
        }
    }
}

data class AnimationStatus(val done: Boolean, val error: String?, val videoUri: String?)
