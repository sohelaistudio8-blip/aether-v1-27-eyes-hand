package com.yasin.assistant.ui

import java.util.Locale

data class LangOption(val code: String, val nativeName: String, val englishName: String, val tag: String)

object Languages {
    val options = listOf(
        LangOption("bn", "বাংলা", "Bangla", "bn-BD"),
        LangOption("en", "English", "English", "en-US"),
        LangOption("hi", "हिन्दी", "Hindi", "hi-IN"),
        LangOption("ur", "اردو", "Urdu", "ur-PK"),
        LangOption("ar", "العربية", "Arabic", "ar-SA"),
        LangOption("es", "Español", "Spanish", "es-ES"),
        LangOption("fr", "Français", "French", "fr-FR"),
        LangOption("id", "Bahasa Indonesia", "Indonesian", "id-ID"),
        LangOption("zh", "中文", "Chinese", "zh-CN"),
        LangOption("ru", "Русский", "Russian", "ru-RU")
    )

    fun byCode(code: String): LangOption = options.firstOrNull { it.code == code } ?: options[1]

    fun tagFor(code: String): String = byCode(code).tag

    fun englishName(code: String): String = byCode(code).englishName

    fun isRtl(code: String): Boolean = code == "ur" || code == "ar"

    /** "system" gives Bangla on a Bangla phone, English otherwise. */
    fun resolve(setting: String): String = when (setting) {
        "system" -> if (Locale.getDefault().language == "bn") "bn" else "en"
        else -> if (options.any { it.code == setting }) setting else "en"
    }
}
