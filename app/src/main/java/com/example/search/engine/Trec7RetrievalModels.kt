package com.example.search.engine

import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin implementation of classic NIST TREC-7 (SP 500-242) Retrieval, Indexing,
 * Two-Stage Feedback, Spreading Activation, Feature Reduction, and Adaptive Filtering algorithms:
 *
 * - BBN Hidden Markov Model (HMM) / Twenty-One Statistical Language Model (pp. 133, 227)
 * - Johns Hopkins Hybrid Character N-Gram + Word Indexing (p. 419)
 * - UMass INQUERY Belief Network + AT&T Pivoted Length Normalization (pp. 201, 239)
 * - PIRCS / Mercure Spreading-Activation Network (pp. 343, 413)
 * - Seoul National Univ. Two-Stage Retrieval with Pseudo-Relevance Feedback (p. 501)
 * - CLARIT Adaptive Filtering Threshold Calibration & Relevance Classification (pp. 149, 443)
 * - Imperial College Feature Reduction & UNC Information Space Normalization (pp. 409, 567)
 */
object Trec7RetrievalModels {

    private const val HMM_DOC_TRANSITION = 0.65       // a_D: probability of emitting from document state
    private const val HMM_DIRICHLET_MU = 35.0         // Dirichlet smoothing prior
    private const val PIVOT_SLOPE = 0.20              // AT&T pivoted length normalization slope
    private const val INQUERY_DEFAULT_BELIEF = 0.40   // UMass INQUERY baseline belief
    private const val SPREADING_DECAY = 0.45          // Mercure/PIRCS 2-hop dampening

    data class CalibratedThreshold(
        val thresholdScore: Double,
        val meanScore: Double,
        val stdDev: Double,
        val highConfidenceCount: Int,
        val relevantCount: Int,
        val probabilities: List<Double>,
        val tiers: List<String>
    )

    data class FeatureSpaceStats(
        val originalDimensions: Int,
        val reducedDimensions: Int,
        val docNormScores: List<Double>
    )

    /**
     * BBN HMM / Twenty-One Statistical Language Model for IR:
     * Two-state generative HMM (Document state D interpolated with Background Collection state C).
     * Computes positive log-likelihood ratio over background:
     *   sum_{q in Q} ln(1 + (a_D * P_dir(q|D)) / ((1 - a_D) * P(q|C)))
     */
    fun computeHmmLanguageModelScores(
        queryStems: List<String>,
        docStemsList: List<List<String>>
    ): List<Double> {
        if (queryStems.isEmpty() || docStemsList.isEmpty()) return List(docStemsList.size) { 0.0 }

        val collectionFreq = HashMap<String, Int>()
        var totalCollectionTokens = 0
        for (stems in docStemsList) {
            totalCollectionTokens += stems.size
            for (s in stems) {
                collectionFreq[s] = (collectionFreq[s] ?: 0) + 1
            }
        }
        val denomCollection = max(1, totalCollectionTokens).toDouble()
        val uniqueQuery = queryStems.distinct()

        return docStemsList.map { docStems ->
            if (docStems.isEmpty()) {
                0.0
            } else {
                val docLen = docStems.size.toDouble()
                val docTf = HashMap<String, Int>()
                for (s in docStems) {
                    docTf[s] = (docTf[s] ?: 0) + 1
                }

                var logOddsSum = 0.0
                for (q in uniqueQuery) {
                    val tf = (docTf[q] ?: 0).toDouble()
                    val pCollection = ((collectionFreq[q] ?: 0).toDouble() + 0.5) / (denomCollection + 1.0)
                    // Dirichlet-smoothed document emission probability
                    val pDocDirichlet = (tf + HMM_DIRICHLET_MU * pCollection) / (docLen + HMM_DIRICHLET_MU)
                    val mixtureRatio = (HMM_DOC_TRANSITION * pDocDirichlet) /
                        ((1.0 - HMM_DOC_TRANSITION) * pCollection).coerceAtLeast(1e-9)
                    // Only reward positive information over background baseline
                    val backgroundBaseline = HMM_DOC_TRANSITION / (1.0 - HMM_DOC_TRANSITION)
                    val excess = (mixtureRatio / backgroundBaseline).coerceAtLeast(0.01)
                    if (tf > 0.0) {
                        logOddsSum += ln(1.0 + excess)
                    }
                }
                // Normalize by query length so score stays commensurate with BM25F
                (logOddsSum / sqrt(uniqueQuery.size.toDouble())).coerceAtLeast(0.0)
            }
        }
    }

