package com.findyourtrain.app.core.util

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

data class AppLocaleOption(
    val code: String,
    val nativeName: String,
    val englishName: String,
    val isRtl: Boolean = false
)

/**
 * In-app localization helper using AndroidX AppCompatDelegate.setApplicationLocales
 * for instant per-app language switching across all 22 supported locales without
 * requiring a device restart.
 */
object LocaleHelper {

    val SUPPORTED_LOCALES: List<AppLocaleOption> = listOf(
        AppLocaleOption("en-US", "English (US)", "English (US)"),
        AppLocaleOption("es-ES", "Español (España)", "Spanish (Spain)"),
        AppLocaleOption("pt-BR", "Português (Brasil)", "Portuguese (Brazil)"),
        AppLocaleOption("hi-IN", "हिन्दी (भारत)", "Hindi (India)"),
        AppLocaleOption("ar", "العربية", "Arabic", isRtl = true),
        AppLocaleOption("de-DE", "Deutsch", "German"),
        AppLocaleOption("fr-FR", "Français", "French"),
        AppLocaleOption("ja-JP", "日本語", "Japanese"),
        AppLocaleOption("ko-KR", "한국어", "Korean"),
        AppLocaleOption("it-IT", "Italiano", "Italian"),
        AppLocaleOption("id", "Bahasa Indonesia", "Indonesian"),
        AppLocaleOption("ru-RU", "Русский", "Russian"),
        AppLocaleOption("tr-TR", "Türkçe", "Turkish"),
        AppLocaleOption("vi", "Tiếng Việt", "Vietnamese"),
        AppLocaleOption("th", "ไทย", "Thai"),
        AppLocaleOption("zh-CN", "简体中文", "Chinese (Simplified)"),
        AppLocaleOption("nl-NL", "Nederlands", "Dutch"),
        AppLocaleOption("bn-BD", "বাংলা", "Bengali"),
        AppLocaleOption("te-IN", "తెలుగు", "Telugu"),
        AppLocaleOption("ta-IN", "தமிழ்", "Tamil"),
        AppLocaleOption("ml-IN", "മലയാളം", "Malayalam"),
        AppLocaleOption("kn-IN", "ಕನ್ನಡ", "Kannada")
    )

    fun applyLocale(localeCode: String) {
        val localeList = LocaleListCompat.forLanguageTags(localeCode)
        AppCompatDelegate.setApplicationLocales(localeList)
    }

    fun getCurrentLocaleCode(): String {
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        if (tags.isBlank()) return "en-US"
        return SUPPORTED_LOCALES.firstOrNull { it.code.equals(tags, ignoreCase = true) }?.code
            ?: tags.split(",").firstOrNull().orEmpty().ifBlank { "en-US" }
    }

    fun isRtlLocale(localeCode: String): Boolean =
        SUPPORTED_LOCALES.firstOrNull { it.code == localeCode }?.isRtl ?: false
}
