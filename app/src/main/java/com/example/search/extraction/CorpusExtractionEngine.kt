package com.example.search.extraction

import com.example.search.engine.ParsedQuery
import com.example.search.engine.RankedSearchResult
import com.example.search.engine.TextAnalysis
import java.util.Locale
import kotlin.math.ln

/**
 * Corpus-level algorithmic analyzer:
 * - TextRank (co-occurrence graph PageRank)
 * - RAKE (degree/frequency phrase extraction)
 * - YAKE! (5-feature statistical keyphrase extraction)
 * - Cross-Algorithm RRF Consensus Fusion (TextRank + RAKE + YAKE!)
 * - RM3 Pseudo-Relevance Feedback Query Expansion
 * - LexRank Multi-Document Extractive Summarization
 * - Open-IE SVO Knowledge Triples
 * - Structured Entity & Identifier Extraction
 * - TF-IDF Cosine Topic Clustering
 * - Linguistic Quality & Readability Telemetry
 */
object CorpusExtractionEngine {

    fun analyze(
        results: List<RankedSearchResult>,
        parsedQuery: ParsedQuery,
        config: ExtractionConfig = ExtractionConfig()
    ): CorpusExtraction {
        if (results.isEmpty()) return CorpusExtraction()

        val startNs = System.nanoTime()

        val texts = results.map { "${it.title}. ${it.content}" }
        val textRank = AlgorithmicExtractors.extractTextRankKeyphrases(
            texts = texts,
            windowSize = config.textRankWindowSize.coerceIn(2, 6),
            maxPhrases = 8
        )
        val rake = AlgorithmicExtractors.extractRakeKeyphrases(texts, maxPhrases = 8)
        val yake = YakeAndConsensusExtractor.extractYakeKeyphrases(texts, maxPhrases = 8)
        val consensus = YakeAndConsensusExtractor.fuseConsensusKeyphrases(
            textRank = textRank,
            rake = rake,
            yake = yake,
            maxPhrases = 8
        )

        val topForRm3 = results.take(6).map { "${it.title} ${it.content}" to it.breakdown.finalScore }
        val rm3 = AlgorithmicExtractors.extractRm3ExpansionTerms(
            topDocuments = topForRm3,
            existingQueryTerms = parsedQuery.terms,
            maxTerms = 6
        )

        val entities = AlgorithmicExtractors.extractEntities(
            texts = results.map { "${it.title} ${it.content} ${it.url} ${it.publishedDate.orEmpty()}" },
            maxEntities = 14
        )

        val taggedForAnalysis = results.take(8).mapIndexed { idx, r ->
            Triple("${r.title}. ${r.content}", idx + 1, r.rootDomain)
        }
        val taggedSnippets = results.take(8).mapIndexed { idx, r ->
            Triple(r.content, idx + 1, r.rootDomain)
        }

        val summary = AlgorithmicExtractors.extractLexRankSummary(
            taggedTexts = taggedSnippets,
            queryTerms = parsedQuery.terms,
            maxSentences = config.maxSummarySentences.coerceIn(2, 5)
        )

        val triples = RelationTripleExtractor.extractTriples(
            taggedTexts = taggedForAnalysis,
            maxTriples = 8
        )

        val corroborated = CrossDocSynthesizer.extractCorroboratedClaims(
            results = results,
            maxClaims = 5
        )
        val metrics = CrossDocSynthesizer.extractMetricComparisons(
            results = results,
            maxRows = 8
        )

        val clusters = clusterResults(
            results = results,
            queryTerms = parsedQuery.terms,
            similarityThreshold = config.clusterSimilarityThreshold.toDouble().coerceIn(0.08, 0.45)
        )

        val quality = TextQualityAnalyzer.analyze(
            texts = results.take(8).map { it.content },
            domains = results.take(8).map { it.rootDomain }
        )

        val trec7 = Trec7ExtractionAlgorithms.analyzeCorpus(
            results = results,
            parsedQuery = parsedQuery
        )

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        return CorpusExtraction(
            consensusKeyphrases = consensus,
            textRankKeyphrases = textRank,
            rakeKeyphrases = rake,
            yakeKeyphrases = yake,
            rm3ExpansionTerms = rm3,
            entities = entities,
            knowledgeTriples = triples,
            corroboratedClaims = corroborated,
            metricComparisons = metrics,
            summarySentences = summary,
            clusters = clusters,
            qualityMetrics = quality,
            trec7Insights = trec7,
            extractionTimeMs = elapsedMs
        )
    }

