package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ml.AntiSpoofConfig
import com.example.model.AmanSettings
import com.example.model.AppDesignDirection
import com.example.model.AppLanguage
import com.example.model.MicTestStatus
import com.example.model.SensitivityLevel
import com.example.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.amanDataStore: DataStore<Preferences> by preferencesDataStore(name = "aman_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DESIGN_DIRECTION = stringPreferencesKey("design_direction")
        val FAMILY_SAFE_WORD = stringPreferencesKey("family_safe_word")
        val SENSITIVITY = stringPreferencesKey("sensitivity")
        val LIVE_NOTES_ENABLED = booleanPreferencesKey("live_notes_enabled")
        val AI_CONSENT_GRANTED = booleanPreferencesKey("ai_consent_granted")
        val MIC_TEST_STATUS = stringPreferencesKey("mic_test_status")
        val FIRST_RUN_DISMISSED = booleanPreferencesKey("first_run_dismissed")
        val ANTI_SPOOF_THRESHOLD = stringPreferencesKey("anti_spoof_threshold")
        val KEYWORD_WATCH = booleanPreferencesKey("keyword_watch_enabled")
        val KEYWORDS = stringPreferencesKey("watched_keywords")
        val AI_CONTEXT = booleanPreferencesKey("ai_context_analysis_enabled")
        val GEMINI_KEY = stringPreferencesKey("gemini_api_key")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val PROFILE_NAME = stringPreferencesKey("profile_name")
        val PROFILE_PHONE = stringPreferencesKey("profile_phone")
        val PROFILE_BIRTH = stringPreferencesKey("profile_birth_date")
        val PROFILE_ID = stringPreferencesKey("profile_id")
    }

    val settingsFlow: Flow<AmanSettings> = context.amanDataStore.data.map { prefs ->
        val rawThr = prefs[Keys.ANTI_SPOOF_THRESHOLD]
        val parsedThr = rawThr?.takeIf { it.isNotBlank() }?.toFloatOrNull()
        AntiSpoofConfig.calibratedThreshold = parsedThr

        AmanSettings(
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE]),
            designDirection = AppDesignDirection.fromKey(prefs[Keys.DESIGN_DIRECTION]),
            familySafeWord = prefs[Keys.FAMILY_SAFE_WORD] ?: "",
            sensitivity = SensitivityLevel.fromKey(prefs[Keys.SENSITIVITY]),
            liveNotesEnabled = prefs[Keys.LIVE_NOTES_ENABLED] ?: true,
            aiConsentGranted = prefs[Keys.AI_CONSENT_GRANTED] ?: true,
            micTestStatus = MicTestStatus.fromKey(prefs[Keys.MIC_TEST_STATUS]),
            firstRunBannerDismissed = prefs[Keys.FIRST_RUN_DISMISSED] ?: false,
            antiSpoofThreshold = parsedThr,
            keywordWatchEnabled = prefs[Keys.KEYWORD_WATCH]
                ?: com.example.BuildConfig.GEMINI_API_KEY.isNotBlank(),
            keywords = prefs[Keys.KEYWORDS]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?: AmanSettings.DEFAULT_KEYWORDS,
            aiContextAnalysisEnabled = prefs[Keys.AI_CONTEXT]
                ?: com.example.BuildConfig.GEMINI_API_KEY.isNotBlank(),
            geminiApiKey = prefs[Keys.GEMINI_KEY]
                ?.takeIf { it.isNotBlank() }
                ?: com.example.BuildConfig.GEMINI_API_KEY,
            onboardingDone = prefs[Keys.ONBOARDING_DONE] ?: false,
            profileName = prefs[Keys.PROFILE_NAME] ?: "",
            profilePhone = prefs[Keys.PROFILE_PHONE] ?: "",
            profileBirthDate = prefs[Keys.PROFILE_BIRTH] ?: "",
            profileId = prefs[Keys.PROFILE_ID] ?: ""
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.amanDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        context.amanDataStore.edit { it[Keys.THEME_MODE] = themeMode.key }
    }

    suspend fun setDesignDirection(direction: AppDesignDirection) {
        context.amanDataStore.edit { it[Keys.DESIGN_DIRECTION] = direction.key }
    }

    suspend fun setFamilySafeWord(word: String) {
        context.amanDataStore.edit { it[Keys.FAMILY_SAFE_WORD] = word.trim() }
    }

    suspend fun setSensitivity(sensitivity: SensitivityLevel) {
        context.amanDataStore.edit { it[Keys.SENSITIVITY] = sensitivity.key }
    }

    suspend fun setLiveNotesEnabled(enabled: Boolean) {
        context.amanDataStore.edit { it[Keys.LIVE_NOTES_ENABLED] = enabled }
    }

    suspend fun setAiConsentGranted(granted: Boolean) {
        context.amanDataStore.edit { it[Keys.AI_CONSENT_GRANTED] = granted }
    }

    suspend fun setMicTestStatus(status: MicTestStatus) {
        context.amanDataStore.edit { it[Keys.MIC_TEST_STATUS] = status.key }
    }

    suspend fun setKeywordWatchEnabled(enabled: Boolean) {
        context.amanDataStore.edit { it[Keys.KEYWORD_WATCH] = enabled }
    }

    suspend fun setKeywords(keywords: List<String>) {
        val clean = keywords.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        context.amanDataStore.edit { it[Keys.KEYWORDS] = clean.joinToString(",") }
    }

    suspend fun setAiContextAnalysisEnabled(enabled: Boolean) {
        context.amanDataStore.edit { it[Keys.AI_CONTEXT] = enabled }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        context.amanDataStore.edit { it[Keys.ONBOARDING_DONE] = done }
    }

    suspend fun saveProfile(id: String, name: String, phone: String, birthDate: String) {
        context.amanDataStore.edit {
            it[Keys.PROFILE_ID] = id
            it[Keys.PROFILE_NAME] = name
            it[Keys.PROFILE_PHONE] = phone
            it[Keys.PROFILE_BIRTH] = birthDate
        }
    }

    suspend fun setGeminiApiKey(key: String) {
        context.amanDataStore.edit { it[Keys.GEMINI_KEY] = key.trim() }
    }

    suspend fun dismissFirstRunBanner() {
        context.amanDataStore.edit { it[Keys.FIRST_RUN_DISMISSED] = true }
    }

    suspend fun setAntiSpoofThreshold(threshold: Float?) {
        AntiSpoofConfig.calibratedThreshold = threshold
        context.amanDataStore.edit { prefs ->
            if (threshold == null) {
                prefs.remove(Keys.ANTI_SPOOF_THRESHOLD)
            } else {
                prefs[Keys.ANTI_SPOOF_THRESHOLD] = threshold.toString()
            }
        }
    }
}