    /**
     * Johns Hopkins Hybrid Character N-Gram + Word Indexing (HAIRCUT-style):
     * Extracts character 4-grams & 5-grams across query and document strings, computes
     * IDF-weighted cosine similarity. Naturally handles morphology, compound words,
     * OCR/ASR transcription noise (SDR), and cross-language cognates (CLIR).
     */
    fun computeHybridNgramScores(
        queryText: String,
        docTexts: List<String>,
        nMin: Int = 4,
        nMax: Int = 5
    ): List<Double> {
        val queryGrams = extractCharNgrams(queryText, nMin, nMax)
        if (queryGrams.isEmpty() || docTexts.isEmpty()) return List(docTexts.size) { 0.0 }

        val docGramMaps = docTexts.map { extractCharNgrams(it, nMin, nMax) }
        val nDocs = docTexts.size.toDouble()

        val df = HashMap<String, Int>()
        for (gram in queryGrams.keys) {
            var count = 0
            for (dm in docGramMaps) {
                if (gram in dm) count++
            }
            df[gram] = count
        }

        val queryWeights = HashMap<String, Double>()
        var qNormSq = 0.0
        for ((gram, tf) in queryGrams) {
            val idf = ln(1.0 + (nDocs + 0.5) / ((df[gram] ?: 0) + 0.5))
            val w = (1.0 + ln(tf.toDouble())) * idf
            queryWeights[gram] = w
            qNormSq += w * w
        }
        val qNorm = sqrt(qNormSq).coerceAtLeast(1e-9)

        return docGramMaps.map { dm ->
            if (dm.isEmpty()) {
                0.0
            } else {
                var dot = 0.0
                var dNormSq = 0.0
                for ((gram, tf) in dm) {
                    val qw = queryWeights[gram]
                    val dTfW = 1.0 + ln(tf.toDouble())
                    if (qw != null) {
                        val idf = ln(1.0 + (nDocs + 0.5) / ((df[gram] ?: 0) + 0.5))
                        val dw = dTfW * idf
                        dot += qw * dw
                        dNormSq += dw * dw
                    } else {
                        dNormSq += dTfW * dTfW * 0.35
                    }
                }
                val dNorm = sqrt(dNormSq).coerceAtLeast(1e-9)
                // Scale cosine [0, 1] into ranker signal scale [0, 2.5]
                ((dot / (qNorm * dNorm)) * 2.5).coerceIn(0.0, 2.5)
            }
        }
    }

    /**
     * UMass INQUERY Inference Network Belief + AT&T Pivoted Unique Length Normalization:
     * Computes pivoted TF normalization with unique-term count pivot, then aggregates
     * per-term beliefs via INQUERY's probabilistic inference formula.
     */
    fun computeInqueryPivotedScores(
        queryStems: List<String>,
        docStemsList: List<List<String>>
    ): List<Double> {
        if (queryStems.isEmpty() || docStemsList.isEmpty()) return List(docStemsList.size) { 0.0 }

        val nDocs = docStemsList.size.toDouble()
        val uniqueCounts = docStemsList.map { it.distinct().size.coerceAtLeast(1) }
        val avgUnique = max(1.0, uniqueCounts.average())
        val uniqueQuery = queryStems.distinct()

        val dfMap = HashMap<String, Int>()
        for (q in uniqueQuery) {
            dfMap[q] = docStemsList.count { q in it }
        }

        return docStemsList.mapIndexed { idx, stems ->
            if (stems.isEmpty()) {
                0.0
            } else {
                val tfMap = HashMap<String, Int>()
                for (s in stems) tfMap[s] = (tfMap[s] ?: 0) + 1
                val pivotedNorm = (1.0 - PIVOT_SLOPE) + PIVOT_SLOPE * (uniqueCounts[idx] / avgUnique)

                var beliefSum = 0.0
                for (q in uniqueQuery) {
                    val tf = tfMap[q] ?: 0
                    val tfNorm = if (tf > 0) {
                        val logTf = (1.0 + ln(tf.toDouble())) / (1.0 + ln(stems.size.toDouble().coerceAtLeast(1.0) / uniqueCounts[idx]))
                        (logTf / pivotedNorm).coerceIn(0.0, 1.0)
                    } else {
                        0.0
                    }
                    val df = (dfMap[q] ?: 0).toDouble()
                    val idfNorm = (ln((nDocs + 0.5) / (df + 0.5)) / ln(nDocs + 1.0)).coerceIn(0.0, 1.0)
                    val belief = INQUERY_DEFAULT_BELIEF + (1.0 - INQUERY_DEFAULT_BELIEF) * tfNorm * idfNorm
                    beliefSum += belief
                }
                // Excess belief above baseline (0.40) scaled for combination
                val avgBelief = beliefSum / uniqueQuery.size.toDouble()
                ((avgBelief - INQUERY_DEFAULT_BELIEF) * 3.5).coerceAtLeast(0.0)
            }
        }
    }