    /**
     * Generates a structured Markdown Research Brief synthesizing all deterministic extractions
     * and top ranked citations for instant clipboard export or offline library storage.
     */
    fun buildResearchBriefMarkdown(
        query: String,
        results: List<RankedSearchResult>,
        extraction: CorpusExtraction
    ): String = buildString {
        appendLine("# CleanSearch Algorithmic Research Brief")
        appendLine("**Query:** `$query`  |  **Sources Analyzed:** ${results.size}  |  **Compute:** ${extraction.extractionTimeMs}ms")
        extraction.qualityMetrics?.let { q ->
            appendLine(
                "**Profile:** ${q.sourceCategory} · Reading Grade ${String.format(Locale.US, "%.1f", q.fleschKincaidGrade)} · " +
                    "Info Density ${(q.informationDensity * 100).toInt()}%"
            )
        }
        appendLine()

        if (extraction.summarySentences.isNotEmpty()) {
            appendLine("## LexRank Extractive Summary")
            extraction.summarySentences.forEach { s ->
                val cite = if (s.sourceRank != null) " `[#${s.sourceRank} ${s.sourceDomain.orEmpty()}]`" else ""
                appendLine("- ${s.text}$cite")
            }
            appendLine()
        }

        if (extraction.corroboratedClaims.isNotEmpty()) {
            appendLine("## Cross-Domain Corroborated Claims")
            extraction.corroboratedClaims.forEach { c ->
                val domains = c.supportingDomains.joinToString(", ")
                appendLine("- ${c.claim} _(corroborated by ${c.supportingDomains.size} domains: $domains)_")
            }
            appendLine()
        }

        if (extraction.consensusKeyphrases.isNotEmpty()) {
            appendLine("## Cross-Algorithm Consensus Keyphrases (TextRank + RAKE + YAKE!)")
            appendLine(
                extraction.consensusKeyphrases.joinToString(", ") { kp ->
                    "`${kp.phrase}` (${kp.algorithm})"
                }
            )
            appendLine()
        }

        if (extraction.knowledgeTriples.isNotEmpty()) {
            appendLine("## Extracted Knowledge Triples (Subject — Predicate → Object)")
            extraction.knowledgeTriples.forEach { t ->
                val cite = if (t.sourceRank != null) " `[#${t.sourceRank}]`" else ""
                appendLine("- **${t.subject}** *${t.predicate}* **${t.obj}**$cite")
            }
            appendLine()
        }

        if (extraction.metricComparisons.isNotEmpty()) {
            appendLine("## Quantitative Metrics Across Sources")
            appendLine("| Source | Metric | Context |")
            appendLine("| --- | --- | --- |")
            extraction.metricComparisons.forEach { m ->
                appendLine("| #${m.sourceRank} ${m.sourceDomain} | `${m.metricValue}` | ${m.context.replace("|", "/")} |")
            }
            appendLine()
        }

        val t7 = extraction.trec7Insights
        if (t7.klDivergenceTerms.isNotEmpty() || t7.wordContributionTerms.isNotEmpty() || t7.semanticForest.isNotEmpty()) {
            appendLine("## TREC-7 Algorithmic Lab Telemetry")
            appendLine(
                "- **CLARIT Adaptive Threshold:** `${String.format(Locale.US, "%.2f", t7.adaptiveThreshold)}` " +
                    "(${t7.highConfidenceDocs} high-confidence / ${t7.relevantDocs} relevant) · " +
                    "**Feature Reduction:** `${t7.originalFeatureDims} → ${t7.reducedFeatureDims}` dims"
            )
            if (t7.klDivergenceTerms.isNotEmpty()) {
                appendLine("- **KL-Divergence Expansion (FUB):** ${t7.klDivergenceTerms.joinToString(", ") { "`${it.phrase}`" }}")
            }
            if (t7.wordContributionTerms.isNotEmpty()) {
                appendLine("- **Word-Contribution Expansion (KDD):** ${t7.wordContributionTerms.joinToString(", ") { "`${it.phrase}`" }}")
            }
            if (t7.semanticForest.isNotEmpty()) {
                appendLine("- **Semantic Forest (DoD):**")
                t7.semanticForest.forEach { node ->
                    appendLine("  - **${node.rootConcept}** → ${node.childConcepts.joinToString(", ")}")
                }
            }
            appendLine()
        }

        if (extraction.entities.isNotEmpty()) {
            appendLine("## Structured Entities & Identifiers")
            appendLine(extraction.entities.joinToString(" · ") { "[${it.kind.label}] `${it.text}`" })
            appendLine()
        }

        if (results.isNotEmpty()) {
            appendLine("## Top Ranked Sources")
            results.take(8).forEachIndexed { idx, r ->
                appendLine("${idx + 1}. [${r.title}](${r.url}) — score `${String.format(Locale.US, "%.2f", r.breakdown.finalScore)}` (${r.engines.joinToString(", ")})")
            }
        }
    }

