package com.example.search.engine

import java.util.Locale

data class OperatorPreset(
    val id: String,
    val label: String,
    val description: String,
    val category: String,
    val snippet: String
)

object QueryParser {

    private val PHRASE_REGEX = Regex("\"([^\"]+)\"")
    private val AROUND_REGEX = Regex(
        "([\\p{L}\\p{N}_-]+)\\s+AROUND\\((\\d{1,2})\\)\\s+([\\p{L}\\p{N}_-]+)",
        RegexOption.IGNORE_CASE
    )
    private val PAREN_OR_GROUP_REGEX = Regex("\\(([^()]+\\s+OR\\s+[^()]+)\\)", RegexOption.IGNORE_CASE)
    private val EXCLUDED_PHRASE_REGEX = Regex("-\"([^\"]+)\"")
    private val QUOTED_OPERATOR_REGEX = Regex(
        "(-?(?:intitle|inurl|intext)):\"([^\"]+)\"",
        RegexOption.IGNORE_CASE
    )
    private val ALL_OPERATOR_REGEX = Regex(
        "(allintitle|allinurl):([^\\s]+(?:\\s+(?!-?(?:site|filetype|ext|intitle|inurl|intext|tld|net|onion|source|mime|lang|index|after|before|allintitle|allinurl):)[\\p{L}\\p{N}_-]+)*)",
        RegexOption.IGNORE_CASE
    )
    private val OPERATOR_REGEX = Regex(
        "(-?site:|filetype:|ext:|-?intitle:|-?inurl:|-?intext:|-?tld:|net:|onion:|source:|mime:|lang:|index:|after:|before:)([^\\s\"()]+)",
        RegexOption.IGNORE_CASE
    )

    val PRESETS: List<OperatorPreset> = listOf(
        OperatorPreset(
            id = "no_ads",
            label = "Pure Web (No Ads)",
            description = "Strips sponsored, affiliate, coupon, and buy-now noise",
            category = "Anti-Noise",
            snippet = "-inurl:sponsored -inurl:affiliate -coupon -promo -buy"
        ),
        OperatorPreset(
            id = "kill_seo_farms",
            label = "Kill SEO Farms",
            description = "Cuts listicle spam and aggregator mirrors",
            category = "Anti-Noise",
            snippet = "-site:pinterest.com -site:quora.com -intitle:\"top 10\" -intitle:review source:primary"
        ),
        OperatorPreset(
            id = "primary_academic",
            label = "Primary & Academic",
            description = "Restricts to scholarly papers, .edu, and .gov sources",
            category = "Trust",
            snippet = "(net:academic OR net:edu OR net:gov)"
        ),
        OperatorPreset(
            id = "code_and_docs",
            label = "Code & Docs",
            description = "Official docs, specs, GitHub, and Markdown references",
            category = "Web",
            snippet = "(inurl:docs OR inurl:wiki OR site:github.com OR filetype:md)"
        ),
        OperatorPreset(
            id = "pdf_papers",
            label = "PDF Papers",
            description = "Direct PDF technical papers and whitepapers",
            category = "Files",
            snippet = "filetype:pdf (net:edu OR net:academic OR site:arxiv.org)"
        ),
        OperatorPreset(
            id = "onion_v3",
            label = "Privacy / .onion v3",
            description = "Valid 56-char v3 .onion hosts only; drops dead v2 links",
            category = "Darknet",
            snippet = "net:onion onion:v3 -coupon -buy"
        ),
        OperatorPreset(
            id = "clearnet_clean",
            label = "Clearnet Only",
            description = "Excludes .onion/.i2p/.loki and sponsored redirects",
            category = "Darknet",
            snippet = "net:clearnet -inurl:sponsored -affiliate"
        ),
        OperatorPreset(
            id = "decentralized",
            label = "Decentralized Web",
            description = "Matches .ipfs, .i2p, .onion, and .loki references",
            category = "Darknet",
            snippet = "(net:onion OR net:i2p OR net:ipfs)"
        ),
        OperatorPreset(
            id = "fresh_2025",
            label = "Fresh 2025+",
            description = "Recent results with strict year enforcement",
            category = "Date",
            snippet = "after:2025 source:primary"
        ),
        OperatorPreset(
            id = "exact_proximity",
            label = "Tight Proximity",
            description = "Template: require two terms within 4 words",
            category = "Precision",
            snippet = "AROUND(4)"
        )
    )