    /**
     * PIRCS / Mercure Spreading-Activation Network:
     * 3-layer bipartite network (Query -> Documents -> Associated Terms -> Documents).
     * Propagates activation forward from Stage-1 activated docs to high-IDF corpus terms,
     * then back to documents, rewarding conceptually connected results.
     */
    fun computeSpreadingActivationScores(
        stage1Scores: List<Double>,
        docStemsList: List<List<String>>,
        queryStems: Set<String>
    ): List<Double> {
        val n = docStemsList.size
        if (n < 2 || stage1Scores.size != n) return List(n) { 0.0 }

        val maxS1 = stage1Scores.maxOrNull()?.coerceAtLeast(1e-6) ?: 1.0
        val initActivation = stage1Scores.map { tanh(it / maxS1) }

        val df = HashMap<String, Int>()
        for (stems in docStemsList) {
            for (s in stems.distinct()) {
                if (s.length >= 3 && s !in TextAnalysis.STOPWORDS) {
                    df[s] = (df[s] ?: 0) + 1
                }
            }
        }

        // Hop 1: Activate term nodes from top-activated documents
        val termActivation = HashMap<String, Double>()
        val topIndices = initActivation.indices.sortedByDescending { initActivation[it] }.take(min(6, n))
        for (docIdx in topIndices) {
            val docAct = initActivation[docIdx]
            if (docAct <= 0.05) continue
            val stems = docStemsList[docIdx]
            val docLenNorm = sqrt(stems.size.toDouble().coerceAtLeast(1.0))
            val tf = HashMap<String, Int>()
            for (s in stems) {
                if (s.length >= 3 && s !in TextAnalysis.STOPWORDS) {
                    tf[s] = (tf[s] ?: 0) + 1
                }
            }
            for ((term, count) in tf) {
                val docFreq = df[term] ?: 1
                if (docFreq < 2 && term !in queryStems) continue
                val idf = ln(1.0 + n.toDouble() / docFreq.toDouble())
                val edgeWeight = (count / docLenNorm) * idf
                termActivation[term] = (termActivation[term] ?: 0.0) + docAct * edgeWeight
            }
        }

        val topActivatedTerms = termActivation.entries
            .sortedByDescending { it.value }
            .take(16)
            .associate { it.key to it.value }
        val maxTermAct = topActivatedTerms.values.maxOrNull()?.coerceAtLeast(1e-6) ?: 1.0

        // Hop 2: Spread activation back from activated term nodes to all documents
        return docStemsList.map { stems ->
            if (stems.isEmpty() || topActivatedTerms.isEmpty()) {
                0.0
            } else {
                val unique = stems.toSet()
                var received = 0.0
                for ((term, act) in topActivatedTerms) {
                    if (term in unique) {
                        received += (act / maxTermAct)
                    }
                }
                (tanh(received / 4.5) * SPREADING_DECAY * 2.4).coerceIn(0.0, 1.5)
            }
        }
    }

