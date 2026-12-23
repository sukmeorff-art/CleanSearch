package com.example.search.engine

enum class SearchMode(val label: String, val searxCategory: String) {
    WEB("Web", "general"),
    DOCUMENTS("Docs", "general"),
    IMAGES("Images", "images")
}

enum class SortOrder(val label: String) {
    HYBRID("Hybrid Score"),
    HMM_LM("HMM Model"),
    CALIBRATED("CLARIT Prob"),
    CONSENSUS("Consensus (RRF)"),
    FRESHNESS("Newest"),
    COVERAGE("Coverage %"),
    FILETYPE("Filetype A-Z"),
    DOMAIN("Domain A-Z")
}

enum class TimeRange(val label: String, val paramValue: String) {
    ANY("Any time", ""),
    DAY("Past 24h", "day"),
    WEEK("Past week", "week"),
    MONTH("Past month", "month"),
    YEAR("Past year", "year")
}

enum class SearchLanguage(val label: String, val paramValue: String) {
    AUTO("Auto", "auto"),
    EN("English", "en"),
    ES("Español", "es"),
    FR("Français", "fr"),
    DE("Deutsch", "de"),
    JA("日本語", "ja"),
    KO("한국어", "ko"),
    ZH("中文", "zh"),
    PT("Português", "pt"),
    IT("Italiano", "it")
}

enum class SafeSearchLevel(val label: String, val paramValue: Int) {
    OFF("Off (0)", 0),
    MODERATE("Moderate (1)", 1),
    STRICT("Strict (2)", 2)
}

enum class RankingPreset(val label: String, val config: RankingConfig) {
    BALANCED(
        label = "Balanced",
        config = RankingConfig()
    ),
    ACADEMIC(
        label = "Academic",
        config = RankingConfig(
            bm25fWeight = 1.35f,
            rrfWeight = 1.0f,
            coverageBoost = 1.25f,
            proximityWeight = 0.60f,
            phraseBoost = 0.90f,
            freshnessWeight = 0.25f,
            diversityPenalty = 0.22f,
            shingleThreshold = 0.76f
        )
    ),
    FRESH_NEWS(
        label = "Freshness",
        config = RankingConfig(
            bm25fWeight = 0.95f,
            rrfWeight = 1.30f,
            coverageBoost = 0.75f,
            proximityWeight = 0.40f,
            phraseBoost = 0.55f,
            freshnessWeight = 1.35f,
            diversityPenalty = 0.38f,
            shingleThreshold = 0.72f
        )
    ),
    HIGH_DIVERSITY(
        label = "Max Diversity",
        config = RankingConfig(
            bm25fWeight = 1.0f,
            rrfWeight = 1.15f,
            coverageBoost = 0.90f,
            proximityWeight = 0.45f,
            phraseBoost = 0.60f,
            freshnessWeight = 0.35f,
            diversityPenalty = 0.62f,
            shingleThreshold = 0.74f
        )
    ),
    TREC7_SUITE(
        label = "TREC-7 Suite",
        config = RankingConfig(
            bm25fWeight = 1.10f,
            rrfWeight = 1.10f,
            coverageBoost = 0.90f,
            proximityWeight = 0.50f,
            phraseBoost = 0.70f,
            freshnessWeight = 0.30f,
            diversityPenalty = 0.28f,
            shingleThreshold = 0.76f,
            hmmLanguageModelWeight = 0.90f,
            hybridNgramWeight = 0.65f,
            inqueryBeliefWeight = 0.55f,
            twoStagePrfWeight = 0.75f,
            spreadingActivationWeight = 0.55f
        )
    )
}

data class RankingConfig(
    val bm25fWeight: Float = 1.0f,
    val rrfWeight: Float = 1.2f,
    val coverageBoost: Float = 0.85f,
    val proximityWeight: Float = 0.45f,
    val phraseBoost: Float = 0.65f,
    val freshnessWeight: Float = 0.35f,
    val diversityPenalty: Float = 0.30f,
    val shingleThreshold: Float = 0.78f,
    val enableFuzzyMatching: Boolean = true,
    val titleFieldWeight: Float = 3.2f,
    val urlFieldWeight: Float = 1.8f,
    val contentFieldWeight: Float = 1.0f,
    val hmmLanguageModelWeight: Float = 0.45f,
    val hybridNgramWeight: Float = 0.35f,
    val inqueryBeliefWeight: Float = 0.30f,
    val twoStagePrfWeight: Float = 0.35f,
    val spreadingActivationWeight: Float = 0.25f,
    val enablePhoneticMode: Boolean = true,
    val phoneticResilienceWeight: Float = 0.30f
)

data class ProximityClause(
    val termA: String,
    val termB: String,
    val maxDistance: Int
)

