package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.search.audio.TtsExportFormat
import com.example.search.audio.TtsReaderEngine
import com.example.search.audio.TtsSourceType
import com.example.search.audio.TtsUiState
import com.example.search.data.FileDownloader
import com.example.search.data.FilePreviewContent
import com.example.search.data.FilePreviewService
import com.example.search.data.PdfTextExtractor
import com.example.search.data.SearchRepository
import com.example.search.data.local.BlockedDomainEntity
import com.example.search.data.local.BookmarkEntity
import com.example.search.data.local.BoostedDomainEntity
import com.example.search.data.local.CleanSearchDatabase
import com.example.search.data.local.HistoryEntity
import com.example.search.data.local.ProxyConfig
import com.example.search.data.local.SavedExtractionEntity
import com.example.search.data.local.SettingsDataStore
import com.example.search.data.local.TopicMonitorEntity
import com.example.search.data.local.UserSettings
import com.example.search.data.network.ConnectionCheckResult
import com.example.search.data.network.CrawlCheckpointStore
import com.example.search.data.network.DemoDataset
import com.example.search.data.network.DetectedUrlQuery
import com.example.search.data.network.DirectUrlDetector
import com.example.search.data.network.ProxyHttpClientFactory
import com.example.search.engine.FileCatalog
import com.example.search.engine.FileLinkItem
import com.example.search.engine.HybridRanker
import com.example.search.engine.NoiseShield
import com.example.search.engine.NoiseShieldMode
import com.example.search.engine.NoiseSignalKind
import com.example.search.engine.OperatorProfile
import com.example.search.engine.OperatorProfiles
import com.example.search.engine.ParsedQuery
import com.example.search.engine.QueryParser
import com.example.search.engine.RankComparisonSummary
import com.example.search.engine.RankedSearchResult
import com.example.search.engine.RankingConfig
import com.example.search.engine.RankingPreset
import com.example.search.engine.RawSearchResult
import com.example.search.engine.SafeSearchLevel
import com.example.search.engine.TextAnalysis
import com.example.search.engine.SearchLanguage
import com.example.search.engine.SearchMode
import com.example.search.engine.SortOrder
import com.example.search.engine.TimeRange
import com.example.search.extraction.CorpusExtraction
import com.example.search.extraction.CorpusExtractionEngine
import com.example.search.extraction.ExtractionConfig
import com.example.search.extraction.NoiseFilterSummary
import com.example.search.extraction.PageExtractionResult
import com.example.search.extraction.PageExtractionService
import com.example.search.extraction.ResearchDossierExporter
import com.example.search.util.AppErrorHandler
import com.example.search.util.GlobalCrashGuard
import com.example.search.util.NetworkStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

sealed interface SearchStatus {
    data object Idle : SearchStatus
    data object Loading : SearchStatus
    data class Success(
        val latencyMs: Long,
        val rawCount: Int,
        val rankedCount: Int,
        val mergedDuplicates: Int,
        val unresponsiveEngines: List<String> = emptyList(),
        val endpointUsed: String = "",
        val usedFallback: Boolean = false,
        val failedEndpoints: List<String> = emptyList(),
        val noiseFilteredCount: Int = 0
    ) : SearchStatus
    data class Error(val message: String) : SearchStatus
}

sealed interface ConnectionUiState {
    data object Idle : ConnectionUiState
    data object Checking : ConnectionUiState
    data class Connected(val message: String) : ConnectionUiState
    data class Failed(val message: String) : ConnectionUiState
}

sealed interface PageExtractionUiState {
    data object Idle : PageExtractionUiState
    data class Loading(val title: String, val url: String) : PageExtractionUiState
    data class Ready(val result: PageExtractionResult) : PageExtractionUiState
}