    /**
     * Seoul National Univ. Two-Stage Retrieval Model (Pseudo-Relevance Feedback Re-Ranking):
     * Uses top-K Stage-1 documents to build a KL-Divergence + Rocchio feedback expansion model,
     * then scores all candidates against the expanded feedback terms in Stage 2.
     */
    fun computeTwoStagePrfScores(
        stage1Scores: List<Double>,
        docTokensList: List<List<String>>,
        queryTerms: Set<String>,
        topK: Int = 5
    ): List<Double> {
        val n = docTokensList.size
        if (n < 3 || stage1Scores.size != n) return List(n) { 0.0 }

        val topIndices = stage1Scores.indices
            .sortedByDescending { stage1Scores[it] }
            .take(min(topK, n))

        val corpusFreq = HashMap<String, Int>()
        var totalCorpus = 0
        for (tokens in docTokensList) {
            for (t in tokens) {
                if (t.length >= 3 && t !in TextAnalysis.STOPWORDS) {
                    corpusFreq[t] = (corpusFreq[t] ?: 0) + 1
                    totalCorpus++
                }
            }
        }
        if (totalCorpus == 0) return List(n) { 0.0 }

        val relFreq = HashMap<String, Int>()
        var totalRel = 0
        for (idx in topIndices) {
            for (t in docTokensList[idx]) {
                if (t.length >= 3 && t !in TextAnalysis.STOPWORDS && t !in queryTerms) {
                    relFreq[t] = (relFreq[t] ?: 0) + 1
                    totalRel++
                }
            }
        }
        if (totalRel == 0) return List(n) { 0.0 }

        // Select top expansion terms via KL-divergence
        val feedbackWeights = relFreq.entries.mapNotNull { (term, rCount) ->
            if (rCount < 2) return@mapNotNull null
            val pRel = rCount.toDouble() / totalRel.toDouble()
            val pCorp = ((corpusFreq[term] ?: 1).toDouble() / totalCorpus.toDouble()).coerceAtLeast(1e-6)
            val kl = pRel * ln(pRel / pCorp)
            if (kl > 0.0) term to kl else null
        }.sortedByDescending { it.second }.take(10).toMap()

        if (feedbackWeights.isEmpty()) return List(n) { 0.0 }
        val maxKl = feedbackWeights.values.maxOrNull()?.coerceAtLeast(1e-6) ?: 1.0

        return docTokensList.map { tokens ->
            if (tokens.isEmpty()) {
                0.0
            } else {
                val tf = HashMap<String, Int>()
                for (t in tokens) tf[t] = (tf[t] ?: 0) + 1
                var score = 0.0
                for ((term, weight) in feedbackWeights) {
                    val count = tf[term] ?: 0
                    if (count > 0) {
                        score += (weight / maxKl) * (1.0 + ln(count.toDouble()))
                    }
                }
                (score / 3.0).coerceIn(0.0, 2.0)
            }
        }
    }

    /**
     * CLARIT Adaptive Filtering Threshold Calibration + LIA Document Relevance Classification:
     * Models score distribution via logistic calibration relative to corpus mean and stdDev,
     * outputting a calibrated relevance probability (0..1) and discrete relevance tier.
     */
    fun calibrateAdaptiveThreshold(scores: List<Double>): CalibratedThreshold {
        if (scores.isEmpty()) {
            return CalibratedThreshold(0.0, 0.0, 0.0, 0, 0, emptyList(), emptyList())
        }
        val mean = scores.average()
        val variance = scores.sumOf { (it - mean) * (it - mean) } / scores.size.toDouble()
        val std = sqrt(variance).coerceAtLeast(0.15)
        // Adaptive dissemination threshold tau* = mean + 0.35 * std
        val threshold = mean + 0.35 * std

        val probs = scores.map { s ->
            val z = ((s - threshold) / std).coerceIn(-6.0, 6.0)
            1.0 / (1.0 + exp(-1.35 * z))
        }
        val tiers = probs.map { p ->
            when {
                p >= 0.72 -> "High Match"
                p >= 0.45 -> "Relevant"
                p >= 0.25 -> "Borderline"
                else -> "Low Signal"
            }
        }
        return CalibratedThreshold(
            thresholdScore = threshold,
            meanScore = mean,
            stdDev = std,
            highConfidenceCount = probs.count { it >= 0.72 },
            relevantCount = probs.count { it >= 0.45 },
            probabilities = probs,
            tiers = tiers
        )
    }

