package com.example.search.engine

import java.util.Locale
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

data class RankComparisonSummary(
    val baselineLabel: String = "BM25F+RRF",
    val kendallTau: Double = 1.0,
    val movedUpCount: Int = 0,
    val movedDownCount: Int = 0,
    val rankDeltas: Map<String, Int> = emptyMap()
)

/**
 * Pure-Kotlin implementations of the 6 advanced upgrades unlocked by the TREC-7 suite:
 * - SMART / Rocchio Interactive Relevance Feedback Re-Ranking
 * - Double-Metaphone-Lite Phonetic Resilient Matching (SDR / OCR / CLIR cognates)
 * - TREC Evaluation Lab Live Rank-Diff & Kendall-Tau Rank Correlation
 */
object Trec7AdvancedEngines {

    private const val ROCCHIO_BETA = 0.85   // Positive relevance centroid weight
    private const val ROCCHIO_GAMMA = 0.55  // Negative irrelevance centroid weight

    /**
     * SMART High-Precision / Rocchio Interactive Relevance Feedback:
     * Computes L2-normalized TF-IDF centroids for user-marked Relevant (+) and Irrelevant (-)
     * documents and returns a signed score adjustment for every candidate document.
     */
    fun computeRocchioFeedbackAdjustments(
        docIds: List<String>,
        docTokensList: List<List<String>>,
        positiveIds: Set<String>,
        negativeIds: Set<String>
    ): List<Double> {
        val n = docIds.size
        if (n == 0 || (positiveIds.isEmpty() && negativeIds.isEmpty())) {
            return List(n) { 0.0 }
        }

        val df = HashMap<String, Int>()
        val tfMaps = docTokensList.map { tokens ->
            val m = HashMap<String, Int>()
            for (t in tokens) {
                if (t.length >= 3 && t !in TextAnalysis.STOPWORDS) {
                    m[t] = (m[t] ?: 0) + 1
                }
            }
            for (k in m.keys) df[k] = (df[k] ?: 0) + 1
            m
        }

        val unitVectors = tfMaps.map { tf ->
            val vec = HashMap<String, Double>()
            var normSq = 0.0
            for ((term, count) in tf) {
                val idf = ln(1.0 + n.toDouble() / ((df[term] ?: 1) + 0.5))
                val w = (1.0 + ln(count.toDouble())) * idf
                vec[term] = w
                normSq += w * w
            }
            val norm = sqrt(normSq).coerceAtLeast(1e-9)
            vec.mapValues { it.value / norm }
        }

        val posCentroid = HashMap<String, Double>()
        var posCount = 0
        val negCentroid = HashMap<String, Double>()
        var negCount = 0

        for (i in docIds.indices) {
            val id = docIds[i]
            when {
                id in positiveIds -> {
                    posCount++
                    for ((t, w) in unitVectors[i]) {
                        posCentroid[t] = (posCentroid[t] ?: 0.0) + w
                    }
                }
                id in negativeIds -> {
                    negCount++
                    for ((t, w) in unitVectors[i]) {
                        negCentroid[t] = (negCentroid[t] ?: 0.0) + w
                    }
                }
            }
        }

        if (posCount > 0) {
            for (k in posCentroid.keys.toList()) {
                posCentroid[k] = (posCentroid[k] ?: 0.0) / posCount.toDouble()
            }
        }
        if (negCount > 0) {
            for (k in negCentroid.keys.toList()) {
                negCentroid[k] = (negCentroid[k] ?: 0.0) / negCount.toDouble()
            }
        }

        return docIds.indices.map { idx ->
            val id = docIds[idx]
            val vec = unitVectors[idx]
            val posSim = if (posCount > 0) dotProduct(vec, posCentroid) else 0.0
            val negSim = if (negCount > 0) dotProduct(vec, negCentroid) else 0.0
            val semanticDelta = (ROCCHIO_BETA * posSim - ROCCHIO_GAMMA * negSim) * 3.2
            val explicitAnchor = when {
                id in positiveIds -> 1.8
                id in negativeIds -> -2.4
                else -> 0.0
            }
            (semanticDelta + explicitAnchor).coerceIn(-3.5, 4.0)
        }
    }

    /**
     * Phonetic + OCR/SDR Resilient Scoring:
     * Uses DoubleMetaphoneLite phonetic hashing so speech-recognition errors, OCR misreads,
     * and cross-language cognates (e.g., "markoff" <-> "markov", "dirishlet" <-> "dirichlet")
     * still contribute meaningful relevance signal.
     */
    fun computePhoneticResilienceScores(
        queryTerms: List<String>,
        docTokensList: List<List<String>>
    ): List<Double> {
        val cleanQuery = queryTerms.filter { it.length >= 4 && it.any(Char::isLetter) }.distinct()
        if (cleanQuery.isEmpty() || docTokensList.isEmpty()) return List(docTokensList.size) { 0.0 }

        val queryCodes = cleanQuery.map { term ->
            term to DoubleMetaphoneLite.encode(term)
        }.filter { it.second.length >= 2 }

        if (queryCodes.isEmpty()) return List(docTokensList.size) { 0.0 }

        return docTokensList.map { tokens ->
            if (tokens.isEmpty()) {
                0.0
            } else {
                val exactSet = tokens.toSet()
                val docCodeFreq = HashMap<String, Int>()
                for (tok in tokens) {
                    if (tok.length >= 4 && tok.any(Char::isLetter)) {
                        val code = DoubleMetaphoneLite.encode(tok)
                        if (code.length >= 2) {
                            docCodeFreq[code] = (docCodeFreq[code] ?: 0) + 1
                        }
                    }
                }

                var score = 0.0
                for ((qTerm, qCode) in queryCodes) {
                    val hits = docCodeFreq[qCode] ?: 0
                    if (hits > 0) {
                        // Give full phonetic boost especially when exact lexical spelling differed (SDR/OCR recovery)
                        val recoveryMultiplier = if (qTerm in exactSet) 0.55 else 1.25
                        score += recoveryMultiplier * (1.0 + ln(hits.toDouble()))
                    }
                }
                (score / sqrt(queryCodes.size.toDouble())).coerceIn(0.0, 2.5)
            }
        }
    }

