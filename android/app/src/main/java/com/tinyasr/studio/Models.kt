package com.tinyasr.studio

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Envelope<T>(
    val ok: Boolean,
    val data: T? = null,
    val error: String? = null
)

@Serializable
data class Cue(
    val id: Int,
    val start: Float,
    val end: Float,
    val text: String,
    val translation: String? = null
)

@Serializable
data class TranscribeStats(
    val title: String = "",
    @SerialName("source_path") val sourcePath: String? = null,
    @SerialName("media_path") val mediaPath: String? = null,
    @SerialName("audio_duration_s") val audioDurationS: Double = 0.0,
    @SerialName("load_time_s") val loadTimeS: Double = 0.0,
    @SerialName("decode_time_s") val decodeTimeS: Double = 0.0,
    @SerialName("realtime_factor") val realtimeFactor: Double = 0.0,
    @SerialName("detected_lang") val detectedLang: String = "auto",
    @SerialName("detected_prob") val detectedProb: Float? = null,
    @SerialName("cues_count") val cuesCount: Int = 0,
    @SerialName("words_count") val wordsCount: Int = 0,
    val threads: Int = 4,
    val beam: Int = 4,
    @SerialName("smart_merge") val smartMerge: Boolean = true
)

@Serializable
data class TranscribeOutput(
    val stats: TranscribeStats,
    val cues: List<Cue>
)

@Serializable
data class LangStatus(
    val code: String,
    @SerialName("label_en") val labelEn: String,
    @SerialName("label_ar") val labelAr: String,
    @SerialName("model_file") val modelFile: String,
    @SerialName("approx_mb") val approxMb: Int,
    val cached: Boolean
)

@Serializable
data class TranslateLangItem(
    val code: String,
    @SerialName("label_en") val labelEn: String,
    @SerialName("label_ar") val labelAr: String
)

@Serializable
data class TranslateOptions(
    val engine: String = "google",
    @SerialName("target_lang") val targetLang: String = "ar",
    @SerialName("ai_provider") val aiProvider: String = "gemini",
    @SerialName("ai_base_url") val aiBaseUrl: String = "https://generativelanguage.googleapis.com/v1beta/openai",
    @SerialName("ai_model") val aiModel: String = "gemini-2.5-flash",
    @SerialName("ai_api_key") val aiApiKey: String = "",
    @SerialName("ai_context") val aiContext: String = ""
)

@Serializable
data class TranslatePayload(
    val translations: List<String>,
    val route: String
)

data class AppPrefs(
    val uiLang: String = "ar",
    val asrLang: String = "auto",
    val beam: Int = 4,
    val threads: Int = 4,
    val smartMerge: Boolean = true,
    val hotwords: String = "",
    val downloadVideo: Boolean = true,
    val translateEngine: String = "google",
    val translateLang: String = "ar",
    val autoTranslate: Boolean = false,
    val aiProvider: String = "gemini",
    val aiBaseUrl: String = "https://generativelanguage.googleapis.com/v1beta/openai",
    val aiModel: String = "gemini-2.5-flash",
    val aiApiKey: String = "",
    val aiContext: String = ""
)

enum class SubDisplayMode { BOTH, TRANSLATED, ORIGINAL, OFF }

data class AiPreset(val id: String, val label: String, val url: String, val model: String, val isLocal: Boolean)

val AI_PRESETS = listOf(
    AiPreset("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash", false),
    AiPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", false),
    AiPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", false),
    AiPreset("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", false),
    AiPreset("ollama", "Ollama (Local)", "http://127.0.0.1:11434/v1", "qwen2.5:7b", true),
    AiPreset("lmstudio", "LM Studio (Local)", "http://127.0.0.1:1234/v1", "local-model", true),
    AiPreset("custom", "Custom", "", "", true)
)
