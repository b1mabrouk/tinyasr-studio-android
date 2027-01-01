package com.tinyasr.studio

object NativeBridge {
    init {
        System.loadLibrary("tinyasr_android")
    }

    interface ProgressCallback {
        fun onProgress(percent: Float, message: String)
    }

    external fun nativeCancel()

    external fun nativeLanguageCatalog(modelsDir: String): String

    external fun nativeTranslateCatalog(): String

    external fun nativeParseSubtitle(content: String, title: String): String

    external fun nativeFormatSubtitle(cuesJson: String, format: String, variant: String): String

    external fun nativeTranscribePcm(
        pcm: FloatArray,
        lang: String,
        beam: Int,
        threads: Int,
        hotwords: String,
        smartMerge: Boolean,
        modelsDir: String,
        title: String,
        mediaPath: String,
        callback: ProgressCallback
    ): String

    external fun nativeTranslateCues(
        cuesJson: String,
        srcLang: String,
        optionsJson: String,
        cacheDir: String,
        callback: ProgressCallback
    ): String
}