    val QUICK_OPERATOR_GROUPS: List<Pair<String, List<Pair<String, String>>>> = listOf(
        "Anti-Noise" to listOf(
            "-inurl:sponsored" to "-inurl:sponsored",
            "-inurl:affiliate" to "-inurl:affiliate",
            "-intitle:\"top 10\"" to "-intitle:\"top 10\"",
            "-intext:commission" to "-intext:commission",
            "-tld:shop" to "-tld:shop",
            "-tld:xyz" to "-tld:xyz",
            "source:primary" to "source:primary",
            "-mirror" to "-mirror"
        ),
        "Darknet & Net Scope" to listOf(
            "net:onion" to "net:onion",
            "onion:v3" to "onion:v3",
            "net:clearnet" to "net:clearnet",
            "net:i2p" to "net:i2p",
            "net:ipfs" to "net:ipfs",
            "net:academic" to "net:academic",
            "net:gov" to "net:gov",
            "net:edu" to "net:edu",
            "index:marginalia" to "index:marginalia",
            "index:mojeek" to "index:mojeek",
            "index:wiby" to "index:wiby",
            "index:ahmia" to "index:ahmia"
        ),
        "Web Precision" to listOf(
            "\"exact phrase\"" to "\"\"",
            "intitle:" to "intitle:",
            "-intitle:" to "-intitle:",
            "inurl:" to "inurl:",
            "-inurl:" to "-inurl:",
            "intext:" to "intext:",
            "allintitle:" to "allintitle:",
            "AROUND(4)" to "AROUND(4)",
            "OR" to "OR"
        ),
        "Domain, File & Date" to listOf(
            "site:" to "site:",
            "-site:" to "-site:",
            "tld:org" to "tld:org",
            "filetype:pdf" to "filetype:pdf",
            "mime:json" to "mime:json",
            "after:2025" to "after:2025",
            "before:2024" to "before:2024",
            "lang:en" to "lang:en"
        )
    )

    /**
     * Parses CleanSearch advanced web & darknet/privacy-network search operators:
     *  - "exact phrase", -"excluded phrase", -exclude
     *  - site: / -site:, tld: / -tld:, filetype: / ext:, mime:, lang:, index:
     *  - intitle: / -intitle:, allintitle:, inurl: / -inurl:, allinurl:, intext: / -intext:
     *  - after:YYYY / before:YYYY
     *  - net:onion | clearnet | i2p | ipfs | gov | edu | academic
     *  - onion:v3 | v2
     *  - source:primary / -mirror
     *  - termA AROUND(N) termB
     *  - (opt1 OR opt2) boolean groups
     */
    fun parse(rawInput: String): ParsedQuery {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ParsedQuery(
                raw = "",
                terms = emptyList(),
                stemmedTerms = emptyList(),
                exactPhrases = emptyList(),
                excludedTerms = emptyList(),
                includeSites = emptyList(),
                excludeSites = emptyList(),
                fileTypes = emptyList(),
                upstreamQuery = ""
            )
        }

        val exactPhrases = mutableListOf<String>()
        val excludedTerms = mutableListOf<String>()
        val includeSites = mutableListOf<String>()
        val excludeSites = mutableListOf<String>()
        val fileTypes = mutableListOf<String>()
        val inTitleTerms = mutableListOf<String>()
        val excludeTitleTerms = mutableListOf<String>()
        val inUrlTerms = mutableListOf<String>()
        val excludeUrlTerms = mutableListOf<String>()
        val inTextTerms = mutableListOf<String>()
        val excludeTextTerms = mutableListOf<String>()
        val includeTlds = mutableListOf<String>()
        val excludeTlds = mutableListOf<String>()
        val networkScopes = mutableListOf<String>()
        val mimeFilters = mutableListOf<String>()
        val indexHints = mutableListOf<String>()
        val orGroups = mutableListOf<List<String>>()
        val proximityClauses = mutableListOf<ProximityClause>()
        var onionVersionFilter: String? = null
        var primarySourceOnly = false
        var languageHint: String? = null
        var afterYear: Int? = null
        var beforeYear: Int? = null

        var remainder = trimmed

        // 1. Quoted field operators like -intitle:"top 10" or intitle:"hybrid search"
        remainder = QUOTED_OPERATOR_REGEX.replace(remainder) { match ->
            val op = match.groupValues[1].lowercase(Locale.ROOT)
            val valClean = match.groupValues[2].trim().lowercase(Locale.ROOT)
            if (valClean.isNotBlank()) {
                when (op) {
                    "intitle" -> inTitleTerms.add(valClean)
                    "-intitle" -> excludeTitleTerms.add(valClean)
                    "inurl" -> inUrlTerms.add(valClean)
                    "-inurl" -> excludeUrlTerms.add(valClean)
                    "intext" -> inTextTerms.add(valClean)
                    "-intext" -> excludeTextTerms.add(valClean)
                }
            }
            " "
        }

