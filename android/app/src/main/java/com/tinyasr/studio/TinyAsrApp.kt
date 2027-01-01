package com.tinyasr.studio

import android.app.Application
import android.content.Context
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class TinyAsrApp : Application() {
    companion object {
        private const val TAG = "TinyAsrApp"
        private const val PREF_NAME = "tinyasr_ytdlp_prefs"
        private const val KEY_LAST_UPDATE_MS = "yt_dlp_last_update_ms"
        private const val UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L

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

        fun ensureYoutubeDlUpdated(
            context: Context,
            force: Boolean = false,
            onStatus: (String) -> Unit = {}
        ) {
            if (!awaitYoutubeDlReady()) return
            synchronized(updateLock) {
                val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                val lastMs = sp.getLong(KEY_LAST_UPDATE_MS, 0L)
                val now = System.currentTimeMillis()
                val version = try {
                    YoutubeDL.getInstance().version(context) ?: ""
                } catch (_: Throwable) {
                    ""
                }
                val looksOld = version.isEmpty() || version.startsWith("2025.") || version.startsWith("2024.")
                val needsUpdate = force || lastMs == 0L || (now - lastMs) > UPDATE_INTERVAL_MS || looksOld
                if (!needsUpdate) return

                try {
                    onStatus("Updating yt-dlp engine...")
                    val status = YoutubeDL.getInstance().updateYoutubeDL(
                        context,
                        YoutubeDL.UpdateChannel.STABLE
                    )
                    sp.edit().putLong(KEY_LAST_UPDATE_MS, now).apply()
                    Log.i(TAG, "yt-dlp update status=$status (prev=$version)")
                } catch (e: Throwable) {
                    Log.e(TAG, "yt-dlp update failed", e)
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
