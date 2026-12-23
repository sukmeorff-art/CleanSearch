package com.example.search.data.network

import com.example.search.engine.FileCatalog
import com.example.search.engine.FileLinkItem
import com.example.search.engine.RawSearchResult
import com.example.search.engine.SimHash
import com.example.search.engine.TextAnalysis
import com.example.search.extraction.HtmlReadabilityExtractor
import com.example.search.extraction.PageExtractionResult
import com.example.search.util.AppErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DetectedUrlQuery(
    val normalizedUrl: String,
    val displayHost: String,
    val inPageQuery: String
)

data class DirectUrlSearchResponse(
    val searxResponse: SearxResponse,
    val pageExtraction: PageExtractionResult?,
    val discoveredAssets: List<FileLinkItem> = emptyList()
)

data class CrawlProgress(
    val pagesCrawled: Int,
    val maxDepthReached: Int,
    val queueSize: Int,
    val currentUrl: String,
    val resultsSnapshot: List<RawSearchResult>,
    val pageExtraction: PageExtractionResult?,
    val elapsedMs: Long,
    val discoveredAssets: List<FileLinkItem> = emptyList()
)

/**
 * Detects whether a search bar input is targeting any direct URL (optionally followed by
 * in-page search keywords, e.g. "https://en.wikipedia.org/wiki/Okapi_BM25 saturation"
 * or "arxiv.org/abs/2402.08912").
 */
object DirectUrlDetector {

    private val SCHEME_URL_REGEX = Regex("""^https?://[^\s]+$""", RegexOption.IGNORE_CASE)
    private val BARE_HOST_URL_REGEX = Regex(
        """^(?:(?:www\.)?[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+|localhost|\d{1,3}(?:\.\d{1,3}){3})(?::\d{1,5})?(?:/[^\s]*)?$""",
        RegexOption.IGNORE_CASE
    )
    private val COMMON_TLDS = setOf(
        "com", "org", "net", "io", "dev", "app", "ai", "edu", "gov", "mil", "int",
        "co", "uk", "de", "fr", "jp", "ca", "au", "in", "ch", "nl", "se", "no",
        "es", "it", "br", "pl", "kr", "cn", "ru", "eu", "info", "biz", "me", "tv",
        "gg", "xyz", "tech", "news", "wiki", "blog", "docs", "cloud", "site", "page",
        "sh", "rs", "so", "to", "cc", "fm", "ly", "be", "is", "im", "pro", "us", "ca"
    )
    private val OPERATOR_PREFIXES = listOf(
        "site:", "-site:", "filetype:", "ext:", "intitle:", "inurl:", "after:", "before:"
    )

    fun detect(rawInput: String): DetectedUrlQuery? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        val parts = trimmed.split(Regex("\\s+"), limit = 2)
        val firstToken = parts[0].trimEnd(',', ';', ')')
        val restQuery = parts.getOrNull(1)?.trim().orEmpty()
        val lowerFirst = firstToken.lowercase(Locale.ROOT)

        // Never hijack CleanSearch query operators like site:arxiv.org
        if (OPERATOR_PREFIXES.any { lowerFirst.startsWith(it) }) return null
        // Avoid quoted phrases
        if (firstToken.startsWith("\"")) return null

        val candidateUrl = when {
            SCHEME_URL_REGEX.matches(firstToken) -> firstToken
            BARE_HOST_URL_REGEX.matches(firstToken) -> {
                val hostPart = firstToken.substringBefore('/').substringBefore(':').lowercase(Locale.ROOT)
                val ipParts = hostPart.split('.')
                val isIpv4 = ipParts.size == 4 && ipParts.all { part ->
                    val n = part.toIntOrNull()
                    n != null && n in 0..255
                }
                val isLocalOrIp = hostPart == "localhost" || isIpv4
                val isPureDecimal = hostPart.all { it.isDigit() || it == '.' }
                val hasValidTld = hostPart.substringAfterLast('.', "") in COMMON_TLDS
                val hasPathOrPort = firstToken.contains('/') || firstToken.contains(':')
                if (isLocalOrIp || (!isPureDecimal && (hasValidTld || (hasPathOrPort && hostPart.contains('.'))))) {
                    val scheme = if (isLocalOrIp) "http://" else "https://"
                    "$scheme$firstToken"
                } else {
                    null
                }
            }
            else -> null
        } ?: return null

        val safe = TextAnalysis.safeUrl(candidateUrl) ?: return null
        val host = TextAnalysis.extractHost(safe).ifBlank { firstToken }
        return DetectedUrlQuery(
            normalizedUrl = safe,
            displayHost = host,
            inPageQuery = restQuery
        )
    }
}

/**
 * Universal direct URL fetcher & parser that turns ANY web page, RSS/Atom feed, JSON API,
 * or plain-text document into searchable, rankable CleanSearch results + full PageExtractionResult.
 */
