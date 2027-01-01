package com.tinyasr.studio

import android.app.Application
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class TinyAsrApp : Application() {
    companion object {
        private const val TAG = "TinyAsrApp"
        private val initLatch = CountDownLatch(1)
        private val ytReady = AtomicBoolean(false)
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
        }.start()
    }
}
