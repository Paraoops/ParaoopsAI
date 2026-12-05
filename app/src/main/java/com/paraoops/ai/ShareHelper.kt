package com.paraoops.ai

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

enum class Platform(val label: String, val packages: List<String>) {
    YOUTUBE("YouTube", listOf("com.google.android.youtube")),
    TIKTOK("TikTok", listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")),
    FACEBOOK("Facebook", listOf("com.facebook.katana")),
    INSTAGRAM("Instagram", listOf("com.instagram.android")),
}

object ShareHelper {

    /** Opens the chosen app's upload/share screen with the video attached. */
    fun share(context: Context, video: File, platform: Platform?) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", video)

        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Made with Paraoops Ai")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        if (platform == null) {
            context.startActivity(Intent.createChooser(send, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }

        val pm = context.packageManager
        val installed = platform.packages.firstOrNull { pm.getLaunchIntentForPackage(it) != null }
        if (installed == null) {
            Toast.makeText(context, "${platform.label} is not installed", Toast.LENGTH_LONG).show()
            return
        }
        send.setPackage(installed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(send)
    }
}
