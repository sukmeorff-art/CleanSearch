package com.example.search.extraction

import com.example.search.engine.TextAnalysis
import java.util.Locale

/**
 * Deterministic Open-IE / Subject-Verb-Object (SVO) Knowledge Triple extractor
 * and linguistic Text Quality / Readability analyzer (Flesch-Kincaid, Lexical Diversity, Info Density).
 */
object RelationTripleExtractor {

    private val SENTENCE_SPLIT = Regex("(?<=[.!?])\\s+")

    // High-signal technical & analytical predicate verbs for deterministic Open-IE relation extraction
    private val PREDICATE_PATTERN = Regex(
        "\\b(introduces?|combines?|outperforms?|compares?|evaluates?|prevents?|reduces?|improves?|" +
            "uses?|applies?|enables?|supports?|implements?|measures?|derives?|normalizes?|merges?|" +
            "penalizes?|promotes?|collapses?|fuses?|covers?|tracks?|extracts?|filters?|replaces?|" +
            "is\\s+a|is\\s+an|refers\\s+to|consists\\s+of|depends\\s+on)\\b",
        RegexOption.IGNORE_CASE
    )

    private val LEADING_FILLER = Regex("^(?:a|an|the|this|that|these|those|modern|official|foundational|empirical|practical|comprehensive|how\\s+to|by|in|for|with|and|or)\\s+", RegexOption.IGNORE_CASE)

    fun extractTriples(
        taggedTexts: List<Triple<String, Int?, String?>>,
        maxTriples: Int = 8
    ): List<KnowledgeTriple> {
        val results = mutableListOf<KnowledgeTriple>()
        val seenKeys = HashSet<String>()

        for ((rawText, rank, domain) in taggedTexts) {
            val cleaned = rawText.replace(Regex("\\s+"), " ").trim()
            if (cleaned.length < 25) continue

            val sentences = cleaned.split(SENTENCE_SPLIT)
            for (sentence in sentences) {
                val trimmed = sentence.trim().trimEnd('.', ';', ':')
                if (trimmed.length !in 28..280) continue

                val match = PREDICATE_PATTERN.find(trimmed) ?: continue
                val predStart = match.range.first
                val predEnd = match.range.last + 1

                val rawSubject = trimmed.substring(0, predStart).trim()
                    .substringAfterLast(',')
                    .substringAfterLast(':')
                    .trim()
                val predicate = match.value.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
                val rawObject = trimmed.substring(predEnd).trim()
                    .substringBefore(" so ")
                    .substringBefore(" while ")
                    .substringBefore(" without ")
                    .substringBefore(';')
                    .trim()

                val subject = cleanClause(rawSubject, maxWords = 6)
                val obj = cleanClause(rawObject, maxWords = 8)

                if (subject.length < 3 || obj.length < 4) continue
                if (subject.split(" ").size > 7 || obj.split(" ").size > 9) continue

                val dedupKey = "${TextAnalysis.stemToken(subject)}|$predicate|${TextAnalysis.stemToken(obj)}"
                if (!seenKeys.add(dedupKey)) continue

                val conf = computeConfidence(subject, predicate, obj)
                results.add(
                    KnowledgeTriple(
                        subject = subject,
                        predicate = predicate,
                        obj = obj,
                        confidence = conf,
                        sourceRank = rank,
                        sourceDomain = domain
                    )
                )
            }
        }

        return results
            .sortedByDescending { it.confidence }
            .take(maxTriples)
    }

    private fun cleanClause(raw: String, maxWords: Int): String {
        var text = raw.trim().trim(',', '.', ':', ';', '-', '(', ')', '"', '\'')
        repeat(2) {
            text = LEADING_FILLER.replace(text, "").trim()
        }
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return ""
        return words.take(maxWords).joinToString(" ").trim(',', '.', ';', ':')
    }

    private fun computeConfidence(subject: String, predicate: String, obj: String): Double {
        var score = 0.62
        if (subject.any { it.isUpperCase() }) score += 0.12
        if (obj.split(" ").size in 2..7) score += 0.10
        if (predicate !in setOf("uses", "use", "is a", "is an")) score += 0.08
        if (subject.split(" ").size in 1..5) score += 0.06
        return score.coerceAtMost(0.98)
    }
}

object TextQualityAnalyzer {

    private val SENTENCE_REGEX = Regex("[.!?]+")
    private val VOWEL_GROUP_REGEX = Regex("[aeiouy]+", RegexOption.IGNORE_CASE)

    fun analyze(texts: List<String>, domains: List<String>): TextQualityMetrics {
        val joined = texts.joinToString(". ").trim()
        val tokens = TextAnalysis.tokenize(joined)
        if (tokens.isEmpty()) {
            return TextQualityMetrics(0.0, 0.0, 0.0, classifySource(domains))
        }

        val sentenceCount = SENTENCE_REGEX.findAll(joined).count().coerceAtLeast(1)
        val wordCount = tokens.size
        val syllableCount = tokens.sumOf { estimateSyllables(it) }

        val fkGrade = (0.39 * (wordCount.toDouble() / sentenceCount.toDouble()) +
            11.8 * (syllableCount.toDouble() / wordCount.toDouble()) - 15.59)
            .coerceIn(1.0, 20.0)

        val uniqueCount = tokens.map { TextAnalysis.stemToken(it) }.toSet().size
        val lexicalDiversity = (uniqueCount.toDouble() / wordCount.toDouble()).coerceIn(0.0, 1.0)

        val contentWords = tokens.count { it !in TextAnalysis.STOPWORDS && it.length >= 3 }
        val infoDensity = (contentWords.toDouble() / wordCount.toDouble()).coerceIn(0.0, 1.0)

        return TextQualityMetrics(
            fleschKincaidGrade = fkGrade,
            lexicalDiversity = lexicalDiversity,
            informationDensity = infoDensity,
            sourceCategory = classifySource(domains)
        )
    }

    private fun estimateSyllables(word: String): Int {
        val lower = word.lowercase(Locale.ROOT).filter { it.isLetter() }
        if (lower.length <= 3) return 1
        var count = VOWEL_GROUP_REGEX.findAll(lower).count()
        if (lower.endsWith("e") && !lower.endsWith("le") && count > 1) count--
        return count.coerceAtLeast(1)
    }

    fun classifySource(domains: List<String>): String {
        if (domains.isEmpty()) return "General Web"
        val lower = domains.map { it.lowercase(Locale.ROOT) }
        return when {
            lower.any { it.contains("arxiv") || it.endsWith(".edu") || it.endsWith(".ac.uk") || it.contains("journal") || it.contains("ieee") || it.contains("acm.org") || it.contains("uwaterloo") } ->
                "Academic / Research"
            lower.any { it.startsWith("docs.") || it.contains("readthedocs") || it.contains("developer.") || it.contains("mdn") } ->
                "Technical Docs"
            lower.any { it.contains("github") || it.contains("gitlab") || it.contains("codeberg") } ->
                "Code / Engineering"
            lower.any { it.contains("wikipedia") || it.contains("wikimedia") } ->
                "Reference / Wiki"
            else -> "Technical Web"
        }
    }
}
