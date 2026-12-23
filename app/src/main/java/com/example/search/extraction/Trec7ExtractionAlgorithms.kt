package com.example.search.extraction

import com.example.search.engine.ParsedQuery
import com.example.search.engine.RankedSearchResult
import com.example.search.engine.TextAnalysis
import com.example.search.engine.Trec7RetrievalModels
import java.util.Locale
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

data class ThesaurusEntry(
    val queryTerm: String,
    val relatedTerms: List<String>,
    val associationScore: Double
)

data class SemanticForestNode(
    val rootConcept: String,
    val childConcepts: List<String>,
    val documentRanks: List<Int>,
    val coverageRatio: Double
)

data class ClickIrLink(
    val concept: String,
    val linkedRanks: List<Int>,
    val strength: Double
)

data class DocumentThumbnailStrip(
    val resultId: String,
    val segmentDensities: List<Float>,
    val dominantSignal: String
)

data class Trec7CorpusInsights(
    val klDivergenceTerms: List<ScoredPhrase> = emptyList(),
    val wordContributionTerms: List<ScoredPhrase> = emptyList(),
    val autoThesaurus: List<ThesaurusEntry> = emptyList(),
    val semanticForest: List<SemanticForestNode> = emptyList(),
    val shortPrecisionQuery: String? = null,
    val clickIrLinks: List<ClickIrLink> = emptyList(),
    val adaptiveThreshold: Double = 0.0,
    val highConfidenceDocs: Int = 0,
    val relevantDocs: Int = 0,
    val originalFeatureDims: Int = 0,
    val reducedFeatureDims: Int = 0,
    val documentThumbnails: Map<String, DocumentThumbnailStrip> = emptyMap()
)

/**
 * Pure-Kotlin implementation of TREC-7 (SP 500-242) Query Expansion, Thesaurus Construction,
 * Semantic Forests, Short Precision Query Distillation, ClickIR Dynamic Hypertext, and
 * NMSU Document Thumbnail Visualization algorithms.
 */
object Trec7ExtractionAlgorithms {

    fun analyzeCorpus(
        results: List<RankedSearchResult>,
        parsedQuery: ParsedQuery
    ): Trec7CorpusInsights {
        if (results.isEmpty()) return Trec7CorpusInsights()

        val docTokens = results.map { TextAnalysis.tokenize("${it.title} ${it.content}") }
        val existingQuery = parsedQuery.terms.map { it.lowercase(Locale.ROOT) }.toSet()

        val klTerms = extractKlDivergenceTerms(docTokens, existingQuery, maxTerms = 6)
        val wcTerms = extractWordContributionTerms(docTokens, existingQuery, maxTerms = 6)
        val thesaurus = buildAutomaticThesaurus(parsedQuery.terms, docTokens, maxEntries = 4)
        val forest = buildSemanticForest(docTokens, maxTrees = 4)
        val shortQuery = deriveShortPrecisionQuery(parsedQuery.terms, docTokens)
        val clickIr = buildClickIrHypertextLinks(results, docTokens, existingQuery, maxLinks = 6)

        val calibration = Trec7RetrievalModels.calibrateAdaptiveThreshold(
            results.map { it.breakdown.finalScore }
        )
        val featureStats = Trec7RetrievalModels.normalizeInformationSpace(
            docTokensList = docTokens,
            queryTerms = parsedQuery.terms
        )

        val expansionSet = (klTerms.map { it.phrase } + wcTerms.map { it.phrase }).toSet()
        val thumbnails = results.associate { r ->
            r.id to buildDocumentThumbnail(
                result = r,
                queryTerms = existingQuery,
                expansionTerms = expansionSet
            )
        }

        return Trec7CorpusInsights(
            klDivergenceTerms = klTerms,
            wordContributionTerms = wcTerms,
            autoThesaurus = thesaurus,
            semanticForest = forest,
            shortPrecisionQuery = shortQuery,
            clickIrLinks = clickIr,
            adaptiveThreshold = calibration.thresholdScore,
            highConfidenceDocs = calibration.highConfidenceCount,
            relevantDocs = calibration.relevantCount,
            originalFeatureDims = featureStats.originalDimensions,
            reducedFeatureDims = featureStats.reducedDimensions,
            documentThumbnails = thumbnails
        )
    }

