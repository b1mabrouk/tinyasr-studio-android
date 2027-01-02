package com.tinyasr.studio

import android.content.Context

class PrefsStore(context: Context) {
    private val sp = context.getSharedPreferences("tinyasr_prefs", Context.MODE_PRIVATE)

    fun load(): AppPrefs {
        val defThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        return AppPrefs(
            uiLang = sp.getString("ui_lang", "ar") ?: "ar",
            asrLang = sp.getString("asr_lang", "auto") ?: "auto",
            beam = sp.getInt("beam", 4),
            threads = sp.getInt("threads", defThreads),
            smartMerge = sp.getBoolean("smart_merge", true),
            hotwords = sp.getString("hotwords", "") ?: "",
            downloadVideo = sp.getBoolean("download_video", true),
            translateEngine = sp.getString("translate_engine", "google") ?: "google",
            translateLang = sp.getString("translate_lang", "ar") ?: "ar",
            autoTranslate = sp.getBoolean("auto_translate", false),
            autoUpdate = sp.getBoolean("auto_update", true),
            aiProvider = sp.getString("ai_provider", "gemini") ?: "gemini",
            aiBaseUrl = sp.getString("ai_base_url", "https://generativelanguage.googleapis.com/v1beta/openai")
                ?: "https://generativelanguage.googleapis.com/v1beta/openai",
            aiModel = sp.getString("ai_model", "gemini-2.5-flash") ?: "gemini-2.5-flash",
            aiApiKey = sp.getString("ai_api_key", "") ?: "",
            aiContext = sp.getString("ai_context", "") ?: "",
            lastProjectId = sp.getString("last_project_id", "") ?: "",
            subFontKey = sp.getString("sub_font_key", "default") ?: "default",
            subBold = sp.getBoolean("sub_bold", true),
            subColorHex = sp.getString("sub_color_hex", "#FFFFFF") ?: "#FFFFFF",
            subBgOpacity = sp.getFloat("sub_bg_opacity", 0.62f)
        )
    }

    fun save(p: AppPrefs) {
        sp.edit()
            .putString("ui_lang", p.uiLang)
            .putString("asr_lang", p.asrLang)
            .putInt("beam", p.beam)
            .putInt("threads", p.threads)
            .putBoolean("smart_merge", p.smartMerge)
            .putString("hotwords", p.hotwords)
            .putBoolean("download_video", p.downloadVideo)
            .putString("translate_engine", p.translateEngine)
            .putString("translate_lang", p.translateLang)
            .putBoolean("auto_translate", p.autoTranslate)
            .putBoolean("auto_update", p.autoUpdate)
            .putString("ai_provider", p.aiProvider)
            .putString("ai_base_url", p.aiBaseUrl)
            .putString("ai_model", p.aiModel)
            .putString("ai_api_key", p.aiApiKey)
            .putString("ai_context", p.aiContext)
            .putString("last_project_id", p.lastProjectId)
            .putString("sub_font_key", p.subFontKey)
            .putBoolean("sub_bold", p.subBold)
            .putString("sub_color_hex", p.subColorHex)
            .putFloat("sub_bg_opacity", p.subBgOpacity)
            .apply()
    }
}