    /**
     * Imperial College Feature Reduction + UNC Information Space Normalization:
     * Retains only top informative vocabulary dimensions (by IDF * variance proxy),
     * L2-normalizes each document vector in the reduced space, and computes projection
     * similarity against the normalized corpus query centroid.
     */
    fun normalizeInformationSpace(
        docTokensList: List<List<String>>,
        queryTerms: List<String>,
        maxFeatures: Int = 48
    ): FeatureSpaceStats {
        if (docTokensList.isEmpty()) return FeatureSpaceStats(0, 0, emptyList())

        val n = docTokensList.size.toDouble()
        val df = HashMap<String, Int>()
        val tfPerDoc = docTokensList.map { tokens ->
            val m = HashMap<String, Int>()
            for (t in tokens) {
                if (t.length >= 3 && t !in TextAnalysis.STOPWORDS) {
                    m[t] = (m[t] ?: 0) + 1
                }
            }
            for (k in m.keys) df[k] = (df[k] ?: 0) + 1
            m
        }

        val originalDims = df.size
        if (originalDims == 0) return FeatureSpaceStats(0, 0, List(docTokensList.size) { 0.0 })

        // Feature Reduction: score each feature by TF-IDF information variance & retain top K
        val querySet = queryTerms.toSet()
        val reducedVocab = df.entries
            .map { (term, docFreq) ->
                val idf = ln(1.0 + n / (docFreq + 0.5))
                val p = docFreq / n
                val entropy = -(p * ln(p.coerceAtLeast(1e-6)) + (1.0 - p).coerceAtLeast(1e-6) * ln((1.0 - p).coerceAtLeast(1e-6)))
                val bonus = if (term in querySet) 2.5 else 1.0
                term to (idf * (0.5 + entropy) * bonus)
            }
            .sortedByDescending { it.second }
            .take(min(maxFeatures, originalDims))
            .map { it.first }
            .toSet()

        // L2-normalize each document in reduced information space
        val normalizedVecs = tfPerDoc.map { tfMap ->
            val vec = HashMap<String, Double>()
            var normSq = 0.0
            for ((term, count) in tfMap) {
                if (term !in reducedVocab) continue
                val idf = ln(1.0 + n / ((df[term] ?: 1) + 0.5))
                val w = (1.0 + ln(count.toDouble())) * idf
                vec[term] = w
                normSq += w * w
            }
            val norm = sqrt(normSq).coerceAtLeast(1e-9)
            vec.mapValues { it.value / norm }
        }

        // Compute normalized centroid across the information space
        val centroid = HashMap<String, Double>()
        for (vec in normalizedVecs) {
            for ((term, w) in vec) {
                centroid[term] = (centroid[term] ?: 0.0) + w
            }
        }
        val cNorm = sqrt(centroid.values.sumOf { it * it }).coerceAtLeast(1e-9)
        val unitCentroid = centroid.mapValues { it.value / cNorm }

        val projections = normalizedVecs.map { vec ->
            var dot = 0.0
            for ((term, w) in vec) {
                dot += w * (unitCentroid[term] ?: 0.0)
            }
            dot.coerceIn(0.0, 1.0)
        }

        return FeatureSpaceStats(
            originalDimensions = originalDims,
            reducedDimensions = reducedVocab.size,
            docNormScores = projections
        )
    }

    internal fun extractCharNgrams(text: String, nMin: Int = 4, nMax: Int = 5): Map<String, Int> {
        val cleaned = text.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{Nd}]+"), " ")
            .trim()
        if (cleaned.isEmpty()) return emptyMap()

        val counts = HashMap<String, Int>()
        val words = cleaned.split(" ").filter { it.length >= 2 }
        for (word in words) {
            val padded = "^$word$"
            for (n in nMin..nMax) {
                if (padded.length < n) continue
                for (i in 0..(padded.length - n)) {
                    val gram = padded.substring(i, i + n)
                    counts[gram] = (counts[gram] ?: 0) + 1
                }
            }
        }
        return counts
    }
}
