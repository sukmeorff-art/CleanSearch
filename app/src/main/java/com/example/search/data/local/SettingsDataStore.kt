package com.example.search.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.search.engine.NoiseShieldMode
import com.example.search.engine.RankingConfig
import com.example.search.engine.SafeSearchLevel
import com.example.search.engine.SearchLanguage
import com.example.search.engine.TimeRange
import com.example.search.extraction.ExtractionConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.cleanSearchDataStore by preferencesDataStore(name = "cleansearch_settings")

data class ProxyConfig(
    val enabled: Boolean = false,
    val type: String = "SOCKS", // "SOCKS" or "HTTP"
    val host: String = "127.0.0.1",
    val port: Int = 9050 // Default Orbot / Tor SOCKS5 port
) {
    val isValid: Boolean
        get() = enabled && host.isNotBlank() && port in 1..65535
}

data class UserSettings(
    val instanceUrl: String = DEFAULT_INSTANCE_URL,
    val fallbackInstances: String = "",
    val timeRange: TimeRange = TimeRange.ANY,
    val language: SearchLanguage = SearchLanguage.AUTO,
    val safeSearch: SafeSearchLevel = SafeSearchLevel.OFF,
    val isDarkTheme: Boolean = true,
    val rankingConfig: RankingConfig = RankingConfig(),
    val extractionConfig: ExtractionConfig = ExtractionConfig(),
    val noiseShieldMode: NoiseShieldMode = NoiseShieldMode.STRIP_SPONSORED,
    // Persistent TTS preferences
    val ttsVoiceId: String = "",
    val ttsRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsExportFormat: String = "M4A", // "M4A" or "WAV"
    val ttsSleepTimerMinutes: Int = 0,
    val ttsResumePositions: Map<String, Int> = emptyMap(),
    // Custom operator profiles JSON array
    val savedOperatorProfilesJson: String = "",
    // Optional SOCKS5 / Tor / HTTP proxy
    val proxyConfig: ProxyConfig = ProxyConfig()
) {
    fun parsedFallbackUrls(): List<String> = fallbackInstances
        .split(',', '\n', ';')
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()

    companion object {
        const val DEFAULT_INSTANCE_URL = "http://127.0.0.1:8080"
    }
}

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val INSTANCE_URL = stringPreferencesKey("instance_url")
        val FALLBACK_INSTANCES = stringPreferencesKey("fallback_instances")
        val TIME_RANGE = stringPreferencesKey("time_range")
        val LANGUAGE = stringPreferencesKey("language")
        val SAFE_SEARCH = intPreferencesKey("safe_search")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val BM25F_WEIGHT = floatPreferencesKey("bm25f_weight")
        val RRF_WEIGHT = floatPreferencesKey("rrf_weight")
        val COVERAGE_BOOST = floatPreferencesKey("coverage_boost")
        val PROXIMITY_WEIGHT = floatPreferencesKey("proximity_weight")
        val PHRASE_BOOST = floatPreferencesKey("phrase_boost")
        val DIVERSITY_PENALTY = floatPreferencesKey("diversity_penalty")
        val SHINGLE_THRESHOLD = floatPreferencesKey("shingle_threshold")
        val FRESHNESS_WEIGHT = floatPreferencesKey("freshness_weight")
        val ENABLE_FUZZY = booleanPreferencesKey("enable_fuzzy")
        val HMM_LM_WEIGHT = floatPreferencesKey("hmm_lm_weight")
        val HYBRID_NGRAM_WEIGHT = floatPreferencesKey("hybrid_ngram_weight")
        val INQUERY_BELIEF_WEIGHT = floatPreferencesKey("inquery_belief_weight")
        val TWO_STAGE_PRF_WEIGHT = floatPreferencesKey("two_stage_prf_weight")
        val SPREADING_ACTIVATION_WEIGHT = floatPreferencesKey("spreading_activation_weight")
        val ENABLE_PHONETIC = booleanPreferencesKey("enable_phonetic")
        val PHONETIC_WEIGHT = floatPreferencesKey("phonetic_weight")
        val MAX_SUMMARY_SENTENCES = intPreferencesKey("max_summary_sentences")
        val TEXTRANK_WINDOW = intPreferencesKey("textrank_window")
        val CLUSTER_THRESHOLD = floatPreferencesKey("cluster_threshold")
        val AUTO_EXPAND_EXTRACTION = booleanPreferencesKey("auto_expand_extraction")
        val NOISE_SHIELD_MODE = stringPreferencesKey("noise_shield_mode")
        // TTS preferences
        val TTS_VOICE_ID = stringPreferencesKey("tts_voice_id")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_EXPORT_FORMAT = stringPreferencesKey("tts_export_format")
        val TTS_SLEEP_TIMER_MINUTES = intPreferencesKey("tts_sleep_timer_minutes")
        val TTS_RESUME_POSITIONS_JSON = stringPreferencesKey("tts_resume_positions_json")
        // Operator profiles
        val SAVED_OPERATOR_PROFILES_JSON = stringPreferencesKey("saved_operator_profiles_json")
        // Proxy settings
        val PROXY_ENABLED = booleanPreferencesKey("proxy_enabled")
        val PROXY_TYPE = stringPreferencesKey("proxy_type")
        val PROXY_HOST = stringPreferencesKey("proxy_host")
        val PROXY_PORT = intPreferencesKey("proxy_port")
    }

    val settingsFlow: Flow<UserSettings> = context.cleanSearchDataStore.data.map { prefs ->
        val defaults = RankingConfig()
        val extDefaults = ExtractionConfig()
        UserSettings(
            instanceUrl = prefs[Keys.INSTANCE_URL] ?: UserSettings.DEFAULT_INSTANCE_URL,
            fallbackInstances = prefs[Keys.FALLBACK_INSTANCES] ?: "",
            timeRange = TimeRange.entries.firstOrNull { it.name == prefs[Keys.TIME_RANGE] } ?: TimeRange.ANY,
            language = SearchLanguage.entries.firstOrNull { it.name == prefs[Keys.LANGUAGE] } ?: SearchLanguage.AUTO,
            safeSearch = SafeSearchLevel.entries.firstOrNull { it.paramValue == prefs[Keys.SAFE_SEARCH] } ?: SafeSearchLevel.OFF,
            isDarkTheme = prefs[Keys.DARK_THEME] ?: true,
            rankingConfig = RankingConfig(
                bm25fWeight = prefs[Keys.BM25F_WEIGHT] ?: defaults.bm25fWeight,
                rrfWeight = prefs[Keys.RRF_WEIGHT] ?: defaults.rrfWeight,
                coverageBoost = prefs[Keys.COVERAGE_BOOST] ?: defaults.coverageBoost,
                proximityWeight = prefs[Keys.PROXIMITY_WEIGHT] ?: defaults.proximityWeight,
                phraseBoost = prefs[Keys.PHRASE_BOOST] ?: defaults.phraseBoost,
                diversityPenalty = prefs[Keys.DIVERSITY_PENALTY] ?: defaults.diversityPenalty,
                shingleThreshold = prefs[Keys.SHINGLE_THRESHOLD] ?: defaults.shingleThreshold,
                freshnessWeight = prefs[Keys.FRESHNESS_WEIGHT] ?: defaults.freshnessWeight,
                enableFuzzyMatching = prefs[Keys.ENABLE_FUZZY] ?: defaults.enableFuzzyMatching,
                hmmLanguageModelWeight = prefs[Keys.HMM_LM_WEIGHT] ?: defaults.hmmLanguageModelWeight,
                hybridNgramWeight = prefs[Keys.HYBRID_NGRAM_WEIGHT] ?: defaults.hybridNgramWeight,
                inqueryBeliefWeight = prefs[Keys.INQUERY_BELIEF_WEIGHT] ?: defaults.inqueryBeliefWeight,
                twoStagePrfWeight = prefs[Keys.TWO_STAGE_PRF_WEIGHT] ?: defaults.twoStagePrfWeight,
                spreadingActivationWeight = prefs[Keys.SPREADING_ACTIVATION_WEIGHT] ?: defaults.spreadingActivationWeight,
                enablePhoneticMode = prefs[Keys.ENABLE_PHONETIC] ?: defaults.enablePhoneticMode,
                phoneticResilienceWeight = prefs[Keys.PHONETIC_WEIGHT] ?: defaults.phoneticResilienceWeight
            ),
            extractionConfig = ExtractionConfig(
                maxSummarySentences = prefs[Keys.MAX_SUMMARY_SENTENCES] ?: extDefaults.maxSummarySentences,
                textRankWindowSize = prefs[Keys.TEXTRANK_WINDOW] ?: extDefaults.textRankWindowSize,
                clusterSimilarityThreshold = prefs[Keys.CLUSTER_THRESHOLD] ?: extDefaults.clusterSimilarityThreshold,
                autoExpandPanel = prefs[Keys.AUTO_EXPAND_EXTRACTION] ?: extDefaults.autoExpandPanel
            ),
            noiseShieldMode = NoiseShieldMode.entries
                .firstOrNull { it.name == prefs[Keys.NOISE_SHIELD_MODE] }
                ?: NoiseShieldMode.STRIP_SPONSORED,
            ttsVoiceId = prefs[Keys.TTS_VOICE_ID] ?: "",
            ttsRate = (prefs[Keys.TTS_RATE] ?: 1.0f).coerceIn(0.5f, 2.0f),
            ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.75f, 1.5f),
            ttsExportFormat = if (prefs[Keys.TTS_EXPORT_FORMAT] == "WAV") "WAV" else "M4A",
            ttsSleepTimerMinutes = (prefs[Keys.TTS_SLEEP_TIMER_MINUTES] ?: 0).coerceIn(0, 120),
            ttsResumePositions = decodeResumeMap(prefs[Keys.TTS_RESUME_POSITIONS_JSON]),
            savedOperatorProfilesJson = prefs[Keys.SAVED_OPERATOR_PROFILES_JSON] ?: "",
            proxyConfig = ProxyConfig(
                enabled = prefs[Keys.PROXY_ENABLED] ?: false,
                type = if (prefs[Keys.PROXY_TYPE] == "HTTP") "HTTP" else "SOCKS",
                host = prefs[Keys.PROXY_HOST] ?: "127.0.0.1",
                port = (prefs[Keys.PROXY_PORT] ?: 9050).coerceIn(1, 65535)
            )
        )
    }

    suspend fun updateInstanceUrl(url: String) {
        context.cleanSearchDataStore.edit { it[Keys.INSTANCE_URL] = url.trim() }
    }

    suspend fun updateFallbackInstances(urls: String) {
        context.cleanSearchDataStore.edit { it[Keys.FALLBACK_INSTANCES] = urls.trim() }
    }

    suspend fun updateTimeRange(range: TimeRange) {
        context.cleanSearchDataStore.edit { it[Keys.TIME_RANGE] = range.name }
    }

    suspend fun updateLanguage(language: SearchLanguage) {
        context.cleanSearchDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun updateSafeSearch(level: SafeSearchLevel) {
        context.cleanSearchDataStore.edit { it[Keys.SAFE_SEARCH] = level.paramValue }
    }

    suspend fun updateDarkTheme(isDark: Boolean) {
        context.cleanSearchDataStore.edit { it[Keys.DARK_THEME] = isDark }
    }

    suspend fun updateNoiseShieldMode(mode: NoiseShieldMode) {
        context.cleanSearchDataStore.edit { it[Keys.NOISE_SHIELD_MODE] = mode.name }
    }

    suspend fun updateTtsPreferences(
        voiceId: String? = null,
        rate: Float? = null,
        pitch: Float? = null,
        exportFormat: String? = null,
        sleepTimerMinutes: Int? = null
    ) {
        context.cleanSearchDataStore.edit { prefs ->
            if (voiceId != null) prefs[Keys.TTS_VOICE_ID] = voiceId
            if (rate != null) prefs[Keys.TTS_RATE] = rate.coerceIn(0.5f, 2.0f)
            if (pitch != null) prefs[Keys.TTS_PITCH] = pitch.coerceIn(0.75f, 1.5f)
            if (exportFormat != null) prefs[Keys.TTS_EXPORT_FORMAT] = if (exportFormat == "WAV") "WAV" else "M4A"
            if (sleepTimerMinutes != null) prefs[Keys.TTS_SLEEP_TIMER_MINUTES] = sleepTimerMinutes.coerceIn(0, 120)
        }
    }

    suspend fun updateTtsResumePosition(sourceKey: String, chunkIndex: Int) {
        if (sourceKey.isBlank()) return
        context.cleanSearchDataStore.edit { prefs ->
            val current = decodeResumeMap(prefs[Keys.TTS_RESUME_POSITIONS_JSON]).toMutableMap()
            if (chunkIndex <= 0) {
                current.remove(sourceKey)
            } else {
                current.remove(sourceKey)
                current[sourceKey] = chunkIndex
            }
            // Keep bounded to the 100 most recent documents
            while (current.size > 100) {
                val oldest = current.keys.firstOrNull() ?: break
                current.remove(oldest)
            }
            prefs[Keys.TTS_RESUME_POSITIONS_JSON] = encodeResumeMap(current)
        }
    }

    suspend fun updateSavedOperatorProfilesJson(json: String) {
        context.cleanSearchDataStore.edit { it[Keys.SAVED_OPERATOR_PROFILES_JSON] = json }
    }

    suspend fun updateProxyConfig(config: ProxyConfig) {
        context.cleanSearchDataStore.edit { prefs ->
            prefs[Keys.PROXY_ENABLED] = config.enabled
            prefs[Keys.PROXY_TYPE] = if (config.type == "HTTP") "HTTP" else "SOCKS"
            prefs[Keys.PROXY_HOST] = config.host.trim().ifBlank { "127.0.0.1" }
            prefs[Keys.PROXY_PORT] = config.port.coerceIn(1, 65535)
        }
    }

    suspend fun updateRankingConfig(config: RankingConfig) {
        context.cleanSearchDataStore.edit { prefs ->
            prefs[Keys.BM25F_WEIGHT] = config.bm25fWeight
            prefs[Keys.RRF_WEIGHT] = config.rrfWeight
            prefs[Keys.COVERAGE_BOOST] = config.coverageBoost
            prefs[Keys.PROXIMITY_WEIGHT] = config.proximityWeight
            prefs[Keys.PHRASE_BOOST] = config.phraseBoost
            prefs[Keys.DIVERSITY_PENALTY] = config.diversityPenalty
            prefs[Keys.SHINGLE_THRESHOLD] = config.shingleThreshold
            prefs[Keys.FRESHNESS_WEIGHT] = config.freshnessWeight
            prefs[Keys.ENABLE_FUZZY] = config.enableFuzzyMatching
            prefs[Keys.HMM_LM_WEIGHT] = config.hmmLanguageModelWeight
            prefs[Keys.HYBRID_NGRAM_WEIGHT] = config.hybridNgramWeight
            prefs[Keys.INQUERY_BELIEF_WEIGHT] = config.inqueryBeliefWeight
            prefs[Keys.TWO_STAGE_PRF_WEIGHT] = config.twoStagePrfWeight
            prefs[Keys.SPREADING_ACTIVATION_WEIGHT] = config.spreadingActivationWeight
            prefs[Keys.ENABLE_PHONETIC] = config.enablePhoneticMode
            prefs[Keys.PHONETIC_WEIGHT] = config.phoneticResilienceWeight
        }
    }

    suspend fun updateExtractionConfig(config: ExtractionConfig) {
        context.cleanSearchDataStore.edit { prefs ->
            prefs[Keys.MAX_SUMMARY_SENTENCES] = config.maxSummarySentences
            prefs[Keys.TEXTRANK_WINDOW] = config.textRankWindowSize
            prefs[Keys.CLUSTER_THRESHOLD] = config.clusterSimilarityThreshold
            prefs[Keys.AUTO_EXPAND_EXTRACTION] = config.autoExpandPanel
        }
    }

    suspend fun resetRankingDefaults() {
        updateRankingConfig(RankingConfig())
        updateExtractionConfig(ExtractionConfig())
    }

    private fun decodeResumeMap(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val idx = obj.optInt(key, 0)
                if (idx > 0) map[key] = idx
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun encodeResumeMap(map: Map<String, Int>): String {
        val obj = JSONObject()
        for ((k, v) in map) {
            obj.put(k, v)
        }
        return obj.toString()
    }
}
