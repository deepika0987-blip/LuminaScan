package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AiProviderConfig
import com.example.domain.model.OcrEngineMode
import com.example.domain.model.ScriptPreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "luminascan_prefs")

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val ENGINE_MODE = stringPreferencesKey("engine_mode")
        val PROVIDER_NAME = stringPreferencesKey("provider_name")
        val ENDPOINT_URL = stringPreferencesKey("endpoint_url")
        val API_KEY = stringPreferencesKey("api_key")
        val MODEL_ID = stringPreferencesKey("model_id")
        val ASK_BEFORE_UPLOAD = booleanPreferencesKey("ask_before_upload")
        val CLOUD_COMPARE_ENABLED = booleanPreferencesKey("cloud_compare_enabled")
        val PREFER_ONLINE_VOICE = booleanPreferencesKey("prefer_online_voice")
        val SCRIPT_PREF = stringPreferencesKey("script_pref")
        val AUTO_DETECT_LANG = booleanPreferencesKey("auto_detect_lang")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOLUME = floatPreferencesKey("tts_volume")
        val PREFERRED_VOICE = stringPreferencesKey("preferred_voice")
        val PREFERRED_TTS_LANG = stringPreferencesKey("preferred_tts_lang")
    }

    val configFlow: Flow<AiProviderConfig> = context.dataStore.data.map { prefs ->
        val mode = prefs[Keys.ENGINE_MODE]?.let {
            runCatching { OcrEngineMode.valueOf(it) }.getOrNull()
        } ?: OcrEngineMode.AUTO
        val script = prefs[Keys.SCRIPT_PREF]?.let { code ->
            ScriptPreference.entries.firstOrNull { it.code == code }
        } ?: ScriptPreference.AUTO

        AiProviderConfig(
            engineMode = mode,
            providerName = prefs[Keys.PROVIDER_NAME] ?: "Offline Local Engine (No Cloud Key)",
            endpointUrl = prefs[Keys.ENDPOINT_URL] ?: "",
            apiKey = prefs[Keys.API_KEY] ?: "",
            modelId = prefs[Keys.MODEL_ID] ?: "",
            askPermissionBeforeUpload = prefs[Keys.ASK_BEFORE_UPLOAD] ?: true,
            cloudComparisonEnabled = prefs[Keys.CLOUD_COMPARE_ENABLED] ?: false,
            preferOnlineVoiceWhenAvailable = prefs[Keys.PREFER_ONLINE_VOICE] ?: true,
            scriptPreference = script,
            autoDetectLanguage = prefs[Keys.AUTO_DETECT_LANG] ?: true,
            ttsSpeed = prefs[Keys.TTS_SPEED] ?: 1.0f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
            ttsVolume = prefs[Keys.TTS_VOLUME] ?: 1.0f,
            preferredVoiceName = prefs[Keys.PREFERRED_VOICE] ?: "",
            preferredTtsLanguage = prefs[Keys.PREFERRED_TTS_LANG] ?: "auto"
        )
    }

    suspend fun updateConfig(transform: (AiProviderConfig) -> AiProviderConfig) {
        context.dataStore.edit { prefs ->
            val current = AiProviderConfig(
                engineMode = prefs[Keys.ENGINE_MODE]?.let { runCatching { OcrEngineMode.valueOf(it) }.getOrNull() } ?: OcrEngineMode.AUTO,
                providerName = prefs[Keys.PROVIDER_NAME] ?: "Offline Local Engine (No Cloud Key)",
                endpointUrl = prefs[Keys.ENDPOINT_URL] ?: "",
                apiKey = prefs[Keys.API_KEY] ?: "",
                modelId = prefs[Keys.MODEL_ID] ?: "",
                askPermissionBeforeUpload = prefs[Keys.ASK_BEFORE_UPLOAD] ?: true,
                cloudComparisonEnabled = prefs[Keys.CLOUD_COMPARE_ENABLED] ?: false,
                preferOnlineVoiceWhenAvailable = prefs[Keys.PREFER_ONLINE_VOICE] ?: true,
                scriptPreference = prefs[Keys.SCRIPT_PREF]?.let { code -> ScriptPreference.entries.firstOrNull { it.code == code } } ?: ScriptPreference.AUTO,
                autoDetectLanguage = prefs[Keys.AUTO_DETECT_LANG] ?: true,
                ttsSpeed = prefs[Keys.TTS_SPEED] ?: 1.0f,
                ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
                ttsVolume = prefs[Keys.TTS_VOLUME] ?: 1.0f,
                preferredVoiceName = prefs[Keys.PREFERRED_VOICE] ?: "",
                preferredTtsLanguage = prefs[Keys.PREFERRED_TTS_LANG] ?: "auto"
            )
            val updated = transform(current)
            prefs[Keys.ENGINE_MODE] = updated.engineMode.name
            prefs[Keys.PROVIDER_NAME] = updated.providerName
            prefs[Keys.ENDPOINT_URL] = updated.endpointUrl
            prefs[Keys.API_KEY] = updated.apiKey
            prefs[Keys.MODEL_ID] = updated.modelId
            prefs[Keys.ASK_BEFORE_UPLOAD] = updated.askPermissionBeforeUpload
            prefs[Keys.CLOUD_COMPARE_ENABLED] = updated.cloudComparisonEnabled
            prefs[Keys.PREFER_ONLINE_VOICE] = updated.preferOnlineVoiceWhenAvailable
            prefs[Keys.SCRIPT_PREF] = updated.scriptPreference.code
            prefs[Keys.AUTO_DETECT_LANG] = updated.autoDetectLanguage
            prefs[Keys.TTS_SPEED] = updated.ttsSpeed
            prefs[Keys.TTS_PITCH] = updated.ttsPitch
            prefs[Keys.TTS_VOLUME] = updated.ttsVolume
            prefs[Keys.PREFERRED_VOICE] = updated.preferredVoiceName
            prefs[Keys.PREFERRED_TTS_LANG] = updated.preferredTtsLanguage
        }
    }
}
