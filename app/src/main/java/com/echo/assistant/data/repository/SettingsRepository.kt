package com.echo.assistant.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.echoDataStore: DataStore<Preferences> by preferencesDataStore(name = "echo_settings")

enum class ThemePreference {
    SYSTEM, DARK, LIGHT
}

data class EchoSettings(
    val assistantName: String = "Echo",
    val userName: String = "Friend",
    val onboardingCompleted: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val startOnBoot: Boolean = true,
    val ownerVoiceOnly: Boolean = true,
    val ownerVoiceEnrolled: Boolean = false,
    val batteryFriendlyWakeWord: Boolean = true,
    val nowBarEnabled: Boolean = false,
    val accentColorHex: String = "#7C3AED",
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVoiceName: String = "",
    val languageTag: String = "en-US",
    val autoTranslateCommands: Boolean = true,
    val smartModeEnabled: Boolean = false,
    val smartApiKey: String = "",
    val smartApiEndpoint: String = "https://generativelanguage.googleapis.com/v1beta/models",
    val smartModel: String = "gemini-2.5-flash",
    val homeAddress: String = "",
    val themePreference: ThemePreference = ThemePreference.DARK,
    val highContrastMode: Boolean = false,
    val soundFeedbackEnabled: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true
)

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val ASSISTANT_NAME = stringPreferencesKey("assistant_name")
        val USER_NAME = stringPreferencesKey("user_name")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val START_ON_BOOT = booleanPreferencesKey("start_on_boot")
        val OWNER_VOICE_ONLY = booleanPreferencesKey("owner_voice_only")
        val OWNER_VOICE_ENROLLED = booleanPreferencesKey("owner_voice_enrolled")
        val BATTERY_FRIENDLY_WAKE = booleanPreferencesKey("battery_friendly_wake")
        val NOW_BAR_ENABLED = booleanPreferencesKey("now_bar_enabled")
        val ACCENT_COLOR_HEX = stringPreferencesKey("accent_color_hex")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOICE_NAME = stringPreferencesKey("tts_voice_name")
        val LANGUAGE_TAG = stringPreferencesKey("language_tag")
        val AUTO_TRANSLATE_COMMANDS = booleanPreferencesKey("auto_translate_commands")
        val SMART_MODE_ENABLED = booleanPreferencesKey("smart_mode_enabled")
        val SMART_API_KEY = stringPreferencesKey("smart_api_key")
        val SMART_API_ENDPOINT = stringPreferencesKey("smart_api_endpoint")
        val SMART_MODEL = stringPreferencesKey("smart_model")
        val HOME_ADDRESS = stringPreferencesKey("home_address")
        val THEME_PREF = stringPreferencesKey("theme_pref")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val SOUND_FEEDBACK = booleanPreferencesKey("sound_feedback")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
    }

    private fun readFromPrefs(prefs: Preferences): EchoSettings = EchoSettings(
        assistantName = prefs[Keys.ASSISTANT_NAME] ?: "Echo",
        userName = prefs[Keys.USER_NAME] ?: "Friend",
        onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
        wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
        startOnBoot = prefs[Keys.START_ON_BOOT] ?: true,
        ownerVoiceOnly = prefs[Keys.OWNER_VOICE_ONLY] ?: true,
        ownerVoiceEnrolled = prefs[Keys.OWNER_VOICE_ENROLLED] ?: false,
        batteryFriendlyWakeWord = prefs[Keys.BATTERY_FRIENDLY_WAKE] ?: true,
        nowBarEnabled = prefs[Keys.NOW_BAR_ENABLED] ?: false,
        accentColorHex = prefs[Keys.ACCENT_COLOR_HEX] ?: "#7C3AED",
        ttsSpeed = prefs[Keys.TTS_SPEED] ?: 1.0f,
        ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
        ttsVoiceName = prefs[Keys.TTS_VOICE_NAME] ?: "",
        languageTag = prefs[Keys.LANGUAGE_TAG] ?: "en-US",
        autoTranslateCommands = prefs[Keys.AUTO_TRANSLATE_COMMANDS] ?: true,
        smartModeEnabled = prefs[Keys.SMART_MODE_ENABLED] ?: false,
        smartApiKey = prefs[Keys.SMART_API_KEY] ?: "",
        smartApiEndpoint = prefs[Keys.SMART_API_ENDPOINT]
            ?: "https://generativelanguage.googleapis.com/v1beta/models",
        smartModel = prefs[Keys.SMART_MODEL] ?: "gemini-2.5-flash",
        homeAddress = prefs[Keys.HOME_ADDRESS] ?: "",
        themePreference = runCatching {
            ThemePreference.valueOf(prefs[Keys.THEME_PREF] ?: ThemePreference.DARK.name)
        }.getOrDefault(ThemePreference.DARK),
        highContrastMode = prefs[Keys.HIGH_CONTRAST] ?: false,
        soundFeedbackEnabled = prefs[Keys.SOUND_FEEDBACK] ?: true,
        hapticFeedbackEnabled = prefs[Keys.HAPTIC_FEEDBACK] ?: true
    )

    val settingsFlow: Flow<EchoSettings> = context.echoDataStore.data.map(::readFromPrefs)

    suspend fun update(transform: (EchoSettings) -> EchoSettings) {
        context.echoDataStore.edit { prefs ->
            val updated = transform(readFromPrefs(prefs))
            prefs[Keys.ASSISTANT_NAME] = updated.assistantName.ifBlank { "Echo" }
            prefs[Keys.USER_NAME] = updated.userName.ifBlank { "Friend" }
            prefs[Keys.ONBOARDING_COMPLETED] = updated.onboardingCompleted
            prefs[Keys.WAKE_WORD_ENABLED] = updated.wakeWordEnabled
            prefs[Keys.START_ON_BOOT] = updated.startOnBoot
            prefs[Keys.OWNER_VOICE_ONLY] = updated.ownerVoiceOnly
            prefs[Keys.OWNER_VOICE_ENROLLED] = updated.ownerVoiceEnrolled
            prefs[Keys.BATTERY_FRIENDLY_WAKE] = updated.batteryFriendlyWakeWord
            prefs[Keys.NOW_BAR_ENABLED] = updated.nowBarEnabled
            prefs[Keys.ACCENT_COLOR_HEX] = updated.accentColorHex
            prefs[Keys.TTS_SPEED] = updated.ttsSpeed
            prefs[Keys.TTS_PITCH] = updated.ttsPitch
            prefs[Keys.TTS_VOICE_NAME] = updated.ttsVoiceName
            prefs[Keys.LANGUAGE_TAG] = updated.languageTag
            prefs[Keys.AUTO_TRANSLATE_COMMANDS] = updated.autoTranslateCommands
            prefs[Keys.SMART_MODE_ENABLED] = updated.smartModeEnabled
            prefs[Keys.SMART_API_KEY] = updated.smartApiKey
            prefs[Keys.SMART_API_ENDPOINT] = updated.smartApiEndpoint
            prefs[Keys.SMART_MODEL] = updated.smartModel
            prefs[Keys.HOME_ADDRESS] = updated.homeAddress
            prefs[Keys.THEME_PREF] = updated.themePreference.name
            prefs[Keys.HIGH_CONTRAST] = updated.highContrastMode
            prefs[Keys.SOUND_FEEDBACK] = updated.soundFeedbackEnabled
            prefs[Keys.HAPTIC_FEEDBACK] = updated.hapticFeedbackEnabled
        }
    }
}
