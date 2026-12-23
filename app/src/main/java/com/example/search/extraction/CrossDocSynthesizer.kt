package com.example.search.extraction

import com.example.search.engine.RankedSearchResult
import com.example.search.engine.TextAnalysis
import kotlin.math.ln

/**
 * Deterministic cross-document synthesis algorithms:
 * 1. Independent-Domain Claim Corroboration: clusters semantically overlapping statements
 *    across >= 2 distinct root domains using TF-IDF cosine + stem Jaccard consensus.
 * 2. Quantitative Metric Comparison Extractor: surfaces benchmarks, percentages, latencies,
 *    parameters, and numeric measurements alongside their local phrase context & source rank.
 */
object CrossDocSynthesizer {

    private val SENTENCE_SPLIT = Regex("""(?<=[.!?])\s+|\n+""")
    private val METRIC_REGEX = Regex(
        """(?i)(?:\b\d+(?:\.\d+)?\s*(?:%|ms|us|μs|ns|sec|seconds|s\b|kb|mb|gb|tb|ghz|mhz|fps|rpm|tokens|params|billion|million|x\b|×)|(?:k|b|k1|ndcg|mrr|f1|p99|p95)\s*[=:@]\s*\d+(?:\.\d+)?|\b\d+(?:\.\d+)?\s*(?:times|x)\s+(?:faster|slower|higher|lower|smaller|larger))"""
    )

    private data class CandidateSentence(
        val text: String,
        val domain: String,
        val rank: Int,
        val stems: Set<String>,
        val vector: Map<String, Double>
    )

    fun extractCorroboratedClaims(
        results: List<RankedSearchResult>,
        maxClaims: Int = 5
    ): List<CorroboratedClaim> {
        if (results.size < 2) return emptyList()

        val rawItems = mutableListOf<Triple<String, String, Int>>()
        results.take(12).forEachIndexed { idx, result ->
            val rank = idx + 1
            val combined = result.content.ifBlank { result.title }
            SENTENCE_SPLIT.split(combined)
                .map { it.trim() }
                .filter { it.length in 34..280 }
                .forEach { sentence ->
                    rawItems.add(Triple(sentence, result.rootDomain, rank))
                }
        }
        if (rawItems.size < 2) return emptyList()

        val df = HashMap<String, Int>()
        val stemLists = rawItems.map { (sentence, _, _) ->
            val stems = TextAnalysis.tokenize(sentence)
                .filter { it.length >= 3 && it !in TextAnalysis.STOPWORDS && !it.all(Char::isDigit) }
                .map { TextAnalysis.stemToken(it) }
            stems.toSet().forEach { s -> df[s] = (df[s] ?: 0) + 1 }
            stems
        }

        val n = rawItems.size
        val candidates = rawItems.mapIndexedNotNull { idx, (sentence, domain, rank) ->
            val stems = stemLists[idx]
            if (stems.size < 3) return@mapIndexedNotNull null
            val vec = HashMap<String, Double>()
            stems.forEach { s -> vec[s] = (vec[s] ?: 0.0) + 1.0 }
            vec.replaceAll { s, tf -> tf * (ln((n + 1.0) / ((df[s] ?: 1) + 0.5)) + 1.0) }
            CandidateSentence(
                text = sentence,
                domain = domain,
                rank = rank,
                stems = stems.toSet(),
                vector = vec
            )
        }

        val visited = BooleanArray(candidates.size)
        val claims = mutableListOf<CorroboratedClaim>()

        for (i in candidates.indices) {
            if (visited[i]) continue
            val seed = candidates[i]
            val group = mutableListOf(seed)
            var simSum = 0.0

            for (j in (i + 1) until candidates.size) {
                if (visited[j]) continue
                val other = candidates[j]
                if (other.domain == seed.domain) continue

                val cos = AlgorithmicExtractors.cosineSimilarity(seed.vector, other.vector)
                val shared = seed.stems.intersect(other.stems).size
                val union = seed.stems.union(other.stems).size.coerceAtLeast(1)
                val jaccard = shared.toDouble() / union

                if ((cos >= 0.24 && shared >= 2) || (jaccard >= 0.22 && shared >= 3)) {
                    visited[j] = true
                    group.add(other)
                    simSum += cos.coerceAtLeast(jaccard)
                }
            }

            val distinctDomains = group.map { it.domain }.distinct()
            if (distinctDomains.size >= 2) {
                visited[i] = true
                // Choose the most informative, well-sized canonical sentence from the group
                val canonical = group
                    .sortedWith(
                        compareBy<CandidateSentence> { it.rank }
                            .thenByDescending { it.stems.size }
                    )
                    .first()
                val avgSim = simSum / (group.size - 1).coerceAtLeast(1)
                val consensus = (distinctDomains.size * 0.55 + avgSim * 0.45)

                claims.add(
                    CorroboratedClaim(
                        claim = canonical.text,
                        supportingDomains = distinctDomains,
                        sourceRanks = group.map { it.rank }.distinct().sorted(),
                        consensusScore = consensus
                    )
                )
            }
        }

        return claims
            .sortedWith(
                compareByDescending<CorroboratedClaim> { it.supportingDomains.size }
                    .thenByDescending { it.consensusScore }
            )
            .take(maxClaims)
    }

    fun extractMetricComparisons(
        results: List<RankedSearchResult>,
        maxRows: Int = 8
    ): List<MetricComparisonRow> {
        if (results.isEmpty()) return emptyList()

        val rows = mutableListOf<MetricComparisonRow>()
        val seen = HashSet<String>()

        results.take(10).forEachIndexed { idx, result ->
            val rank = idx + 1
            val sourceText = "${result.title}. ${result.content}"
            METRIC_REGEX.findAll(sourceText).forEach { match ->
                val rawMetric = match.value.trim().replace(Regex("\\s+"), " ")
                val dedupKey = "${result.rootDomain}|${rawMetric.lowercase()}"
                if (rawMetric.length >= 2 && seen.add(dedupKey)) {
                    val context = extractContextWindow(sourceText, match.range.first, match.range.last)
                    rows.add(
                        MetricComparisonRow(
                            sourceDomain = result.rootDomain,
                            sourceRank = rank,
                            metricValue = rawMetric,
                            context = context
                        )
                    )
                }
            }
        }

        return rows.take(maxRows)
    }

    private fun extractContextWindow(text: String, start: Int, endInclusive: Int): String {
        val leftStart = (start - 36).coerceAtLeast(0)
        val rightEnd = (endInclusive + 44).coerceAtMost(text.length)
        var snippet = text.substring(leftStart, rightEnd).replace(Regex("\\s+"), " ").trim()
        if (leftStart > 0) {
            val firstSpace = snippet.indexOf(' ')
            if (firstSpace in 1..14) snippet = snippet.substring(firstSpace + 1)
            snippet = "…$snippet"
        }
        if (rightEnd < text.length) {
            val lastSpace = snippet.lastIndexOf(' ')
            if (lastSpace > snippet.length - 14 && lastSpace > 0) {
                snippet = snippet.substring(0, lastSpace)
            }
            snippet = "$snippet…"
        }
        return snippet
    }
}