    /**
     * Fondazione Ugo Bordoni / Univ. of Avignon (TREC-7 p. 363):
     * Information-Theoretic Term Selection for Automatic Query Expansion via Kullback–Leibler
     * Divergence between top pseudo-relevant documents (R) and the full corpus (C):
     *   KLD(t) = P_R(t) * log2(P_R(t) / P_C(t))
     */
    fun extractKlDivergenceTerms(
        docTokensList: List<List<String>>,
        existingQueryTerms: Set<String>,
        topR: Int = 5,
        maxTerms: Int = 6
    ): List<ScoredPhrase> {
        if (docTokensList.size < 2) return emptyList()

        val corpusCounts = HashMap<String, Int>()
        var totalCorpus = 0
        for (tokens in docTokensList) {
            for (t in tokens) {
                if (isCandidateTerm(t)) {
                    corpusCounts[t] = (corpusCounts[t] ?: 0) + 1
                    totalCorpus++
                }
            }
        }
        if (totalCorpus == 0) return emptyList()

        val relDocs = docTokensList.take(min(topR, docTokensList.size))
        val relCounts = HashMap<String, Int>()
        var totalRel = 0
        for (tokens in relDocs) {
            for (t in tokens) {
                if (isCandidateTerm(t) && t !in existingQueryTerms) {
                    relCounts[t] = (relCounts[t] ?: 0) + 1
                    totalRel++
                }
            }
        }
        if (totalRel == 0) return emptyList()

        val ln2 = ln(2.0)
        return relCounts.entries.mapNotNull { (term, rCount) ->
            if (rCount < 2) return@mapNotNull null
            val pRel = rCount.toDouble() / totalRel.toDouble()
            val pCorp = ((corpusCounts[term] ?: 1).toDouble() / totalCorpus.toDouble()).coerceAtLeast(1e-6)
            val kld = pRel * (ln(pRel / pCorp) / ln2)
            if (kld > 0.0) {
                ScoredPhrase(
                    phrase = term,
                    score = kld * 100.0,
                    algorithm = "KL-Div"
                )
            } else {
                null
            }
        }.sortedByDescending { it.score }.take(maxTerms)
    }

    /**
     * KDD R&D Laboratories (TREC-7 p. 433):
     * Query Expansion Method Based on Word Contribution:
     * Evaluates each term's total pairwise contribution to cosine similarity among top documents:
     *   WC(t) = sum_{i < j in R} w_norm(t, d_i) * w_norm(t, d_j)
     */
    fun extractWordContributionTerms(
        docTokensList: List<List<String>>,
        existingQueryTerms: Set<String>,
        topR: Int = 6,
        maxTerms: Int = 6
    ): List<ScoredPhrase> {
        val relDocs = docTokensList.take(min(topR, docTokensList.size))
        if (relDocs.size < 2) return emptyList()

        val n = docTokensList.size.toDouble()
        val df = HashMap<String, Int>()
        for (tokens in docTokensList) {
            for (t in tokens.distinct()) {
                if (isCandidateTerm(t)) df[t] = (df[t] ?: 0) + 1
            }
        }

        val normalizedDocVecs = relDocs.map { tokens ->
            val tf = HashMap<String, Int>()
            for (t in tokens) if (isCandidateTerm(t)) tf[t] = (tf[t] ?: 0) + 1
            val weights = HashMap<String, Double>()
            var normSq = 0.0
            for ((term, count) in tf) {
                val idf = ln(1.0 + n / ((df[term] ?: 1) + 0.5))
                val w = (1.0 + ln(count.toDouble())) * idf
                weights[term] = w
                normSq += w * w
            }
            val norm = sqrt(normSq).coerceAtLeast(1e-9)
            weights.mapValues { it.value / norm }
        }

        val contributions = HashMap<String, Double>()
        for (i in normalizedDocVecs.indices) {
            for (j in (i + 1) until normalizedDocVecs.size) {
                val vi = normalizedDocVecs[i]
                val vj = normalizedDocVecs[j]
                for ((term, wi) in vi) {
                    if (term in existingQueryTerms) continue
                    val wj = vj[term] ?: continue
                    contributions[term] = (contributions[term] ?: 0.0) + (wi * wj)
                }
            }
        }

        return contributions.entries
            .sortedByDescending { it.value }
            .take(maxTerms)
            .map { (term, score) ->
                ScoredPhrase(
                    phrase = term,
                    score = score * 10.0,
                    algorithm = "WordContrib"
                )
            }
    }

