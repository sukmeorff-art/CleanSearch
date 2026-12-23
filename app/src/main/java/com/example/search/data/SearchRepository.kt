package com.example.search.data

import com.example.search.data.local.BlockedDomainEntity
import com.example.search.data.local.BookmarkEntity
import com.example.search.data.local.BoostedDomainEntity
import com.example.search.data.local.CleanSearchDao
import com.example.search.data.local.CleanSearchDatabase
import com.example.search.data.local.HistoryEntity
import com.example.search.data.local.ProxyConfig
import com.example.search.data.local.SavedExtractionEntity
import com.example.search.data.local.SettingsDataStore
import com.example.search.data.local.TopicMonitorEntity
import com.example.search.data.local.UserSettings
import com.example.search.data.network.ConnectionCheckResult
import com.example.search.data.network.CrawlCheckpoint
import com.example.search.data.network.CrawlProgress
import com.example.search.data.network.DemoDataset
import com.example.search.data.network.DetectedUrlQuery
import com.example.search.data.network.DirectUrlSearchEngine
import com.example.search.data.network.DirectUrlSearchResponse
import com.example.search.data.network.ProxyHttpClientFactory
import com.example.search.data.network.SearxClient
import com.example.search.data.network.SearxResponse
import com.example.search.engine.ParsedQuery
import com.example.search.engine.RankedSearchResult
import com.example.search.engine.RankingConfig
import com.example.search.engine.SafeSearchLevel
import com.example.search.engine.SearchLanguage
import com.example.search.engine.SearchMode
import com.example.search.engine.TimeRange
import com.example.search.extraction.ExtractionConfig
import kotlinx.coroutines.flow.Flow
import java.util.Locale