    /**
     * TREC Evaluation Lab: Computes Kendall's tau rank correlation and per-document rank deltas
     * between the current ranked ordering and a baseline ordering (e.g., pure BM25F + RRF).
     * Positive delta (+3) means the document moved UP 3 positions compared to baseline.
     */
    fun computeRankComparison(
        currentIds: List<String>,
        baselineIds: List<String>,
        baselineLabel: String = "BM25F+RRF"
    ): RankComparisonSummary {
        if (currentIds.size < 2 || baselineIds.isEmpty()) {
            return RankComparisonSummary(baselineLabel = baselineLabel, kendallTau = 1.0)
        }

        val baselineRank = HashMap<String, Int>(baselineIds.size)
        baselineIds.forEachIndexed { idx, id -> baselineRank[id] = idx }

        val deltas = HashMap<String, Int>(currentIds.size)
        var movedUp = 0
        var movedDown = 0
        val mappedBaselinePositions = mutableListOf<Int>()

        currentIds.forEachIndexed { curIdx, id ->
            val baseIdx = baselineRank[id] ?: curIdx
            val delta = baseIdx - curIdx
            deltas[id] = delta
            if (delta > 0) movedUp++ else if (delta < 0) movedDown++
            mappedBaselinePositions.add(baseIdx)
        }

        // Exact Kendall's tau on the common items
        val m = mappedBaselinePositions.size
        var concordant = 0
        var discordant = 0
        for (i in 0 until m) {
            for (j in (i + 1) until m) {
                if (mappedBaselinePositions[i] < mappedBaselinePositions[j]) {
                    concordant++
                } else if (mappedBaselinePositions[i] > mappedBaselinePositions[j]) {
                    discordant++
                }
            }
        }
        val totalPairs = (m * (m - 1)) / 2.0
        val tau = if (totalPairs > 0.0) {
            ((concordant - discordant) / totalPairs).coerceIn(-1.0, 1.0)
        } else {
            1.0
        }

        return RankComparisonSummary(
            baselineLabel = baselineLabel,
            kendallTau = tau,
            movedUpCount = movedUp,
            movedDownCount = movedDown,
            rankDeltas = deltas
        )
    }

    private fun dotProduct(a: Map<String, Double>, b: Map<String, Double>): Double {
        var sum = 0.0
        val (small, large) = if (a.size <= b.size) a to b else b to a
        for ((k, v) in small) {
            val bv = large[k]
            if (bv != null) sum += v * bv
        }
        return sum
    }
}

/**
 * Lightweight phonetic encoder (Metaphone-inspired) for SDR/OCR/CLIR cognate resilience.
 */
object DoubleMetaphoneLite {
    fun encode(word: String, maxLen: Int = 6): String {
        var s = word.lowercase(Locale.ROOT).filter { it in 'a'..'z' }
        if (s.length < 2) return s

        // Normalize common phonetic digraphs & silent prefixes
        s = when {
            s.startsWith("kn") || s.startsWith("gn") || s.startsWith("pn") || s.startsWith("wr") -> s.drop(1)
            s.startsWith("x") -> "s" + s.drop(1)
            else -> s
        }

        s = s
            .replace("tion", "xn")
            .replace("sion", "xn")
            .replace("tch", "x")
            .replace("sch", "sk")
            .replace("ph", "f")
            .replace("gh", "f")
            .replace("ck", "k")
            .replace("qu", "kw")
            .replace("sh", "x")
            .replace("ch", "x")
            .replace("th", "0")
            .replace("wh", "w")
            .replace("dg", "j")

        val out = StringBuilder()
        var prev = '\u0000'
        for (i in s.indices) {
            val ch = s[i]
            val mapped = when (ch) {
                'a', 'e', 'i', 'o', 'u', 'y' -> if (i == 0) 'a' else '\u0000'
                'c' -> {
                    val next = s.getOrNull(i + 1)
                    if (next == 'e' || next == 'i' || next == 'y') 's' else 'k'
                }
                'g' -> {
                    val next = s.getOrNull(i + 1)
                    if (next == 'e' || next == 'i' || next == 'y') 'j' else 'k'
                }
                'q' -> 'k'
                'z' -> 's'
                'v', 'f' -> 'f'
                'w' -> 'f'
                'h' -> '\u0000'
                else -> ch
            }
            if (mapped != '\u0000' && mapped != prev) {
                out.append(mapped)
                prev = mapped
                if (out.length >= maxLen) break
            }
        }
        return out.toString().take(min(maxLen, out.length))
    }
}
