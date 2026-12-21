package com.echo.assistant.domain.parser

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

data class SupportedLanguage(
    val tag: String,
    val label: String,
    val mlKitCode: String
)

/**
 * On-device multilingual translator that converts spoken commands in other languages
 * to English before routing through Echo's command parser and skills.
 */
@Singleton
class MultilingualTranslator @Inject constructor() {

    val supportedLanguages: List<SupportedLanguage> = listOf(
        SupportedLanguage("en-US", "English (US)", TranslateLanguage.ENGLISH),
        SupportedLanguage("en-GB", "English (UK)", TranslateLanguage.ENGLISH),
        SupportedLanguage("es-ES", "Spanish", TranslateLanguage.SPANISH),
        SupportedLanguage("fr-FR", "French", TranslateLanguage.FRENCH),
        SupportedLanguage("de-DE", "German", TranslateLanguage.GERMAN),
        SupportedLanguage("pt-BR", "Portuguese", TranslateLanguage.PORTUGUESE),
        SupportedLanguage("it-IT", "Italian", TranslateLanguage.ITALIAN),
        SupportedLanguage("sw-KE", "Swahili", TranslateLanguage.SWAHILI),
        SupportedLanguage("ar-SA", "Arabic", TranslateLanguage.ARABIC),
        SupportedLanguage("hi-IN", "Hindi", TranslateLanguage.HINDI),
        SupportedLanguage("zh-CN", "Chinese", TranslateLanguage.CHINESE),
        SupportedLanguage("ja-JP", "Japanese", TranslateLanguage.JAPANESE),
        SupportedLanguage("ko-KR", "Korean", TranslateLanguage.KOREAN),
        SupportedLanguage("ru-RU", "Russian", TranslateLanguage.RUSSIAN),
        SupportedLanguage("tr-TR", "Turkish", TranslateLanguage.TURKISH)
    )

    private val nameToMlKit: Map<String, String> = mapOf(
        "english" to TranslateLanguage.ENGLISH,
        "spanish" to TranslateLanguage.SPANISH,
        "french" to TranslateLanguage.FRENCH,
        "german" to TranslateLanguage.GERMAN,
        "italian" to TranslateLanguage.ITALIAN,
        "portuguese" to TranslateLanguage.PORTUGUESE,
        "swahili" to TranslateLanguage.SWAHILI,
        "kiswahili" to TranslateLanguage.SWAHILI,
        "arabic" to TranslateLanguage.ARABIC,
        "hindi" to TranslateLanguage.HINDI,
        "japanese" to TranslateLanguage.JAPANESE,
        "korean" to TranslateLanguage.KOREAN,
        "chinese" to TranslateLanguage.CHINESE,
        "mandarin" to TranslateLanguage.CHINESE,
        "russian" to TranslateLanguage.RUSSIAN,
        "turkish" to TranslateLanguage.TURKISH,
        "dutch" to TranslateLanguage.DUTCH,
        "polish" to TranslateLanguage.POLISH
    )

    fun mlKitCodeForName(name: String): String? = nameToMlKit[name.trim().lowercase()]

    fun mlKitCodeForTag(tag: String): String? {
        val base = tag.substringBefore("-").lowercase()
        return TranslateLanguage.fromLanguageTag(base)
    }

    /**
     * Translates a non-English command into English so all device skills understand it.
     * Returns null if already English or if translation could not complete.
     */
    suspend fun translateToEnglish(rawText: String, languageTag: String): String? {
        val sourceCode = mlKitCodeForTag(languageTag) ?: return null
        if (sourceCode == TranslateLanguage.ENGLISH) {
            return quickOfflineNormalizeToEnglish(rawText)
        }

        val quick = quickOfflineNormalizeToEnglish(rawText)
        if (quick != null) return quick

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(TranslateLanguage.ENGLISH)
            .build()
        val translator = Translation.getClient(options)
        return runCatching {
            val conditions = DownloadConditions.Builder().build()
            translator.downloadModelIfNeeded(conditions).await()
            val translated = translator.translate(rawText).await().trim()
            translator.close()
            translated.takeIf { it.isNotBlank() && !it.equals(rawText.trim(), ignoreCase = true) }
        }.getOrElse {
            translator.close()
            null
        }
    }

    suspend fun translate(text: String, sourceCode: String, targetCode: String): Result<String> {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(targetCode)
            .build()
        val translator = Translation.getClient(options)
        return runCatching {
            val conditions = DownloadConditions.Builder().build()
            translator.downloadModelIfNeeded(conditions).await()
            val out = translator.translate(text).await().trim()
            translator.close()
            out
        }.onFailure {
            translator.close()
        }
    }

    /**
     * Instant zero-latency mapping for common command verbs in major languages
     * even before the 30 MB on-device ML Kit language pack finishes downloading.
     */
    private fun quickOfflineNormalizeToEnglish(raw: String): String? {
        val t = raw.trim()
        val lower = t.lowercase()
        val prefixes = listOf(
            // Spanish
            "llama a " to "call ",
            "llamar a " to "call ",
            "abre " to "open ",
            "abrir " to "open ",
            "pon una alarma" to "set an alarm",
            "toma una nota " to "take a note: ",
            "toma una nota:" to "take a note:",
            // French
            "appelle " to "call ",
            "appeler " to "call ",
            "ouvre " to "open ",
            "ouvrir " to "open ",
            "prends une note " to "take a note: ",
            // German
            "ruf " to "call ",
            "öffne " to "open ",
            "oeffne " to "open ",
            "mach eine notiz " to "take a note: ",
            // Portuguese
            "ligar para " to "call ",
            "liga para " to "call ",
            "abra " to "open ",
            // Italian
            "chiama " to "call ",
            "apri " to "open ",
            // Swahili
            "fungua " to "open ",
            "piga simu " to "call ",
            "piga " to "call ",
            "andika dokezo " to "take a note: ",
            "anza kuandika " to "start dictating "
        )
        for ((src, dst) in prefixes) {
            if (lower.startsWith(src)) {
                return dst + t.substring(src.length)
            }
        }
        return null
    }
}
