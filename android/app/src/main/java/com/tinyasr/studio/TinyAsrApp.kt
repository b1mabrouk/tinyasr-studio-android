package com.tinyasr.studio

import android.app.Application
import android.content.Context
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class TinyAsrApp : Application() {
    companion object {
        private const val TAG = "TinyAsrApp"
        private const val PREF_NAME = "tinyasr_ytdlp_prefs"
        private const val KEY_LAST_UPDATE_MS = "yt_dlp_direct_update_ms"
        private const val KEY_DIRECT_TAG = "yt_dlp_direct_tag"
        private const val UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val DIRECT_YTDLP_URL = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp"
        private const val MIN_VALID_YTDLP_BYTES = 1_000_000L

        private val initLatch = CountDownLatch(1)
        private val ytReady = AtomicBoolean(false)
        private val updateLock = Any()

        @Volatile
        var ytInitError: String? = null
            private set

        fun awaitYoutubeDlReady(timeoutSeconds: Long = 25): Boolean {
            try {
                initLatch.await(timeoutSeconds, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            return ytReady.get()
        }

        /**
         * Downloads the latest yt-dlp zipimport directly from GitHub releases (bypassing
         * api.github.com which hits unauthenticated 403 rate limits on mobile/shared IPs).
         */
        private fun directDownloadYtDlp(context: Context): Pair<String, Long> {
            var currentUrl = DIRECT_YTDLP_URL
            var resolvedTag = "latest"
            var conn: HttpURLConnection? = null
            for (hop in 0..5) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "TinyASR-Studio/0.2.2")
                }
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location") ?: error("Redirect without Location header")
                    val nextUrl = URL(URL(currentUrl), loc).toString()
                    val tagMatch = Regex("/releases/download/([^/]+)/").find(nextUrl)
                    if (tagMatch != null) resolvedTag = tagMatch.groupValues[1]
                    c.disconnect()
                    currentUrl = nextUrl
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    c.disconnect()
                    error("Direct yt-dlp download HTTP $code")
                }
                conn = c
                break
            }
            val activeConn = conn ?: error("Too many redirects downloading yt-dlp")
            val tmpFile = File(context.cacheDir, "yt-dlp.update.tmp")
            try {
                activeConn.inputStream.use { inp ->
                    FileOutputStream(tmpFile).use { out ->
                        inp.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
                val size = tmpFile.length()
                if (size < MIN_VALID_YTDLP_BYTES) {
                    error("Downloaded yt-dlp too small ($size bytes)")
                }
                val ytdlpDir = File(File(context.noBackupFilesDir, "youtubedl-android"), "yt-dlp")
                ytdlpDir.mkdirs()
                val targetBin = File(ytdlpDir, "yt-dlp")
                val backupBin = File(ytdlpDir, "yt-dlp.bak")
                if (backupBin.exists()) backupBin.delete()
                if (targetBin.exists()) targetBin.renameTo(backupBin)
                tmpFile.copyTo(targetBin, overwrite = true)
                targetBin.setExecutable(true, false)
                if (backupBin.exists()) backupBin.delete()
                return resolvedTag to targetBin.length()
            } finally {
                activeConn.disconnect()
                if (tmpFile.exists()) tmpFile.delete()
            }
        }

        fun ensureYoutubeDlUpdated(
            context: Context,
            force: Boolean = false,
            onStatus: (String) -> Unit = {}
        ) {
            if (!awaitYoutubeDlReady()) return
            synchronized(updateLock) {
                val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                val lastMs = sp.getLong(KEY_LAST_UPDATE_MS, 0L)
                val savedTag = sp.getString(KEY_DIRECT_TAG, "") ?: ""
                val now = System.currentTimeMillis()
                val needsUpdate = force || lastMs == 0L || (now - lastMs) > UPDATE_INTERVAL_MS || savedTag.isEmpty()
                if (!needsUpdate) return

                onStatus("Updating yt-dlp engine...")
                try {
                    val (tag, size) = directDownloadYtDlp(context)
                    sp.edit()
                        .putLong(KEY_LAST_UPDATE_MS, now)
                        .putString(KEY_DIRECT_TAG, tag)
                        .apply()
                    Log.i(TAG, "Direct yt-dlp update succeeded: tag=$tag size=$size bytes")
                    return
                } catch (e: Throwable) {
                    Log.w(TAG, "Direct yt-dlp update failed, falling back to library updater", e)
                }

                try {
                    val status = YoutubeDL.getInstance().updateYoutubeDL(
                        context,
                        YoutubeDL.UpdateChannel.STABLE
                    )
                    sp.edit().putLong(KEY_LAST_UPDATE_MS, now).apply()
                    Log.i(TAG, "Fallback yt-dlp update status=$status")
                } catch (e: Throwable) {
                    Log.e(TAG, "Fallback yt-dlp update failed", e)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Thread {
            try {
                YoutubeDL.getInstance().init(this)
                FFmpeg.getInstance().init(this)
                ytReady.set(true)
            } catch (e: Throwable) {
                ytInitError = e.message ?: e.javaClass.simpleName
                Log.e(TAG, "youtubedl-android init failed", e)
            } finally {
                initLatch.countDown()
            }
            if (ytReady.get()) {
                ensureYoutubeDlUpdated(this, force = false)
            }
        }.start()
    }
}