    /**
     * NEC / Tokyo Institute of Technology (TREC-7 p. 475):
     * Automatically Constructed Co-Occurrence Thesaurus:
     * Associates each query term with its strongest Dice / PMI corpus co-occurring terms.
     */
    fun buildAutomaticThesaurus(
        queryTerms: List<String>,
        docTokensList: List<List<String>>,
        maxEntries: Int = 4
    ): List<ThesaurusEntry> {
        if (queryTerms.isEmpty() || docTokensList.size < 2) return emptyList()

        val docSets = docTokensList.map { tokens ->
            tokens.filter { isCandidateTerm(it) }.toSet()
        }
        val df = HashMap<String, Int>()
        for (set in docSets) {
            for (t in set) df[t] = (df[t] ?: 0) + 1
        }
        val querySet = queryTerms.map { it.lowercase(Locale.ROOT) }.toSet()

        return queryTerms.distinct().take(maxEntries).mapNotNull { qTerm ->
            val qLower = qTerm.lowercase(Locale.ROOT)
            val qStem = TextAnalysis.stemToken(qLower)
            val qDocs = docSets.filter { set ->
                qLower in set || set.any { TextAnalysis.stemToken(it) == qStem }
            }
            if (qDocs.isEmpty()) return@mapNotNull null

            val coOcc = HashMap<String, Int>()
            for (set in qDocs) {
                for (t in set) {
                    if (t != qLower && t !in querySet && TextAnalysis.stemToken(t) != qStem) {
                        coOcc[t] = (coOcc[t] ?: 0) + 1
                    }
                }
            }

            val scored = coOcc.entries.mapNotNull { (cand, both) ->
                if (both < 2) return@mapNotNull null
                val dice = (2.0 * both) / (qDocs.size + (df[cand] ?: both)).toDouble()
                cand to dice
            }.sortedByDescending { it.second }.take(4)

            if (scored.isEmpty()) {
                null
            } else {
                ThesaurusEntry(
                    queryTerm = qLower,
                    relatedTerms = scored.map { it.first },
                    associationScore = scored.first().second
                )
            }
        }
    }

    /**
     * U.S. Department of Defense (TREC-7 p. 583):
     * Semantic Forests — builds subsumption-based concept trees where a broader root term
     * subsumes narrower child terms when P(root | child) >= 0.60 and df(root) > df(child).
     */
    fun buildSemanticForest(
        docTokensList: List<List<String>>,
        maxTrees: Int = 4
    ): List<SemanticForestNode> {
        if (docTokensList.size < 2) return emptyList()

        val termToDocs = HashMap<String, MutableSet<Int>>()
        docTokensList.forEachIndexed { docIdx, tokens ->
            for (t in tokens.distinct()) {
                if (isCandidateTerm(t)) {
                    termToDocs.getOrPut(t) { LinkedHashSet() }.add(docIdx)
                }
            }
        }

        val frequentTerms = termToDocs.entries
            .filter { it.value.size >= 2 }
            .sortedByDescending { it.value.size }
            .take(36)

        val usedAsChild = HashSet<String>()
        val trees = mutableListOf<SemanticForestNode>()

        for ((rootTerm, rootDocs) in frequentTerms) {
            if (trees.size >= maxTrees) break
            if (rootTerm in usedAsChild) continue
            if (rootDocs.size < 2) continue

            val children = mutableListOf<String>()
            for ((candTerm, candDocs) in frequentTerms) {
                if (candTerm == rootTerm || candTerm in usedAsChild) continue
                if (candDocs.size > rootDocs.size) continue
                val overlap = candDocs.count { it in rootDocs }
                val subsumptionProb = overlap.toDouble() / candDocs.size.toDouble()
                if (subsumptionProb >= 0.60 && overlap >= 2) {
                    children.add(candTerm)
                    usedAsChild.add(candTerm)
                    if (children.size >= 4) break
                }
            }

            if (children.isNotEmpty()) {
                trees.add(
                    SemanticForestNode(
                        rootConcept = rootTerm,
                        childConcepts = children,
                        documentRanks = rootDocs.map { it + 1 }.sorted().take(6),
                        coverageRatio = rootDocs.size.toDouble() / docTokensList.size.toDouble()
                    )
                )
            }
        }
        return trees
    }

