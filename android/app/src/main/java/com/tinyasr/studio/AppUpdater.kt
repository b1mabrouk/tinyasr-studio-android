package com.tinyasr.studio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException

data class AppUpdateInfo(
    val tagName: String,
    val versionName: String,
    val apkUrl: String,
    val abi: String,
    val sizeBytes: Long,
    val releaseNotes: String,
    val releaseUrl: String
)

object AppUpdater {
    private const val TAG = "AppUpdater"
    private const val REPO = "b1mabrouk/tinyasr-studio-android"
    private const val LATEST_WEB_URL = "https://github.com/$REPO/releases/latest"
    private const val MIN_APK_BYTES = 10_000_000L

    private val SUPPORTED_TARGETS = listOf("x86_64", "arm64-v8a", "armeabi-v7a")
    private val json = Json { ignoreUnknownKeys = true }

    @Suppress("DEPRECATION")
    fun currentVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
                ?.takeIf { it.isNotBlank() } ?: "0.3.0"
        } catch (_: Throwable) {
            "0.3.0"
        }
    }

    fun detectPreferredAbi(): String {
        val abis = Build.SUPPORTED_ABIS ?: emptyArray()
        for (abi in abis) {
            if (abi in SUPPORTED_TARGETS) return abi
        }
        return "arm64-v8a"
    }

    fun compareSemver(remote: String, local: String): Int {
        fun parse(v: String): List<Int> {
            val cleaned = v.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            return cleaned.split('.').map { it.toIntOrNull() ?: 0 }
        }
        val r = parse(remote)
        val l = parse(local)
        val len = maxOf(r.size, l.size)
        for (i in 0 until len) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv.compareTo(lv)
        }
        return 0
    }

    fun cleanupOldApks(context: Context) {
        try {
            val dir = File(context.cacheDir, "updates")
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.delete() }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "cleanupOldApks failed", e)
        }
    }

    private fun resolveLatestTag(userAgent: String): String? {
        var currentUrl = LATEST_WEB_URL
        for (hop in 0..5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", userAgent)
            }
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    val nextUrl = URL(URL(currentUrl), loc).toString()
                    val m = Regex("/releases/tag/([^/?#]+)").find(nextUrl)
                    if (m != null) return m.groupValues[1]
                    currentUrl = nextUrl
                    continue
                }
                val m = Regex("/releases/tag/([^/?#]+)").find(currentUrl)
                return m?.groupValues?.get(1)
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun checkAssetReady(url: String, userAgent: String): Long? {
        var currentUrl = url
        for (hop in 0..5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "HEAD"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", userAgent)
            }
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    Log.i(TAG, "Asset not ready yet: HTTP $code for $url")
                    return null
                }
                val len = conn.contentLengthLong
                return if (len >= MIN_APK_BYTES) len else {
                    Log.i(TAG, "Asset too small or unknown length: $len bytes for $url")
                    null
                }
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun fetchReleaseNotesBestEffort(tagName: String, userAgent: String): String {
        return try {
            val conn = (URL("https://api.github.com/repos/$REPO/releases/tags/$tagName").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return ""
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val obj = json.parseToJsonElement(text).jsonObject
                obj["body"]?.jsonPrimitive?.content?.trim().orEmpty()
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
            ""
        }
    }

    fun checkForUpdate(context: Context): AppUpdateInfo? {
        val localVer = currentVersionName(context)
        val abi = detectPreferredAbi()
        val ua = "TinyASR-Studio/$localVer"
        val latestTag = resolveLatestTag(ua) ?: run {
            Log.w(TAG, "Could not resolve latest GitHub release tag")
            return null
        }
        if (compareSemver(latestTag, localVer) <= 0) {
            Log.i(TAG, "Up to date: local=$localVer remote=$latestTag abi=$abi")
            return null
        }
        val apkUrl = "https://github.com/$REPO/releases/download/$latestTag/TinyASR-Studio-Android-$abi.apk"
        val sizeBytes = checkAssetReady(apkUrl, ua) ?: return null
        val notes = fetchReleaseNotesBestEffort(latestTag, ua)
        Log.i(TAG, "Update available: local=$localVer remote=$latestTag abi=$abi size=$sizeBytes")
        return AppUpdateInfo(
            tagName = latestTag,
            versionName = latestTag.removePrefix("v").removePrefix("V"),
            apkUrl = apkUrl,
            abi = abi,
            sizeBytes = sizeBytes,
            releaseNotes = notes,
            releaseUrl = "https://github.com/$REPO/releases/tag/$latestTag"
        )
    }

    private fun openFollowingRedirects(url: String, userAgent: String): HttpURLConnection {
        var currentUrl = url
        for (hop in 0..6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 45_000
                setRequestProperty("User-Agent", userAgent)
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location") ?: run {
                    conn.disconnect()
                    error("Redirect without Location header")
                }
                conn.disconnect()
                currentUrl = URL(URL(currentUrl), loc).toString()
                continue
            }
            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                error("Download failed (HTTP $code)")
            }
            return conn
        }
        error("Too many redirects downloading update")
    }

    private fun hasZipMagic(file: File): Boolean {
        return try {
            if (file.length() < 4) return false
            val magic = ByteArray(4)
            RandomAccessFile(file, "r").use { it.readFully(magic) }
            magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte() &&
                magic[2] == 0x03.toByte() && magic[3] == 0x04.toByte()
        } catch (_: Throwable) {
            false
        }
    }

    fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        isCancelled: () -> Boolean,
        onProgress: (Float, Long, Long) -> Unit
    ): File {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val finalFile = File(updatesDir, "TinyASR-Studio-${info.tagName}-${info.abi}.apk")
        val partFile = File(updatesDir, "TinyASR-Studio-${info.tagName}-${info.abi}.apk.part")
        if (partFile.exists()) partFile.delete()

        val ua = "TinyASR-Studio/${currentVersionName(context)}"
        val conn = openFollowingRedirects(info.apkUrl, ua)
        try {
            val total = conn.contentLengthLong.let { if (it > 0L) it else info.sizeBytes }
            var downloaded = 0L
            var lastReportMs = 0L
            val buf = ByteArray(64 * 1024)
            conn.inputStream.use { inp ->
                FileOutputStream(partFile).use { out ->
                    while (true) {
                        if (isCancelled()) {
                            partFile.delete()
                            throw CancellationException("Update cancelled")
                        }
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 150L || (total > 0 && downloaded >= total)) {
                            lastReportMs = now
                            val pct = if (total > 0) (downloaded.toFloat() / total.toFloat()) * 100f else 0f
                            onProgress(pct.coerceIn(0f, 100f), downloaded, total)
                        }
                    }
                    out.flush()
                }
            }
            if (partFile.length() < MIN_APK_BYTES) {
                partFile.delete()
                error("Downloaded APK is incomplete (${partFile.length()} bytes)")
            }
            if (total > 0 && partFile.length() != total) {
                partFile.delete()
                error("Downloaded APK size mismatch (${partFile.length()} / $total)")
            }
            if (!hasZipMagic(partFile)) {
                partFile.delete()
                error("Downloaded file is not a valid APK archive")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            onProgress(100f, finalFile.length(), finalFile.length())
            return finalFile
        } finally {
            conn.disconnect()
        }
    }

    fun canInstallApks(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