data class CleanSearchUiState(
    val queryInput: String = "",
    val activeQuery: String = "",
    val parsedQuery: ParsedQuery = QueryParser.parse(""),
    val detectedDirectUrl: DetectedUrlQuery? = null,
    val activeDirectUrl: String? = null,
    val cachedDirectPageExtraction: PageExtractionResult? = null,
    val isCrawlingSite: Boolean = false,
    val isInfiniteCrawlMode: Boolean = true,
    val hasCrawlCheckpoint: Boolean = false,
    val crawlDepthReached: Int = 0,
    val crawlPagesFetched: Int = 0,
    val crawlQueueSize: Int = 0,
    val noiseSummary: NoiseFilterSummary = NoiseFilterSummary(),
    val customOperatorProfiles: List<OperatorProfile> = emptyList(),
    val mode: SearchMode = SearchMode.WEB,
    val sortOrder: SortOrder = SortOrder.HYBRID,
    val isDemoMode: Boolean = false,
    val currentPage: Int = 1,
    val isLoadingMore: Boolean = false,
    val status: SearchStatus = SearchStatus.Idle,
    val results: List<RankedSearchResult> = emptyList(),
    val rankComparison: RankComparisonSummary = RankComparisonSummary(),
    val corpusExtraction: CorpusExtraction = CorpusExtraction(),
    val isExtractionPanelExpanded: Boolean = true,
    val selectedClusterId: String? = null,
    val localConceptFilterLabel: String? = null,
    val highMatchOnlyFilter: Boolean = false,
    val positiveFeedbackIds: Set<String> = emptySet(),
    val negativeFeedbackIds: Set<String> = emptySet(),
    val pageExtractionState: PageExtractionUiState = PageExtractionUiState.Idle,
    val expandedScoreIds: Set<String> = emptySet(),
    val selectedImageResult: RankedSearchResult? = null,
    val settings: UserSettings = UserSettings(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val bookmarkedUrls: Set<String> = emptySet(),
    val savedExtractions: List<SavedExtractionEntity> = emptyList(),
    val topicMonitors: List<TopicMonitorEntity> = emptyList(),
    val recentHistory: List<HistoryEntity> = emptyList(),
    val blockedDomains: List<BlockedDomainEntity> = emptyList(),
    val boostedDomains: List<BoostedDomainEntity> = emptyList(),
    val boostedDomainSet: Set<String> = emptySet(),
    val discoveredAssets: List<FileLinkItem> = emptyList(),
    val isDownloadingFiles: Boolean = false,
    val downloadProgressLabel: String? = null,
    val filePreviewContent: FilePreviewContent? = null,
    val filePreviewIndex: Int = 0,
    val filePreviewTotal: Int = 0,
    val connectionState: ConnectionUiState = ConnectionUiState.Idle,
    val snackbarMessage: String? = null
)

private data class InternalSearchState(
    val queryInput: String = "",
    val activeQuery: String = "",
    val parsedQuery: ParsedQuery = QueryParser.parse(""),
    val detectedDirectUrl: DetectedUrlQuery? = null,
    val activeDirectUrl: String? = null,
    val cachedDirectPageExtraction: PageExtractionResult? = null,
    val isCrawlingSite: Boolean = false,
    val isInfiniteCrawlMode: Boolean = true,
    val hasCrawlCheckpoint: Boolean = false,
    val crawlDepthReached: Int = 0,
    val crawlPagesFetched: Int = 0,
    val crawlQueueSize: Int = 0,
    val lastNoiseSummary: NoiseFilterSummary = NoiseFilterSummary(),
    val mode: SearchMode = SearchMode.WEB,
    val sortOrder: SortOrder = SortOrder.HYBRID,
    val isDemoMode: Boolean = false,
    val currentPage: Int = 1,
    val isLoadingMore: Boolean = false,
    val status: SearchStatus = SearchStatus.Idle,
    val rawResults: List<RawSearchResult> = emptyList(),
    val lastLatencyMs: Long = 0L,
    val lastUnresponsive: List<String> = emptyList(),
    val lastEndpointUsed: String = "",
    val lastUsedFallback: Boolean = false,
    val lastFailedEndpoints: List<String> = emptyList(),
    val isExtractionPanelExpanded: Boolean = true,
    val selectedClusterId: String? = null,
    val localConceptFilterLabel: String? = null,
    val localConceptFilterIds: Set<String>? = null,
    val highMatchOnlyFilter: Boolean = false,
    val positiveFeedbackIds: Set<String> = emptySet(),
    val negativeFeedbackIds: Set<String> = emptySet(),
    val pageExtractionState: PageExtractionUiState = PageExtractionUiState.Idle,
    val expandedScoreIds: Set<String> = emptySet(),
    val selectedImageResult: RankedSearchResult? = null,
    val discoveredAssets: List<FileLinkItem> = emptyList(),
    val isDownloadingFiles: Boolean = false,
    val downloadProgressLabel: String? = null,
    val filePreviewContent: FilePreviewContent? = null,
    val filePreviewList: List<FileLinkItem> = emptyList(),
    val filePreviewIndex: Int = 0,
    val connectionState: ConnectionUiState = ConnectionUiState.Idle,
    val snackbarMessage: String? = null
)

private data class RerankInputs(
    val state: InternalSearchState,
    val settings: UserSettings,
    val blockedSet: Set<String>,
    val boostedSet: Set<String>
)

class CleanSearchViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SearchRepository(
        dao = CleanSearchDatabase.getInstance(application).dao(),
        settingsStore = SettingsDataStore(application)
    )
    private val pageExtractionService = PageExtractionService()
    private val fileDownloader = FileDownloader()
    private val filePreviewService = FilePreviewService()
    private val ttsEngine = TtsReaderEngine(application)

    val ttsState: StateFlow<TtsUiState> = ttsEngine.state
    private val _showTtsSheet = MutableStateFlow(false)
    val showTtsSheet: StateFlow<Boolean> = _showTtsSheet.asStateFlow()

    private val _lastCrashReport = MutableStateFlow(
        AppErrorHandler.readCrashReport(GlobalCrashGuard.crashFile(application))
    )
    val lastCrashReport: StateFlow<String?> = _lastCrashReport.asStateFlow()

    private val _ftsMatchedExtractions = MutableStateFlow<List<SavedExtractionEntity>?>(null)
    val ftsMatchedExtractions: StateFlow<List<SavedExtractionEntity>?> = _ftsMatchedExtractions.asStateFlow()

    private val safeLaunchHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            showMessage(AppErrorHandler.classifyThrowable(throwable, "Background task").formatCompact())
        }
    }

    private val internalState = MutableStateFlow(
        InternalSearchState(hasCrawlCheckpoint = CrawlCheckpointStore.load(application.filesDir) != null)
    )
    private val rankedResults = MutableStateFlow<List<RankedSearchResult>>(emptyList())
    private val rankComparisonFlow = MutableStateFlow(RankComparisonSummary())
    private val corpusExtraction = MutableStateFlow(CorpusExtraction())
    private var rerankJob: Job? = null
    private var searchJob: Job? = null
    private var crawlJob: Job? = null
    private var extractPageJob: Job? = null
    private var previewJob: Job? = null
    private var ttsLoadJob: Job? = null
    private var ftsSearchJob: Job? = null

    val uiState: StateFlow<CleanSearchUiState> = combine(
        internalState,
        rankedResults,
        rankComparisonFlow,
        corpusExtraction,
        repository.settings,
        repository.bookmarks,
        repository.savedExtractions,
        repository.topicMonitors,
        repository.recentHistory,
        repository.blockedDomains,
        repository.boostedDomains
    ) { values ->
        val state = values[0] as InternalSearchState
        @Suppress("UNCHECKED_CAST")
        val ranked = values[1] as List<RankedSearchResult>
        val comparison = values[2] as RankComparisonSummary
        val extraction = values[3] as CorpusExtraction
        val settings = values[4] as UserSettings
        @Suppress("UNCHECKED_CAST")
        val bookmarks = values[5] as List<BookmarkEntity>
        @Suppress("UNCHECKED_CAST")
        val savedExtractions = values[6] as List<SavedExtractionEntity>
        @Suppress("UNCHECKED_CAST")
        val topicMonitors = values[7] as List<TopicMonitorEntity>
        @Suppress("UNCHECKED_CAST")
        val history = values[8] as List<HistoryEntity>
        @Suppress("UNCHECKED_CAST")
        val blocked = values[9] as List<BlockedDomainEntity>
        @Suppress("UNCHECKED_CAST")
        val boosted = values[10] as List<BoostedDomainEntity>

        val clusterFilter = state.selectedClusterId?.let { id ->
            extraction.clusters.firstOrNull { it.id == id }?.resultIds
        }
        var visibleResults = ranked
        if (clusterFilter != null) {
            visibleResults = visibleResults.filter { it.id in clusterFilter }
        }
        if (state.localConceptFilterIds != null) {
            visibleResults = visibleResults.filter { it.id in state.localConceptFilterIds }
        }
        if (state.highMatchOnlyFilter) {
            visibleResults = visibleResults.filter { it.breakdown.calibratedProbability >= 0.45 }
        }

        CleanSearchUiState(
            queryInput = state.queryInput,
            activeQuery = state.activeQuery,
            parsedQuery = state.parsedQuery,
            detectedDirectUrl = state.detectedDirectUrl,
            activeDirectUrl = state.activeDirectUrl,
            cachedDirectPageExtraction = state.cachedDirectPageExtraction,
            isCrawlingSite = state.isCrawlingSite,
            isInfiniteCrawlMode = state.isInfiniteCrawlMode,
            hasCrawlCheckpoint = state.hasCrawlCheckpoint,
            crawlDepthReached = state.crawlDepthReached,
            crawlPagesFetched = state.crawlPagesFetched,
            crawlQueueSize = state.crawlQueueSize,
            noiseSummary = state.lastNoiseSummary,
            customOperatorProfiles = OperatorProfiles.decodeCustomProfiles(settings.savedOperatorProfilesJson),
            mode = state.mode,
            sortOrder = state.sortOrder,
            isDemoMode = state.isDemoMode,
            currentPage = state.currentPage,
            isLoadingMore = state.isLoadingMore,
            status = state.status,
            results = visibleResults,
            rankComparison = comparison,
            corpusExtraction = extraction,
            isExtractionPanelExpanded = state.isExtractionPanelExpanded,
            selectedClusterId = state.selectedClusterId,
            localConceptFilterLabel = state.localConceptFilterLabel,
            highMatchOnlyFilter = state.highMatchOnlyFilter,
            positiveFeedbackIds = state.positiveFeedbackIds,
            negativeFeedbackIds = state.negativeFeedbackIds,
            pageExtractionState = state.pageExtractionState,
            expandedScoreIds = state.expandedScoreIds,
            selectedImageResult = state.selectedImageResult,
            settings = settings,
            bookmarks = bookmarks,
            bookmarkedUrls = bookmarks.map { it.url }.toSet(),
            savedExtractions = savedExtractions,
            topicMonitors = topicMonitors,
            recentHistory = history,
            blockedDomains = blocked,
            boostedDomains = boosted,
            boostedDomainSet = boosted.map { it.domain }.toSet(),
            discoveredAssets = mergeAssets(state.discoveredAssets, FileCatalog.fromRankedResults(ranked)),
            isDownloadingFiles = state.isDownloadingFiles,
            downloadProgressLabel = state.downloadProgressLabel,
            filePreviewContent = state.filePreviewContent,
            filePreviewIndex = state.filePreviewIndex,
            filePreviewTotal = state.filePreviewList.size,
            connectionState = state.connectionState,
            snackbarMessage = state.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CleanSearchUiState()
    )

    init {
        // Wire TTS Reader preference & per-URL resume persistence hooks
        ttsEngine.onPreferencesChanged = { voiceId, rate, pitch, exportFormat, sleepTimerMinutes ->
            viewModelScope.launch(safeLaunchHandler) {
                repository.updateTtsPreferences(
                    voiceId = voiceId,
                    rate = rate,
                    pitch = pitch,
                    exportFormat = exportFormat,
                    sleepTimerMinutes = sleepTimerMinutes
                )
            }
        }
        ttsEngine.onResumePositionChanged = { sourceKey, chunkIndex ->
            viewModelScope.launch(safeLaunchHandler) {
                repository.updateTtsResumePosition(sourceKey, chunkIndex)
            }
        }

        // Apply saved ProxyConfig to all HTTP clients whenever it changes
        viewModelScope.launch(safeLaunchHandler) {
            repository.settings
                .map { it.proxyConfig }
                .distinctUntilChanged()
                .collect { cfg ->
                    applyProxyToAllClients(cfg)
                }
        }

        // Apply saved TTS preferences once on startup / when persisted settings update
        viewModelScope.launch(safeLaunchHandler) {
            repository.settings
                .map {
                    listOf(
                        it.ttsVoiceId,
                        it.ttsRate.toString(),
                        it.ttsPitch.toString(),
                        it.ttsExportFormat,
                        it.ttsSleepTimerMinutes.toString(),
                        it.ttsResumePositions.size.toString()
                    )
                }
                .distinctUntilChanged()
                .collect {
                    val s = uiState.value.settings
                    ttsEngine.applySavedSettings(
                        voiceId = s.ttsVoiceId,
                        rate = s.ttsRate,
                        pitch = s.ttsPitch,
                        exportFormat = s.ttsExportFormat,
                        sleepTimerMinutes = s.ttsSleepTimerMinutes,
                        savedResumePositions = s.ttsResumePositions
                    )
                }
        }

        // Automatically re-rank AND re-run corpus extraction whenever settings, sort order, feedback, blocklist, or boostlist change
        viewModelScope.launch {
            combine(
                internalState,
                repository.settings,
                repository.blockedDomains,
                repository.boostedDomains
            ) { state, settings, blocked, boosted ->
                RerankInputs(
                    state = state,
                    settings = settings,
                    blockedSet = blocked.map { it.domain }.toSet(),
                    boostedSet = boosted.map { it.domain }.toSet()
                )
            }.catch { err ->
                if (err !is CancellationException) {
                    showMessage(AppErrorHandler.classifyThrowable(err, "Local storage").formatCompact())
                }
            }.collect { (state, settings, blockedSet, boostedSet) ->
                if (state.rawResults.isEmpty()) {
                    rankedResults.value = emptyList()
                    rankComparisonFlow.value = RankComparisonSummary()
                    corpusExtraction.value = CorpusExtraction()
                } else {
                    rerankJob?.cancel()
                    rerankJob = launch(safeLaunchHandler) {
                        val (computedPair, extracted, noiseSummary) = try {
                            withContext(Dispatchers.Default) {
                                val pair = HybridRanker.rankWithComparison(
                                    rawResults = state.rawResults,
                                    parsedQuery = state.parsedQuery,
                                    mode = state.mode,
                                    blockedDomains = blockedSet,
                                    boostedDomains = boostedSet,
                                    config = settings.rankingConfig,
                                    sortOrder = state.sortOrder,
                                    positiveFeedbackIds = state.positiveFeedbackIds,
                                    negativeFeedbackIds = state.negativeFeedbackIds,
                                    noiseShieldMode = settings.noiseShieldMode
                                )
                                var totalCut = 0
                                var sponsoredCut = 0
                                var trackerCut = 0
                                if (settings.noiseShieldMode != NoiseShieldMode.OFF) {
                                    state.rawResults.forEach { raw ->
                                        val safe = TextAnalysis.safeUrl(raw.url) ?: return@forEach
                                        val host = TextAnalysis.extractHost(safe)
                                        val root = TextAnalysis.extractRootDomain(safe)
                                        val a = NoiseShield.assess(
                                            url = safe,
                                            host = host,
                                            rootDomain = root,
                                            title = raw.title,
                                            snippet = raw.content
                                        )
                                        if (NoiseShield.shouldDrop(a, settings.noiseShieldMode)) {
                                            totalCut++
                                            if (a.isHardSponsored || NoiseSignalKind.SPONSORED in a.signals || NoiseSignalKind.AD_REDIRECT in a.signals) {
                                                sponsoredCut++
                                            }
                                            if (a.isTrackingHeavy || NoiseSignalKind.TRACKING in a.signals) {
                                                trackerCut++
                                            }
                                        }
                                    }
                                }
                                val corpus = CorpusExtractionEngine.analyze(
                                    results = pair.first,
                                    parsedQuery = state.parsedQuery,
                                    config = settings.extractionConfig
                                )
                                Triple(pair, corpus, NoiseFilterSummary(totalCut, sponsoredCut, trackerCut))
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            showMessage("Re-ranking error: ${AppErrorHandler.classifyThrowable(e, "Ranking engine").message}")
                            return@launch
                        }
                        val (computed, comparison) = computedPair
                        rankedResults.value = computed
                        rankComparisonFlow.value = comparison
                        corpusExtraction.value = extracted
                        val mergedCount = computed.sumOf { it.breakdown.mergedDuplicateCount }
                        if (state.status is SearchStatus.Success) {
                            internalState.update { cur ->
                                cur.copy(
                                    lastNoiseSummary = noiseSummary,
                                    status = SearchStatus.Success(
                                        latencyMs = cur.lastLatencyMs,
                                        rawCount = cur.rawResults.size,
                                        rankedCount = computed.size,
                                        mergedDuplicates = mergedCount,
                                        unresponsiveEngines = cur.lastUnresponsive,
                                        endpointUsed = cur.lastEndpointUsed,
                                        usedFallback = cur.lastUsedFallback,
                                        failedEndpoints = cur.lastFailedEndpoints,
                                        noiseFilteredCount = noiseSummary.totalRemoved
                                    )
                                )
                            }
                        } else {
                            internalState.update { cur -> cur.copy(lastNoiseSummary = noiseSummary) }
                        }
                    }
                }
            }
        }
    }

    fun onQueryInputChange(newText: String) {
        internalState.update {
            it.copy(
                queryInput = newText,
                parsedQuery = QueryParser.parse(newText),
                detectedDirectUrl = DirectUrlDetector.detect(newText)
            )
        }
    }

    fun openCachedDirectPageExtraction() {
        val cached = internalState.value.cachedDirectPageExtraction ?: return
        internalState.update { it.copy(pageExtractionState = PageExtractionUiState.Ready(cached)) }
    }

    fun appendOperatorToken(token: String) {
        val current = internalState.value.queryInput
        val updated = if (current.isBlank()) token else "${current.trimEnd()} $token"
        onQueryInputChange(updated)
    }

    fun removeOperatorToken(token: String) {
        val updated = QueryParser.removeToken(internalState.value.queryInput, token)
        onQueryInputChange(updated)
    }

    fun applyOperatorPreset(snippet: String) {
        val current = internalState.value.queryInput.trim()
        val updated = if (current.contains(snippet, ignoreCase = true)) {
            current
        } else if (current.isBlank()) {
            snippet
        } else {
            "$current $snippet"
        }
        onQueryInputChange(updated)
        showMessage("Added operator preset")
    }

    fun setSortOrder(order: SortOrder) {
        if (internalState.value.sortOrder == order) return
        internalState.update { it.copy(sortOrder = order) }
    }

    fun applyRankingPreset(preset: RankingPreset) {
        viewModelScope.launch {
            repository.updateRankingConfig(preset.config)
            showMessage("Applied ${preset.label} ranking profile")
        }
    }

    fun refineWithExtractedTerm(term: String) {
        val cleaned = term.trim()
        if (cleaned.isBlank()) return
        val current = internalState.value.queryInput.trim()
        val addition = if (cleaned.contains(" ") && !cleaned.startsWith("\"")) "\"$cleaned\"" else cleaned
        val updated = if (current.contains(cleaned, ignoreCase = true)) {
            current
        } else if (current.isBlank()) {
            addition
        } else {
            "$current $addition"
        }
        if (internalState.value.isDemoMode) {
            runDemoSearch(queryOverride = updated)
        } else {
            executeSearch(queryOverride = updated)
        }
    }

    fun toggleExtractionPanel() {
        internalState.update { it.copy(isExtractionPanelExpanded = !it.isExtractionPanelExpanded) }
    }

    fun selectTopicCluster(clusterId: String?) {
        internalState.update { cur ->
            val next = if (cur.selectedClusterId == clusterId) null else clusterId
            cur.copy(selectedClusterId = next)
        }
    }

    fun extractPageContent(result: RankedSearchResult) {
        extractPageJob?.cancel()
        val isDemo = internalState.value.isDemoMode
        val queryTerms = internalState.value.parsedQuery.terms
        extractPageJob = viewModelScope.launch(safeLaunchHandler) {
            internalState.update {
                it.copy(pageExtractionState = PageExtractionUiState.Loading(result.title, result.url))
            }
            try {
                val extracted = pageExtractionService.extractPage(
                    result = result,
                    queryTerms = queryTerms,
                    isDemoMode = isDemo
                )
                internalState.update {
                    it.copy(pageExtractionState = PageExtractionUiState.Ready(extracted))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                internalState.update {
                    it.copy(
                        pageExtractionState = PageExtractionUiState.Idle,
                        snackbarMessage = AppErrorHandler.classifyThrowable(e, "Page extraction").formatCompact()
                    )
                }
            }
        }
    }

    fun dismissPageExtraction() {
        extractPageJob?.cancel()
        internalState.update { it.copy(pageExtractionState = PageExtractionUiState.Idle) }
    }

    fun clearQuery() {
        internalState.update {
            it.copy(
                queryInput = "",
                parsedQuery = QueryParser.parse(""),
                detectedDirectUrl = null
            )
        }
    }

    fun selectMode(mode: SearchMode) {
        if (internalState.value.mode == mode) return
        internalState.update {
            it.copy(
                mode = mode,
                selectedImageResult = null,
                selectedClusterId = null
            )
        }
        val active = internalState.value.activeQuery
        if (internalState.value.isDemoMode) {
            runDemoSearch(queryOverride = active.ifBlank { DemoDataset.DEFAULT_DEMO_QUERY })
        } else if (active.isNotBlank()) {
            executeSearch(queryOverride = active)
        }
    }

    fun executeSearch(queryOverride: String? = null, forceUpstream: Boolean = false) {
        val queryText = (queryOverride ?: internalState.value.queryInput).trim()
        if (queryText.isBlank()) {
            showMessage("Enter a search query, paste any URL, or tap Demo.")
            return
        }

        if (!NetworkStatus.isOnline(getApplication())) {
            internalState.update {
                it.copy(
                    queryInput = queryText,
                    activeQuery = queryText,
                    status = SearchStatus.Error("You appear to be offline. Check Wi-Fi or mobile data and tap Retry, or explore offline Demo mode.")
                )
            }
            return
        }

        val detectedUrl = if (!forceUpstream) DirectUrlDetector.detect(queryText) else null
        val rankingParsed = if (detectedUrl != null) {
            QueryParser.parse(detectedUrl.inPageQuery)
        } else {
            QueryParser.parse(queryText)
        }
        val settings = uiState.value.settings
        val mode = internalState.value.mode
        val sortOrder = internalState.value.sortOrder

        searchJob?.cancel()
        searchJob = viewModelScope.launch(safeLaunchHandler) {
            internalState.update {
                it.copy(
                    queryInput = queryText,
                    activeQuery = queryText,
                    parsedQuery = rankingParsed,
                    detectedDirectUrl = DirectUrlDetector.detect(queryText),
                    activeDirectUrl = detectedUrl?.normalizedUrl,
                    cachedDirectPageExtraction = null,
                    isCrawlingSite = false,
                    crawlDepthReached = 0,
                    crawlPagesFetched = 0,
                    crawlQueueSize = 0,
                    isDemoMode = false,
                    currentPage = 1,
                    isLoadingMore = false,
                    status = SearchStatus.Loading,
                    selectedClusterId = null,
                    localConceptFilterLabel = null,
                    localConceptFilterIds = null,
                    positiveFeedbackIds = emptySet(),
                    negativeFeedbackIds = emptySet(),
                    expandedScoreIds = emptySet(),
                    selectedImageResult = null,
                    discoveredAssets = emptyList(),
                    downloadProgressLabel = null
                )
            }
            repository.recordHistory(queryText, mode)

            if (detectedUrl != null) {
                val directResult = repository.searchDirectUrl(detectedUrl)
                directResult.onSuccess { direct ->
                    val searx = direct.searxResponse
                    val blockedSet = uiState.value.blockedDomains.map { it.domain }.toSet()
                    val boostedSet = uiState.value.boostedDomainSet
                    val (pair, corpus) = withContext(Dispatchers.Default) {
                        val p = HybridRanker.rankWithComparison(
                            rawResults = searx.results,
                            parsedQuery = rankingParsed,
                            mode = mode,
                            blockedDomains = blockedSet,
                            boostedDomains = boostedSet,
                            config = settings.rankingConfig,
                            sortOrder = sortOrder
                        )
                        p to CorpusExtractionEngine.analyze(p.first, rankingParsed, settings.extractionConfig)
                    }
                    val (ranked, comparison) = pair
                    rankedResults.value = ranked
                    rankComparisonFlow.value = comparison
                    corpusExtraction.value = corpus
                    internalState.update {
                        it.copy(
                            rawResults = searx.results,
                            cachedDirectPageExtraction = direct.pageExtraction,
                            discoveredAssets = direct.discoveredAssets,
                            lastLatencyMs = searx.latencyMs,
                            lastUnresponsive = emptyList(),
                            lastEndpointUsed = searx.endpointUsed,
                            lastUsedFallback = false,
                            lastFailedEndpoints = emptyList(),
                            status = SearchStatus.Success(
                                latencyMs = searx.latencyMs,
                                rawCount = searx.results.size,
                                rankedCount = ranked.size,
                                mergedDuplicates = ranked.sumOf { r -> r.breakdown.mergedDuplicateCount },
                                endpointUsed = searx.endpointUsed
                            )
                        )
                    }
                }.onFailure { err ->
                    rankedResults.value = emptyList()
                    corpusExtraction.value = CorpusExtraction()
                    internalState.update {
                        it.copy(
                            rawResults = emptyList(),
                            activeDirectUrl = null,
                            status = SearchStatus.Error(err.message ?: "Unable to fetch ${detectedUrl.normalizedUrl}.")
                        )
                    }
                }
                return@launch
            }

            val response = repository.searchLive(
                instanceUrl = settings.instanceUrl,
                parsedQuery = rankingParsed,
                mode = mode,
                timeRange = settings.timeRange,
                language = settings.language,
                safeSearch = settings.safeSearch,
                page = 1,
                fallbackUrls = settings.parsedFallbackUrls()
            )

            response.onSuccess { searx ->
                val blockedSet = uiState.value.blockedDomains.map { it.domain }.toSet()
                val boostedSet = uiState.value.boostedDomainSet
                val (pair, corpus) = withContext(Dispatchers.Default) {
                    val p = HybridRanker.rankWithComparison(
                        rawResults = searx.results,
                        parsedQuery = rankingParsed,
                        mode = mode,
                        blockedDomains = blockedSet,
                        boostedDomains = boostedSet,
                        config = settings.rankingConfig,
                        sortOrder = sortOrder
                    )
                    p to CorpusExtractionEngine.analyze(p.first, rankingParsed, settings.extractionConfig)
                }
                val (ranked, comparison) = pair
                rankedResults.value = ranked
                rankComparisonFlow.value = comparison
                corpusExtraction.value = corpus
                internalState.update {
                    it.copy(
                        rawResults = searx.results,
                        lastLatencyMs = searx.latencyMs,
                        lastUnresponsive = searx.unresponsiveEngines,
                        lastEndpointUsed = searx.endpointUsed,
                        lastUsedFallback = searx.usedFallback,
                        lastFailedEndpoints = searx.failedEndpoints,
                        status = SearchStatus.Success(
                            latencyMs = searx.latencyMs,
                            rawCount = searx.results.size,
                            rankedCount = ranked.size,
                            mergedDuplicates = ranked.sumOf { r -> r.breakdown.mergedDuplicateCount },
                            unresponsiveEngines = searx.unresponsiveEngines,
                            endpointUsed = searx.endpointUsed,
                            usedFallback = searx.usedFallback,
                            failedEndpoints = searx.failedEndpoints
                        )
                    )
                }
                if (searx.usedFallback) {
                    showMessage("Failover active: served from ${searx.endpointUsed}")
                }
            }.onFailure { err ->
                rankedResults.value = emptyList()
                corpusExtraction.value = CorpusExtraction()
                internalState.update {
                    it.copy(
                        rawResults = emptyList(),
                        status = SearchStatus.Error(err.message ?: "Unable to reach search endpoint.")
                    )
                }
            }
        }
    }

    fun loadMorePage() {
        val state = internalState.value
        if (state.isDemoMode || state.activeDirectUrl != null || state.isLoadingMore || state.activeQuery.isBlank()) return

        val nextPage = state.currentPage + 1
        val settings = uiState.value.settings
        viewModelScope.launch {
            internalState.update { it.copy(isLoadingMore = true) }
            val result = repository.searchLive(
                instanceUrl = settings.instanceUrl,
                parsedQuery = state.parsedQuery,
                mode = state.mode,
                timeRange = settings.timeRange,
                language = settings.language,
                safeSearch = settings.safeSearch,
                page = nextPage,
                fallbackUrls = settings.parsedFallbackUrls()
            )
            result.onSuccess { searx ->
                if (searx.results.isEmpty()) {
                    internalState.update { it.copy(isLoadingMore = false) }
                    showMessage("No additional results on page $nextPage.")
                } else {
                    val combinedRaw = state.rawResults + searx.results
                    internalState.update {
                        it.copy(
                            currentPage = nextPage,
                            isLoadingMore = false,
                            rawResults = combinedRaw,
                            lastLatencyMs = searx.latencyMs,
                            lastUnresponsive = searx.unresponsiveEngines,
                            lastEndpointUsed = searx.endpointUsed,
                            lastUsedFallback = searx.usedFallback,
                            lastFailedEndpoints = searx.failedEndpoints
                        )
                    }
                }
            }.onFailure { err ->
                internalState.update { it.copy(isLoadingMore = false) }
                showMessage(err.message ?: "Failed to load page $nextPage")
            }
        }
    }

    fun runDemoSearch(queryOverride: String? = null) {
        val query = (queryOverride ?: internalState.value.queryInput)
            .trim()
            .ifBlank { DemoDataset.DEFAULT_DEMO_QUERY }
        val parsed = QueryParser.parse(query)
        val mode = internalState.value.mode
        val sortOrder = internalState.value.sortOrder
        val settings = uiState.value.settings

        searchJob?.cancel()
        viewModelScope.launch {
            val demo = repository.loadDemoResults(mode)
            val blockedSet = uiState.value.blockedDomains.map { it.domain }.toSet()
            val boostedSet = uiState.value.boostedDomainSet
            val (pair, corpus) = withContext(Dispatchers.Default) {
                val p = HybridRanker.rankWithComparison(
                    rawResults = demo.results,
                    parsedQuery = parsed,
                    mode = mode,
                    blockedDomains = blockedSet,
                    boostedDomains = boostedSet,
                    config = settings.rankingConfig,
                    sortOrder = sortOrder
                )
                p to CorpusExtractionEngine.analyze(p.first, parsed, settings.extractionConfig)
            }
            val (ranked, comparison) = pair
            rankedResults.value = ranked
            rankComparisonFlow.value = comparison
            corpusExtraction.value = corpus
            internalState.update {
                it.copy(
                    queryInput = query,
                    activeQuery = query,
                    parsedQuery = parsed,
                    detectedDirectUrl = null,
                    activeDirectUrl = null,
                    cachedDirectPageExtraction = null,
                    isCrawlingSite = false,
                    isDemoMode = true,
                    currentPage = 1,
                    isLoadingMore = false,
                    rawResults = demo.results,
                    lastLatencyMs = demo.latencyMs,
                    lastUnresponsive = emptyList(),
                    lastEndpointUsed = "offline-demo",
                    lastUsedFallback = false,
                    lastFailedEndpoints = emptyList(),
                    selectedClusterId = null,
                    localConceptFilterLabel = null,
                    localConceptFilterIds = null,
                    highMatchOnlyFilter = false,
                    positiveFeedbackIds = emptySet(),
                    negativeFeedbackIds = emptySet(),
                    discoveredAssets = emptyList(),
                    downloadProgressLabel = null,
                    expandedScoreIds = ranked.firstOrNull()?.let { first -> setOf(first.id) } ?: emptySet(),
                    status = SearchStatus.Success(
                        latencyMs = demo.latencyMs,
                        rawCount = demo.results.size,
                        rankedCount = ranked.size,
                        mergedDuplicates = ranked.sumOf { r -> r.breakdown.mergedDuplicateCount },
                        endpointUsed = "offline-demo"
                    )
                )
            }
        }
    }

    // --- Upgrade #1: SMART / Rocchio Interactive Relevance Feedback ---
    fun togglePositiveFeedback(resultId: String) {
        internalState.update { cur ->
            val nextPos = cur.positiveFeedbackIds.toMutableSet()
            val nextNeg = cur.negativeFeedbackIds.toMutableSet()
            nextNeg.remove(resultId)
            val added = nextPos.add(resultId)
            if (!added) nextPos.remove(resultId)
            cur.copy(
                positiveFeedbackIds = nextPos,
                negativeFeedbackIds = nextNeg,
                snackbarMessage = if (added) "Rocchio + feedback applied — re-ranking live" else "Removed positive feedback"
            )
        }
    }

    fun toggleNegativeFeedback(resultId: String) {
        internalState.update { cur ->
            val nextPos = cur.positiveFeedbackIds.toMutableSet()
            val nextNeg = cur.negativeFeedbackIds.toMutableSet()
            nextPos.remove(resultId)
            val added = nextNeg.add(resultId)
            if (!added) nextNeg.remove(resultId)
            cur.copy(
                positiveFeedbackIds = nextPos,
                negativeFeedbackIds = nextNeg,
                snackbarMessage = if (added) "Rocchio − feedback applied — demoting similar noise" else "Removed negative feedback"
            )
        }
    }

    fun clearRelevanceFeedback() {
        internalState.update {
            it.copy(
                positiveFeedbackIds = emptySet(),
                negativeFeedbackIds = emptySet(),
                snackbarMessage = "Cleared Rocchio relevance feedback"
            )
        }
    }

    // --- Upgrade #3: Zero-Latency ClickIR / Semantic Forest / CLARIT Local Filtering ---
    fun filterByLocalConcept(label: String, linkedRanks: List<Int>) {
        val currentRanked = rankedResults.value
        val matchingIds = linkedRanks.mapNotNull { rank ->
            currentRanked.getOrNull(rank - 1)?.id
        }.toSet()
        if (matchingIds.isEmpty()) return

        internalState.update { cur ->
            if (cur.localConceptFilterLabel == label) {
                cur.copy(localConceptFilterLabel = null, localConceptFilterIds = null)
            } else {
                cur.copy(
                    localConceptFilterLabel = label,
                    localConceptFilterIds = matchingIds,
                    snackbarMessage = "Filtered locally to \"$label\" (${matchingIds.size} results)"
                )
            }
        }
    }

    fun clearLocalConceptFilter() {
        internalState.update {
            it.copy(localConceptFilterLabel = null, localConceptFilterIds = null)
        }
    }

    fun toggleHighMatchOnly() {
        internalState.update { cur ->
            val next = !cur.highMatchOnlyFilter
            cur.copy(
                highMatchOnlyFilter = next,
                snackbarMessage = if (next) "CLARIT filter active: showing Relevant & High Match only" else "Showing all relevance tiers"
            )
        }
    }

    // --- Upgrade #4: Multi-Hop & Infinite-Depth Direct-URL Site Crawler & Synthesizer ---
    fun toggleInfiniteCrawlMode() {
        internalState.update { cur ->
            val next = !cur.isInfiniteCrawlMode
            cur.copy(
                isInfiniteCrawlMode = next,
                snackbarMessage = if (next) "Crawl depth set to ∞ (unlimited until stopped)" else "Crawl depth set to 1 hop (fast 5-page preview)"
            )
        }
    }

    fun stopSiteCrawl() {
        crawlJob?.cancel()
        crawlJob = null
        val cur = internalState.value
        internalState.update {
            it.copy(
                isCrawlingSite = false,
                snackbarMessage = "Stopped crawl at depth ${cur.crawlDepthReached} (${cur.crawlPagesFetched} pages indexed)"
            )
        }
    }

    fun resumeSavedCrawl() {
        val cp = CrawlCheckpointStore.load(getApplication<Application>().filesDir)
        if (cp == null) {
            internalState.update { it.copy(hasCrawlCheckpoint = false) }
            showMessage("No saved crawl checkpoint found.")
            return
        }
        internalState.update { it.copy(activeDirectUrl = cp.seedUrl, isInfiniteCrawlMode = true) }
        crawlActiveDirectUrlSite(resume = true)
    }

    fun crawlActiveDirectUrlSite(resume: Boolean = false) {
        val seedUrl = internalState.value.activeDirectUrl ?: return
        if (internalState.value.isCrawlingSite) {
            stopSiteCrawl()
            return
        }
        val filesDir = getApplication<Application>().filesDir
        val checkpoint = if (resume) CrawlCheckpointStore.load(filesDir) else null
        val inPageQuery = internalState.value.detectedDirectUrl?.inPageQuery.orEmpty()
        val settings = uiState.value.settings
        val mode = internalState.value.mode
        val sortOrder = internalState.value.sortOrder
        val rankingParsed = internalState.value.parsedQuery
        val infiniteMode = internalState.value.isInfiniteCrawlMode

        crawlJob?.cancel()
        crawlJob = viewModelScope.launch {
            internalState.update {
                it.copy(
                    isCrawlingSite = true,
                    crawlDepthReached = 0,
                    crawlPagesFetched = 0,
                    crawlQueueSize = checkpoint?.pendingQueue?.size ?: 1
                )
            }
            try {
                if (infiniteMode) {
                    val result = repository.crawlDirectUrlInfinite(
                        seedUrl = seedUrl,
                        inPageQuery = inPageQuery,
                        sameDomainOnly = true,
                        maxDepth = null,
                        respectRobotsTxt = true,
                        resumeCheckpoint = checkpoint,
                        onSaveCheckpoint = { cp ->
                            CrawlCheckpointStore.save(filesDir, cp)
                            internalState.update { it.copy(hasCrawlCheckpoint = cp.pendingQueue.isNotEmpty()) }
                        }
                    ) { progress ->
                        val blockedSet = uiState.value.blockedDomains.map { it.domain }.toSet()
                        val boostedSet = uiState.value.boostedDomainSet
                        val posFb = internalState.value.positiveFeedbackIds
                        val negFb = internalState.value.negativeFeedbackIds
                        val (pair, corpus) = withContext(Dispatchers.Default) {
                            val p = HybridRanker.rankWithComparison(
                                rawResults = progress.resultsSnapshot,
                                parsedQuery = rankingParsed,
                                mode = mode,
                                blockedDomains = blockedSet,
                                boostedDomains = boostedSet,
                                config = settings.rankingConfig,
                                sortOrder = sortOrder,
                                positiveFeedbackIds = posFb,
                                negativeFeedbackIds = negFb
                            )
                            p to CorpusExtractionEngine.analyze(p.first, rankingParsed, settings.extractionConfig)
                        }
                        val (ranked, comparison) = pair
                        rankedResults.value = ranked
                        rankComparisonFlow.value = comparison
                        corpusExtraction.value = corpus
                        internalState.update {
                            it.copy(
                                rawResults = progress.resultsSnapshot,
                                cachedDirectPageExtraction = progress.pageExtraction ?: it.cachedDirectPageExtraction,
                                discoveredAssets = progress.discoveredAssets,
                                crawlDepthReached = progress.maxDepthReached,
                                crawlPagesFetched = progress.pagesCrawled,
                                crawlQueueSize = progress.queueSize,
                                lastLatencyMs = progress.elapsedMs,
                                lastEndpointUsed = "crawl-∞ d${progress.maxDepthReached}: ${progress.pagesCrawled} pages",
                                status = SearchStatus.Success(
                                    latencyMs = progress.elapsedMs,
                                    rawCount = progress.resultsSnapshot.size,
                                    rankedCount = ranked.size,
                                    mergedDuplicates = ranked.sumOf { r -> r.breakdown.mergedDuplicateCount },
                                    endpointUsed = "crawl-∞ d${progress.maxDepthReached}: ${progress.pagesCrawled} pages"
                                )
                            )
                        }
                    }
                    result.onSuccess { crawled ->
                        CrawlCheckpointStore.clear(filesDir)
                        internalState.update {
                            it.copy(
                                isCrawlingSite = false,
                                hasCrawlCheckpoint = false,
                                crawlQueueSize = 0,
                                snackbarMessage = "Finished full site crawl: ${crawled.searxResponse.endpointUsed}"
                            )
                        }
                    }.onFailure { err ->
                        internalState.update {
                            it.copy(
                                isCrawlingSite = false,
                                hasCrawlCheckpoint = CrawlCheckpointStore.load(filesDir) != null,
                                snackbarMessage = err.message ?: "Site crawl failed"
                            )
                        }
                    }
                } else {
                    val result = repository.crawlDirectUrlSite(seedUrl = seedUrl, inPageQuery = inPageQuery, maxHops = 5)
                    result.onSuccess { crawled ->
                        val searx = crawled.searxResponse
                        val blockedSet = uiState.value.blockedDomains.map { it.domain }.toSet()
                        val boostedSet = uiState.value.boostedDomainSet
                        val (pair, corpus) = withContext(Dispatchers.Default) {
                            val p = HybridRanker.rankWithComparison(
                                rawResults = searx.results,
                                parsedQuery = rankingParsed,
                                mode = mode,
                                blockedDomains = blockedSet,
                                boostedDomains = boostedSet,
                                config = settings.rankingConfig,
                                sortOrder = sortOrder
                            )
                            p to CorpusExtractionEngine.analyze(p.first, rankingParsed, settings.extractionConfig)
                        }
                        val (ranked, comparison) = pair
                        rankedResults.value = ranked
                        rankComparisonFlow.value = comparison
                        corpusExtraction.value = corpus
                        internalState.update {
                            it.copy(
                                isCrawlingSite = false,
                                crawlDepthReached = 1,
                                crawlPagesFetched = searx.results.size,
                                crawlQueueSize = 0,
                                rawResults = searx.results,
                                cachedDirectPageExtraction = crawled.pageExtraction ?: it.cachedDirectPageExtraction,
                                discoveredAssets = crawled.discoveredAssets,
                                lastLatencyMs = searx.latencyMs,
                                lastEndpointUsed = searx.endpointUsed,
                                status = SearchStatus.Success(
                                    latencyMs = searx.latencyMs,
                                    rawCount = searx.results.size,
                                    rankedCount = ranked.size,
                                    mergedDuplicates = ranked.sumOf { r -> r.breakdown.mergedDuplicateCount },
                                    endpointUsed = searx.endpointUsed
                                ),
                                snackbarMessage = "Synthesized ${searx.endpointUsed}"
                            )
                        }
                    }.onFailure { err ->
                        internalState.update {
                            it.copy(
                                isCrawlingSite = false,
                                snackbarMessage = err.message ?: "Site crawl failed"
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                internalState.update { it.copy(isCrawlingSite = false) }
                throw ce
            }
        }
    }

    // --- Upgrade #5: CLARIT / SIGMA Adaptive Topic Monitors ---
    fun saveCurrentAsTopicMonitor() {
        val state = uiState.value
        val queryOrUrl = state.activeQuery.ifBlank { state.queryInput }.trim()
        if (queryOrUrl.isBlank()) {
            showMessage("Run a search or URL query first to save a CLARIT Topic Monitor.")
            return
        }
        val t7 = state.corpusExtraction.trec7Insights
        val monitor = TopicMonitorEntity(
            id = "mon:${queryOrUrl.lowercase()}",
            name = queryOrUrl.take(48),
            queryOrUrl = queryOrUrl,
            calibratedThreshold = t7.adaptiveThreshold,
            positiveFeedbackCount = state.positiveFeedbackIds.size,
            negativeFeedbackCount = state.negativeFeedbackIds.size,
            lastMatchedCount = t7.relevantDocs.coerceAtLeast(state.results.size),
            lastRunAt = System.currentTimeMillis()
        )
        viewModelScope.launch {
            repository.upsertTopicMonitor(monitor)
            showMessage("Saved CLARIT Topic Monitor (τ*=${String.format(java.util.Locale.US, "%.2f", t7.adaptiveThreshold)})")
        }
    }

    fun runTopicMonitor(monitor: TopicMonitorEntity) {
        viewModelScope.launch {
            repository.upsertTopicMonitor(monitor.copy(lastRunAt = System.currentTimeMillis()))
        }
        internalState.update { it.copy(highMatchOnlyFilter = true) }
        executeSearch(queryOverride = monitor.queryOrUrl)
        showMessage("Running CLARIT monitor: ${monitor.name}")
    }

    fun deleteTopicMonitor(id: String) {
        viewModelScope.launch {
            repository.deleteTopicMonitor(id)
            showMessage("Deleted Topic Monitor")
        }
    }

    fun toggleScoreBreakdown(resultId: String) {
        internalState.update { state ->
            val next = state.expandedScoreIds.toMutableSet()
            if (!next.add(resultId)) next.remove(resultId)
            state.copy(expandedScoreIds = next)
        }
    }

    fun openImageLightbox(result: RankedSearchResult?) {
        internalState.update { it.copy(selectedImageResult = result) }
    }

    fun toggleBookmark(result: RankedSearchResult) {
        val isSaved = result.url in uiState.value.bookmarkedUrls
        viewModelScope.launch {
            repository.toggleBookmark(result, isSaved)
            showMessage(if (isSaved) "Removed bookmark" else "Saved to library")
        }
    }

    fun removeBookmark(url: String) {
        viewModelScope.launch {
            repository.removeBookmark(url)
            showMessage("Bookmark removed")
        }
    }

    fun blockDomain(domain: String) {
        viewModelScope.launch {
            repository.blockDomain(domain)
            showMessage("Blocked $domain")
        }
    }

    fun unblockDomain(domain: String) {
        viewModelScope.launch {
            repository.unblockDomain(domain)
            showMessage("Unblocked $domain")
        }
    }

    fun toggleBoostDomain(domain: String) {
        val isBoosted = domain in uiState.value.boostedDomainSet
        viewModelScope.launch {
            if (isBoosted) {
                repository.unboostDomain(domain)
                showMessage("Removed ×1.35 boost for $domain")
            } else {
                repository.boostDomain(domain)
                showMessage("Boosted $domain (×1.35 score)")
            }
        }
    }

    fun boostDomain(domain: String) {
        viewModelScope.launch {
            repository.boostDomain(domain)
            showMessage("Boosted $domain (×1.35)")
        }
    }

    fun unboostDomain(domain: String) {
        viewModelScope.launch {
            repository.unboostDomain(domain)
            showMessage("Removed boost for $domain")
        }
    }

    fun saveCurrentResearchBrief() {
        val state = uiState.value
        val query = state.activeQuery.ifBlank { state.queryInput }.trim()
        if (query.isBlank() || state.results.isEmpty()) {
            showMessage("Run a search before saving a Research Brief.")
            return
        }
        val markdown = buildResearchBriefMarkdown()
        val preview = state.corpusExtraction.summarySentences.firstOrNull()?.text
            ?: "${state.results.size} sources · ${state.corpusExtraction.consensusKeyphrases.take(3).joinToString(", ") { it.phrase }}"
        val entity = SavedExtractionEntity(
            id = "brief:${query.lowercase()}",
            title = "Brief: $query",
            sourceUrl = "cleansearch://brief",
            kind = "BRIEF",
            markdownContent = markdown,
            summaryPreview = preview.take(220)
        )
        viewModelScope.launch {
            repository.saveExtraction(entity)
            showMessage("Saved Research Brief to Offline Library")
        }
    }

    fun savePageExtraction(extracted: PageExtractionResult) {
        val markdown = buildPageExtractionMarkdown(extracted)
        val preview = extracted.summarySentences.firstOrNull()?.text
            ?: extracted.cleanParagraphs.firstOrNull()
            ?: extracted.metadata.description.orEmpty()
        val entity = SavedExtractionEntity(
            id = "page:${extracted.sourceUrl}",
            title = extracted.metadata.title,
            sourceUrl = extracted.sourceUrl,
            kind = "PAGE",
            markdownContent = markdown,
            summaryPreview = preview.take(220)
        )
        viewModelScope.launch {
            repository.saveExtraction(entity)
            showMessage("Saved extracted page to Offline Library")
        }
    }

    fun deleteSavedExtraction(id: String) {
        viewModelScope.launch {
            repository.deleteSavedExtraction(id)
            showMessage("Removed item from Research Library")
        }
    }

    fun deleteHistoryItem(query: String) {
        viewModelScope.launch { repository.deleteHistoryItem(query) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            showMessage("Search history cleared")
        }
    }

    fun updateInstanceUrl(url: String) {
        viewModelScope.launch {
            repository.updateInstanceUrl(url)
            internalState.update { it.copy(connectionState = ConnectionUiState.Idle) }
        }
    }

    fun updateFallbackInstances(urls: String) {
        viewModelScope.launch {
            repository.updateFallbackInstances(urls)
            showMessage("Saved fallback SearXNG endpoints")
        }
    }

    fun testInstanceConnection(url: String) {
        viewModelScope.launch {
            repository.updateInstanceUrl(url)
            internalState.update { it.copy(connectionState = ConnectionUiState.Checking) }
            when (val res = repository.testConnection(url)) {
                is ConnectionCheckResult.Success -> {
                    internalState.update { it.copy(connectionState = ConnectionUiState.Connected(res.message)) }
                }
                is ConnectionCheckResult.Failure -> {
                    internalState.update { it.copy(connectionState = ConnectionUiState.Failed(res.message)) }
                }
            }
        }
    }

    fun updateTimeRange(range: TimeRange) {
        viewModelScope.launch {
            repository.updateTimeRange(range)
            if (!internalState.value.isDemoMode && internalState.value.activeQuery.isNotBlank()) {
                executeSearch(internalState.value.activeQuery)
            }
        }
    }

    fun updateLanguage(language: SearchLanguage) {
        viewModelScope.launch {
            repository.updateLanguage(language)
            if (!internalState.value.isDemoMode && internalState.value.activeQuery.isNotBlank()) {
                executeSearch(internalState.value.activeQuery)
            }
        }
    }

    fun updateSafeSearch(level: SafeSearchLevel) {
        viewModelScope.launch {
            repository.updateSafeSearch(level)
        }
    }

    fun toggleDarkTheme() {
        val next = !uiState.value.settings.isDarkTheme
        viewModelScope.launch { repository.updateDarkTheme(next) }
    }

    fun updateNoiseShieldMode(mode: NoiseShieldMode) {
        viewModelScope.launch {
            repository.updateNoiseShieldMode(mode)
            showMessage("Noise Shield: ${mode.label}")
        }
    }

    fun updateRankingConfig(transform: (RankingConfig) -> RankingConfig) {
        val updated = transform(uiState.value.settings.rankingConfig)
        viewModelScope.launch { repository.updateRankingConfig(updated) }
    }

    fun updateExtractionConfig(transform: (ExtractionConfig) -> ExtractionConfig) {
        val updated = transform(uiState.value.settings.extractionConfig)
        viewModelScope.launch { repository.updateExtractionConfig(updated) }
    }

    fun buildResearchBriefMarkdown(): String {
        val state = uiState.value
        return CorpusExtractionEngine.buildResearchBriefMarkdown(
            query = state.activeQuery.ifBlank { state.queryInput },
            results = state.results,
            extraction = state.corpusExtraction
        )
    }

    fun buildPageExtractionMarkdown(extracted: PageExtractionResult): String = buildString {
        appendLine("# ${extracted.metadata.title}")
        appendLine("Source: ${extracted.sourceUrl}")
        extracted.metadata.author?.let { appendLine("Author: $it") }
        appendLine()
        appendLine("## LexRank Extractive Summary")
        extracted.summarySentences.forEach { appendLine("- ${it.text}") }
        if (extracted.consensusPhrases.isNotEmpty()) {
            appendLine()
            appendLine("## Consensus Keyphrases")
            appendLine(extracted.consensusPhrases.joinToString(", ") { it.phrase })
        }
        if (extracted.knowledgeTriples.isNotEmpty()) {
            appendLine()
            appendLine("## Extracted Facts")
            extracted.knowledgeTriples.forEach { appendLine("- **${it.subject}** *${it.predicate}* **${it.obj}**") }
        }
    }

    fun resetRankingDefaults() {
        viewModelScope.launch {
            repository.resetRankingDefaults()
            showMessage("Ranking & extraction parameters reset to defaults")
        }
    }

    fun downloadSingleAsset(
        url: String,
        suggestedName: String? = null,
        extensionHint: String? = null
    ) {
        if (internalState.value.isDownloadingFiles) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            internalState.update {
                it.copy(
                    isDownloadingFiles = true,
                    downloadProgressLabel = "Saving…"
                )
            }
            val result = fileDownloader.downloadSingleFile(
                context = ctx,
                url = url,
                suggestedFileName = suggestedName,
                extensionHint = extensionHint
            )
            result.onSuccess { info ->
                val kb = (info.bytesWritten / 1024L).coerceAtLeast(1L)
                val msg = "Saved ${info.fileName} (${kb} KB) → ${info.displayLocation}"
                internalState.update {
                    it.copy(
                        isDownloadingFiles = false,
                        downloadProgressLabel = msg,
                        snackbarMessage = msg
                    )
                }
            }.onFailure { err ->
                val msg = err.message ?: "Download failed"
                internalState.update {
                    it.copy(
                        isDownloadingFiles = false,
                        downloadProgressLabel = msg,
                        snackbarMessage = msg
                    )
                }
            }
        }
    }

    fun downloadAssetsBundleZip(items: List<FileLinkItem>, label: String) {
        if (internalState.value.isDownloadingFiles || items.isEmpty()) return
        val ctx = getApplication<Application>()
        val targetCount = items.size.coerceAtMost(80)
        viewModelScope.launch {
            internalState.update {
                it.copy(
                    isDownloadingFiles = true,
                    downloadProgressLabel = "Zipping 0/$targetCount…"
                )
            }
            val result = fileDownloader.downloadBundleAsZip(
                context = ctx,
                items = items,
                bundleLabel = label,
                maxFiles = 80
            ) { completed, total ->
                internalState.update {
                    it.copy(downloadProgressLabel = "Zipping $completed/$total…")
                }
            }
            result.onSuccess { info ->
                val kb = (info.bytesWritten / 1024L).coerceAtLeast(1L)
                val failNote = if (info.failedCount > 0) " (${info.failedCount} skipped)" else ""
                val msg = "Saved ${info.fileCount} files$failNote (${kb} KB) → ${info.displayLocation}"
                internalState.update {
                    it.copy(
                        isDownloadingFiles = false,
                        downloadProgressLabel = msg,
                        snackbarMessage = msg
                    )
                }
            }.onFailure { err ->
                val msg = err.message ?: "ZIP bundle download failed"
                internalState.update {
                    it.copy(
                        isDownloadingFiles = false,
                        downloadProgressLabel = msg,
                        snackbarMessage = msg
                    )
                }
            }
        }
    }

    private fun mergeAssets(
        primary: List<FileLinkItem>,
        secondary: List<FileLinkItem>
    ): List<FileLinkItem> {
        if (primary.isEmpty()) return secondary
        if (secondary.isEmpty()) return primary
        val seen = HashSet<String>(primary.size + secondary.size)
        val out = ArrayList<FileLinkItem>(primary.size + secondary.size)
        var order = 0
        for (item in primary) {
            if (seen.add(TextAnalysis.canonicalizeUrl(item.url))) {
                out.add(item.copy(discoveredOrder = order++))
            }
        }
        for (item in secondary) {
            if (seen.add(TextAnalysis.canonicalizeUrl(item.url))) {
                out.add(item.copy(discoveredOrder = order++))
            }
        }
        return out
    }

    fun openFilePreview(item: FileLinkItem, listContext: List<FileLinkItem> = listOf(item)) {
        val safeList = listContext.ifEmpty { listOf(item) }
        val index = safeList.indexOfFirst { it.url == item.url }.coerceAtLeast(0)
        loadPreviewAt(safeList, index)
    }

    fun openResultPreview(result: RankedSearchResult) {
        val safe = TextAnalysis.safeUrl(result.url) ?: run {
            showMessage("Blocked unsafe URL scheme.")
            return
        }
        val ext = result.fileExtension?.lowercase(java.util.Locale.ROOT)
            ?: FileCatalog.inferExtension(safe, "a")
        val item = FileLinkItem(
            url = safe,
            fileName = FileCatalog.suggestFileName(safe, ext),
            extension = ext,
            category = FileCatalog.categorize(ext, "a"),
            sourceTag = "result",
            anchorText = result.title,
            domain = result.rootDomain.ifBlank { TextAnalysis.extractHost(safe) }
        )
        openFilePreview(item, uiState.value.discoveredAssets.ifEmpty { listOf(item) })
    }

    fun stepFilePreview(delta: Int) {
        val state = internalState.value
        val list = state.filePreviewList
        if (list.isEmpty()) return
        val next = (state.filePreviewIndex + delta).coerceIn(0, list.lastIndex)
        if (next == state.filePreviewIndex) return
        loadPreviewAt(list, next)
    }

    fun retryFilePreview() {
        val state = internalState.value
        val list = state.filePreviewList
        if (list.isEmpty()) return
        loadPreviewAt(list, state.filePreviewIndex.coerceIn(0, list.lastIndex))
    }

    fun dismissFilePreview() {
        previewJob?.cancel()
        internalState.update {
            it.copy(
                filePreviewContent = null,
                filePreviewList = emptyList(),
                filePreviewIndex = 0
            )
        }
    }

    private fun loadPreviewAt(list: List<FileLinkItem>, index: Int) {
        val target = list.getOrNull(index) ?: return
        previewJob?.cancel()
        internalState.update {
            it.copy(
                filePreviewList = list,
                filePreviewIndex = index,
                filePreviewContent = FilePreviewContent.Loading(target)
            )
        }
        previewJob = viewModelScope.launch {
            val loaded = filePreviewService.loadPreview(target)
            internalState.update { cur ->
                if (cur.filePreviewList.getOrNull(cur.filePreviewIndex)?.url == target.url) {
                    cur.copy(filePreviewContent = loaded)
                } else {
                    cur
                }
            }
        }
    }

    // --- On-Device TTS Reader (PDF, HTML, Documents, Australian Voices, WAV Export) ---
    fun openTtsSheet() {
        ttsEngine.initialize()
        _showTtsSheet.value = true
    }

    fun dismissTtsSheet() {
        _showTtsSheet.value = false
    }

    fun playTts() = ttsEngine.play()
    fun pauseTts() = ttsEngine.pause()
    fun stopTts() = ttsEngine.stop()
    fun closeTtsSession() {
        ttsLoadJob?.cancel()
        ttsEngine.clearSession()
        _showTtsSheet.value = false
    }
    fun stepTtsChunk(delta: Int) = ttsEngine.stepChunk(delta)
    fun jumpToTtsChunk(index: Int) = ttsEngine.jumpToChunk(index)
    fun selectTtsVoice(voiceId: String) = ttsEngine.selectVoice(voiceId)
    fun toggleTtsShowAllVoices(showAll: Boolean) = ttsEngine.setShowAllEnglishVoices(showAll)
    fun setTtsRate(rate: Float) = ttsEngine.setSpeechRate(rate)
    fun setTtsPitch(pitch: Float) = ttsEngine.setPitch(pitch)
    fun setTtsExportFormat(format: TtsExportFormat) = ttsEngine.setExportFormat(format)
    fun setTtsSleepTimer(minutes: Int) = ttsEngine.setSleepTimerMinutes(minutes)
    fun dismissTtsError() = ttsEngine.dismissError()

    // --- FTS4 Offline Archive Search ---
    fun searchSavedExtractionsFts(rawQuery: String) {
        ftsSearchJob?.cancel()
        if (rawQuery.isBlank()) {
            _ftsMatchedExtractions.value = null
            return
        }
        ftsSearchJob = viewModelScope.launch(safeLaunchHandler) {
            _ftsMatchedExtractions.value = repository.searchSavedExtractionsFts(rawQuery)
        }
    }

    // --- Custom Saved Operator Profiles ---
    fun saveOperatorProfile(name: String, templateQuery: String) {
        val cleanName = name.trim().take(40)
        val cleanTemplate = templateQuery.trim()
        if (cleanName.isBlank() || cleanTemplate.isBlank()) {
            showMessage("Enter a profile name and query template first.")
            return
        }
        val current = uiState.value.customOperatorProfiles.toMutableList()
        current.add(
            0,
            OperatorProfile(
                id = "custom_${UUID.randomUUID().toString().take(8)}",
                name = cleanName,
                templateQuery = cleanTemplate,
                description = "Saved operator profile",
                isBuiltIn = false
            )
        )
        viewModelScope.launch(safeLaunchHandler) {
            repository.updateSavedOperatorProfilesJson(OperatorProfiles.encodeCustomProfiles(current.take(25)))
            showMessage("Saved operator profile \"$cleanName\"")
        }
    }

    fun deleteOperatorProfile(id: String) {
        val updated = uiState.value.customOperatorProfiles.filterNot { it.id == id }
        viewModelScope.launch(safeLaunchHandler) {
            repository.updateSavedOperatorProfilesJson(OperatorProfiles.encodeCustomProfiles(updated))
            showMessage("Removed saved profile")
        }
    }

    // --- Optional SOCKS5 / Tor / HTTP Proxy Routing ---
    fun updateProxyConfig(config: ProxyConfig) {
        viewModelScope.launch(safeLaunchHandler) {
            applyProxyToAllClients(config)
            repository.updateProxyConfig(config)
            val label = if (config.enabled) "${config.type} proxy ${config.host}:${config.port}" else "Direct connection (proxy off)"
            showMessage("Network updated: $label")
        }
    }

    private fun applyProxyToAllClients(config: ProxyConfig) {
        repository.applyProxyConfigToClients(config)
        val client = ProxyHttpClientFactory.buildClient(config, connectTimeoutSeconds = 15L, readTimeoutSeconds = 30L)
        fileDownloader.updateClient(client)
        filePreviewService.updateClient(client)
    }

    // --- Self-Contained HTML Research Dossier Export ---
    fun exportHtmlDossier() {
        val currentResults = uiState.value.results
        if (currentResults.isEmpty()) {
            showMessage("Run a search before exporting an HTML dossier.")
            return
        }
        val query = uiState.value.activeQuery.ifBlank { uiState.value.queryInput }
        val corpus = uiState.value.corpusExtraction
        val noise = uiState.value.noiseSummary
        viewModelScope.launch(safeLaunchHandler) {
            val html = withContext(Dispatchers.Default) {
                ResearchDossierExporter.buildHtmlDossier(
                    query = query,
                    results = currentResults,
                    corpusExtraction = corpus,
                    noiseSummary = noise
                )
            }
            val slug = query.lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(36)
                .ifBlank { "research" }
            val fileName = "cleansearch_dossier_${slug}.html"
            val result = fileDownloader.saveBytesToDownloads(
                context = getApplication(),
                fileName = fileName,
                mimeType = "text/html",
                bytes = html.toByteArray(Charsets.UTF_8)
            )
            result.onSuccess { info ->
                showMessage("Exported HTML dossier → ${info.displayLocation}")
            }.onFailure { err ->
                showMessage(err.message ?: "Failed to export HTML dossier.")
            }
        }
    }

    fun installTtsVoicePack() {
        val opened = ttsEngine.openInstallVoiceData(getApplication())
        if (!opened) {
            showMessage("Open Android Settings → Text-to-Speech to install English (Australia).")
        }
    }

    fun openTtsForResult(result: RankedSearchResult) {
        val isPdf = result.fileExtension.equals("pdf", ignoreCase = true) ||
            result.url.substringBefore('?').substringBefore('#').endsWith(".pdf", ignoreCase = true)
        val isDemo = internalState.value.isDemoMode
        val queryTerms = internalState.value.parsedQuery.terms

        _showTtsSheet.value = true
        ttsLoadJob?.cancel()
        ttsLoadJob = viewModelScope.launch {
            if (isPdf && !isDemo) {
                ttsEngine.setPreparing(result.title.ifBlank { "PDF Document" }, result.url, TtsSourceType.PDF)
                val pdfResult = PdfTextExtractor.fetchAndExtract(result.url)
                pdfResult.onSuccess { extracted ->
                    ttsEngine.loadDocument(
                        title = result.title.ifBlank { "PDF Document" },
                        sourceUrl = result.url,
                        sourceType = TtsSourceType.PDF,
                        rawText = extracted.text,
                        autoPlay = true
                    )
                }.onFailure { err ->
                    val fallbackSnippet = result.content.trim()
                    if (fallbackSnippet.isNotBlank()) {
                        ttsEngine.loadDocument(
                            title = result.title.ifBlank { "PDF Summary" },
                            sourceUrl = result.url,
                            sourceType = TtsSourceType.PDF,
                            rawText = "${result.title}. ${fallbackSnippet}",
                            autoPlay = true
                        )
                        showMessage("PDF text unavailable (${err.message ?: "scan/blocked"}); reading snippet instead.")
                    } else {
                        ttsEngine.setLoadError(err.message ?: "Unable to extract readable text from PDF.")
                    }
                }
            } else {
                val srcType = if (isPdf) TtsSourceType.PDF else TtsSourceType.HTML
                ttsEngine.setPreparing(result.title.ifBlank { "Web Document" }, result.url, srcType)
                val extracted = pageExtractionService.extractPage(
                    result = result,
                    queryTerms = queryTerms,
                    isDemoMode = isDemo
                )
                val bodyText = buildString {
                    appendLine(extracted.metadata.title.ifBlank { result.title })
                    if (extracted.cleanParagraphs.isNotEmpty()) {
                        extracted.cleanParagraphs.forEach { appendLine(it) }
                    } else if (extracted.summarySentences.isNotEmpty()) {
                        extracted.summarySentences.forEach { appendLine(it.text) }
                    } else {
                        appendLine(result.content)
                    }
                }.trim()
                ttsEngine.loadDocument(
                    title = extracted.metadata.title.ifBlank { result.title },
                    sourceUrl = result.url,
                    sourceType = srcType,
                    rawText = bodyText,
                    autoPlay = true
                )
            }
        }
    }

    fun openTtsForPageExtraction(extracted: PageExtractionResult, summaryOnly: Boolean) {
        _showTtsSheet.value = true
        ttsLoadJob?.cancel()
        val text = if (summaryOnly && extracted.summarySentences.isNotEmpty()) {
            buildString {
                appendLine(extracted.metadata.title)
                extracted.summarySentences.forEach { appendLine(it.text) }
            }
        } else {
            buildString {
                appendLine(extracted.metadata.title)
                if (extracted.cleanParagraphs.isNotEmpty()) {
                    extracted.cleanParagraphs.forEach { appendLine(it) }
                } else {
                    extracted.summarySentences.forEach { appendLine(it.text) }
                }
            }
        }
        ttsEngine.loadDocument(
            title = extracted.metadata.title,
            sourceUrl = extracted.sourceUrl,
            sourceType = if (summaryOnly) TtsSourceType.BRIEF else TtsSourceType.HTML,
            rawText = text.trim(),
            autoPlay = true
        )
    }

    fun openTtsForPreview(content: FilePreviewContent) {
        _showTtsSheet.value = true
        ttsLoadJob?.cancel()
        when (content) {
            is FilePreviewContent.HtmlDocument -> {
                val combined = "${content.extractedTitle}\n\n${content.extractedText}".trim()
                ttsEngine.loadDocument(
                    title = content.extractedTitle.ifBlank { content.item.fileName },
                    sourceUrl = content.item.url,
                    sourceType = TtsSourceType.HTML,
                    rawText = combined,
                    autoPlay = true
                )
            }
            is FilePreviewContent.CodeOrText -> {
                ttsEngine.loadDocument(
                    title = content.item.fileName,
                    sourceUrl = content.item.url,
                    sourceType = TtsSourceType.TEXT,
                    rawText = content.rawText,
                    autoPlay = true
                )
            }
            is FilePreviewContent.BinaryMeta -> {
                val isPdf = content.item.extension.equals("pdf", ignoreCase = true) ||
                    content.meta.mimeType.contains("pdf", ignoreCase = true)
                if (!isPdf) {
                    ttsEngine.setLoadError("This binary file type has no readable text layer for TTS.")
                    return
                }
                ttsLoadJob = viewModelScope.launch {
                    ttsEngine.setPreparing(content.item.fileName, content.item.url, TtsSourceType.PDF)
                    PdfTextExtractor.fetchAndExtract(content.item.url)
                        .onSuccess { extracted ->
                            ttsEngine.loadDocument(
                                title = content.item.fileName,
                                sourceUrl = content.item.url,
                                sourceType = TtsSourceType.PDF,
                                rawText = extracted.text,
                                autoPlay = true
                            )
                        }
                        .onFailure { err ->
                            ttsEngine.setLoadError(err.message ?: "Could not extract text from PDF.")
                        }
                }
            }
            else -> ttsEngine.setLoadError("Wait for preview to finish loading before reading aloud.")
        }
    }

    fun exportTtsAudio() {
        viewModelScope.launch {
            val result = ttsEngine.exportAudioToDownloads(fileDownloader)
            result.onSuccess { info ->
                val kb = (info.bytesWritten / 1024L).coerceAtLeast(1L)
                showMessage("Saved ${info.fileName} ($kb KB) → ${info.displayLocation}")
            }.onFailure { err ->
                showMessage(err.message ?: "Failed to export TTS audio.")
            }
        }
    }

    fun retryLastSearch() {
        val last = internalState.value.activeQuery.ifBlank { internalState.value.queryInput }.trim()
        if (last.isNotBlank()) {
            executeSearch(queryOverride = last)
        } else {
            runDemoSearch()
        }
    }

    fun dismissCrashReport() {
        AppErrorHandler.clearCrashReport(GlobalCrashGuard.crashFile(getApplication()))
        _lastCrashReport.value = null
    }

    fun showMessage(message: String) {
        internalState.update { it.copy(snackbarMessage = message) }
    }

    fun consumeMessage() {
        internalState.update { it.copy(snackbarMessage = null) }
    }

    override fun onCleared() {
        ttsLoadJob?.cancel()
        ttsEngine.release()
        super.onCleared()
    }
}
