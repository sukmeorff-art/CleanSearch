package com.example.search.extraction

import com.example.search.engine.RankedSearchResult
import com.example.search.engine.TextAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/**
 * Advanced HTML Algorithmic Extractor:
 * - JSON-LD (<script type="application/ld+json">) Schema.org metadata parser
 * - Boilerplate-removal Readability / Text-to-Link-Density content extractor
 * - HTML <table> matrix parser, <pre>/<code> block extractor, and outbound citation link extractor
 * - LexRank summarization, TextRank + RAKE + YAKE! consensus keyphrases, SVO triples & Readability metrics
 */
object HtmlReadabilityExtractor {

    private val JSON_LD_REGEX = Regex(
        "<script[^>]+type=[\"']application/ld\\+json[\"'][^>]*>([\\s\\S]*?)</script>",
        RegexOption.IGNORE_CASE
    )

    private val REMOVE_NOISE_TAGS = listOf(
        Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE),
        Regex("<style\\b[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE),
        Regex("<noscript\\b[^>]*>[\\s\\S]*?</noscript>", RegexOption.IGNORE_CASE),
        Regex("<svg\\b[^>]*>[\\s\\S]*?</svg>", RegexOption.IGNORE_CASE),
        Regex("<nav\\b[^>]*>[\\s\\S]*?</nav>", RegexOption.IGNORE_CASE),
        Regex("<footer\\b[^>]*>[\\s\\S]*?</footer>", RegexOption.IGNORE_CASE),
        Regex("<aside\\b[^>]*>[\\s\\S]*?</aside>", RegexOption.IGNORE_CASE),
        Regex("<!--[\\s\\S]*?-->")
    )

