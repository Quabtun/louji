package com.quabtun.louji.data.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

private val Context.aiConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "louji_ai_config",
)

/**
 * Non-secret AI settings live in their own DataStore. The API key is stored separately by
 * [SecureKeyStore]; an empty [saveConfig] key means "keep the existing ciphertext".
 */
class AiConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val secureKeyStore = SecureKeyStore(appContext)

    /**
     * SharedPreferences (where the Keystore ciphertext lives) is not a Flow source. This counter
     * forces a config re-read after saving or clearing a key so `hasApiKey` never goes stale.
     */
    private val keyRevision = MutableStateFlow(0)

    val config: Flow<AiLlmConfig> = combine(
        appContext.aiConfigDataStore.data.catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        },
        keyRevision,
    ) { preferences, _ ->
        AiLlmConfig(
            enabled = preferences[ENABLED] ?: false,
            providerId = preferences[PROVIDER_ID] ?: AiProviderPreset.CUSTOM_ID,
            baseUrl = preferences[BASE_URL].orEmpty(),
            model = preferences[MODEL].orEmpty(),
            supportsVision = preferences[SUPPORTS_VISION] ?: false,
            hasApiKey = secureKeyStore.hasApiKey(),
            apiKeyHint = secureKeyStore.maskedHint(),
        )
    }.flowOn(Dispatchers.IO)

    suspend fun saveConfig(
        enabled: Boolean,
        providerId: String,
        baseUrl: String,
        model: String,
        supportsVision: Boolean,
        newApiKey: String?,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!newApiKey.isNullOrBlank()) {
                // Abort before touching the DataStore if encryption fails; the old ciphertext
                // remains intact and the UI surfaces an explicit error.
                secureKeyStore.saveApiKey(newApiKey).getOrThrow()
                keyRevision.update { it + 1 }
            }
            appContext.aiConfigDataStore.edit { preferences ->
                preferences[ENABLED] = enabled
                preferences[PROVIDER_ID] = providerId
                preferences[BASE_URL] = baseUrl.trim()
                preferences[MODEL] = model.trim()
                preferences[SUPPORTS_VISION] = supportsVision
            }
            Unit
        }
    }

    suspend fun setEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        appContext.aiConfigDataStore.edit { it[ENABLED] = enabled }
    }

    suspend fun clearApiKey() = withContext(Dispatchers.IO) {
        secureKeyStore.clearApiKey()
        keyRevision.update { it + 1 }
    }

    fun readApiKey(): String? = secureKeyStore.readApiKey()

    fun hasApiKey(): Boolean = secureKeyStore.hasApiKey()

    private companion object {
        val ENABLED = booleanPreferencesKey("enabled")
        val PROVIDER_ID = stringPreferencesKey("provider_id")
        val BASE_URL = stringPreferencesKey("base_url")
        val MODEL = stringPreferencesKey("model")
        val SUPPORTS_VISION = booleanPreferencesKey("supports_vision")
    }
}