data class ParsedQuery(
    val raw: String,
    val terms: List<String>,
    val stemmedTerms: List<String>,
    val exactPhrases: List<String>,
    val excludedTerms: List<String>,
    val includeSites: List<String>,
    val excludeSites: List<String>,
    val fileTypes: List<String>,
    val inTitleTerms: List<String> = emptyList(),
    val excludeTitleTerms: List<String> = emptyList(),
    val inUrlTerms: List<String> = emptyList(),
    val excludeUrlTerms: List<String> = emptyList(),
    val inTextTerms: List<String> = emptyList(),
    val excludeTextTerms: List<String> = emptyList(),
    val includeTlds: List<String> = emptyList(),
    val excludeTlds: List<String> = emptyList(),
    val networkScopes: List<String> = emptyList(), // onion, clearnet, i2p, ipfs, gov, edu, academic
    val onionVersionFilter: String? = null, // "v3" or "v2"
    val primarySourceOnly: Boolean = false,
    val mimeFilters: List<String> = emptyList(),
    val languageHint: String? = null,
    val indexHints: List<String> = emptyList(),
    val orGroups: List<List<String>> = emptyList(),
    val proximityClauses: List<ProximityClause> = emptyList(),
    val afterYear: Int? = null,
    val beforeYear: Int? = null,
    val upstreamQuery: String
) {
    val hasAnyOperators: Boolean
        get() = exactPhrases.isNotEmpty() ||
            excludedTerms.isNotEmpty() ||
            includeSites.isNotEmpty() ||
            excludeSites.isNotEmpty() ||
            fileTypes.isNotEmpty() ||
            inTitleTerms.isNotEmpty() ||
            excludeTitleTerms.isNotEmpty() ||
            inUrlTerms.isNotEmpty() ||
            excludeUrlTerms.isNotEmpty() ||
            inTextTerms.isNotEmpty() ||
            excludeTextTerms.isNotEmpty() ||
            includeTlds.isNotEmpty() ||
            excludeTlds.isNotEmpty() ||
            networkScopes.isNotEmpty() ||
            onionVersionFilter != null ||
            primarySourceOnly ||
            mimeFilters.isNotEmpty() ||
            languageHint != null ||
            indexHints.isNotEmpty() ||
            orGroups.isNotEmpty() ||
            proximityClauses.isNotEmpty() ||
            afterYear != null ||
            beforeYear != null
}

data class RawSearchResult(
    val title: String,
    val url: String,
    val content: String,
    val engines: List<String>,
    val engineRanks: Map<String, Int>,
    val category: String = "general",
    val publishedDate: String? = null,
    val thumbnailUrl: String? = null,
    val imgSrc: String? = null,
    val resolution: String? = null,
    val imgFormat: String? = null,
    val rawScore: Double = 0.0
)

data class ScoreBreakdown(
    val bm25f: Double,
    val rrf: Double,
    val coverageRatio: Double,
    val coverageMultiplier: Double,
    val proximityScore: Double,
    val phraseBonus: Double,
    val freshnessBonus: Double = 0.0,
    val domainBoostMultiplier: Double = 1.0,
    val docModeBonus: Double,
    val diversityMultiplier: Double,
    val finalScore: Double,
    val matchedTerms: Int,
    val totalQueryTerms: Int,
    val fuzzyMatches: Int = 0,
    val mergedDuplicateCount: Int,
    val hmmLmScore: Double = 0.0,
    val hybridNgramScore: Double = 0.0,
    val inqueryBeliefScore: Double = 0.0,
    val twoStagePrfBonus: Double = 0.0,
    val spreadingActivationScore: Double = 0.0,
    val phoneticScore: Double = 0.0,
    val rocchioFeedbackDelta: Double = 0.0,
    val rankDeltaVsBaseline: Int = 0,
    val calibratedProbability: Double = 0.0,
    val relevanceTier: String = "",
    val noiseScore: Double = 0.0,
    val noisePenaltyApplied: Double = 0.0
)

data class RankedSearchResult(
    val id: String,
    val title: String,
    val url: String,
    val displayUrl: String,
    val rootDomain: String,
    val content: String,
    val engines: List<String>,
    val engineRanks: Map<String, Int>,
    val publishedDate: String?,
    val publishedYear: Int? = null,
    val thumbnailUrl: String?,
    val imgSrc: String?,
    val resolution: String?,
    val fileExtension: String?,
    val isDocument: Boolean,
    val isDomainBoosted: Boolean = false,
    val breakdown: ScoreBreakdown,
    val mergedSources: List<String> = emptyList(),
    val noiseSignals: List<NoiseSignalKind> = emptyList(),
    val networkScope: String = "clearnet",
    val onionVersion: String? = null
)