    private val TITLE_TAG_REGEX = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
    private val META_TAG_REGEX = Regex("<meta\\s+([^>]+)>", RegexOption.IGNORE_CASE)
    private val LINK_CANONICAL_REGEX = Regex("<link[^>]+rel=[\"']canonical[\"'][^>]+href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val HEADING_REGEX = Regex("<h([1-3])\\b[^>]*>([\\s\\S]*?)</h\\1>", RegexOption.IGNORE_CASE)
    private val TABLE_REGEX = Regex("<table\\b[^>]*>([\\s\\S]*?)</table>", RegexOption.IGNORE_CASE)
    private val ROW_REGEX = Regex("<tr\\b[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE)
    private val CELL_REGEX = Regex("<(th|td)\\b[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)
    private val PRE_CODE_REGEX = Regex("<pre\\b[^>]*>(?:\\s*<code(?:\\s+class=[\"']([^\"']+)[\"'])?[^>]*>)?([\\s\\S]*?)(?:</code>\\s*)?</pre>", RegexOption.IGNORE_CASE)
    private val BLOCK_REGEX = Regex("<(p|li|blockquote)\\b[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)
    private val ANCHOR_FULL_REGEX = Regex("<a\\b[^>]*href=[\"']([^\"'#][^\"']*)[\"'][^>]*>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE)
    private val ANCHOR_REGEX = Regex("<a\\b[^>]*>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE)
    private val ALL_TAGS_REGEX = Regex("<[^>]+>")

    fun extractFromHtml(
        html: String,
        sourceUrl: String,
        fallbackTitle: String,
        queryTerms: List<String>
    ): PageExtractionResult {
        val startNs = System.nanoTime()

        // 1. Parse JSON-LD structured schema data BEFORE removing <script> tags
        val jsonLdMeta = parseJsonLd(html)
        val metadata = extractMetadata(html, fallbackTitle, jsonLdMeta)

        // 2. Strip scripts, styles, navs, footers, asides, comments
        var cleanedHtml = html
        for (regex in REMOVE_NOISE_TAGS) {
            cleanedHtml = regex.replace(cleanedHtml, " ")
        }

        // 3. Extract structured H1-H3 outline
        val headings = HEADING_REGEX.findAll(cleanedHtml)
            .mapNotNull { match ->
                val level = match.groupValues[1].toIntOrNull() ?: 2
                val text = stripTagsClean(match.groupValues[2])
                if (text.length in 3..160) ExtractedHeading(level, text) else null
            }
            .distinctBy { it.text.lowercase(Locale.ROOT) }
            .take(18)
            .toList()

        // 4. Extract structured HTML tables
        val tables = extractTables(cleanedHtml)

        // 5. Extract <pre>/<code> blocks
        val codeBlocks = extractCodeBlocks(cleanedHtml)

        // 6. Extract high-signal outbound citations/references
        val sourceRoot = TextAnalysis.extractRootDomain(sourceUrl)
        val outboundCitations = extractOutboundLinks(cleanedHtml, sourceUrl, sourceRoot)

        // 7. Boilerpipe / Readability density scoring per content block
        val keptParagraphs = mutableListOf<String>()
        var strippedBlocks = 0
        var totalCleanChars = 0

        for (match in BLOCK_REGEX.findAll(cleanedHtml)) {
            val tag = match.groupValues[1].lowercase(Locale.ROOT)
            val innerHtml = match.groupValues[2]

            val plainText = stripTagsClean(innerHtml)
            if (plainText.length < 35) {
                strippedBlocks++
                continue
            }

            val anchorTextLen = ANCHOR_REGEX.findAll(innerHtml)
                .sumOf { stripTagsClean(it.groupValues[1]).length }
            val linkDensity = anchorTextLen.toDouble() / plainText.length.coerceAtLeast(1).toDouble()

            val words = plainText.split(" ").filter { it.isNotBlank() }
            val punctuationCount = plainText.count { it == '.' || it == ',' || it == ';' || it == ':' }
            val looksLikeBoilerplate = linkDensity > 0.45 ||
                (words.size < 7 && tag != "blockquote") ||
                (punctuationCount == 0 && words.size < 14)

            if (looksLikeBoilerplate) {
                strippedBlocks++
            } else {
                keptParagraphs.add(plainText)
                totalCleanChars += plainText.length
            }
        }

        val finalParagraphs = if (keptParagraphs.isNotEmpty()) {
            keptParagraphs.distinct().take(40)
        } else {
            val strippedAll = decodeEntities(ALL_TAGS_REGEX.replace(cleanedHtml, "\n"))
                .lines()
                .map { it.replace(Regex("\\s+"), " ").trim() }
                .filter { it.length >= 45 }
                .distinct()
                .take(25)
            totalCleanChars = strippedAll.sumOf { it.length }
            strippedAll
        }

        val fullBody = finalParagraphs.joinToString("\n\n")
        val wordCount = TextAnalysis.tokenize(fullBody).size
        val readMinutes = ceil(wordCount / 220.0).toInt().coerceAtLeast(1)
        val textToMarkup = if (html.isNotEmpty()) {
            (totalCleanChars.toDouble() / html.length.toDouble()).coerceIn(0.0, 1.0)
        } else 0.0

        val analysisTexts = listOf(metadata.title, metadata.description.orEmpty()) + finalParagraphs
        val summary = AlgorithmicExtractors.extractLexRankSummary(
            taggedTexts = finalParagraphs.map { Triple(it, null, null) },
            queryTerms = queryTerms,
            maxSentences = 4
        )
        val textRank = AlgorithmicExtractors.extractTextRankKeyphrases(analysisTexts, maxPhrases = 10)
        val rake = AlgorithmicExtractors.extractRakeKeyphrases(analysisTexts, maxPhrases = 8)
        val yake = YakeAndConsensusExtractor.extractYakeKeyphrases(analysisTexts, maxPhrases = 8)
        val consensus = YakeAndConsensusExtractor.fuseConsensusKeyphrases(textRank, rake, yake, maxPhrases = 8)
        val entities = AlgorithmicExtractors.extractEntities(analysisTexts + sourceUrl, maxEntities = 14)
        val triples = RelationTripleExtractor.extractTriples(
            taggedTexts = finalParagraphs.map { Triple(it, null, sourceRoot) },
            maxTriples = 8
        )
        val quality = TextQualityAnalyzer.analyze(finalParagraphs, listOf(sourceRoot))

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        return PageExtractionResult(
            sourceUrl = sourceUrl,
            rootDomain = sourceRoot,
            metadata = metadata,
            wordCount = wordCount,
            estimatedReadMinutes = readMinutes,
            textToMarkupRatio = textToMarkup,
            boilerplateStrippedBlocks = strippedBlocks,
            qualityMetrics = quality,
            headings = headings,
            summarySentences = summary,
            consensusPhrases = consensus,
            textRankPhrases = textRank,
            rakePhrases = rake,
            yakePhrases = yake,
            entities = entities,
            knowledgeTriples = triples,
            tables = tables,
            codeBlocks = codeBlocks,
            outboundCitations = outboundCitations,
            cleanParagraphs = finalParagraphs,
            isLiveFetched = true,
            extractionTimeMs = elapsedMs
        )
    }

    private data class JsonLdFields(
        val type: String? = null,
        val headline: String? = null,
        val author: String? = null,
        val datePublished: String? = null,
        val publisher: String? = null,
        val description: String? = null,
        val keywords: List<String> = emptyList()
    )

    private fun parseJsonLd(html: String): JsonLdFields {
        for (match in JSON_LD_REGEX.findAll(html)) {
            val rawJson = match.groupValues[1].trim()
            if (rawJson.isBlank()) continue
            val parsed = MiniJsonParser(rawJson).parseValue() ?: continue

            val candidates = mutableListOf<Map<String, Any?>>()
            @Suppress("UNCHECKED_CAST")
            when (parsed) {
                is List<*> -> parsed.filterIsInstance<Map<String, Any?>>().forEach(candidates::add)
                is Map<*, *> -> {
                    val map = parsed as Map<String, Any?>
                    candidates.add(map)
                    (map["@graph"] as? List<*>)?.filterIsInstance<Map<String, Any?>>()?.forEach(candidates::add)
                }
            }

            for (obj in candidates) {
                val type = (obj["@type"] as? String)?.trim()?.takeIf { it.isNotBlank() }
                val headline = ((obj["headline"] as? String) ?: (obj["name"] as? String))?.trim()?.takeIf { it.isNotBlank() }
                if (headline != null || type != null) {
                    val author = extractJsonLdPerson(obj["author"])
                    val publisher = extractJsonLdPerson(obj["publisher"])
                    val date = ((obj["datePublished"] as? String) ?: (obj["dateModified"] as? String))?.trim()?.takeIf { it.isNotBlank() }
                    val desc = (obj["description"] as? String)?.trim()?.takeIf { it.isNotBlank() }
                    val kwList = extractJsonLdKeywords(obj["keywords"])
                    return JsonLdFields(type, headline, author, date, publisher, desc, kwList)
                }
            }
        }
        return JsonLdFields()
    }

    private fun extractJsonLdPerson(raw: Any?): String? = when (raw) {
        is String -> raw.trim().takeIf { it.isNotBlank() }
        is Map<*, *> -> (raw["name"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        is List<*> -> raw.mapNotNull { extractJsonLdPerson(it) }.take(3).joinToString(", ").takeIf { it.isNotBlank() }
        else -> null
    }

    private fun extractJsonLdKeywords(raw: Any?): List<String> = when (raw) {
        is String -> raw.split(",").map { it.trim() }.filter { it.length >= 2 }.take(10)
        is List<*> -> raw.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.length >= 2 } }.take(10)
        else -> emptyList()
    }

    /** Zero-dependency pure-Kotlin JSON parser so JSON-LD works identically on Android & JVM tests. */
    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++ // '{'
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                if (pos >= src.length || src[pos] != '"') break
                val key = parseString()
                skipWs()
                if (pos < src.length && src[pos] == ':') pos++
                map[key] = parseValue()
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else if (pos < src.length && src[pos] == '}') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            val list = mutableListOf<Any?>()
            pos++ // '['
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else if (pos < src.length && src[pos] == ']') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return list
        }

        private fun parseString(): String {
            val sb = StringBuilder()
            pos++ // '"'
            while (pos < src.length) {
                val ch = src[pos++]
                if (ch == '"') break
                if (ch == '\\' && pos < src.length) {
                    val esc = src[pos++]
                    when (esc) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (pos + 4 <= src.length) {
                            val code = src.substring(pos, pos + 4).toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4; true
            } else {
                pos += 5; false
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) pos += 4
            return null
        }

        private fun parseNumber(): String {
            val start = pos
            while (pos < src.length && src[pos] !in charArrayOf(',', '}', ']', ' ', '\n', '\r', '\t')) pos++
            return src.substring(start, pos)
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }

    private fun extractTables(cleanedHtml: String): List<ExtractedTable> {
        val tables = mutableListOf<ExtractedTable>()
        for (tableMatch in TABLE_REGEX.findAll(cleanedHtml)) {
            val rows = mutableListOf<List<String>>()
            var headers = emptyList<String>()

            for (rowMatch in ROW_REGEX.findAll(tableMatch.groupValues[1])) {
                val cells = CELL_REGEX.findAll(rowMatch.groupValues[1]).toList()
                if (cells.isEmpty()) continue
                val texts = cells.map { stripTagsClean(it.groupValues[2]).take(80) }
                if (texts.all { it.isBlank() }) continue

                val isHeaderRow = cells.all { it.groupValues[1].equals("th", ignoreCase = true) }
                if (isHeaderRow && headers.isEmpty()) {
                    headers = texts
                } else {
                    rows.add(texts)
                }
            }

            if (headers.isEmpty() && rows.size >= 2) {
                headers = rows.removeAt(0)
            }
            if (rows.isNotEmpty() && (headers.size in 2..8 || rows.first().size in 2..8)) {
                tables.add(ExtractedTable(headers = headers.take(6), rows = rows.take(12).map { it.take(6) }))
            }
            if (tables.size >= 4) break
        }
        return tables
    }

    private fun extractCodeBlocks(cleanedHtml: String): List<ExtractedCodeBlock> {
        return PRE_CODE_REGEX.findAll(cleanedHtml)
            .mapNotNull { m ->
                val classAttr = m.groupValues[1]
                val lang = Regex("language-([a-zA-Z0-9+#-]+)").find(classAttr)?.groupValues?.getOrNull(1)
                val code = decodeEntities(ALL_TAGS_REGEX.replace(m.groupValues[2], "")).trim()
                if (code.length in 16..1500) ExtractedCodeBlock(lang, code) else null
            }
            .take(5)
            .toList()
    }

    private fun extractOutboundLinks(
        cleanedHtml: String,
        sourceUrl: String,
        sourceRoot: String
    ): List<ExtractedLink> {
        val baseUri = try { URI(sourceUrl) } catch (_: Exception) { null }
        val links = LinkedHashMap<String, ExtractedLink>()

        for (match in ANCHOR_FULL_REGEX.findAll(cleanedHtml)) {
            val rawHref = match.groupValues[1].trim()
            val anchor = stripTagsClean(match.groupValues[2])
            if (anchor.length !in 4..110) continue

            val resolved = try {
                val uri = if (rawHref.startsWith("http://") || rawHref.startsWith("https://")) {
                    rawHref
                } else if (baseUri != null) {
                    baseUri.resolve(rawHref).toString()
                } else {
                    continue
                }
                TextAnalysis.safeUrl(uri)
            } catch (_: Exception) {
                null
            } ?: continue

            val root = TextAnalysis.extractRootDomain(resolved)
            // Prioritize genuine external references / citations over same-domain navigation links
            if (root == sourceRoot) continue
            if (resolved !in links) {
                links[resolved] = ExtractedLink(anchorText = anchor, url = resolved, rootDomain = root)
            }
            if (links.size >= 15) break
        }

        return links.values.toList()
    }

    private fun extractMetadata(
        html: String,
        fallbackTitle: String,
        jsonLd: JsonLdFields
    ): PageMetadata {
        val metaMap = HashMap<String, String>()
        META_TAG_REGEX.findAll(html).forEach { match ->
            val attrs = match.groupValues[1]
            val name = extractAttr(attrs, "name") ?: extractAttr(attrs, "property")
            val content = extractAttr(attrs, "content")
            if (!name.isNullOrBlank() && !content.isNullOrBlank()) {
                metaMap[name.lowercase(Locale.ROOT)] = decodeEntities(content).trim()
            }
        }

        val htmlTitle = TITLE_TAG_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let { stripTagsClean(it) }
            ?.takeIf { it.isNotBlank() }

        val canonical = LINK_CANONICAL_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()

        return PageMetadata(
            title = jsonLd.headline ?: metaMap["og:title"] ?: htmlTitle ?: fallbackTitle,
            author = jsonLd.author ?: metaMap["author"] ?: metaMap["article:author"] ?: metaMap["dc.creator"],
            publishedDate = jsonLd.datePublished ?: metaMap["article:published_time"] ?: metaMap["date"] ?: metaMap["dc.date"],
            publisher = jsonLd.publisher ?: metaMap["og:site_name"],
            schemaType = jsonLd.type,
            description = jsonLd.description ?: metaMap["og:description"] ?: metaMap["description"],
            canonicalUrl = canonical,
            jsonLdKeywords = jsonLd.keywords
        )
    }

    private fun extractAttr(attrs: String, attrName: String): String? {
        val regex = Regex("$attrName\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
        val m = regex.find(attrs) ?: return null
        return m.groupValues[1].ifEmpty { m.groupValues[2] }
    }

    private fun stripTagsClean(raw: String): String =
        decodeEntities(ALL_TAGS_REGEX.replace(raw, " "))
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun decodeEntities(input: String): String {
        return input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: ""
            }
    }
}

class PageExtractionService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    suspend fun extractPage(
        result: RankedSearchResult,
        queryTerms: List<String>,
        isDemoMode: Boolean
    ): PageExtractionResult = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext buildOfflineSnippetExtraction(
                result = result,
                queryTerms = queryTerms,
                notice = "Offline Demo Mode — Running TextRank, RAKE, YAKE!, SVO Triples & Readability locally on the demo record."
            )
        }

        val safe = TextAnalysis.safeUrl(result.url)
            ?: return@withContext buildOfflineSnippetExtraction(
                result = result,
                queryTerms = queryTerms,
                notice = "Skipped network fetch for non-HTTP URL."
            )

        val request = Request.Builder()
            .url(safe)
            .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9")
            .header("User-Agent", "CleanSearch-Extractor/2.1 (Android; Readability)")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext buildOfflineSnippetExtraction(
                        result = result,
                        queryTerms = queryTerms,
                        notice = "Target returned HTTP ${response.code}; extracted from search snippet instead."
                    )
                }

                val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (contentType.contains("application/pdf") || contentType.contains("octet-stream") || contentType.startsWith("image/")) {
                    return@withContext buildOfflineSnippetExtraction(
                        result = result,
                        queryTerms = queryTerms,
                        notice = "Binary document ($contentType); extracted from metadata & snippet."
                    )
                }

                val source = response.body?.source()
                val rawBytes = if (source != null) {
                    source.request(512 * 1024L)
                    val buf = source.buffer
                    val readLen = minOf(buf.size, 512 * 1024L)
                    buf.readByteArray(readLen)
                } else {
                    ByteArray(0)
                }
                val html = rawBytes.toString(Charsets.UTF_8)

                if (html.isBlank()) {
                    return@withContext buildOfflineSnippetExtraction(
                        result = result,
                        queryTerms = queryTerms,
                        notice = "Empty response body; extracted from search snippet."
                    )
                }

                HtmlReadabilityExtractor.extractFromHtml(
                    html = html,
                    sourceUrl = safe,
                    fallbackTitle = result.title,
                    queryTerms = queryTerms
                )
            }
        } catch (e: Exception) {
            buildOfflineSnippetExtraction(
                result = result,
                queryTerms = queryTerms,
                notice = "Could not fetch live page (${e.message ?: "network error"}); extracted from search snippet."
            )
        }
    }

    private fun buildOfflineSnippetExtraction(
        result: RankedSearchResult,
        queryTerms: List<String>,
        notice: String
    ): PageExtractionResult {
        val startNs = System.nanoTime()
        val texts = listOf(result.title, result.content)
        val summary = AlgorithmicExtractors.extractLexRankSummary(
            taggedTexts = listOf(Triple(result.content, null, result.rootDomain)),
            queryTerms = queryTerms,
            maxSentences = 3
        ).ifEmpty {
            if (result.content.isNotBlank()) listOf(ExtractedSentence(result.content, 1.0, null, result.rootDomain))
            else emptyList()
        }
        val textRank = AlgorithmicExtractors.extractTextRankKeyphrases(texts, maxPhrases = 8)
        val rake = AlgorithmicExtractors.extractRakeKeyphrases(texts, maxPhrases = 6)
        val yake = YakeAndConsensusExtractor.extractYakeKeyphrases(texts, maxPhrases = 6)
        val consensus = YakeAndConsensusExtractor.fuseConsensusKeyphrases(textRank, rake, yake, maxPhrases = 6)
        val entities = AlgorithmicExtractors.extractEntities(
            texts + listOf(result.url, result.publishedDate.orEmpty()),
            maxEntities = 10
        )
        val triples = RelationTripleExtractor.extractTriples(
            taggedTexts = listOf(Triple("${result.title}. ${result.content}", null, result.rootDomain)),
            maxTriples = 5
        )
        val quality = TextQualityAnalyzer.analyze(texts, listOf(result.rootDomain))
        val words = TextAnalysis.tokenize("${result.title} ${result.content}").size
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        return PageExtractionResult(
            sourceUrl = result.url,
            rootDomain = result.rootDomain,
            metadata = PageMetadata(
                title = result.title,
                publishedDate = result.publishedDate,
                description = result.content
            ),
            wordCount = words,
            estimatedReadMinutes = 1,
            textToMarkupRatio = 1.0,
            boilerplateStrippedBlocks = 0,
            qualityMetrics = quality,
            headings = emptyList(),
            summarySentences = summary,
            consensusPhrases = consensus,
            textRankPhrases = textRank,
            rakePhrases = rake,
            yakePhrases = yake,
            entities = entities,
            knowledgeTriples = triples,
            tables = emptyList(),
            codeBlocks = emptyList(),
            outboundCitations = emptyList(),
            cleanParagraphs = listOfNotNull(result.content.takeIf { it.isNotBlank() }),
            isLiveFetched = false,
            fetchNotice = notice,
            extractionTimeMs = elapsedMs
        )
    }
}
