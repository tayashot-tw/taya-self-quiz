package com.examlens.app.data.prefs

import android.content.Context
import com.examlens.app.data.model.AiProvider
import com.examlens.app.data.model.RecognitionMode

data class AiSettings(
    val provider: AiProvider = AiProvider.OFFLINE,
    val apiKey: String = "",
    val modelName: String = "",
    val baseUrl: String = "",
    val accountLabel: String = "",
    val mode: RecognitionMode = RecognitionMode.restore(null, provider)
) {
    val hasCloudAccount get() = provider != AiProvider.OFFLINE && apiKey.isNotBlank()
    val isCloudEnabled get() = mode == RecognitionMode.CLOUD && hasCloudAccount
    val localModel get() = mode.model

    val effectiveModel: String
        get() = modelName.ifBlank { provider.defaultModel }

    val effectiveBaseUrl: String
        get() = baseUrl.ifBlank { provider.defaultBaseUrl }.trimEnd('/')
}

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("examlens_prefs", Context.MODE_PRIVATE)

    fun loadAiSettings(): AiSettings {
        val providerName = prefs.getString(KEY_PROVIDER, AiProvider.OFFLINE.name) ?: AiProvider.OFFLINE.name
        val provider = runCatching { AiProvider.valueOf(providerName) }.getOrDefault(AiProvider.OFFLINE)
        val savedModel = prefs.getString(KEY_MODEL, "") ?: ""
        // Auto-migrate deprecated Gemini 2.x model IDs to latest supported Gemini 3.5
        val migratedModel = if (provider == AiProvider.GEMINI &&
            (savedModel == "gemini-2.5-flash" || savedModel == "gemini-2.0-flash" || savedModel == "gemini-1.5-flash")
        ) {
            AiProvider.GEMINI.defaultModel
        } else {
            savedModel
        }
        return AiSettings(
            provider = provider,
            apiKey = prefs.getString(KEY_API_KEY, "") ?: "",
            modelName = migratedModel,
            baseUrl = prefs.getString(KEY_BASE_URL, "") ?: "",
            accountLabel = prefs.getString(KEY_ACCOUNT_LABEL, "") ?: "",
            mode = RecognitionMode.restore(prefs.getString(KEY_MODE, null), provider)
        )
    }

    fun saveAiSettings(settings: AiSettings) {
        prefs.edit()
            .putString(KEY_PROVIDER, settings.provider.name)
            .putString(KEY_MODE, settings.mode.name)
            .putString(KEY_API_KEY, settings.apiKey.trim())
            .putString(KEY_MODEL, settings.modelName.trim())
            .putString(KEY_BASE_URL, settings.baseUrl.trim())
            .putString(KEY_ACCOUNT_LABEL, settings.accountLabel.trim())
            .apply()
    }

    fun clearAiAccount(): AiSettings {
        val offline = AiSettings(provider = AiProvider.OFFLINE)
        saveAiSettings(offline)
        return offline
    }

    fun isAutoAdvanceEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_ADVANCE, true)

    fun setAutoAdvanceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_ADVANCE, enabled).apply()
    }

    companion object {
        private const val KEY_PROVIDER = "ai_provider"
        private const val KEY_MODE = "ai_recognition_mode"
        private const val KEY_API_KEY = "ai_api_key"
        private const val KEY_MODEL = "ai_model"
        private const val KEY_BASE_URL = "ai_base_url"
        private const val KEY_ACCOUNT_LABEL = "ai_account_label"
        private const val KEY_AUTO_ADVANCE = "auto_advance_next"
    }
}
