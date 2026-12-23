package com.example.search.engine

import java.net.URI
import java.util.Locale

object TextAnalysis {

    val STOPWORDS: Set<String> = setOf(
        "a", "an", "and", "are", "as", "at", "be", "but", "by", "for", "from",
        "has", "have", "he", "in", "is", "it", "its", "of", "on", "or", "that",
        "the", "to", "was", "were", "will", "with", "this", "these", "those",
        "they", "them", "their", "you", "your", "we", "our", "i", "me", "my",
        "not", "no", "so", "if", "into", "than", "then", "about", "can", "do",
        "does", "did", "how", "what", "when", "where", "which", "who", "why"
    )

    val DOCUMENT_EXTENSIONS: Set<String> = setOf(
        "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "csv",
        "epub", "txt", "md", "rtf", "odt", "ods", "odp", "tex", "ps"
    )

    private val TRACKING_PARAM_PREFIXES = listOf("utm_", "mc_", "fbclid", "gclid", "msclkid", "igshid", "yclid")
    private val TRACKING_PARAMS_EXACT = setOf("ref", "ref_src", "source", "si", "feature", "spm", "share")

    private val TWO_PART_TLDS = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "org.au",
        "co.jp", "ne.jp", "or.jp", "co.kr", "com.br", "com.cn", "co.nz",
        "co.in", "com.sg", "com.mx", "co.za"
    )

    private val TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")
    private val FILE_EXT_REGEX = Regex("\\.(pdf|docx?|pptx?|xlsx?|csv|epub|txt|md|rtf|od[tsp]|tex|ps|html?|xhtml|php|aspx?|jsp|m?js|cjs|tsx?|jsx|wasm|css|scss|sass|less|json|xml|ya?ml|toml|svg|png|jpe?g|webp|gif|ico|avif|mp[34]|webm|wav|ogg|flac|woff2?|ttf|otf|zip|tar|gz|tgz|7z|rar|apk|exe|msi)(?:[?#/\"]|$)", RegexOption.IGNORE_CASE)

    fun tokenize(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return TOKEN_REGEX.findAll(text.lowercase(Locale.ROOT))
            .map { it.value }
            .filter { it.length > 1 || it[0].isDigit() }
            .toList()
    }

    /**
     * Porter-Lite English stemmer for fast morphological normalization on-device
     * (e.g., comparing <-> compare, architectures <-> architecture, running <-> run).
     */
    fun stemToken(word: String): String {
        var w = word.lowercase(Locale.ROOT).trim()
        if (w.length <= 3) return w

        // Step 1: Plurals & possessive forms
        w = when {
            w.endsWith("sses") && w.length > 5 -> w.dropLast(2)
            w.endsWith("ies") && w.length > 4 -> w.dropLast(3) + "y"
            w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes") -> w.dropLast(2)
            w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") -> w.dropLast(1)
            else -> w
        }

        // Step 2: Verb / participle endings
        w = when {
            w.endsWith("ingly") && w.length > 7 -> w.dropLast(5)
            w.endsWith("edly") && w.length > 6 -> w.dropLast(4)
            w.endsWith("ing") && w.length > 5 -> {
                val base = w.dropLast(3)
                reduceDoubleConsonant(base)
            }
            w.endsWith("ed") && w.length > 4 -> {
                val base = w.dropLast(2)
                reduceDoubleConsonant(base)
            }
            else -> w
        }

        // Step 3: Common derivational suffixes
        val suffixes = listOf(
            "ization" to "iz",
            "ational" to "at",
            "fulness" to "ful",
            "ousness" to "ous",
            "iveness" to "iv",
            "ation" to "at",
            "ition" to "it",
            "ment" to "",
            "ness" to "",
            "able" to "",
            "ible" to "",
            "ally" to "",
            "tion" to "t",
            "sion" to "s",
            "ity" to "",
            "ive" to "",
            "ous" to "",
            "ful" to "",
            "less" to "",
            "ize" to "",
            "ise" to "",
            "ly" to "",
            "er" to "",
            "or" to ""
        )

        for ((suffix, replacement) in suffixes) {
            if (w.endsWith(suffix) && w.length - suffix.length >= 3) {
                w = w.dropLast(suffix.length) + replacement
                break
            }
        }

        // Trailing silent 'e' normalization so "compare" and "comparing" meet at "compar"
        if (w.length > 4 && w.endsWith("e") && !w.endsWith("ee")) {
            w = w.dropLast(1)
        }

        return w
    }

    private fun reduceDoubleConsonant(base: String): String {
        if (base.length >= 4) {
            val last = base.last()
            val prev = base[base.length - 2]
            if (last == prev && last !in setOf('l', 's', 'z', 'a', 'e', 'i', 'o', 'u')) {
                return base.dropLast(1)
            }
        }
        return base
    }

    fun safeUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
                trimmed
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun extractHost(url: String): String {
        return try {
            val host = URI(url).host?.lowercase(Locale.ROOT) ?: return ""
            host.removePrefix("www.").removePrefix("m.").removePrefix("mobile.")
        } catch (_: Exception) {
            ""
        }
    }

    fun extractRootDomain(url: String): String {
        val host = extractHost(url)
        if (host.isBlank()) return "unknown"
        // Handle IPv4 or localhost directly
        if (host == "localhost" || host.all { it.isDigit() || it == '.' }) return host

        val parts = host.split('.').filter { it.isNotBlank() }
        if (parts.size <= 2) return host

        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in TWO_PART_TLDS && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    fun formatDisplayUrl(url: String): String {
        return try {
            val uri = URI(url)
            val host = uri.host?.removePrefix("www.") ?: return url
            val path = uri.path?.trimEnd('/') ?: ""
            if (path.isBlank()) host else "$host$path"
        } catch (_: Exception) {
            url
        }
    }

    fun canonicalizeUrl(url: String): String {
        return try {
            val uri = URI(url.trim())
            val host = (uri.host ?: "").lowercase(Locale.ROOT).removePrefix("www.")
            val path = (uri.path ?: "").trimEnd('/').lowercase(Locale.ROOT)
            val cleanQuery = uri.rawQuery
                ?.split('&')
                ?.filter { param ->
                    val key = param.substringBefore('=').lowercase(Locale.ROOT)
                    key.isNotBlank() &&
                        key !in TRACKING_PARAMS_EXACT &&
                        TRACKING_PARAM_PREFIXES.none { key.startsWith(it) }
                }
                ?.sorted()
                ?.joinToString("&")
                .orEmpty()

            if (cleanQuery.isBlank()) "$host$path" else "$host$path?$cleanQuery"
        } catch (_: Exception) {
            url.trim().lowercase(Locale.ROOT).trimEnd('/')
        }
    }

    fun detectFileExtension(url: String, title: String, content: String): String? {
        val fromUrl = FILE_EXT_REGEX.find(url)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
        if (fromUrl != null) return normalizeExt(fromUrl)

        FileCatalog.detectExtensionFromUrl(url)?.let { return normalizeExt(it) }

        // Common academic PDF routes like arxiv.org/pdf/2301.00001
        val lowerUrl = url.lowercase(Locale.ROOT)
        if (lowerUrl.contains("/pdf/") || lowerUrl.contains("format=pdf")) return "pdf"

        val fromTitle = Regex("\\[(pdf|docx?|pptx?|xlsx?|epub|csv|html?|js|css|json|xml|zip)]", RegexOption.IGNORE_CASE)
            .find(title)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
        if (fromTitle != null) return normalizeExt(fromTitle)

        val fromContent = FILE_EXT_REGEX.find(content)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
        if (fromContent != null && (lowerUrl.contains("download") || lowerUrl.contains("doc") || lowerUrl.contains("file"))) {
            return normalizeExt(fromContent)
        }
        return null
    }

    private fun normalizeExt(ext: String): String = when (ext) {
        "doc" -> "docx"
        "ppt" -> "pptx"
        "xls" -> "xlsx"
        else -> ext
    }

    fun buildShingles(text: String, k: Int = 3): Set<String> {
        val tokens = tokenize(text).filterNot { it in STOPWORDS }
        if (tokens.isEmpty()) return emptySet()
        if (tokens.size < k) return setOf(tokens.joinToString(" "))
        val shingles = HashSet<String>(tokens.size - k + 1)
        for (i in 0..tokens.size - k) {
            shingles.add("${tokens[i]} ${tokens[i + 1]} ${tokens[i + 2]}")
        }
        return shingles
    }

    fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val smaller = if (a.size <= b.size) a else b
        val larger = if (a.size <= b.size) b else a
        var intersection = 0
        for (item in smaller) {
            if (item in larger) intersection++
        }
        val union = a.size + b.size - intersection
        return if (union == 0) 0.0 else intersection.toDouble() / union.toDouble()
    }

    /**
     * Optimal String Alignment (bounded Damerau-Levenshtein) distance for typo-tolerant
     * fuzzy matching without allocating large matrices when strings differ too much in length.
     */
    fun isFuzzyMatch(queryTerm: String, candidateToken: String): Boolean {
        val lenA = queryTerm.length
        val lenB = candidateToken.length
        if (lenA < 5 || lenB < 4) return false
        val maxDist = if (lenA >= 8) 2 else 1
        if (kotlin.math.abs(lenA - lenB) > maxDist) return false
        if (queryTerm[0] != candidateToken[0] && maxDist == 1) return false
        return damerauLevenshtein(queryTerm, candidateToken) <= maxDist
    }

    fun damerauLevenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in 0..m) dp[i][0] = i
        for (j in 0..n) dp[0][j] = j
        for (i in 1..m) {
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    best = minOf(best, dp[i - 2][j - 2] + 1)
                }
                dp[i][j] = best
            }
        }
        return dp[m][n]
    }

    private val YEAR_REGEX = Regex("\\b((?:19|20)\\d{2})\\b")
    private val ISO_DATE_REGEX = Regex("((?:19|20)\\d{2})-(\\d{2})-(\\d{2})")

    fun extractPublishedYear(dateStr: String?, fallbackText: String = ""): Int? {
        if (!dateStr.isNullOrBlank()) {
            YEAR_REGEX.find(dateStr)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        }
        if (fallbackText.isNotBlank()) {
            YEAR_REGEX.find(fallbackText)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        }
        return null
    }

    /**
     * Estimates approximate document age in days relative to [referenceYear]/[referenceMonth]/[referenceDay]
     * using pure arithmetic (compatible with minSdk 24 without desugaring java.time issues).
     */
    fun estimateAgeDays(
        dateStr: String?,
        referenceYear: Int = 2026,
        referenceMonth: Int = 12,
        referenceDay: Int = 2
    ): Double? {
        if (dateStr.isNullOrBlank()) return null
        val refEpochApprox = referenceYear * 365.25 + referenceMonth * 30.44 + referenceDay
        val iso = ISO_DATE_REGEX.find(dateStr)
        if (iso != null) {
            val y = iso.groupValues[1].toIntOrNull() ?: return null
            val m = iso.groupValues[2].toIntOrNull()?.coerceIn(1, 12) ?: 6
            val d = iso.groupValues[3].toIntOrNull()?.coerceIn(1, 31) ?: 15
            val docApprox = y * 365.25 + m * 30.44 + d
            return (refEpochApprox - docApprox).coerceAtLeast(0.0)
        }
        val yearOnly = extractPublishedYear(dateStr) ?: return null
        val docApprox = yearOnly * 365.25 + 6 * 30.44 + 15
        return (refEpochApprox - docApprox).coerceAtLeast(0.0)
    }
}
