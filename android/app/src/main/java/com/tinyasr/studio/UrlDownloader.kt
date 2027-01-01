package com.tinyasr.studio

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID

object UrlDownloader {
    @Volatile
    private var activeProcessId: String? = null

    fun cancelActive() {
        val pid = activeProcessId
        if (pid != null) {
            try {
                YoutubeDL.getInstance().destroyProcessById(pid)
            } catch (_: Throwable) {}
        }
    }

    fun download(
        context: Context,
        url: String,
        keepVideo: Boolean,
        onProgress: (Float, String) -> Unit
    ): Pair<File, String> {
        onProgress(2f, "Preparing yt-dlp engine...")
        if (!TinyAsrApp.awaitYoutubeDlReady()) {
            val detail = TinyAsrApp.ytInitError ?: "Unknown initialization error"
            error("yt-dlp failed to initialize: $detail")
        }

        val mediaDir = File(context.cacheDir, "media").apply {
            mkdirs()
            listFiles()?.filter { it.name.startsWith("downloaded.") }?.forEach { it.delete() }
        }

        val request = YoutubeDLRequest(url.trim()).apply {
            addOption("--no-playlist")
            if (keepVideo) {
                addOption("-f", "bv*[height<=720][ext=mp4]+ba[ext=m4a]/bv*[height<=720]+ba/b[ext=mp4]/b")
                addOption("--merge-output-format", "mp4")
            } else {
                addOption("-f", "bestaudio/best")
            }
            addOption("-o", File(mediaDir, "downloaded.%(ext)s").absolutePath)
            addOption("--print", "before_dl:TITLE:%(title)s")
        }

        var title = "video"
        val pid = UUID.randomUUID().toString()
        activeProcessId = pid
        return try {
            val resp = YoutubeDL.getInstance().execute(request, pid) { progress, _, line ->
                if (line.startsWith("TITLE:")) {
                    val t = line.removePrefix("TITLE:").trim()
                    if (t.isNotEmpty()) title = t
                }
                val p = progress.coerceIn(0f, 100f)
                val msg = if (keepVideo) "Downloading video (${p.toInt()}%)" else "Downloading audio (${p.toInt()}%)"
                onProgress(p, msg)
            }
            resp.out?.lineSequence()?.forEach { line ->
                if (line.startsWith("TITLE:")) {
                    val t = line.removePrefix("TITLE:").trim()
                    if (t.isNotEmpty()) title = t
                }
            }
            val downloaded = mediaDir.listFiles()
                ?.firstOrNull { it.isFile && it.name.startsWith("downloaded.") && !it.name.endsWith(".part") }
                ?: error("Downloaded media file not found.")
            downloaded to title
        } finally {
            activeProcessId = null
        }
    }
}
