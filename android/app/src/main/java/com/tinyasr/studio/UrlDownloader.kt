package com.tinyasr.studio

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID

object UrlDownloader {
    private const val TAG = "UrlDownloader"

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

    private fun cleanYtDlpError(raw: String?): String {
        if (raw.isNullOrBlank()) return "URL download failed."
        val lines = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val lastErr = lines.lastOrNull { it.contains("ERROR:", ignoreCase = true) }
        if (lastErr != null) return lastErr
        val nonWarn = lines.lastOrNull { !it.startsWith("WARNING:", ignoreCase = true) }
        return nonWarn ?: lines.last()
    }

    private fun runOnce(
        context: Context,
        url: String,
        keepVideo: Boolean,
        useFallbackClient: Boolean,
        onProgress: (Float, String) -> Unit
    ): Pair<File, String> {
        val mediaDir = File(context.cacheDir, "media").apply {
            mkdirs()
            listFiles()?.filter { it.name.startsWith("downloaded") }?.forEach { it.delete() }
        }

        val stem = "downloaded_${System.currentTimeMillis()}"
        val qjsFile = File(context.applicationInfo.nativeLibraryDir, "libqjs.so")
        val request = YoutubeDLRequest(url.trim()).apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            if (qjsFile.exists()) {
                addOption("--js-runtimes", "quickjs:${qjsFile.absolutePath}")
                addOption("--remote-components", "ejs:github")
            }
            if (useFallbackClient) {
                addOption("--extractor-args", "youtube:player_client=android_vr,tv,web")
            }
            if (keepVideo) {
                addOption("-f", "bv*[height<=720][vcodec^=avc1]+ba[ext=m4a]/bv*[height<=720][vcodec^=vp9]+ba/bv*[height<=720][ext=mp4][vcodec!^=av01]+ba[ext=m4a]/bv*[height<=720]+ba/b[ext=mp4]/b")
                addOption("--merge-output-format", "mp4")
            } else {
                addOption("-f", "bestaudio/best")
            }
            addOption("-o", File(mediaDir, "$stem.%(ext)s").absolutePath)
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
                ?.firstOrNull { it.isFile && it.name.startsWith("$stem.") && !it.name.endsWith(".part") }
                ?: error("Downloaded media file not found.")
            downloaded to title
        } finally {
            activeProcessId = null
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

        TinyAsrApp.ensureYoutubeDlUpdated(context, force = false) { msg ->
            onProgress(4f, msg)
        }

        return try {
            runOnce(context, url, keepVideo, useFallbackClient = false, onProgress = onProgress)
        } catch (first: Throwable) {
            Log.e(TAG, "First yt-dlp attempt failed; forcing direct update & retry", first)
            TinyAsrApp.ensureYoutubeDlUpdated(context, force = true) { msg ->
                onProgress(6f, msg)
            }
            try {
                runOnce(context, url, keepVideo, useFallbackClient = true, onProgress = onProgress)
            } catch (second: Throwable) {
                Log.e(TAG, "Retry yt-dlp attempt failed", second)
                val cleanMsg = cleanYtDlpError(second.message ?: first.message)
                throw IllegalStateException(cleanMsg, second)
            }
        }
    }
}