        // 2. Excluded exact phrase -"sponsored post"
        remainder = EXCLUDED_PHRASE_REGEX.replace(remainder) { match ->
            val phrase = match.groupValues[1].trim().lowercase(Locale.ROOT)
            if (phrase.isNotBlank()) excludeTextTerms.add(phrase)
            " "
        }

        // 3. Exact positive phrases "hybrid search"
        remainder = PHRASE_REGEX.replace(remainder) { match ->
            val phrase = match.groupValues[1].trim().lowercase(Locale.ROOT)
            if (phrase.isNotBlank()) exactPhrases.add(phrase)
            " "
        }

        // 4. Parenthesized OR groups: (net:academic OR net:edu) or (rust OR kotlin)
        remainder = PAREN_OR_GROUP_REGEX.replace(remainder) { match ->
            val inner = match.groupValues[1].trim()
            val branches = inner.split(Regex("\\s+OR\\s+", RegexOption.IGNORE_CASE))
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
            if (branches.size >= 2) {
                orGroups.add(branches)
            }
            " "
        }

        // 5. Proximity AROUND(N) operator: termA AROUND(4) termB
        remainder = AROUND_REGEX.replace(remainder) { match ->
            val a = match.groupValues[1].trim().lowercase(Locale.ROOT)
            val dist = match.groupValues[2].toIntOrNull()?.coerceIn(1, 25) ?: 4
            val b = match.groupValues[3].trim().lowercase(Locale.ROOT)
            if (a.isNotBlank() && b.isNotBlank()) {
                proximityClauses.add(ProximityClause(a, b, dist))
                "$a $b"
            } else {
                " "
            }
        }

        // 6. Multi-word allintitle:/allinurl:
        remainder = ALL_OPERATOR_REGEX.replace(remainder) { match ->
            val op = match.groupValues[1].lowercase(Locale.ROOT)
            val words = match.groupValues[2].split(Regex("\\s+"))
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
            when (op) {
                "allintitle" -> inTitleTerms.addAll(words)
                "allinurl" -> inUrlTerms.addAll(words)
            }
            " "
        }

        // 7. Key:value operators
        remainder = OPERATOR_REGEX.replace(remainder) { match ->
            val op = match.groupValues[1].lowercase(Locale.ROOT)
            val value = match.groupValues[2].trim().lowercase(Locale.ROOT).removePrefix("www.")
            if (value.isNotBlank()) {
                when (op) {
                    "site:" -> includeSites.add(value)
                    "-site:" -> excludeSites.add(value)
                    "filetype:", "ext:" -> fileTypes.add(value.removePrefix("."))
                    "intitle:" -> inTitleTerms.add(value)
                    "-intitle:" -> excludeTitleTerms.add(value)
                    "inurl:" -> inUrlTerms.add(value)
                    "-inurl:" -> excludeUrlTerms.add(value)
                    "intext:" -> inTextTerms.add(value)
                    "-intext:" -> excludeTextTerms.add(value)
                    "tld:" -> includeTlds.add(value.removePrefix("."))
                    "-tld:" -> excludeTlds.add(value.removePrefix("."))
                    "net:" -> networkScopes.add(value.removePrefix("."))
                    "onion:" -> {
                        if (value == "v3" || value == "v2") {
                            onionVersionFilter = value
                            if ("onion" !in networkScopes) networkScopes.add("onion")
                        }
                    }
                    "source:" -> if (value == "primary" || value == "original" || value == "nospam") {
                        primarySourceOnly = true
                    }
                    "mime:" -> mimeFilters.add(value)
                    "lang:" -> languageHint = value
                    "index:" -> indexHints.add(value)
                    "after:" -> value.take(4).toIntOrNull()?.let { afterYear = it }
                    "before:" -> value.take(4).toIntOrNull()?.let { beforeYear = it }
                }
            }
            " "
        }