    /**
     * University of Waterloo MultiText (TREC-7 p. 121):
     * Deriving Very Short Queries for High Precision and Recall:
     * Distills verbose queries (> 3 terms) to the 2–3 highest-IDF discriminative terms.
     */
    fun deriveShortPrecisionQuery(
        queryTerms: List<String>,
        docTokensList: List<List<String>>
    ): String? {
        val cleanTerms = queryTerms.filter { it.length >= 2 && it !in TextAnalysis.STOPWORDS }.distinct()
        if (cleanTerms.size <= 3 || docTokensList.isEmpty()) return null

        val n = docTokensList.size.toDouble()
        val scored = cleanTerms.map { term ->
            val stem = TextAnalysis.stemToken(term)
            val df = docTokensList.count { tokens ->
                term in tokens || tokens.any { TextAnalysis.stemToken(it) == stem }
            }
            val idf = ln(1.0 + (n + 0.5) / (df + 0.5))
            // Favor specific terms that still appear in the corpus (df > 0)
            val presenceFactor = if (df > 0) 1.25 else 0.75
            term to (idf * presenceFactor)
        }.sortedByDescending { it.second }.take(3)

        // Preserve original query order for readability
        val chosenSet = scored.map { it.first }.toSet()
        return cleanTerms.filter { it in chosenSet }.joinToString(" ")
    }

    /**
     * University of Toronto ClickIR (TREC-7 p. 573):
     * Dynamic Hypertext Concept Links — discovers cross-document anchor concepts linking
     * multiple retrieved results so users can navigate laterally through the result space.
     */
    fun buildClickIrHypertextLinks(
        results: List<RankedSearchResult>,
        docTokensList: List<List<String>>,
        existingQueryTerms: Set<String>,
        maxLinks: Int = 6
    ): List<ClickIrLink> {
        if (results.size < 2) return emptyList()

        val conceptDocs = HashMap<String, MutableList<Int>>()
        docTokensList.forEachIndexed { idx, tokens ->
            for (t in tokens.distinct()) {
                if (isCandidateTerm(t) && t !in existingQueryTerms) {
                    conceptDocs.getOrPut(t) { mutableListOf() }.add(idx + 1)
                }
            }
        }

        val n = results.size.toDouble()
        return conceptDocs.entries
            .filter { it.value.size in 2..results.size }
            .map { (concept, ranks) ->
                val spread = ranks.size.toDouble() / n
                val topWeight = ranks.sumOf { 1.0 / it.toDouble() }
                ClickIrLink(
                    concept = concept,
                    linkedRanks = ranks.take(5),
                    strength = (topWeight * (1.0 - spread * 0.35)).coerceAtLeast(0.1)
                )
            }
            .sortedByDescending { it.strength }
            .take(maxLinks)
    }

    /**
     * New Mexico State University (TREC-7):
     * Document Thumbnail Visualization for Rapid Relevance Judgments:
     * Divides the document text into 8 visual segments and computes normalized query +
     * expansion term hit density per segment for instant visual relevance scanning.
     */
    fun buildDocumentThumbnail(
        result: RankedSearchResult,
        queryTerms: Set<String>,
        expansionTerms: Set<String>,
        segments: Int = 8
    ): DocumentThumbnailStrip {
        val tokens = TextAnalysis.tokenize("${result.title} ${result.content}")
        if (tokens.isEmpty()) {
            return DocumentThumbnailStrip(result.id, List(segments) { 0f }, "None")
        }
        val queryStems = queryTerms.map { TextAnalysis.stemToken(it) }.toSet()
        val expStems = expansionTerms.map { TextAnalysis.stemToken(it) }.toSet()

        val densities = MutableList(segments) { 0f }
        for (i in tokens.indices) {
            val segIdx = ((i.toDouble() / tokens.size.toDouble()) * segments).toInt().coerceIn(0, segments - 1)
            val tok = tokens[i]
            val stem = TextAnalysis.stemToken(tok)
            val weight = when {
                tok in queryTerms || stem in queryStems -> 1.0f
                tok in expansionTerms || stem in expStems -> 0.55f
                else -> 0.0f
            }
            densities[segIdx] += weight
        }
        val maxVal = densities.maxOrNull()?.coerceAtLeast(1f) ?: 1f
        val normalized = densities.map { (it / maxVal).coerceIn(0f, 1f) }

        val dominant = when {
            result.breakdown.hmmLmScore >= result.breakdown.bm25f * 0.5 && result.breakdown.hmmLmScore > 0.3 -> "HMM-LM"
            result.breakdown.hybridNgramScore >= 0.8 -> "N-Gram"
            result.breakdown.twoStagePrfBonus >= 0.4 -> "2-Stage PRF"
            else -> "BM25F"
        }

        return DocumentThumbnailStrip(
            resultId = result.id,
            segmentDensities = normalized,
            dominantSignal = dominant
        )
    }

    private fun isCandidateTerm(token: String): Boolean {
        return token.length >= 4 &&
            token !in TextAnalysis.STOPWORDS &&
            token.any { it.isLetter() }
    }
}
