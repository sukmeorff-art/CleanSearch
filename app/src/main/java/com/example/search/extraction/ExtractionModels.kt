package com.example.search.extraction

data class ExtractionConfig(
    val maxSummarySentences: Int = 3,
    val textRankWindowSize: Int = 4,
    val clusterSimilarityThreshold: Float = 0.16f,
    val autoExpandPanel: Boolean = true
)

data class ScoredPhrase(
    val phrase: String,
    val score: Double,
    val algorithm: String,
    val agreedAlgorithms: List<String> = listOf(algorithm)
)

enum class EntityKind(val label: String) {
    ARXIV("arXiv"),
    DOI("DOI"),
    RFC("RFC"),
    CVE("CVE"),
    VERSION("Ver"),
    METRIC("Metric"),
    DATE("Date"),
    ACRONYM("Term")
}

data class ExtractedEntity(
    val text: String,
    val kind: EntityKind,
    val frequency: Int = 1
)

data class ExtractedSentence(
    val text: String,
    val score: Double,
    val sourceRank: Int? = null,
    val sourceDomain: String? = null
)

data class KnowledgeTriple(
    val subject: String,
    val predicate: String,
    val obj: String,
    val confidence: Double,
    val sourceRank: Int? = null,
    val sourceDomain: String? = null
)

data class TopicCluster(
    val id: String,
    val label: String,
    val keywords: List<String>,
    val resultIds: Set<String>
)

data class TextQualityMetrics(
    val fleschKincaidGrade: Double,
    val lexicalDiversity: Double,
    val informationDensity: Double,
    val sourceCategory: String
)

data class CorroboratedClaim(
    val claim: String,
    val supportingDomains: List<String>,
    val sourceRanks: List<Int>,
    val consensusScore: Double
)

data class MetricComparisonRow(
    val sourceDomain: String,
    val sourceRank: Int,
    val metricValue: String,
    val context: String
)

data class CorpusExtraction(
    val consensusKeyphrases: List<ScoredPhrase> = emptyList(),
    val textRankKeyphrases: List<ScoredPhrase> = emptyList(),
    val rakeKeyphrases: List<ScoredPhrase> = emptyList(),
    val yakeKeyphrases: List<ScoredPhrase> = emptyList(),
    val rm3ExpansionTerms: List<ScoredPhrase> = emptyList(),
    val entities: List<ExtractedEntity> = emptyList(),
    val knowledgeTriples: List<KnowledgeTriple> = emptyList(),
    val corroboratedClaims: List<CorroboratedClaim> = emptyList(),
    val metricComparisons: List<MetricComparisonRow> = emptyList(),
    val summarySentences: List<ExtractedSentence> = emptyList(),
    val clusters: List<TopicCluster> = emptyList(),
    val qualityMetrics: TextQualityMetrics? = null,
    val trec7Insights: Trec7CorpusInsights = Trec7CorpusInsights(),
    val extractionTimeMs: Long = 0L
)

data class PageMetadata(
    val title: String,
    val author: String? = null,
    val publishedDate: String? = null,
    val publisher: String? = null,
    val schemaType: String? = null,
    val description: String? = null,
    val canonicalUrl: String? = null,
    val jsonLdKeywords: List<String> = emptyList()
)

data class ExtractedHeading(
    val level: Int,
    val text: String
)

data class ExtractedTable(
    val headers: List<String>,
    val rows: List<List<String>>
)

data class ExtractedCodeBlock(
    val languageHint: String?,
    val code: String
)

data class ExtractedLink(
    val anchorText: String,
    val url: String,
    val rootDomain: String
)

data class PageExtractionResult(
    val sourceUrl: String,
    val rootDomain: String,
    val metadata: PageMetadata,
    val wordCount: Int,
    val estimatedReadMinutes: Int,
    val textToMarkupRatio: Double,
    val boilerplateStrippedBlocks: Int,
    val qualityMetrics: TextQualityMetrics,
    val headings: List<ExtractedHeading>,
    val summarySentences: List<ExtractedSentence>,
    val consensusPhrases: List<ScoredPhrase>,
    val textRankPhrases: List<ScoredPhrase>,
    val rakePhrases: List<ScoredPhrase>,
    val yakePhrases: List<ScoredPhrase>,
    val entities: List<ExtractedEntity>,
    val knowledgeTriples: List<KnowledgeTriple>,
    val tables: List<ExtractedTable>,
    val codeBlocks: List<ExtractedCodeBlock>,
    val outboundCitations: List<ExtractedLink>,
    val cleanParagraphs: List<String>,
    val isLiveFetched: Boolean,
    val fetchNotice: String? = null,
    val extractionTimeMs: Long = 0L
)