class DirectUrlSearchEngine(
    @Volatile private var client: OkHttpClient = ProxyHttpClientFactory.buildClient(
        connectTimeoutSeconds = 15L,
        readTimeoutSeconds = 20L
    )
) {
    fun updateClient(newClient: OkHttpClient) {
        client = newClient
    }

    private fun fetchRobotsPolicy(baseUrl: String): RobotsRules {
        return runCatching {
            val uri = URI(baseUrl)
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return RobotsRules()
            val portPart = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
            val robotsUrl = "$scheme://$host$portPart/robots.txt"
            val req = Request.Builder()
                .url(robotsUrl)
                .header("User-Agent", "CleanSearch/3.1")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) RobotsRules()
                else RobotsPolicy.parse(resp.body?.string().orEmpty().take(32_000))
            }
        }.getOrDefault(RobotsRules())
    }

    suspend fun searchUrl(
        detected: DetectedUrlQuery
    ): Result<DirectUrlSearchResponse> = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val request = Request.Builder()
            .url(detected.normalizedUrl)
            .header(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.9,text/plain;q=0.8,*/*;q=0.5"
            )
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; CleanSearch/3.1) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept-Language", "en-US,en;q=0.9")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                val finalUrl = response.request.url.toString()

                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("Target URL returned HTTP ${response.code} (${response.message.ifBlank { "Error" }}) for $finalUrl")
                    )
                }

                val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (contentType.startsWith("image/")) {
                    val imgResult = RawSearchResult(
                        title = finalUrl.substringAfterLast('/').ifBlank { detected.displayHost },
                        url = finalUrl,
                        content = "Direct image URL ($contentType) fetched from ${detected.displayHost}.",
                        engines = listOf("direct-url"),
                        engineRanks = mapOf("direct-url" to 1),
                        category = "images",
                        thumbnailUrl = finalUrl,
                        imgSrc = finalUrl
                    )
                    val ext = FileCatalog.detectExtensionFromUrl(finalUrl)
                        ?: contentType.substringAfter("image/").substringBefore(';').trim().takeIf { it.isNotBlank() }
                        ?: "png"
                    val imgAsset = FileLinkItem(
                        url = finalUrl,
                        fileName = FileCatalog.suggestFileName(finalUrl, ext),
                        extension = ext,
                        category = FileCatalog.categorize(ext, "img"),
                        sourceTag = "direct-media",
                        anchorText = imgResult.title,
                        domain = detected.displayHost,
                        discoveredOrder = 0
                    )
                    return@withContext Result.success(
                        DirectUrlSearchResponse(
                            searxResponse = SearxResponse(
                                results = listOf(imgResult),
                                latencyMs = latencyMs,
                                endpointUsed = finalUrl
                            ),
                            pageExtraction = null,
                            discoveredAssets = listOf(imgAsset)
                        )
                    )
                }

                if (contentType.contains("application/pdf") || contentType.contains("octet-stream")) {
                    val docResult = RawSearchResult(
                        title = finalUrl.substringAfterLast('/').ifBlank { detected.displayHost },
                        url = finalUrl,
                        content = "Direct downloadable document ($contentType) hosted at ${detected.displayHost}. Tap Open to view.",
                        engines = listOf("direct-url"),
                        engineRanks = mapOf("direct-url" to 1),
                        category = "files"
                    )
                    val ext = FileCatalog.detectExtensionFromUrl(finalUrl)
                        ?: if (contentType.contains("pdf")) "pdf" else "bin"
                    val docAsset = FileLinkItem(
                        url = finalUrl,
                        fileName = FileCatalog.suggestFileName(finalUrl, ext),
                        extension = ext,
                        category = FileCatalog.categorize(ext, "a"),
                        sourceTag = "direct-file",
                        anchorText = docResult.title,
                        domain = detected.displayHost,
                        discoveredOrder = 0
                    )
                    return@withContext Result.success(
                        DirectUrlSearchResponse(
                            searxResponse = SearxResponse(
                                results = listOf(docResult),
                                latencyMs = latencyMs,
                                endpointUsed = finalUrl
                            ),
                            pageExtraction = null,
                            discoveredAssets = listOf(docAsset)
                        )
                    )
                }

                val source = response.body?.source()
                val rawBytes = if (source != null) {
                    source.request(768 * 1024L)
                    val buf = source.buffer
                    val readLen = minOf(buf.size, 768 * 1024L)
                    buf.readByteArray(readLen)
                } else {
                    ByteArray(0)
                }
                val body = rawBytes.toString(Charsets.UTF_8)
                val queryTerms = TextAnalysis.tokenize(detected.inPageQuery)

                val parsed = parseAnyBodyToResults(
                    body = body,
                    contentType = contentType,
                    finalUrl = finalUrl,
                    queryTerms = queryTerms,
                    latencyMs = latencyMs
                )
                Result.success(parsed)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            Result.failure(IOException("Page exceeded available memory while fetching.", oom))
        } catch (e: Exception) {
            val classified = AppErrorHandler.classifyThrowable(e, detected.normalizedUrl)
            Result.failure(IOException(classified.formatCompact(), e))
        }
    }

    /**
     * Multi-Hop Direct-URL Site Crawler & Synthesizer:
     * Fetches the seed URL, prioritizes same-domain / query-relevant child links, concurrently
     * fetches up to [maxHops] linked pages, extracts clean readable summaries via Readability,
     * and merges them into a unified corpus for LexRank, Semantic Forests, and Cross-Doc Synthesis.
     */
    suspend fun crawlSiteFromUrl(
        seedUrl: String,
        inPageQuery: String = "",
        maxHops: Int = 5
    ): Result<DirectUrlSearchResponse> = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val safeSeed = TextAnalysis.safeUrl(seedUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid seed URL: $seedUrl"))
        val seedHost = TextAnalysis.extractHost(safeSeed)
        val seedRoot = TextAnalysis.extractRootDomain(safeSeed)

        val seedResp = searchUrl(
            DetectedUrlQuery(
                normalizedUrl = safeSeed,
                displayHost = seedHost,
                inPageQuery = inPageQuery
            )
        ).getOrElse { return@withContext Result.failure(it) }

        val seedResults = seedResp.searxResponse.results
        val queryTerms = TextAnalysis.tokenize(inPageQuery).toSet()

        // Prioritize same-domain pages (skipping section anchors, images, binaries)
        val hopCandidates = seedResults
            .filter { r ->
                r.url != safeSeed &&
                    !r.url.contains("#section-") &&
                    TextAnalysis.detectFileExtension(r.url, r.title, r.content) == null
            }
            .sortedByDescending { r ->
                val sameRoot = if (TextAnalysis.extractRootDomain(r.url) == seedRoot) 3.0 else 0.0
                val termHits = if (queryTerms.isEmpty()) 0.0 else {
                    TextAnalysis.tokenize("${r.title} ${r.content}").count { it in queryTerms }.toDouble()
                }
                sameRoot + termHits
            }
            .distinctBy { TextAnalysis.canonicalizeUrl(it.url) }
            .take(maxHops.coerceIn(1, 8))

        val crawledPages = coroutineScope {
            hopCandidates.map { candidate ->
                async {
                    val host = TextAnalysis.extractHost(candidate.url)
                    val fetched = searchUrl(
                        DetectedUrlQuery(
                            normalizedUrl = candidate.url,
                            displayHost = host,
                            inPageQuery = inPageQuery
                        )
                    ).getOrNull()
                    val primary = fetched?.searxResponse?.results?.firstOrNull()
                    if (primary != null) {
                        val richBody = fetched.pageExtraction?.let { ext ->
                            ext.summarySentences.take(3).joinToString(" ") { it.text }
                                .ifBlank { ext.cleanParagraphs.take(2).joinToString(" ") }
                        }?.take(420).orEmpty()
                        primary.copy(
                            content = richBody.ifBlank { primary.content },
                            engines = (primary.engines + "site-crawl").distinct(),
                            engineRanks = primary.engineRanks + ("site-crawl" to 2)
                        ) to fetched.discoveredAssets
                    } else {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }

        // Merge: Seed primary + Deep-crawled pages + remaining discovered links
        val merged = mutableListOf<RawSearchResult>()
        val seen = HashSet<String>()
        fun addIfNew(item: RawSearchResult) {
            val key = TextAnalysis.canonicalizeUrl(item.url)
            if (seen.add(key)) merged.add(item)
        }

        seedResults.firstOrNull()?.let { addIfNew(it.copy(engines = (it.engines + "site-crawl").distinct())) }
        crawledPages.forEach { addIfNew(it.first) }
        seedResults.drop(1).forEach { addIfNew(it) }

        val mergedAssets = LinkedHashMap<String, FileLinkItem>()
        var assetOrder = 0
        fun addAsset(item: FileLinkItem) {
            val key = TextAnalysis.canonicalizeUrl(item.url)
            if (!mergedAssets.containsKey(key)) {
                mergedAssets[key] = item.copy(discoveredOrder = assetOrder++)
            }
        }
        seedResp.discoveredAssets.forEach { addAsset(it) }
        crawledPages.forEach { (_, assets) -> assets.forEach { addAsset(it) } }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        Result.success(
            DirectUrlSearchResponse(
                searxResponse = SearxResponse(
                    results = merged,
                    latencyMs = elapsedMs,
                    endpointUsed = "site-crawl:${crawledPages.size + 1}-pages ($seedHost)"
                ),
                pageExtraction = seedResp.pageExtraction,
                discoveredAssets = mergedAssets.values.toList()
            )
        )
    }

    /**
     * Infinite-Depth Streaming BFS Site Crawler:
     * Recursively follows discovered links without any fixed hop limit when [maxDepth] is null.
     * Uses canonical URL deduplication to prevent infinite cycles, prioritizes same-root-domain
     * and query-relevant links, streams live [CrawlProgress] snapshots after each concurrent wave,
     * and halts cleanly when the coroutine is cancelled (e.g., user presses Stop Crawl).
     */
    suspend fun crawlInfiniteDepth(
        seedUrl: String,
        inPageQuery: String = "",
        sameDomainOnly: Boolean = true,
        maxDepth: Int? = null,
        batchSize: Int = 3,
        respectRobotsTxt: Boolean = true,
        resumeCheckpoint: CrawlCheckpoint? = null,
        onSaveCheckpoint: (CrawlCheckpoint) -> Unit = {},
        onProgress: suspend (CrawlProgress) -> Unit = {}
    ): Result<DirectUrlSearchResponse> = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val safeSeed = TextAnalysis.safeUrl(seedUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid seed URL: $seedUrl"))
        val seedHost = TextAnalysis.extractHost(safeSeed)
        val seedRoot = TextAnalysis.extractRootDomain(safeSeed)
        val queryTerms = TextAnalysis.tokenize(inPageQuery).toSet()

        val robotsCache = HashMap<String, RobotsRules>()
        val lastHostHitMs = HashMap<String, Long>()
        if (respectRobotsTxt) {
            robotsCache[seedHost.lowercase(Locale.ROOT)] = fetchRobotsPolicy(safeSeed)
        }

        val visited = HashSet<String>()
        val queued = HashSet<String>()
        val frontier = ArrayDeque<Pair<String, Int>>()
        val seenSimHashes = ArrayList<Long>()
        val mergedByKey = LinkedHashMap<String, RawSearchResult>()
        val mergedAssets = LinkedHashMap<String, FileLinkItem>()
        var assetOrder = 0

        fun recordResult(item: RawSearchResult, preferReplace: Boolean = false) {
            val key = TextAnalysis.canonicalizeUrl(item.url)
            if (preferReplace || !mergedByKey.containsKey(key)) {
                mergedByKey[key] = item
            }
        }

        fun recordAsset(item: FileLinkItem) {
            val key = TextAnalysis.canonicalizeUrl(item.url)
            if (!mergedAssets.containsKey(key)) {
                mergedAssets[key] = item.copy(discoveredOrder = assetOrder++)
            }
        }

        if (resumeCheckpoint != null && resumeCheckpoint.seedUrl == safeSeed && resumeCheckpoint.pendingQueue.isNotEmpty()) {
            visited.addAll(resumeCheckpoint.visitedUrls)
            seenSimHashes.addAll(resumeCheckpoint.simHashes)
            for ((u, d) in resumeCheckpoint.pendingQueue) {
                val c = TextAnalysis.canonicalizeUrl(u)
                if (c !in visited && queued.add(c)) frontier.addLast(u to d)
            }
        } else {
            val seedCanon = TextAnalysis.canonicalizeUrl(safeSeed)
            frontier.addLast(safeSeed to 0)
            queued.add(seedCanon)
        }

        var pagesCrawled = 0
        var maxDepthReached = 0
        var seedExtraction: PageExtractionResult? = null
        var lastVisitedUrl = safeSeed
        var wavesSinceCheckpoint = 0

        try {
            while (frontier.isNotEmpty()) {
                coroutineContext.ensureActive()

                val wave = mutableListOf<Pair<String, Int>>()
                val limit = batchSize.coerceIn(1, 6)
                while (wave.size < limit && frontier.isNotEmpty()) {
                    val next = frontier.removeFirst()
                    val canon = TextAnalysis.canonicalizeUrl(next.first)
                    if (visited.add(canon)) {
                        if (respectRobotsTxt) {
                            val hostKey = TextAnalysis.extractHost(next.first).lowercase(Locale.ROOT)
                            val rules = robotsCache.getOrPut(hostKey) { fetchRobotsPolicy(next.first) }
                            val path = RobotsPolicy.extractPath(next.first)
                            if (next.second > 0 && !rules.isAllowed(path)) {
                                continue
                            }
                            val minDelay = rules.crawlDelayMs.coerceAtLeast(200L)
                            val lastHit = lastHostHitMs[hostKey] ?: 0L
                            val waitMs = minDelay - (System.currentTimeMillis() - lastHit)
                            if (waitMs > 0L) delay(waitMs.coerceAtMost(3000L))
                            lastHostHitMs[hostKey] = System.currentTimeMillis()
                        }
                        wave.add(next)
                    }
                }
                if (wave.isEmpty()) continue

                val fetchedWave = coroutineScope {
                    wave.map { (targetUrl, depth) ->
                        async {
                            coroutineContext.ensureActive()
                            val host = TextAnalysis.extractHost(targetUrl)
                            val resp = searchUrl(
                                DetectedUrlQuery(
                                    normalizedUrl = targetUrl,
                                    displayHost = host,
                                    inPageQuery = inPageQuery
                                )
                            ).getOrNull()
                            Triple(targetUrl, depth, resp)
                        }
                    }.awaitAll()
                }

                for ((targetUrl, depth, resp) in fetchedWave) {
                    if (resp == null) continue
                    pagesCrawled++
                    lastVisitedUrl = targetUrl
                    if (depth > maxDepthReached) maxDepthReached = depth
                    if (depth == 0 && seedExtraction == null) {
                        seedExtraction = resp.pageExtraction
                    }

                    val pageResults = resp.searxResponse.results
                    resp.discoveredAssets.forEach { recordAsset(it) }
                    val primary = pageResults.firstOrNull()
                    if (primary != null) {
                        val richBody = resp.pageExtraction?.let { ext ->
                            ext.summarySentences.take(3).joinToString(" ") { it.text }
                                .ifBlank { ext.cleanParagraphs.take(2).joinToString(" ") }
                        }?.take(420).orEmpty()
                        val effectiveBody = richBody.ifBlank { primary.content }
                        val fp = SimHash.fingerprint("${primary.title} $effectiveBody")
                        val isNearDup = depth > 0 && seenSimHashes.any { existing -> SimHash.isNearDuplicate(existing, fp, maxDistance = 5) }
                        if (!isNearDup) {
                            if (fp != 0L) seenSimHashes.add(fp)
                            recordResult(
                                primary.copy(
                                    content = effectiveBody,
                                    engines = (primary.engines + "crawl-d$depth").distinct(),
                                    engineRanks = primary.engineRanks + ("crawl-d$depth" to (depth + 1))
                                ),
                                preferReplace = true
                            )
                        }
                    }

                    if (depth == 0) {
                        pageResults.drop(1).forEach { recordResult(it, preferReplace = false) }
                    }

                    val canGoDeeper = maxDepth == null || depth < maxDepth
                    if (canGoDeeper) {
                        val nextLinks = selectNextFrontierLinks(
                            discovered = pageResults,
                            seedRootDomain = seedRoot,
                            queryTerms = queryTerms,
                            visitedCanonical = visited,
                            queuedCanonical = queued,
                            sameDomainOnly = sameDomainOnly
                        )
                        for (linkUrl in nextLinks) {
                            val canon = TextAnalysis.canonicalizeUrl(linkUrl)
                            if (queued.add(canon)) {
                                frontier.addLast(linkUrl to (depth + 1))
                            }
                        }
                    }
                }

                wavesSinceCheckpoint++
                if (wavesSinceCheckpoint >= 2 && frontier.isNotEmpty()) {
                    wavesSinceCheckpoint = 0
                    onSaveCheckpoint(
                        CrawlCheckpoint(
                            seedUrl = safeSeed,
                            visitedUrls = visited.toList(),
                            pendingQueue = frontier.toList(),
                            simHashes = seenSimHashes.toList()
                        )
                    )
                }

                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                onProgress(
                    CrawlProgress(
                        pagesCrawled = pagesCrawled,
                        maxDepthReached = maxDepthReached,
                        queueSize = frontier.size,
                        currentUrl = lastVisitedUrl,
                        resultsSnapshot = mergedByKey.values.toList(),
                        pageExtraction = seedExtraction,
                        elapsedMs = elapsedMs,
                        discoveredAssets = mergedAssets.values.toList()
                    )
                )
            }
        } catch (ce: CancellationException) {
            if (frontier.isNotEmpty()) {
                onSaveCheckpoint(
                    CrawlCheckpoint(
                        seedUrl = safeSeed,
                        visitedUrls = visited.toList(),
                        pendingQueue = frontier.toList(),
                        simHashes = seenSimHashes.toList()
                    )
                )
            }
            throw ce
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        if (pagesCrawled == 0) {
            return@withContext Result.failure(IOException("Could not crawl any pages starting from $safeSeed"))
        }

        val depthLabel = if (maxDepth == null) "∞ (reached d$maxDepthReached)" else "d$maxDepthReached"
        Result.success(
            DirectUrlSearchResponse(
                searxResponse = SearxResponse(
                    results = mergedByKey.values.toList(),
                    latencyMs = elapsedMs,
                    endpointUsed = "crawl-$depthLabel: $pagesCrawled pages ($seedHost)"
                ),
                pageExtraction = seedExtraction,
                discoveredAssets = mergedAssets.values.toList()
            )
        )
    }

    companion object {
        /**
         * Pure frontier-expansion filter & prioritizer for infinite-depth BFS crawling.
         * Excludes section fragments, binary files, already-visited/queued canonical URLs,
         * and (when [sameDomainOnly] is true) off-site domains to stay focused and loop-free.
         */
        fun selectNextFrontierLinks(
            discovered: List<RawSearchResult>,
            seedRootDomain: String,
            queryTerms: Set<String>,
            visitedCanonical: Set<String>,
            queuedCanonical: Set<String>,
            sameDomainOnly: Boolean = true,
            maxPerPage: Int = 18
        ): List<String> {
            return discovered
                .asSequence()
                .mapNotNull { r ->
                    val safe = TextAnalysis.safeUrl(r.url) ?: return@mapNotNull null
                    if (safe.contains("#section-")) return@mapNotNull null
                    if (TextAnalysis.detectFileExtension(safe, r.title, r.content) != null) return@mapNotNull null
                    val canon = TextAnalysis.canonicalizeUrl(safe)
                    if (canon in visitedCanonical || canon in queuedCanonical) return@mapNotNull null
                    val root = TextAnalysis.extractRootDomain(safe)
                    if (sameDomainOnly && seedRootDomain.isNotBlank() && root != seedRootDomain) return@mapNotNull null
                    val relevance = if (queryTerms.isEmpty()) 0.0 else {
                        TextAnalysis.tokenize("${r.title} ${r.content}").count { it in queryTerms }.toDouble()
                    }
                    val sameBonus = if (root == seedRootDomain) 2.0 else 0.0
                    Triple(safe, canon, sameBonus + relevance)
                }
                .distinctBy { it.second }
                .sortedByDescending { it.third }
                .take(maxPerPage)
                .map { it.first }
                .toList()
        }
    }

    internal fun parseAnyBodyToResults(
        body: String,
        contentType: String,
        finalUrl: String,
        queryTerms: List<String>,
        latencyMs: Long = 1L
    ): DirectUrlSearchResponse {
        val trimmed = body.trimStart()
        return when {
            contentType.contains("json") || trimmed.startsWith("{") || trimmed.startsWith("[") -> {
                val results = UniversalDocumentParser.parseJsonResults(body, finalUrl, engineName = "direct-json")
                val assets = buildStructuredFileAssets(finalUrl, results, defaultExt = "json", sourceTag = "json-api")
                DirectUrlSearchResponse(
                    searxResponse = SearxResponse(
                        results = results,
                        latencyMs = latencyMs,
                        endpointUsed = finalUrl
                    ),
                    pageExtraction = null,
                    discoveredAssets = assets
                )
            }
            contentType.contains("xml") || contentType.contains("rss") || contentType.contains("atom") ||
                trimmed.startsWith("<?xml", ignoreCase = true) ||
                trimmed.startsWith("<rss", ignoreCase = true) ||
                trimmed.startsWith("<feed", ignoreCase = true) -> {
                val results = UniversalDocumentParser.parseRssOrAtom(body, finalUrl, engineName = "direct-feed")
                val assets = buildStructuredFileAssets(finalUrl, results, defaultExt = "xml", sourceTag = "feed")
                DirectUrlSearchResponse(
                    searxResponse = SearxResponse(
                        results = results,
                        latencyMs = latencyMs,
                        endpointUsed = finalUrl
                    ),
                    pageExtraction = null,
                    discoveredAssets = assets
                )
            }
            else -> {
                val extracted = HtmlReadabilityExtractor.extractFromHtml(
                    html = body,
                    sourceUrl = finalUrl,
                    fallbackTitle = TextAnalysis.extractHost(finalUrl),
                    queryTerms = queryTerms
                )
                val synthesized = buildResultsFromHtmlPage(
                    html = body,
                    finalUrl = finalUrl,
                    extracted = extracted,
                    queryTerms = queryTerms
                )
                val assets = WebAssetExtractor.extractAllLinksAndAssets(body, finalUrl)
                DirectUrlSearchResponse(
                    searxResponse = SearxResponse(
                        results = synthesized,
                        latencyMs = latencyMs,
                        endpointUsed = finalUrl
                    ),
                    pageExtraction = extracted,
                    discoveredAssets = assets
                )
            }
        }
    }

    private fun buildStructuredFileAssets(
        finalUrl: String,
        results: List<RawSearchResult>,
        defaultExt: String,
        sourceTag: String
    ): List<FileLinkItem> {
        val out = mutableListOf<FileLinkItem>()
        val seen = HashSet<String>()
        var order = 0
        val selfSafe = TextAnalysis.safeUrl(finalUrl)
        if (selfSafe != null) {
            seen.add(TextAnalysis.canonicalizeUrl(selfSafe))
            val ext = FileCatalog.detectExtensionFromUrl(selfSafe) ?: defaultExt
            out.add(
                FileLinkItem(
                    url = selfSafe,
                    fileName = FileCatalog.suggestFileName(selfSafe, ext),
                    extension = ext,
                    category = FileCatalog.categorize(ext, sourceTag),
                    sourceTag = sourceTag,
                    anchorText = "Source $defaultExt document",
                    domain = TextAnalysis.extractHost(selfSafe),
                    discoveredOrder = order++
                )
            )
        }
        for (r in results) {
            val safe = TextAnalysis.safeUrl(r.url) ?: continue
            if (!seen.add(TextAnalysis.canonicalizeUrl(safe))) continue
            val ext = FileCatalog.detectExtensionFromUrl(safe) ?: FileCatalog.inferExtension(safe, "a")
            out.add(
                FileLinkItem(
                    url = safe,
                    fileName = FileCatalog.suggestFileName(safe, ext),
                    extension = ext,
                    category = FileCatalog.categorize(ext, "a"),
                    sourceTag = "a",
                    anchorText = r.title,
                    domain = TextAnalysis.extractHost(safe),
                    discoveredOrder = order++
                )
            )
        }
        return out
    }

    private fun buildResultsFromHtmlPage(
        html: String,
        finalUrl: String,
        extracted: PageExtractionResult,
        queryTerms: List<String>
    ): List<RawSearchResult> {
        val out = mutableListOf<RawSearchResult>()
        val primarySummary = buildString {
            extracted.metadata.description?.takeIf { it.isNotBlank() }?.let { append(it) }
            if (isEmpty() && extracted.summarySentences.isNotEmpty()) {
                append(extracted.summarySentences.take(2).joinToString(" ") { it.text })
            }
            if (isEmpty() && extracted.cleanParagraphs.isNotEmpty()) {
                append(extracted.cleanParagraphs.first().take(280))
            }
        }.ifBlank { "Live webpage fetched directly from ${extracted.rootDomain}." }

        // 1. Primary fetched page
        out.add(
            RawSearchResult(
                title = extracted.metadata.title.ifBlank { finalUrl },
                url = finalUrl,
                content = primarySummary,
                engines = listOf("direct-url", "readability"),
                engineRanks = mapOf("direct-url" to 1, "readability" to 1),
                publishedDate = extracted.metadata.publishedDate
            )
        )

        // 2. If the user searched inside the URL with keywords, surface matching passages as section hits
        if (queryTerms.isNotEmpty() && extracted.cleanParagraphs.size > 1) {
            val stems = queryTerms.map { TextAnalysis.stemToken(it) }.toSet()
            val scoredParagraphs = extracted.cleanParagraphs.mapIndexedNotNull { idx, para ->
                val tokens = TextAnalysis.tokenize(para)
                val hits = tokens.count { tok ->
                    tok in queryTerms || TextAnalysis.stemToken(tok) in stems
                }
                if (hits > 0) Triple(idx, para, hits) else null
            }.sortedByDescending { it.third }.take(6)

            scoredParagraphs.forEachIndexed { rankIdx, (paraIdx, para, _) ->
                val headingHint = extracted.headings.getOrNull(paraIdx.coerceAtMost(extracted.headings.lastIndex))?.text
                    ?: "Section ${paraIdx + 1}"
                out.add(
                    RawSearchResult(
                        title = "${extracted.metadata.title} — $headingHint",
                        url = "$finalUrl#section-${paraIdx + 1}",
                        content = para.take(320),
                        engines = listOf("in-page"),
                        engineRanks = mapOf("in-page" to (rankIdx + 2)),
                        publishedDate = extracted.metadata.publishedDate
                    )
                )
            }
        }

        // 3. Discovered links on the page (outbound citations + semantic HTML links)
        val discoveredLinks = UniversalDocumentParser.extractHtmlLinksAsResults(
            html = html,
            baseUrl = finalUrl,
            engineName = "page-link",
            maxLinks = 24
        )
        val seenUrls = out.map { it.url }.toHashSet()
        discoveredLinks.forEach { linkRes ->
            if (seenUrls.add(linkRes.url)) {
                out.add(linkRes)
            }
        }

        return out
    }
}

/**
 * Pure-Kotlin universal parser for HTML search/listing pages, RSS/Atom feeds, and generic JSON APIs
 * (HN Algolia, Reddit, Wikipedia OpenSearch, generic items/results arrays).
 */
object UniversalDocumentParser {

    private val NOISE_TAG_REGEX = listOf(
        Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE),
        Regex("<style\\b[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE),
        Regex("<noscript\\b[^>]*>[\\s\\S]*?</noscript>", RegexOption.IGNORE_CASE),
        Regex("<svg\\b[^>]*>[\\s\\S]*?</svg>", RegexOption.IGNORE_CASE),
        Regex("<!--[\\s\\S]*?-->")
    )
    private val ANCHOR_REGEX = Regex(
        """<a\b[^>]*href=["']([^"'#][^"']*)["'][^>]*>([\s\S]*?)</a>""",
        RegexOption.IGNORE_CASE
    )
    private val ALL_TAGS_REGEX = Regex("<[^>]+>")
    private val XML_ITEM_REGEX = Regex("""<(?:item|entry)\b[^>]*>([\s\S]*?)</(?:item|entry)>""", RegexOption.IGNORE_CASE)
    private val XML_TITLE_REGEX = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
    private val XML_LINK_TEXT_REGEX = Regex("""<link[^>]*>([^<]+)</link>""", RegexOption.IGNORE_CASE)
    private val XML_LINK_HREF_REGEX = Regex("""<link[^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val XML_DESC_REGEX = Regex("""<(?:description|summary|content)[^>]*>([\s\S]*?)</(?:description|summary|content)>""", RegexOption.IGNORE_CASE)
    private val XML_DATE_REGEX = Regex("""<(?:pubDate|published|updated)[^>]*>([\s\S]*?)</(?:pubDate|published|updated)>""", RegexOption.IGNORE_CASE)

    fun extractHtmlLinksAsResults(
        html: String,
        baseUrl: String,
        engineName: String = "web-html",
        maxLinks: Int = 30
    ): List<RawSearchResult> {
        var cleaned = html
        for (rx in NOISE_TAG_REGEX) cleaned = rx.replace(cleaned, " ")

        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        val results = mutableListOf<RawSearchResult>()
        val seen = HashSet<String>()
        var rank = 1

        for (match in ANCHOR_REGEX.findAll(cleaned)) {
            if (results.size >= maxLinks) break
            val rawHref = match.groupValues[1].trim()
            if (rawHref.startsWith("javascript:", true) ||
                rawHref.startsWith("mailto:", true) ||
                rawHref.startsWith("tel:", true)
            ) continue

            val anchorTitle = stripTags(match.groupValues[2])
            if (anchorTitle.length < 4 || anchorTitle.length > 220) continue
            if (isLikelyChromeAnchor(anchorTitle)) continue

            val resolved = resolveHref(rawHref, baseUri) ?: continue
            val unwrapped = unwrapRedirectUrl(resolved)
            val safe = TextAnalysis.safeUrl(unwrapped) ?: continue
            if (safe == baseUrl || !seen.add(safe)) continue

            // Extract nearby context around the anchor for snippet
            val ctxStart = (match.range.first - 60).coerceAtLeast(0)
            val ctxEnd = (match.range.last + 260).coerceAtMost(cleaned.length)
            val surrounding = stripTags(cleaned.substring(ctxStart, ctxEnd))
                .removePrefix(anchorTitle)
                .trim()
                .take(240)

            results.add(
                RawSearchResult(
                    title = anchorTitle,
                    url = safe,
                    content = surrounding.ifBlank { "Linked resource from ${TextAnalysis.extractRootDomain(baseUrl)}" },
                    engines = listOf(engineName),
                    engineRanks = mapOf(engineName to rank++)
                )
            )
        }

        return results
    }

    fun parseRssOrAtom(
        xml: String,
        baseUrl: String,
        engineName: String = "rss-feed"
    ): List<RawSearchResult> {
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        val results = mutableListOf<RawSearchResult>()
        var rank = 1

        for (match in XML_ITEM_REGEX.findAll(xml)) {
            val block = match.groupValues[1]
            val title = XML_TITLE_REGEX.find(block)?.groupValues?.get(1)?.let { cleanCdata(it) }.orEmpty()
            val rawLink = XML_LINK_TEXT_REGEX.find(block)?.groupValues?.get(1)?.trim()
                ?: XML_LINK_HREF_REGEX.find(block)?.groupValues?.get(1)?.trim()
                ?: ""
            val resolved = resolveHref(rawLink, baseUri) ?: continue
            val safe = TextAnalysis.safeUrl(resolved) ?: continue
            val desc = XML_DESC_REGEX.find(block)?.groupValues?.get(1)?.let { cleanCdata(it) }.orEmpty().take(320)
            val pubDate = XML_DATE_REGEX.find(block)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

            results.add(
                RawSearchResult(
                    title = title.ifBlank { safe },
                    url = safe,
                    content = desc,
                    engines = listOf(engineName),
                    engineRanks = mapOf(engineName to rank++),
                    publishedDate = pubDate
                )
            )
        }
        return results
    }

    fun parseJsonResults(
        body: String,
        baseUrl: String,
        engineName: String = "json-api"
    ): List<RawSearchResult> {
        val trimmed = body.trim()
        val results = mutableListOf<RawSearchResult>()

        // Case 1: Wikipedia / MediaWiki OpenSearch JSON array: ["query", [titles], [descs], [urls]]
        if (trimmed.startsWith("[")) {
            runCatching {
                val arr = JSONArray(trimmed)
                if (arr.length() >= 4 && arr.optJSONArray(1) != null && arr.optJSONArray(3) != null) {
                    val titles = arr.getJSONArray(1)
                    val descs = arr.optJSONArray(2)
                    val urls = arr.getJSONArray(3)
                    val count = minOf(titles.length(), urls.length())
                    for (i in 0 until count) {
                        val u = TextAnalysis.safeUrl(urls.optString(i)) ?: continue
                        val t = titles.optString(i, u)
                        val d = descs?.optString(i, "").orEmpty()
                        results.add(
                            RawSearchResult(
                                title = t,
                                url = u,
                                content = d.ifBlank { "Result from ${TextAnalysis.extractRootDomain(u)}" },
                                engines = listOf(engineName),
                                engineRanks = mapOf(engineName to (i + 1))
                            )
                        )
                    }
                    if (results.isNotEmpty()) return results
                }
                // Generic JSON array of objects
                parseJsonObjectArray(arr, baseUrl, engineName, results)
            }
            return results
        }

        // Case 2: JSON Object APIs (HN Algolia "hits", Reddit "data.children", Wikipedia "query.search", generic "items"/"results")
        runCatching {
            val root = JSONObject(trimmed)

            // Reddit listing: { data: { children: [ { data: { title, url, permalink, selftext } } ] } }
            val redditChildren = root.optJSONObject("data")?.optJSONArray("children")
            if (redditChildren != null) {
                var rank = 1
                for (i in 0 until redditChildren.length()) {
                    val data = redditChildren.optJSONObject(i)?.optJSONObject("data") ?: continue
                    val title = data.optString("title", "").trim()
                    val permalink = data.optString("permalink", "").trim()
                    val rawUrl = data.optString("url", "").ifBlank {
                        if (permalink.isNotBlank()) "https://www.reddit.com$permalink" else ""
                    }
                    val safe = TextAnalysis.safeUrl(rawUrl) ?: continue
                    val snippet = data.optString("selftext", "").trim().take(280)
                        .ifBlank { "r/${data.optString("subreddit", "reddit")} · ${data.optInt("score", 0)} pts" }
                    results.add(
                        RawSearchResult(
                            title = title.ifBlank { safe },
                            url = safe,
                            content = snippet,
                            engines = listOf("reddit"),
                            engineRanks = mapOf("reddit" to rank++)
                        )
                    )
                }
                if (results.isNotEmpty()) return results
            }

            // MediaWiki query.search: { query: { search: [ { title, snippet, timestamp } ] } }
            val wikiSearch = root.optJSONObject("query")?.optJSONArray("search")
            if (wikiSearch != null) {
                val baseHost = TextAnalysis.extractHost(baseUrl).ifBlank { "en.wikipedia.org" }
                for (i in 0 until wikiSearch.length()) {
                    val item = wikiSearch.optJSONObject(i) ?: continue
                    val title = item.optString("title", "").trim()
                    if (title.isBlank()) continue
                    val slug = title.replace(' ', '_')
                    val url = "https://$baseHost/wiki/$slug"
                    val snippet = stripTags(item.optString("snippet", ""))
                    results.add(
                        RawSearchResult(
                            title = title,
                            url = url,
                            content = snippet,
                            engines = listOf("wikipedia"),
                            engineRanks = mapOf("wikipedia" to (i + 1)),
                            publishedDate = item.optString("timestamp", "").takeIf { it.isNotBlank() }
                        )
                    )
                }
                if (results.isNotEmpty()) return results
            }

            // HN Algolia ("hits"), generic ("items", "results", "entries", "data")
            val candidateArray = root.optJSONArray("hits")
                ?: root.optJSONArray("items")
                ?: root.optJSONArray("results")
                ?: root.optJSONArray("entries")
                ?: root.optJSONArray("data")
            if (candidateArray != null) {
                parseJsonObjectArray(candidateArray, baseUrl, engineName, results)
            }
        }

        // Fallback: return the JSON URL itself with a readable preview if it's a single JSON document
        if (results.isEmpty()) {
            val safe = TextAnalysis.safeUrl(baseUrl)
            if (safe != null) {
                results.add(
                    RawSearchResult(
                        title = "JSON Document · ${TextAnalysis.extractHost(safe)}",
                        url = safe,
                        content = trimmed.replace(Regex("\\s+"), " ").take(320),
                        engines = listOf(engineName),
                        engineRanks = mapOf(engineName to 1)
                    )
                )
            }
        }
        return results
    }

    private fun parseJsonObjectArray(
        arr: JSONArray,
        baseUrl: String,
        engineName: String,
        out: MutableList<RawSearchResult>
    ) {
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        var rank = 1
        for (i in 0 until arr.length().coerceAtMost(40)) {
            val obj = arr.optJSONObject(i) ?: continue
            val rawUrl = obj.optString("url", "")
                .ifBlank { obj.optString("html_url", "") }
                .ifBlank { obj.optString("link", "") }
                .ifBlank { obj.optString("href", "") }
                .ifBlank {
                    val objectId = obj.optString("objectID", "")
                    if (objectId.isNotBlank() && baseUrl.contains("algolia", true)) {
                        "https://news.ycombinator.com/item?id=$objectId"
                    } else ""
                }
            val resolved = resolveHref(rawUrl, baseUri) ?: continue
            val safe = TextAnalysis.safeUrl(resolved) ?: continue
            val title = obj.optString("title", "")
                .ifBlank { obj.optString("story_title", "") }
                .ifBlank { obj.optString("name", "") }
                .ifBlank { obj.optString("full_name", "") }
                .ifBlank { safe }
            val snippet = obj.optString("content", "")
                .ifBlank { obj.optString("description", "") }
                .ifBlank { obj.optString("snippet", "") }
                .ifBlank { obj.optString("summary", "") }
                .ifBlank { obj.optString("comment_text", "") }
                .let { stripTags(it) }
                .take(300)
            val date = obj.optString("publishedDate", "")
                .ifBlank { obj.optString("created_at", "") }
                .ifBlank { obj.optString("updated_at", "") }
                .takeIf { it.isNotBlank() && it != "null" }

            out.add(
                RawSearchResult(
                    title = stripTags(title),
                    url = safe,
                    content = snippet.ifBlank { "Result from ${TextAnalysis.extractRootDomain(safe)}" },
                    engines = listOf(engineName),
                    engineRanks = mapOf(engineName to rank++),
                    publishedDate = date
                )
            )
        }
    }

    internal fun unwrapRedirectUrl(url: String): String {
        // Unwrap DuckDuckGo HTML redirect links: //duckduckgo.com/l/?uddg=https%3A%2F%2F...
        val uddgMatch = Regex("""[?&]uddg=([^&]+)""").find(url)
        if (uddgMatch != null) {
            return runCatching { URLDecoder.decode(uddgMatch.groupValues[1], "UTF-8") }.getOrDefault(url)
        }
        return url
    }

    private fun resolveHref(href: String, baseUri: URI?): String? {
        if (href.isBlank()) return null
        return try {
            when {
                href.startsWith("http://", true) || href.startsWith("https://", true) -> href
                href.startsWith("//") -> "https:$href"
                baseUri != null -> baseUri.resolve(href).toString()
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isLikelyChromeAnchor(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT).trim()
        return lower in setOf(
            "home", "login", "log in", "sign in", "sign up", "register", "menu", "skip to content",
            "privacy", "privacy policy", "terms", "terms of use", "cookies", "cookie settings",
            "about", "contact", "help", "next", "previous", "back to top", "edit", "view source"
        )
    }

    private fun cleanCdata(raw: String): String {
        val stripped = raw.replace("<![CDATA[", "").replace("]]>", "")
        return stripTags(stripped)
    }

    private fun stripTags(html: String): String {
        return ALL_TAGS_REGEX.replace(html, " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
