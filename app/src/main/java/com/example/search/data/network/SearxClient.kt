package com.example.search.data.network

import com.example.search.engine.ParsedQuery
import com.example.search.engine.RawSearchResult
import com.example.search.engine.SafeSearchLevel
import com.example.search.engine.SearchLanguage
import com.example.search.engine.SearchMode
import com.example.search.engine.TimeRange
import com.example.search.util.AppErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class SearxResponse(
    val results: List<RawSearchResult>,
    val latencyMs: Long,
    val unresponsiveEngines: List<String> = emptyList(),
    val endpointUsed: String = "",
    val failedEndpoints: List<String> = emptyList(),
    val usedFallback: Boolean = false
)

sealed interface ConnectionCheckResult {
    data class Success(val latencyMs: Long, val message: String) : ConnectionCheckResult
    data class Failure(val message: String) : ConnectionCheckResult
}

class SearxClient(
    @Volatile private var client: OkHttpClient = ProxyHttpClientFactory.buildClient(
        connectTimeoutSeconds = 15L,
        readTimeoutSeconds = 25L
    ),
    private val circuitBreaker: HostCircuitBreaker = HostCircuitBreaker()
) {
    fun updateClient(newClient: OkHttpClient) {
        client = newClient
    }

    fun getCircuitBreaker(): HostCircuitBreaker = circuitBreaker

    suspend fun search(
        instanceUrl: String,
        parsedQuery: ParsedQuery,
        mode: SearchMode,
        timeRange: TimeRange,
        language: SearchLanguage,
        safeSearch: SafeSearchLevel,
        page: Int = 1,
        fallbackUrls: List<String> = emptyList()
    ): Result<SearxResponse> = withContext(Dispatchers.IO) {
        val candidates = buildList {
            if (instanceUrl.isNotBlank()) add(normalizeBaseUrl(instanceUrl))
            fallbackUrls.forEach { raw ->
                val norm = normalizeBaseUrl(raw)
                if (norm.isNotBlank() && norm !in this) add(norm)
            }
        }
        if (candidates.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("No SearXNG instance URL configured.")
            )
        }

        val failedEndpoints = mutableListOf<String>()
        var lastError: Throwable? = null

        for ((index, candidateBase) in candidates.withIndex()) {
            val host = candidateBase.toHttpUrlOrNull()?.host.orEmpty()
            val hasHealthyFallback = index < candidates.lastIndex
            if (host.isNotBlank() && !circuitBreaker.allowRequest(host) && hasHealthyFallback) {
                failedEndpoints.add("$candidateBase (circuit open)")
                continue
            }

            val attempt = executeSingleSearch(
                base = candidateBase,
                parsedQuery = parsedQuery,
                mode = mode,
                timeRange = timeRange,
                language = language,
                safeSearch = safeSearch,
                page = page
            )
            if (attempt.isSuccess) {
                if (host.isNotBlank()) circuitBreaker.recordSuccess(host)
                val resp = attempt.getOrThrow()
                return@withContext Result.success(
                    resp.copy(
                        failedEndpoints = failedEndpoints.toList(),
                        usedFallback = index > 0
                    )
                )
            } else {
                if (host.isNotBlank()) circuitBreaker.recordFailure(host)
                failedEndpoints.add(candidateBase)
                lastError = attempt.exceptionOrNull()
            }
        }

        val failSummary = if (candidates.size > 1) {
            "All ${candidates.size} SearXNG endpoints failed. Last error: ${lastError?.message ?: "Unknown"}"
        } else {
            lastError?.message ?: "Search request failed."
        }
        Result.failure(IOException(failSummary, lastError))
    }

    private fun executeSingleSearch(
        base: String,
        parsedQuery: ParsedQuery,
        mode: SearchMode,
        timeRange: TimeRange,
        language: SearchLanguage,
        safeSearch: SafeSearchLevel,
        page: Int
    ): Result<SearxResponse> {
        val queryForUpstream = when (mode) {
            SearchMode.DOCUMENTS -> {
                if (parsedQuery.fileTypes.isEmpty()) {
                    "${parsedQuery.upstreamQuery} (pdf OR docx OR epub OR pptx)"
                } else {
                    parsedQuery.upstreamQuery
                }
            }
            else -> parsedQuery.upstreamQuery
        }

        val finalUrl = buildSearchRequestUrl(
            rawBase = base,
            query = queryForUpstream,
            mode = mode,
            timeRange = timeRange,
            language = language,
            safeSearch = safeSearch,
            page = page
        ) ?: return Result.failure(
            IllegalArgumentException("Invalid search URL: \"$base\". Include http:// or https://.")
        )

        val isCustomTemplate = isCustomSearchEndpoint(base)
        val request = Request.Builder()
            .url(finalUrl)
            .header(
                "Accept",
                if (isCustomTemplate) {
                    "application/json,text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                } else {
                    "application/json,text/html;q=0.8"
                }
            )
            .header(
                "User-Agent",
                if (isCustomTemplate) {
                    "Mozilla/5.0 (Linux; Android 14; CleanSearch/3.1) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                } else {
                    "CleanSearch-Android/3.1"
                }
            )
            .get()
            .build()

        val startNs = System.nanoTime()
        return try {
            client.newCall(request).execute().use { response ->
                val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
                val bodyStr = response.body?.string().orEmpty()
                val contentType = response.header("Content-Type").orEmpty().lowercase(java.util.Locale.ROOT)
                val resolvedUrl = response.request.url.toString()

                if (!response.isSuccessful) {
                    val hint = when (response.code) {
                        403 -> "HTTP 403 Forbidden from ${finalUrl.host} — for SearXNG enable 'json' under search.formats, or try a custom URL template."
                        404 -> "HTTP 404 Not Found — verify the endpoint URL (${finalUrl.host})."
                        429 -> "HTTP 429 Rate Limited — endpoint is throttling requests; wait a moment or add a fallback URL."
                        else -> "Upstream HTTP ${response.code}: ${response.message.ifBlank { "Request failed" }}"
                    }
                    return Result.failure(IOException(hint))
                }

                val parsed = parseUniversalResponse(
                    bodyStr = bodyStr,
                    contentType = contentType,
                    resolvedUrl = resolvedUrl,
                    defaultCategory = mode.searxCategory,
                    hostLabel = finalUrl.host
                )

                val portSuffix = if ((finalUrl.scheme == "http" && finalUrl.port == 80) ||
                    (finalUrl.scheme == "https" && finalUrl.port == 443)
                ) "" else ":${finalUrl.port}"

                Result.success(
                    SearxResponse(
                        results = parsed.first,
                        latencyMs = latencyMs,
                        unresponsiveEngines = parsed.second,
                        endpointUsed = "${finalUrl.scheme}://${finalUrl.host}$portSuffix"
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            Result.failure(IOException("Search response exceeded available memory.", oom))
        } catch (e: Exception) {
            val classified = AppErrorHandler.classifyThrowable(e, base)
            Result.failure(IOException(classified.formatCompact(), e))
        }
    }

    internal fun isCustomSearchEndpoint(rawBase: String): Boolean {
        return rawBase.contains("{query}", ignoreCase = true) ||
            rawBase.contains("%s") ||
            rawBase.contains("?")
    }

    internal fun buildSearchRequestUrl(
        rawBase: String,
        query: String,
        mode: SearchMode,
        timeRange: TimeRange,
        language: SearchLanguage,
        safeSearch: SafeSearchLevel,
        page: Int
    ): okhttp3.HttpUrl? {
        val base = normalizeBaseUrl(rawBase)
        val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")

        // 1. Custom URL template containing {query} or %s
        if (base.contains("{query}", ignoreCase = true) || base.contains("%s")) {
            val replaced = base
                .replace(Regex("\\{query\\}", RegexOption.IGNORE_CASE), encodedQuery)
                .replace("%s", encodedQuery)
                .replace(Regex("\\{page\\}", RegexOption.IGNORE_CASE), page.coerceAtLeast(1).toString())
            return replaced.toHttpUrlOrNull()
        }

        // 2. Custom URL with existing query string (e.g. https://site.com/search?q= or ?query=)
        if (base.contains("?")) {
            val combined = when {
                base.endsWith("=") -> "$base$encodedQuery"
                base.endsWith("?") || base.endsWith("&") -> "${base}q=$encodedQuery"
                else -> "$base&q=$encodedQuery"
            }
            return combined.toHttpUrlOrNull()
        }

        // 3. Standard SearXNG JSON instance URL
        val parsedBase = base.toHttpUrlOrNull() ?: return null
        val urlBuilder = parsedBase.newBuilder()
        if (!parsedBase.encodedPath.endsWith("/search")) {
            urlBuilder.addPathSegment("search")
        }
        urlBuilder
            .addQueryParameter("q", query)
            .addQueryParameter("format", "json")
            .addQueryParameter("safesearch", safeSearch.paramValue.toString())
            .addQueryParameter("categories", mode.searxCategory)
            .addQueryParameter("pageno", page.coerceAtLeast(1).toString())

        if (timeRange.paramValue.isNotEmpty()) {
            urlBuilder.addQueryParameter("time_range", timeRange.paramValue)
        }
        if (language != SearchLanguage.AUTO) {
            urlBuilder.addQueryParameter("language", language.paramValue)
        }
        return urlBuilder.build()
    }

    internal fun parseUniversalResponse(
        bodyStr: String,
        contentType: String,
        resolvedUrl: String,
        defaultCategory: String,
        hostLabel: String
    ): Pair<List<RawSearchResult>, List<String>> {
        val trimmed = bodyStr.trimStart()
        if (trimmed.startsWith("{")) {
            // Try SearXNG JSON first if it has a top-level "results" array
            val looksLikeSearx = runCatching {
                val obj = JSONObject(trimmed)
                obj.has("results") && obj.optJSONArray("results") != null
            }.getOrDefault(false)
            if (looksLikeSearx) {
                val searxParsed = parseSearxJson(trimmed, defaultCategory)
                if (searxParsed.first.isNotEmpty() || trimmed.contains("unresponsive_engines") || trimmed.contains("\"query\"")) {
                    return searxParsed
                }
            }
            return UniversalDocumentParser.parseJsonResults(trimmed, resolvedUrl, engineName = hostLabel) to emptyList()
        }
        if (trimmed.startsWith("[")) {
            return UniversalDocumentParser.parseJsonResults(trimmed, resolvedUrl, engineName = hostLabel) to emptyList()
        }
        if (contentType.contains("xml") || contentType.contains("rss") || contentType.contains("atom") ||
            trimmed.startsWith("<?xml", ignoreCase = true) ||
            trimmed.startsWith("<rss", ignoreCase = true) ||
            trimmed.startsWith("<feed", ignoreCase = true)
        ) {
            return UniversalDocumentParser.parseRssOrAtom(trimmed, resolvedUrl, engineName = hostLabel) to emptyList()
        }
        return UniversalDocumentParser.extractHtmlLinksAsResults(trimmed, resolvedUrl, engineName = hostLabel) to emptyList()
    }

    suspend fun testConnection(instanceUrl: String): ConnectionCheckResult = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(instanceUrl)
        val testUrl = buildSearchRequestUrl(
            rawBase = base,
            query = "cleansearch",
            mode = SearchMode.WEB,
            timeRange = TimeRange.ANY,
            language = SearchLanguage.AUTO,
            safeSearch = SafeSearchLevel.OFF,
            page = 1
        ) ?: return@withContext ConnectionCheckResult.Failure(
            "Invalid URL format. Example: https://html.duckduckgo.com/html/?q={query} or http://127.0.0.1:8080"
        )

        val request = Request.Builder()
            .url(testUrl)
            .header("Accept", "application/json,text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; CleanSearch/3.1) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .get()
            .build()

        val startNs = System.nanoTime()
        try {
            client.newCall(request).execute().use { response ->
                val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
                val body = response.body?.string().orEmpty()
                val contentType = response.header("Content-Type").orEmpty().lowercase(java.util.Locale.ROOT)
                when {
                    response.isSuccessful && body.isNotBlank() -> {
                        val parsed = parseUniversalResponse(
                            bodyStr = body,
                            contentType = contentType,
                            resolvedUrl = response.request.url.toString(),
                            defaultCategory = "general",
                            hostLabel = testUrl.host
                        )
                        val modeLabel = when {
                            body.trimStart().startsWith("{") || body.trimStart().startsWith("[") -> "JSON API"
                            contentType.contains("xml") -> "RSS/XML"
                            else -> "HTML Search"
                        }
                        ConnectionCheckResult.Success(
                            latencyMs = latencyMs,
                            message = "Connected (${latencyMs}ms) — $modeLabel active (${parsed.first.size} results)"
                        )
                    }
                    response.code == 403 -> {
                        ConnectionCheckResult.Failure("HTTP 403: Target rejected automated query. For SearXNG enable 'json' under search.formats.")
                    }
                    else -> {
                        ConnectionCheckResult.Failure("HTTP ${response.code}: Unexpected response from $base")
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            ConnectionCheckResult.Failure(AppErrorHandler.classifyThrowable(e, base).formatCompact())
        }
    }

    internal fun parseSearxJson(
        bodyStr: String,
        defaultCategory: String
    ): Pair<List<RawSearchResult>, List<String>> {
        val root = JSONObject(bodyStr)
        val resultsArray = root.optJSONArray("results") ?: JSONArray()
        val engineRankCounter = HashMap<String, Int>()
        val results = ArrayList<RawSearchResult>(resultsArray.length())

        for (i in 0 until resultsArray.length()) {
            val item = resultsArray.optJSONObject(i) ?: continue
            val url = item.optString("url", "").trim()
            if (url.isBlank()) continue

            val title = item.optString("title", "").trim()
            val content = item.optString("content", "").trim()

            val engines = mutableListOf<String>()
            val enginesArr = item.optJSONArray("engines")
            if (enginesArr != null) {
                for (eIdx in 0 until enginesArr.length()) {
                    val eng = enginesArr.optString(eIdx, "").trim()
                    if (eng.isNotBlank()) engines.add(eng)
                }
            }
            if (engines.isEmpty()) {
                val singleEngine = item.optString("engine", "").trim()
                if (singleEngine.isNotBlank()) engines.add(singleEngine)
            }
            if (engines.isEmpty()) engines.add("searxng")

            val positionsArr = item.optJSONArray("positions")
            val engineRanks = LinkedHashMap<String, Int>()
            engines.forEachIndexed { idx, eng ->
                val nextCounter = (engineRankCounter[eng] ?: 0) + 1
                engineRankCounter[eng] = nextCounter
                val explicitPos = if (positionsArr != null && idx < positionsArr.length()) {
                    positionsArr.optInt(idx, -1)
                } else {
                    -1
                }
                engineRanks[eng] = if (explicitPos > 0) explicitPos else nextCounter
            }

            val thumbnail = item.optString("thumbnail_src", "")
                .ifBlank { item.optString("thumbnail", "") }
                .takeIf { it.isNotBlank() }

            val imgSrc = item.optString("img_src", "").takeIf { it.isNotBlank() }
            val resolution = item.optString("resolution", "").takeIf { it.isNotBlank() }
            val imgFormat = item.optString("img_format", "").takeIf { it.isNotBlank() }
            val publishedDate = item.optString("publishedDate", "").takeIf { it.isNotBlank() && it != "null" }

            results.add(
                RawSearchResult(
                    title = title,
                    url = url,
                    content = content,
                    engines = engines,
                    engineRanks = engineRanks,
                    category = item.optString("category", defaultCategory),
                    publishedDate = publishedDate,
                    thumbnailUrl = thumbnail,
                    imgSrc = imgSrc,
                    resolution = resolution,
                    imgFormat = imgFormat,
                    rawScore = item.optDouble("score", 0.0)
                )
            )
        }

        val unresponsive = mutableListOf<String>()
        val unrespArr = root.optJSONArray("unresponsive_engines")
        if (unrespArr != null) {
            for (i in 0 until unrespArr.length()) {
                val entry = unrespArr.optJSONArray(i)
                val name = entry?.optString(0)?.takeIf { it.isNotBlank() } ?: unrespArr.optString(i)
                if (name.isNotBlank()) unresponsive.add(name)
            }
        }

        return results to unresponsive
    }

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }
}