    private fun clusterResults(
        results: List<RankedSearchResult>,
        queryTerms: List<String>,
        similarityThreshold: Double
    ): List<TopicCluster> {
        if (results.size < 3) return emptyList()

        val queryStems = queryTerms.map { TextAnalysis.stemToken(it) }.toSet()
        val n = results.size
        val docTokens = results.map { r ->
            TextAnalysis.tokenize("${r.title} ${r.content}")
                .filter { it.length >= 3 && it !in TextAnalysis.STOPWORDS && !it.all(Char::isDigit) }
        }

        val df = HashMap<String, Int>()
        val docStems = docTokens.map { toks ->
            val stems = toks.map { TextAnalysis.stemToken(it) }
            stems.toSet().forEach { s -> df[s] = (df[s] ?: 0) + 1 }
            stems
        }

        val vectors = docStems.map { stems ->
            val vec = HashMap<String, Double>()
            stems.forEach { s ->
                val baseWeight = if (s in queryStems) 0.25 else 1.0
                vec[s] = (vec[s] ?: 0.0) + baseWeight
            }
            vec.replaceAll { s, tf ->
                val idf = ln((n + 1.0) / ((df[s] ?: 1) + 0.5)) + 1.0
                tf * idf
            }
            vec
        }

        val clusterMembers = mutableListOf<MutableList<Int>>()
        val clusterCentroids = mutableListOf<MutableMap<String, Double>>()

        for (i in results.indices) {
            val vec = vectors[i]
            var bestCluster = -1
            var bestSim = similarityThreshold

            for (cIdx in clusterCentroids.indices) {
                val sim = AlgorithmicExtractors.cosineSimilarity(vec, clusterCentroids[cIdx])
                if (sim >= bestSim) {
                    bestSim = sim
                    bestCluster = cIdx
                }
            }

            if (bestCluster == -1) {
                clusterMembers.add(mutableListOf(i))
                clusterCentroids.add(HashMap(vec))
            } else {
                clusterMembers[bestCluster].add(i)
                val centroid = clusterCentroids[bestCluster]
                vec.forEach { (k, v) -> centroid[k] = (centroid[k] ?: 0.0) + v }
            }
        }

        return clusterMembers.mapIndexedNotNull { idx, members ->
            if (members.size < 2) return@mapIndexedNotNull null
            buildClusterLabel(idx, members, results, docTokens, queryStems)
        }.sortedByDescending { it.resultIds.size }.take(5)
    }

    private fun buildClusterLabel(
        clusterIndex: Int,
        members: List<Int>,
        results: List<RankedSearchResult>,
        docTokens: List<List<String>>,
        queryStems: Set<String>
    ): TopicCluster {
        val termFreq = HashMap<String, Int>()
        val stemToWord = HashMap<String, String>()
        for (idx in members) {
            for (tok in docTokens[idx]) {
                val stem = TextAnalysis.stemToken(tok)
                if (stem in queryStems) continue
                termFreq[stem] = (termFreq[stem] ?: 0) + 1
                stemToWord.putIfAbsent(stem, tok)
            }
        }

        val topKeywords = termFreq.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { stemToWord[it.key] ?: it.key }

        val label = topKeywords.take(2)
            .joinToString(" · ") { word -> word.replaceFirstChar { it.uppercase() } }
            .ifBlank { "Topic ${clusterIndex + 1}" }

        return TopicCluster(
            id = "cluster_$clusterIndex",
            label = label,
            keywords = topKeywords,
            resultIds = members.map { results[it].id }.toSet()
        )
    }
}
