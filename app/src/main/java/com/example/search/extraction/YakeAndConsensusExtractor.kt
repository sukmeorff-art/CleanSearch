package com.example.search.extraction

import com.example.search.engine.TextAnalysis
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Unsupervised statistical keyphrase extractor implementing YAKE! (Campos et al., 2020)
 * plus Cross-Algorithm Consensus Fusion (combining TextRank + RAKE + YAKE!).
 */
object YakeAndConsensusExtractor {

    private val SENTENCE_SPLIT = Regex("(?<=[.!?])\\s+")
    private val RAW_WORD_REGEX = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}-]*")

    private val STOPWORDS = TextAnalysis.STOPWORDS + setOf(
        "using", "used", "use", "via", "also", "more", "most", "such", "their",
        "there", "here", "over", "under", "between", "across", "within", "without",
        "based", "other", "new", "one", "two", "first", "second", "best", "guide"
    )

    /**
     * YAKE! Algorithm:
     * Evaluates every term using 5 statistical features:
     *   1. Casing (W_Case): uppercase/acronym prominence not solely at sentence start
     *   2. Position (W_Pos): ln(ln(3 + medianSentenceOffset))
     *   3. Normalized Term Frequency (W_Freq): tf / (meanTf + stdTf)
     *   4. Context Relatedness (W_Rel): left/right contextual dispersion
     *   5. Sentence Spread (W_DifSentence): distinct sentence ratio
     * Produces 1..3-gram candidates normalized to an intuitive prominence scale (higher = stronger).
     */
    fun extractYakeKeyphrases(
        texts: List<String>,
        maxPhrases: Int = 8
    ): List<ScoredPhrase> {
        val sentences = texts.flatMap { it.split(SENTENCE_SPLIT) }
            .map { it.trim() }
            .filter { it.length >= 12 }
        if (sentences.isEmpty()) return emptyList()

        val tf = HashMap<String, Int>()
        val upperCount = HashMap<String, Int>()
        val sentencePositions = HashMap<String, MutableList<Int>>()
        val leftNeighbors = HashMap<String, MutableSet<String>>()
        val rightNeighbors = HashMap<String, MutableSet<String>>()
        val totalLeft = HashMap<String, Int>()
        val totalRight = HashMap<String, Int>()

        val tokenizedSentences = mutableListOf<List<String>>()

        sentences.forEachIndexed { sentIdx, sentence ->
            val rawMatches = RAW_WORD_REGEX.findAll(sentence).map { it.value }.toList()
            val lowerWords = rawMatches.map { it.lowercase(Locale.ROOT) }
            tokenizedSentences.add(lowerWords)

            rawMatches.forEachIndexed { wordIdx, surface ->
                val w = surface.lowercase(Locale.ROOT)
                if (w.length < 2 || w.all(Char::isDigit)) return@forEachIndexed
                tf[w] = (tf[w] ?: 0) + 1
                sentencePositions.getOrPut(w) { mutableListOf() }.add(sentIdx)

                val isAcronym = surface.length >= 2 && surface.all { it.isUpperCase() || it.isDigit() || it == '-' }
                val isMidSentenceCap = wordIdx > 0 && surface.first().isUpperCase()
                if (isAcronym || isMidSentenceCap) {
                    upperCount[w] = (upperCount[w] ?: 0) + 1
                }

                if (wordIdx > 0) {
                    leftNeighbors.getOrPut(w) { HashSet() }.add(lowerWords[wordIdx - 1])
                    totalLeft[w] = (totalLeft[w] ?: 0) + 1
                }
                if (wordIdx < lowerWords.lastIndex) {
                    rightNeighbors.getOrPut(w) { HashSet() }.add(lowerWords[wordIdx + 1])
                    totalRight[w] = (totalRight[w] ?: 0) + 1
                }
            }
        }

        val contentTerms = tf.keys.filter { it !in STOPWORDS && it.length >= 3 }
        if (contentTerms.isEmpty()) return emptyList()

        val freqs = contentTerms.map { (tf[it] ?: 1).toDouble() }
        val meanTf = freqs.average()
        val stdTf = sqrt(freqs.map { (it - meanTf) * (it - meanTf) }.average()).coerceAtLeast(0.5)
        val maxTf = freqs.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
        val totalSentences = sentences.size.toDouble()

        // Compute canonical YAKE word score (lower is better)
        val wordScore = HashMap<String, Double>(contentTerms.size)
        for (w in contentTerms) {
            val f = (tf[w] ?: 1).toDouble()
            val u = (upperCount[w] ?: 0).toDouble()
            val wCase = max(u, 0.0) / (1.0 + ln(f))

            val posList = sentencePositions[w] ?: listOf(0)
            val medianPos = posList.sorted()[posList.size / 2].toDouble()
            val wPos = ln(ln(3.0 + medianPos))

            val wFreq = f / (meanTf + stdTf)

            val dl = (leftNeighbors[w]?.size ?: 0).toDouble() / (totalLeft[w] ?: 1).coerceAtLeast(1).toDouble()
            val dr = (rightNeighbors[w]?.size ?: 0).toDouble() / (totalRight[w] ?: 1).coerceAtLeast(1).toDouble()
            val wRel = 1.0 + (dl + dr) * (f / maxTf)

            val distinctSents = posList.toSet().size.toDouble()
            val wDifSent = distinctSents / totalSentences

            val numerator = wRel * wPos
            val denominator = (wCase + (wFreq / wRel) + (wDifSent / wRel)).coerceAtLeast(0.05)
            wordScore[w] = (numerator / denominator).coerceAtLeast(0.001)
        }

        // Generate 1..3-gram candidates and compute YAKE phrase score
        val candidateCounts = HashMap<String, Int>()
        val candidateRawScore = HashMap<String, Double>()

        for (sent in tokenizedSentences) {
            for (i in sent.indices) {
                for (len in 1..3) {
                    if (i + len > sent.size) break
                    val slice = sent.subList(i, i + len)
                    if (slice.first() in STOPWORDS || slice.last() in STOPWORDS) continue
                    if (slice.any { it.length < 2 || it.all(Char::isDigit) }) continue
                    if (slice.all { it in STOPWORDS }) continue

                    val phrase = slice.joinToString(" ")
                    candidateCounts[phrase] = (candidateCounts[phrase] ?: 0) + 1

                    if (phrase !in candidateRawScore) {
                        var prod = 1.0
                        var sum = 0.0
                        for (tok in slice) {
                            val s = wordScore[tok] ?: 1.2
                            prod *= s
                            sum += s
                        }
                        candidateRawScore[phrase] = prod / (1.0 + sum)
                    }
                }
            }
        }

        val scored = candidateRawScore.entries.map { (phrase, base) ->
            val count = (candidateCounts[phrase] ?: 1).toDouble()
            val yakeVal = base / (count * (1.0 + 0.15 * (phrase.count { it == ' ' })))
            // Convert lower-is-better YAKE score into intuitive higher-is-better prominence score
            val prominence = (1.0 / (yakeVal + 0.08)).coerceIn(0.1, 12.0)
            phrase to prominence
        }.sortedByDescending { it.second }

        val seenStems = HashSet<String>()
        val selected = mutableListOf<ScoredPhrase>()
        for ((phrase, prominence) in scored) {
            if (selected.size >= maxPhrases) break
            val stemSig = phrase.split(" ").joinToString(" ") { TextAnalysis.stemToken(it) }
            if (!seenStems.add(stemSig)) continue
            if (!phrase.contains(" ") && selected.any { it.phrase.contains(phrase) }) continue
            selected.add(ScoredPhrase(phrase = phrase, score = prominence, algorithm = "YAKE!"))
        }

        return selected
    }

    /**
     * Cross-Algorithm Consensus Keyphrase Fusion:
     * Fuses rankings from TextRank, RAKE, and YAKE! via Reciprocal Rank Fusion over stem signatures
     * so phrases validated by multiple independent extraction paradigms rise to the top.
     */
    fun fuseConsensusKeyphrases(
        textRank: List<ScoredPhrase>,
        rake: List<ScoredPhrase>,
        yake: List<ScoredPhrase>,
        maxPhrases: Int = 8
    ): List<ScoredPhrase> {
        data class Bucket(
            var bestSurface: String,
            var rrfScore: Double,
            val algos: LinkedHashSet<String>
        )

        val buckets = LinkedHashMap<String, Bucket>()

        fun ingest(list: List<ScoredPhrase>, algoName: String) {
            list.forEachIndexed { idx, item ->
                val sig = item.phrase.split(" ")
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { TextAnalysis.stemToken(it) }
                if (sig.isBlank()) return@forEachIndexed
                val contrib = 1.0 / (12.0 + idx + 1)
                val existing = buckets[sig]
                if (existing == null) {
                    buckets[sig] = Bucket(
                        bestSurface = item.phrase,
                        rrfScore = contrib,
                        algos = linkedSetOf(algoName)
                    )
                } else {
                    existing.rrfScore += contrib
                    existing.algos.add(algoName)
                    if (item.phrase.length > existing.bestSurface.length && item.phrase.count { it == ' ' } <= 2) {
                        existing.bestSurface = item.phrase
                    }
                }
            }
        }

        ingest(textRank, "TextRank")
        ingest(rake, "RAKE")
        ingest(yake, "YAKE!")

        return buckets.values
            .sortedWith(
                compareByDescending<Bucket> { it.algos.size }
                    .thenByDescending { it.rrfScore }
            )
            .take(maxPhrases)
            .map { b ->
                ScoredPhrase(
                    phrase = b.bestSurface,
                    score = b.rrfScore * 30.0 * (1.0 + 0.35 * (b.algos.size - 1)),
                    algorithm = if (b.algos.size > 1) "${b.algos.size}/3 Consensus" else b.algos.first(),
                    agreedAlgorithms = b.algos.toList()
                )
            }
    }
}