        // 8. Standalone -mirror / -exclude / positive words / simple inline A OR B
        val positiveWords = mutableListOf<String>()
        val rawParts = remainder.replace("(", " ").replace(")", " ")
            .split(Regex("\\s+")).filter { it.isNotBlank() }
        var i = 0
        while (i < rawParts.size) {
            val part = rawParts[i]
            if (part.equals("-mirror", ignoreCase = true) || part.equals("-mirrors", ignoreCase = true)) {
                primarySourceOnly = true
                i++
                continue
            }
            if (part.equals("OR", ignoreCase = true)) {
                // Capture inline `prev OR next`
                val prev = positiveWords.removeLastOrNull()
                val next = rawParts.getOrNull(i + 1)?.lowercase(Locale.ROOT)
                if (prev != null && next != null && !next.startsWith("-")) {
                    orGroups.add(listOf(prev, next))
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (part.startsWith("-") && part.length > 1) {
                val cleaned = part.drop(1).lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]"), "")
                if (cleaned.isNotBlank()) excludedTerms.add(cleaned)
            } else {
                positiveWords.addAll(TextAnalysis.tokenize(part))
            }
            i++
        }

        val phraseTokens = exactPhrases.flatMap { TextAnalysis.tokenize(it) }
        val inTitleTokens = inTitleTerms.flatMap { TextAnalysis.tokenize(it) }
        val inTextTokens = inTextTerms.flatMap { TextAnalysis.tokenize(it) }
        val proxTokens = proximityClauses.flatMap { listOf(it.termA, it.termB) }
        val combinedPositive = (positiveWords + phraseTokens + inTitleTokens + inTextTokens + proxTokens).distinct()
        val nonStop = combinedPositive.filterNot { it in TextAnalysis.STOPWORDS }
        val finalTerms = if (nonStop.isNotEmpty()) nonStop else combinedPositive
        val stemmedTerms = finalTerms.map { TextAnalysis.stemToken(it) }

        // Build clean upstream query for SearXNG / custom endpoints (avoid leaking client-only darknet DSL)
        val upstreamParts = mutableListOf<String>()
        if (positiveWords.isNotEmpty()) upstreamParts.add(positiveWords.joinToString(" "))
        exactPhrases.forEach { upstreamParts.add("\"$it\"") }
        inTitleTerms.forEach { t ->
            if (t.contains(' ')) upstreamParts.add("intitle:\"$t\"") else upstreamParts.add("intitle:$t")
        }
        inTextTerms.forEach { upstreamParts.add(it) }
        includeSites.forEach { upstreamParts.add("site:$it") }
        excludeSites.forEach { upstreamParts.add("-site:$it") }
        fileTypes.forEach { upstreamParts.add("filetype:$it") }
        // Forward safe exclusions to upstream so we receive less spam in the first place
        excludedTerms.take(6).forEach { upstreamParts.add("-$it") }
        // Translate simple TLD/net hints cleanly
        includeTlds.forEach { if (it != "onion" && it != "i2p") upstreamParts.add("site:.$it") }
        if ("gov" in networkScopes && includeSites.isEmpty()) upstreamParts.add("site:.gov")
        if ("edu" in networkScopes && includeSites.isEmpty()) upstreamParts.add("site:.edu")

        // If user entered only operators like "net:academic filetype:pdf", keep fallback readable
        val upstreamFallback = if (upstreamParts.isNotEmpty()) upstreamParts.joinToString(" ") else positiveWords.joinToString(" ").ifBlank { trimmed }

        return ParsedQuery(
            raw = trimmed,
            terms = finalTerms,
            stemmedTerms = stemmedTerms,
            exactPhrases = exactPhrases,
            excludedTerms = excludedTerms.distinct(),
            includeSites = includeSites.distinct(),
            excludeSites = excludeSites.distinct(),
            fileTypes = fileTypes.distinct(),
            inTitleTerms = inTitleTerms.distinct(),
            excludeTitleTerms = excludeTitleTerms.distinct(),
            inUrlTerms = inUrlTerms.distinct(),
            excludeUrlTerms = excludeUrlTerms.distinct(),
            inTextTerms = inTextTerms.distinct(),
            excludeTextTerms = excludeTextTerms.distinct(),
            includeTlds = includeTlds.distinct(),
            excludeTlds = excludeTlds.distinct(),
            networkScopes = networkScopes.distinct(),
            onionVersionFilter = onionVersionFilter,
            primarySourceOnly = primarySourceOnly,
            mimeFilters = mimeFilters.distinct(),
            languageHint = languageHint,
            indexHints = indexHints.distinct(),
            orGroups = orGroups,
            proximityClauses = proximityClauses,
            afterYear = afterYear,
            beforeYear = beforeYear,
            upstreamQuery = upstreamFallback
        )
    }

    /**
     * Removes a single operator badge token cleanly from the raw query input.
     */
    fun removeToken(rawInput: String, tokenText: String): String {
        val escaped = Regex.escape(tokenText)
        return rawInput
            .replace(Regex("(?i)(?:^|\\s)$escaped(?=\\s|$)"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }
}
