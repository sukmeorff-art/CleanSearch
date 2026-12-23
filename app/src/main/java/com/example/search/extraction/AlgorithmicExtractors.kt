package com.example.search.extraction

import com.example.search.engine.TextAnalysis
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Deterministic graph-based, statistical, and pattern-based extraction algorithms:
 * - TextRank (sliding-window co-occurrence graph + PageRank)
 * - RAKE (Rapid Automatic Keyword Extraction via degree/frequency ratio)
 * - LexRank (TF-IDF cosine centrality extractive sentence summarization)
 * - RM3 (Pseudo-Relevance Feedback query expansion model)
 * - Structured Entity & Identifier extraction (arXiv, DOI, RFC, CVE, metrics, dates, acronyms)
 */
object AlgorithmicExtractors {

    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?])\\s+(?=[A-Z0-9\"\\[(])")
    private val PHRASE_BOUNDARY_REGEX = Regex("[,.;:!?()\\[\\]{}\"“”‘’/\\\\|—–\\n\\r]+")

    private val ARXIV_REGEX = Regex("\\b(?:arXiv:)?(\\d{4}\\.\\d{4,5}(?:v\\d+)?)\\b", RegexOption.IGNORE_CASE)
    private val DOI_REGEX = Regex("\\b(10\\.\\d{4,9}/[-._;()/:A-Za-z0-9]+)\\b")
    private val RFC_REGEX = Regex("\\b(RFC\\s?\\d{3,5})\\b", RegexOption.IGNORE_CASE)
    private val CVE_REGEX = Regex("\\b(CVE-\\d{4}-\\d{4,7})\\b", RegexOption.IGNORE_CASE)
    private val VERSION_REGEX = Regex("\\b(v?\\d+\\.\\d+(?:\\.\\d+)?)\\b")
    private val METRIC_REGEX = Regex("\\b(\\d+(?:\\.\\d+)?\\s?(?:%|ms|GB|MB|KB|Hz|GHz|MHz)|[kKbB]\\s?=\\s?\\d+(?:\\.\\d+)?)\\b")
    private val DATE_REGEX = Regex("\\b(20\\d{2}-\\d{2}-\\d{2}|(?:19|20)\\d{2})\\b")
    private val ACRONYM_REGEX = Regex("\\b([A-Z]{2,}[0-9A-Z-]{0,5})\\b")

    private val IGNORED_ACRONYMS = setOf(
        "THE", "AND", "FOR", "WITH", "FROM", "THIS", "THAT", "HTTP", "HTTPS",
        "WWW", "COM", "ORG", "NET", "HTML", "PHP", "ASP", "URL", "NOT", "ALL"
    )

    private val EXTRA_STOPWORDS = TextAnalysis.STOPWORDS + setOf(
        "using", "used", "use", "via", "also", "more", "most", "such", "their",
        "there", "here", "over", "under", "between", "across", "within", "without",
        "based", "other", "new", "one", "two", "first", "second", "best", "guide",
        "page", "site", "web", "results", "result", "paper", "article", "shows"
    )

    /**
     * TextRank Keyphrase Extraction:
     * Constructs an undirected weighted co-occurrence graph within a sliding window of size [windowSize],
     * runs iterative damped PageRank, and collapses contiguous top-ranked vertices into keyphrases.
     */
    fun extractTextRankKeyphrases(
        texts: List<String>,
        windowSize: Int = 4,
        damping: Double = 0.85,
        iterations: Int = 22,
        maxPhrases: Int = 10
    ): List<ScoredPhrase> {
        val tokenSequences = texts.map { text ->
            TextAnalysis.tokenize(text).filter { it.length >= 3 && it !in EXTRA_STOPWORDS && !it.all(Char::isDigit) }
        }.filter { it.isNotEmpty() }

        if (tokenSequences.isEmpty()) return emptyList()

        // Build co-occurrence adjacency map with weights
        val graph = HashMap<String, HashMap<String, Double>>()
        for (seq in tokenSequences) {
            for (i in seq.indices) {
                val u = seq[i]
                graph.putIfAbsent(u, HashMap())
                val end = min(seq.lastIndex, i + windowSize - 1)
                for (j in (i + 1)..end) {
                    val v = seq[j]
                    if (u == v) continue
                    val weight = 1.0 / (j - i).toDouble()
                    graph.getOrPut(u) { HashMap() }[v] = (graph[u]?.get(v) ?: 0.0) + weight
                    graph.getOrPut(v) { HashMap() }[u] = (graph[v]?.get(u) ?: 0.0) + weight
                }
            }
        }

        val vertices = graph.keys.toList()
        if (vertices.isEmpty()) return emptyList()

        val scores = HashMap<String, Double>(vertices.size)
        vertices.forEach { scores[it] = 1.0 }

        val outWeightSum = vertices.associateWith { v ->
            graph[v]?.values?.sum()?.coerceAtLeast(1e-6) ?: 1.0
        }

        // Power iteration PageRank
        for (iter in 0 until iterations) {
            var maxDelta = 0.0
            val nextScores = HashMap<String, Double>(vertices.size)
            for (v in vertices) {
                var sum = 0.0
                val neighbors = graph[v] ?: continue
                for ((neighbor, edgeWeight) in neighbors) {
                    val nScore = scores[neighbor] ?: 1.0
                    val nOut = outWeightSum[neighbor] ?: 1.0
                    sum += (edgeWeight / nOut) * nScore
                }
                val updated = (1.0 - damping) + damping * sum
                nextScores[v] = updated
                val delta = abs(updated - (scores[v] ?: 1.0))
                if (delta > maxDelta) maxDelta = delta
            }
            scores.putAll(nextScores)
            if (maxDelta < 1e-4) break
        }

        // Keep top third of vertices as phrase anchors and merge adjacent anchors into bi/trigrams
        val sortedVertices = scores.entries.sortedByDescending { it.value }
        val topVertexSet = sortedVertices.take(maxOf(8, (vertices.size * 0.45).toInt())).map { it.key }.toSet()

        val phraseScores = HashMap<String, Double>()
        for (text in texts) {
            val rawTokens = TextAnalysis.tokenize(text)
            var i = 0
            while (i < rawTokens.size) {
                if (rawTokens[i] in topVertexSet) {
                    val group = mutableListOf(rawTokens[i])
                    var j = i + 1
                    while (j < rawTokens.size && group.size < 3 && rawTokens[j] in topVertexSet && rawTokens[j] != group.last()) {
                        group.add(rawTokens[j])
                        j++
                    }
                    val phrase = group.joinToString(" ")
                    val combinedScore = group.sumOf { scores[it] ?: 0.0 } / (1.0 + 0.15 * (group.size - 1))
                    val cur = phraseScores[phrase]
                    if (cur == null || combinedScore > cur) {
                        phraseScores[phrase] = combinedScore
                    }
                    i = j
                } else {
                    i++
                }
            }
        }

        // Deduplicate single words that are already covered by higher-scoring multi-word phrases
        val ordered = phraseScores.entries.sortedByDescending { it.value }
        val selected = mutableListOf<ScoredPhrase>()
        val coveredStems = HashSet<String>()

        for ((phrase, score) in ordered) {
            if (selected.size >= maxPhrases) break
            val stemSig = phrase.split(" ").joinToString(" ") { TextAnalysis.stemToken(it) }
            if (stemSig in coveredStems) continue
            val isRedundantUnigram = !phrase.contains(" ") && selected.any { it.phrase.contains(phrase) }
            if (isRedundantUnigram) continue
            coveredStems.add(stemSig)
            selected.add(ScoredPhrase(phrase = phrase, score = score, algorithm = "TextRank"))
        }

        return selected
    }

    /**
     * RAKE (Rapid Automatic Keyword Extraction):
     * Splits text on stopword & punctuation delimiters to form candidate phrases,
     * computes deg(w)/freq(w) for every word, and sums word scores per candidate phrase.
     */
    fun extractRakeKeyphrases(
        texts: List<String>,
        maxPhrases: Int = 8
    ): List<ScoredPhrase> {
        val candidates = mutableListOf<List<String>>()
        for (text in texts) {
            val clauses = text.split(PHRASE_BOUNDARY_REGEX)
            for (clause in clauses) {
                val words = TextAnalysis.tokenize(clause)
                val current = mutableListOf<String>()
                for (w in words) {
                    if (w in EXTRA_STOPWORDS || w.length < 2 || w.all(Char::isDigit)) {
                        if (current.isNotEmpty()) {
                            candidates.add(current.toList())
                            current.clear()
                        }
                    } else {
                        current.add(w)
                    }
                }
                if (current.isNotEmpty()) candidates.add(current.toList())
            }
        }

        if (candidates.isEmpty()) return emptyList()

        val freq = HashMap<String, Int>()
        val degree = HashMap<String, Int>()

        for (phrase in candidates) {
            val degIncrement = phrase.size - 1
            for (word in phrase) {
                freq[word] = (freq[word] ?: 0) + 1
                degree[word] = (degree[word] ?: 0) + degIncrement
            }
        }

        val wordScore = HashMap<String, Double>()
        for ((w, f) in freq) {
            val totalDeg = (degree[w] ?: 0) + f
            wordScore[w] = totalDeg.toDouble() / f.toDouble()
        }

        val phraseScores = LinkedHashMap<String, Double>()
        for (phrase in candidates) {
            if (phrase.size > 4) continue
            val text = phrase.joinToString(" ")
            if (text.length < 3) continue
            val score = phrase.sumOf { wordScore[it] ?: 0.0 }
            val existing = phraseScores[text]
            if (existing == null || score > existing) {
                phraseScores[text] = score
            }
        }

        val seenStems = HashSet<String>()
        return phraseScores.entries
            .sortedByDescending { it.value }
            .mapNotNull { (phrase, score) ->
                val sig = phrase.split(" ").joinToString(" ") { TextAnalysis.stemToken(it) }
                if (!seenStems.add(sig)) return@mapNotNull null
                ScoredPhrase(phrase = phrase, score = score, algorithm = "RAKE")
            }
            .take(maxPhrases)
    }

    /**
     * RM3 Pseudo-Relevance Feedback Query Expansion:
     * Estimates P(w | R) across top-K ranked documents weighted by their normalized hybrid scores
     * to suggest high-precision expansion terms absent from the original query.
     */
    fun extractRm3ExpansionTerms(
        topDocuments: List<Pair<String, Double>>,
        existingQueryTerms: List<String>,
        maxTerms: Int = 6
    ): List<ScoredPhrase> {
        if (topDocuments.isEmpty()) return emptyList()

        val existingStems = existingQueryTerms.map { TextAnalysis.stemToken(it) }.toSet()
        val totalDocWeight = topDocuments.sumOf { it.second.coerceAtLeast(0.05) }.coerceAtLeast(1e-6)

        val termMass = HashMap<String, Double>()
        val docPresence = HashMap<String, Int>()
        val bestSurfaceForm = HashMap<String, String>()

        for ((text, docScore) in topDocuments) {
            val tokens = TextAnalysis.tokenize(text)
                .filter { it.length >= 3 && it !in EXTRA_STOPWORDS && !it.all(Char::isDigit) }
            if (tokens.isEmpty()) continue

            val docLen = tokens.size.toDouble()
            val normDocProb = docScore.coerceAtLeast(0.05) / totalDocWeight
            val counts = HashMap<String, Int>()
            val surfaceMap = HashMap<String, String>()

            for (tok in tokens) {
                val stem = TextAnalysis.stemToken(tok)
                if (stem in existingStems) continue
                counts[stem] = (counts[stem] ?: 0) + 1
                surfaceMap.putIfAbsent(stem, tok)
            }

            for ((stem, tf) in counts) {
                val pWordGivenDoc = tf.toDouble() / docLen
                termMass[stem] = (termMass[stem] ?: 0.0) + normDocProb * pWordGivenDoc
                docPresence[stem] = (docPresence[stem] ?: 0) + 1
                bestSurfaceForm.putIfAbsent(stem, surfaceMap[stem] ?: stem)
            }
        }

        return termMass.entries
            .map { (stem, prob) ->
                val spreadBoost = 1.0 + 0.35 * ((docPresence[stem] ?: 1) - 1)
                ScoredPhrase(
                    phrase = bestSurfaceForm[stem] ?: stem,
                    score = prob * spreadBoost * 100.0,
                    algorithm = "RM3"
                )
            }
            .sortedByDescending { it.score }
            .take(maxTerms)
    }

    /**
     * LexRank Extractive Summarization:
     * Splits candidate texts into sentences, builds TF-IDF sentence vectors, computes a cosine
     * similarity graph + query-relevance prior, runs power iteration, and selects top non-redundant
     * sentences with maximal marginal diversity.
     */
    fun extractLexRankSummary(
        taggedTexts: List<Triple<String, Int?, String?>>,
        queryTerms: List<String>,
        maxSentences: Int = 3
    ): List<ExtractedSentence> {
        data class SentItem(
            val text: String,
            val tokens: List<String>,
            val orderIndex: Int,
            val sourceRank: Int?,
            val sourceDomain: String?
        )

        val sentences = mutableListOf<SentItem>()
        var orderCounter = 0

        for ((rawText, rank, domain) in taggedTexts) {
            val cleaned = rawText.replace(Regex("\\s+"), " ").trim()
            if (cleaned.length < 30) continue
            val parts = cleaned.split(SENTENCE_SPLIT_REGEX)
            for (part in parts) {
                val trimmed = part.trim()
                val tokens = TextAnalysis.tokenize(trimmed).filter { it !in TextAnalysis.STOPWORDS }
                if (trimmed.length in 35..380 && tokens.size >= 5) {
                    sentences.add(SentItem(trimmed, tokens, orderCounter++, rank, domain))
                }
            }
        }

        if (sentences.isEmpty()) return emptyList()
        if (sentences.size <= maxSentences) {
            return sentences.map {
                ExtractedSentence(it.text, score = 1.0, sourceRank = it.sourceRank, sourceDomain = it.sourceDomain)
            }
        }

        val n = sentences.size
        val df = HashMap<String, Int>()
        val stemSets = sentences.map { item ->
            val stems = item.tokens.map { TextAnalysis.stemToken(it) }
            stems.toSet().forEach { s -> df[s] = (df[s] ?: 0) + 1 }
            stems
        }

        // Build TF-IDF vectors
        val vectors = stemSets.map { stems ->
            val vec = HashMap<String, Double>()
            stems.forEach { s -> vec[s] = (vec[s] ?: 0.0) + 1.0 }
            vec.replaceAll { s, tf ->
                val idf = ln((n + 1.0) / ((df[s] ?: 1) + 0.5)) + 1.0
                tf * idf
            }
            vec
        }

        // Pairwise cosine similarity matrix
        val sim = Array(n) { DoubleArray(n) }
        val degree = DoubleArray(n)
        for (i in 0 until n) {
            for (j in (i + 1) until n) {
                val c = cosineSimilarity(vectors[i], vectors[j])
                if (c > 0.08) {
                    sim[i][j] = c
                    sim[j][i] = c
                    degree[i] += c
                    degree[j] += c
                }
            }
        }

        // Query relevance prior
        val queryStems = queryTerms.map { TextAnalysis.stemToken(it) }.toSet()
        val queryPrior = DoubleArray(n) { i ->
            if (queryStems.isEmpty()) {
                1.0 / n
            } else {
                val overlap = stemSets[i].count { it in queryStems }.toDouble()
                0.2 + (overlap / queryStems.size.toDouble())
            }
        }
        val priorSum = queryPrior.sum().coerceAtLeast(1e-6)
        for (i in 0 until n) queryPrior[i] /= priorSum

        // LexRank power iteration (damping = 0.85, biased by query prior)
        var scores = DoubleArray(n) { 1.0 / n }
        val damping = 0.85
        for (iter in 0 until 18) {
            val next = DoubleArray(n)
            for (i in 0 until n) {
                var sum = 0.0
                for (j in 0 until n) {
                    if (sim[j][i] > 0.0 && degree[j] > 0.0) {
                        sum += (sim[j][i] / degree[j]) * scores[j]
                    }
                }
                next[i] = (1.0 - damping) * queryPrior[i] + damping * sum
            }
            scores = next
        }

        // MMR greedy selection to prevent picking near-identical sentences
        val pickedIndices = mutableListOf<Int>()
        val remaining = (0 until n).toMutableList()
        while (pickedIndices.size < maxSentences && remaining.isNotEmpty()) {
            var bestCandidate = remaining.first()
            var bestMmr = Double.NEGATIVE_INFINITY
            for (idx in remaining) {
                val maxSimToPicked = pickedIndices.maxOfOrNull { p -> cosineSimilarity(vectors[idx], vectors[p]) } ?: 0.0
                val mmr = 0.78 * scores[idx] - 0.22 * maxSimToPicked
                if (mmr > bestMmr) {
                    bestMmr = mmr
                    bestCandidate = idx
                }
            }
            pickedIndices.add(bestCandidate)
            remaining.remove(bestCandidate)
        }

        // Return in natural document/rank order for readable narrative flow
        return pickedIndices
            .sortedBy { sentences[it].orderIndex }
            .map { idx ->
                val item = sentences[idx]
                ExtractedSentence(
                    text = item.text,
                    score = scores[idx] * n,
                    sourceRank = item.sourceRank,
                    sourceDomain = item.sourceDomain
                )
            }
    }

    /**
     * Deterministic Structured Entity & Identifier Extractor:
     * Pulls arXiv IDs, DOIs, RFCs, CVEs, versions, quantitative metrics, dates, and technical acronyms.
     */
    fun extractEntities(texts: List<String>, maxEntities: Int = 14): List<ExtractedEntity> {
        val counts = LinkedHashMap<Pair<EntityKind, String>, Int>()

        fun addMatch(kind: EntityKind, raw: String) {
            val cleaned = raw.trim().trimEnd('.', ',', ';', ')', ']')
            if (cleaned.isBlank()) return
            val key = kind to cleaned
            counts[key] = (counts[key] ?: 0) + 1
        }

        for (text in texts) {
            ARXIV_REGEX.findAll(text).forEach { m ->
                val id = m.groupValues[1]
                // Avoid matching plain years/numbers unless arXiv context or 4+4/5 digits
                addMatch(EntityKind.ARXIV, "arXiv:$id")
            }
            DOI_REGEX.findAll(text).forEach { m -> addMatch(EntityKind.DOI, m.groupValues[1]) }
            RFC_REGEX.findAll(text).forEach { m -> addMatch(EntityKind.RFC, m.groupValues[1].uppercase(Locale.ROOT)) }
            CVE_REGEX.findAll(text).forEach { m -> addMatch(EntityKind.CVE, m.groupValues[1].uppercase(Locale.ROOT)) }
            METRIC_REGEX.findAll(text).forEach { m -> addMatch(EntityKind.METRIC, m.groupValues[1]) }
            VERSION_REGEX.findAll(text).forEach { m ->
                val v = m.groupValues[1]
                if (!v.matches(Regex("^\\d{4}\\.\\d{4,5}$"))) {
                    addMatch(EntityKind.VERSION, v)
                }
            }
            DATE_REGEX.findAll(text).forEach { m -> addMatch(EntityKind.DATE, m.groupValues[1]) }
            ACRONYM_REGEX.findAll(text).forEach { m ->
                val acro = m.groupValues[1]
                if (acro.length in 2..8 && acro !in IGNORED_ACRONYMS && !acro.all(Char::isDigit)) {
                    addMatch(EntityKind.ACRONYM, acro)
                }
            }
        }

        val kindPriority = mapOf(
            EntityKind.ARXIV to 7,
            EntityKind.DOI to 7,
            EntityKind.CVE to 7,
            EntityKind.RFC to 6,
            EntityKind.METRIC to 5,
            EntityKind.ACRONYM to 4,
            EntityKind.VERSION to 3,
            EntityKind.DATE to 2
        )

        return counts.entries
            .sortedWith(
                compareByDescending<Map.Entry<Pair<EntityKind, String>, Int>> { kindPriority[it.key.first] ?: 0 }
                    .thenByDescending { it.value }
            )
            .take(maxEntities)
            .map { (pair, freq) ->
                ExtractedEntity(text = pair.second, kind = pair.first, frequency = freq)
            }
    }

    internal fun cosineSimilarity(a: Map<String, Double>, b: Map<String, Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var dot = 0.0
        var magA = 0.0
        var magB = 0.0
        for ((k, v) in a) {
            magA += v * v
            val bv = b[k]
            if (bv != null) dot += v * bv
        }
        for (v in b.values) magB += v * v
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom <= 1e-9) 0.0 else dot / denom
    }
}
