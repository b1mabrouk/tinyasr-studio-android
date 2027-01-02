package com.tinyasr.studio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

object ProjectStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun projectsRoot(context: Context): File =
        File(context.filesDir, "projects").apply { mkdirs() }

    fun fontsDir(context: Context): File =
        File(context.filesDir, "fonts").apply { mkdirs() }

    fun newProjectId(): String = "proj_${System.currentTimeMillis()}"

    private fun cleanId(id: String): String =
        id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(80)

    private fun projectDir(context: Context, id: String): File =
        File(projectsRoot(context), cleanId(id))

    fun save(context: Context, proj: ProjectData): ProjectSummary? {
        val cid = cleanId(proj.id.ifBlank { newProjectId() })
        if (cid.isEmpty()) return null
        val now = System.currentTimeMillis()
        val fixed = proj.copy(
            id = cid,
            createdAt = if (proj.createdAt == 0L) now else proj.createdAt,
            updatedAt = now,
            name = proj.name.trim().ifEmpty {
                proj.stats?.title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: proj.mediaTitle.trim().takeIf { it.isNotEmpty() }
                    ?: proj.urlText.trim().takeIf { it.isNotEmpty() }
                    ?: "Untitled"
            }
        )
        return try {
            val dir = File(projectsRoot(context), cid).apply { mkdirs() }
            val tmp = File(dir, "project.json.tmp")
            val dst = File(dir, "project.json")
            tmp.writeText(json.encodeToString(fixed), Charsets.UTF_8)
            if (dst.exists()) dst.delete()
            tmp.renameTo(dst)
            summarize(fixed)
        } catch (e: Throwable) {
            Log.e("TinyAsrProj", "Save project failed", e)
            null
        }
    }

    fun load(context: Context, id: String): ProjectData? {
        val cid = cleanId(id)
        if (cid.isEmpty()) return null
        val file = File(projectDir(context, cid), "project.json")
        if (!file.isFile) return null
        return try {
            json.decodeFromString<ProjectData>(file.readText(Charsets.UTF_8))
        } catch (e: Throwable) {
            Log.e("TinyAsrProj", "Load project failed: $cid", e)
            null
        }
    }

    fun listSummaries(context: Context): List<ProjectSummary> {
        val root = projectsRoot(context)
        val dirs = root.listFiles()?.filter { it.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val f = File(dir, "project.json")
            if (!f.isFile) return@mapNotNull null
            try {
                summarize(json.decodeFromString<ProjectData>(f.readText(Charsets.UTF_8)))
            } catch (_: Throwable) {
                null
            }
        }.sortedByDescending { it.updatedAt }
    }

    fun delete(context: Context, id: String) {
        val cid = cleanId(id)
        if (cid.isEmpty()) return
        try {
            projectDir(context, cid).deleteRecursively()
        } catch (e: Throwable) {
            Log.w("TinyAsrProj", "Delete project failed: $cid", e)
        }
    }

    fun rename(context: Context, id: String, newName: String): ProjectSummary? {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return null
        val existing = load(context, id) ?: return null
        return save(context, existing.copy(name = trimmed))
    }

    fun copyTempMediaToProject(context: Context, projId: String, src: File): File {
        if (!src.isFile) return src
        val isInCache = try {
            src.canonicalPath.startsWith(context.cacheDir.canonicalPath)
        } catch (_: Throwable) {
            false
        }
        if (!isInCache) return src
        return try {
            val dir = projectDir(context, projId).apply { mkdirs() }
            val ext = src.extension.ifBlank { "mp4" }
            val dest = File(dir, "media.$ext")
            if (dest.absolutePath != src.absolutePath) {
                src.copyTo(dest, overwrite = true)
            }
            dest
        } catch (e: Throwable) {
            Log.w("TinyAsrProj", "Persist media failed", e)
            src
        }
    }

    fun summarize(p: ProjectData): ProjectSummary {
        val hasTr = p.cues.any { !it.translation.isNullOrBlank() }
        val hasMedia = !p.mediaPath.isNullOrBlank() && (
            p.mediaPath.startsWith("content://") ||
            (p.mediaPath.startsWith("file://") && (Uri.parse(p.mediaPath).path?.let { File(it).isFile } == true)) ||
            File(p.mediaPath).isFile
        )
        return ProjectSummary(
            id = p.id,
            name = p.name.ifBlank { p.stats?.title ?: "Untitled" },
            urlText = p.urlText,
            inputMode = p.inputMode,
            detectedLang = p.stats?.detectedLang ?: "",
            cuesCount = p.cues.size,
            hasTranslations = hasTr,
            hasMedia = hasMedia,
            updatedAt = p.updatedAt
        )
    }

    fun listFonts(context: Context): List<SubFontOption> {
        val out = mutableListOf(
            SubFontOption("default", "Default"),
            SubFontOption("sans", "Sans-Serif"),
            SubFontOption("serif", "Serif"),
            SubFontOption("monospace", "Monospace")
        )
        val dir = fontsDir(context)
        val custom = dir.listFiles()
            ?.filter { it.isFile && (it.extension.equals("ttf", true) || it.extension.equals("otf", true)) }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
        for (f in custom) {
            out.add(SubFontOption("file:${f.name}", f.nameWithoutExtension, f.absolutePath))
        }
        return out
    }

    fun importFontFromUri(context: Context, uri: Uri): SubFontOption? {
        return try {
            val rawName = context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                ?: uri.lastPathSegment
                ?: "custom_font.ttf"
            val ext = rawName.substringAfterLast('.', "ttf").lowercase()
            if (ext != "ttf" && ext != "otf") return null
            val safeBase = rawName.substringBeforeLast('.')
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .take(50)
                .ifBlank { "font_${System.currentTimeMillis()}" }
            val safeFile = "$safeBase.$ext"
            val dest = File(fontsDir(context), safeFile)
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            SubFontOption("file:$safeFile", safeBase, dest.absolutePath)
        } catch (e: Throwable) {
            Log.e("TinyAsrProj", "Font import failed", e)
            null
        }
    }
}