class SearchRepository(
    private val dao: CleanSearchDao,
    private val settingsStore: SettingsDataStore,
    private val searxClient: SearxClient = SearxClient(),
    private val directUrlEngine: DirectUrlSearchEngine = DirectUrlSearchEngine()
) {
    val settings: Flow<UserSettings> = settingsStore.settingsFlow
    val bookmarks: Flow<List<BookmarkEntity>> = dao.observeBookmarks()
    val recentHistory: Flow<List<HistoryEntity>> = dao.observeRecentHistory()
    val blockedDomains: Flow<List<BlockedDomainEntity>> = dao.observeBlockedDomains()
    val boostedDomains: Flow<List<BoostedDomainEntity>> = dao.observeBoostedDomains()
    val savedExtractions: Flow<List<SavedExtractionEntity>> = dao.observeSavedExtractions()
    val topicMonitors: Flow<List<TopicMonitorEntity>> = dao.observeTopicMonitors()

    suspend fun searchLive(
        instanceUrl: String,
        parsedQuery: ParsedQuery,
        mode: SearchMode,
        timeRange: TimeRange,
        language: SearchLanguage,
        safeSearch: SafeSearchLevel,
        page: Int,
        fallbackUrls: List<String> = emptyList()
    ): Result<SearxResponse> = searxClient.search(
        instanceUrl = instanceUrl,
        parsedQuery = parsedQuery,
        mode = mode,
        timeRange = timeRange,
        language = language,
        safeSearch = safeSearch,
        page = page,
        fallbackUrls = fallbackUrls
    )

    suspend fun searchDirectUrl(detected: DetectedUrlQuery): Result<DirectUrlSearchResponse> =
        directUrlEngine.searchUrl(detected)

    suspend fun crawlDirectUrlSite(seedUrl: String, inPageQuery: String = "", maxHops: Int = 5): Result<DirectUrlSearchResponse> =
        directUrlEngine.crawlSiteFromUrl(seedUrl = seedUrl, inPageQuery = inPageQuery, maxHops = maxHops)

    suspend fun crawlDirectUrlInfinite(
        seedUrl: String,
        inPageQuery: String = "",
        sameDomainOnly: Boolean = true,
        maxDepth: Int? = null,
        respectRobotsTxt: Boolean = true,
        resumeCheckpoint: CrawlCheckpoint? = null,
        onSaveCheckpoint: (CrawlCheckpoint) -> Unit = {},
        onProgress: suspend (CrawlProgress) -> Unit = {}
    ): Result<DirectUrlSearchResponse> = directUrlEngine.crawlInfiniteDepth(
        seedUrl = seedUrl,
        inPageQuery = inPageQuery,
        sameDomainOnly = sameDomainOnly,
        maxDepth = maxDepth,
        respectRobotsTxt = respectRobotsTxt,
        resumeCheckpoint = resumeCheckpoint,
        onSaveCheckpoint = onSaveCheckpoint,
        onProgress = onProgress
    )

    fun loadDemoResults(mode: SearchMode): SearxResponse {
        return SearxResponse(
            results = DemoDataset.sampleResults(mode),
            latencyMs = 4L,
            endpointUsed = "offline-demo"
        )
    }

    suspend fun testConnection(instanceUrl: String): ConnectionCheckResult =
        searxClient.testConnection(instanceUrl)

    suspend fun recordHistory(query: String, mode: SearchMode) {
        val clean = query.trim()
        if (clean.isNotEmpty()) {
            dao.upsertHistory(HistoryEntity(query = clean, mode = mode.name, searchedAt = System.currentTimeMillis()))
        }
    }

    suspend fun deleteHistoryItem(query: String) = dao.deleteHistoryItem(query)

    suspend fun clearHistory() = dao.clearHistory()

    suspend fun toggleBookmark(result: RankedSearchResult, currentlyBookmarked: Boolean) {
        if (currentlyBookmarked) {
            dao.deleteBookmark(result.url)
        } else {
            dao.upsertBookmark(
                BookmarkEntity(
                    url = result.url,
                    title = result.title,
                    snippet = result.content,
                    rootDomain = result.rootDomain,
                    fileExtension = result.fileExtension,
                    thumbnailUrl = result.thumbnailUrl ?: result.imgSrc
                )
            )
        }
    }

    suspend fun removeBookmark(url: String) = dao.deleteBookmark(url)

    suspend fun blockDomain(domain: String) {
        val clean = cleanDomain(domain)
        if (clean.isNotBlank()) {
            dao.deleteBoostedDomain(clean)
            dao.upsertBlockedDomain(BlockedDomainEntity(domain = clean))
        }
    }

    suspend fun unblockDomain(domain: String) = dao.deleteBlockedDomain(domain)

    suspend fun boostDomain(domain: String) {
        val clean = cleanDomain(domain)
        if (clean.isNotBlank()) {
            dao.deleteBlockedDomain(clean)
            dao.upsertBoostedDomain(BoostedDomainEntity(domain = clean))
        }
    }

    suspend fun unboostDomain(domain: String) = dao.deleteBoostedDomain(domain)

    suspend fun saveExtraction(entity: SavedExtractionEntity) = dao.upsertSavedExtraction(entity)

    suspend fun deleteSavedExtraction(id: String) = dao.deleteSavedExtraction(id)

    suspend fun searchSavedExtractionsFts(rawQuery: String): List<SavedExtractionEntity> {
        val ftsQuery = CleanSearchDatabase.sanitizeFtsQuery(rawQuery)
        if (ftsQuery.isBlank()) return emptyList()
        return runCatching { dao.searchSavedExtractionsFts(ftsQuery) }.getOrDefault(emptyList())
    }

    suspend fun upsertTopicMonitor(monitor: TopicMonitorEntity) = dao.upsertTopicMonitor(monitor)

    suspend fun deleteTopicMonitor(id: String) = dao.deleteTopicMonitor(id)

    suspend fun updateInstanceUrl(url: String) = settingsStore.updateInstanceUrl(url)
    suspend fun updateFallbackInstances(urls: String) = settingsStore.updateFallbackInstances(urls)
    suspend fun updateTimeRange(range: TimeRange) = settingsStore.updateTimeRange(range)
    suspend fun updateLanguage(language: SearchLanguage) = settingsStore.updateLanguage(language)
    suspend fun updateSafeSearch(level: SafeSearchLevel) = settingsStore.updateSafeSearch(level)
    suspend fun updateDarkTheme(isDark: Boolean) = settingsStore.updateDarkTheme(isDark)
    suspend fun updateNoiseShieldMode(mode: com.example.search.engine.NoiseShieldMode) = settingsStore.updateNoiseShieldMode(mode)
    suspend fun updateRankingConfig(config: RankingConfig) = settingsStore.updateRankingConfig(config)
    suspend fun updateExtractionConfig(config: ExtractionConfig) = settingsStore.updateExtractionConfig(config)
    suspend fun resetRankingDefaults() = settingsStore.resetRankingDefaults()

    suspend fun updateTtsPreferences(
        voiceId: String? = null,
        rate: Float? = null,
        pitch: Float? = null,
        exportFormat: String? = null,
        sleepTimerMinutes: Int? = null
    ) = settingsStore.updateTtsPreferences(
        voiceId = voiceId,
        rate = rate,
        pitch = pitch,
        exportFormat = exportFormat,
        sleepTimerMinutes = sleepTimerMinutes
    )

    suspend fun updateTtsResumePosition(url: String, chunkIndex: Int) =
        settingsStore.updateTtsResumePosition(url, chunkIndex)

    suspend fun updateSavedOperatorProfilesJson(json: String) =
        settingsStore.updateSavedOperatorProfilesJson(json)

    suspend fun updateProxyConfig(config: ProxyConfig) {
        applyProxyConfigToClients(config)
        settingsStore.updateProxyConfig(config)
    }

    fun applyProxyConfigToClients(config: ProxyConfig) {
        ProxyHttpClientFactory.updateActiveConfig(config)
        searxClient.updateClient(ProxyHttpClientFactory.buildClient(config, connectTimeoutSeconds = 10L, readTimeoutSeconds = 15L))
        directUrlEngine.updateClient(ProxyHttpClientFactory.buildClient(config, connectTimeoutSeconds = 12L, readTimeoutSeconds = 20L))
    }

    private fun cleanDomain(raw: String): String = raw.trim().lowercase(Locale.ROOT)
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore("/")
        .removePrefix("www.")
}
