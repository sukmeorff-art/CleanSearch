package com.example

import com.example.search.data.local.CleanSearchDatabase
import com.example.search.data.network.CrawlCheckpoint
import com.example.search.data.network.CrawlCheckpointStore
import com.example.search.data.network.HostCircuitBreaker
import com.example.search.data.network.RobotsPolicy
import com.example.search.engine.OperatorProfile
import com.example.search.engine.OperatorProfiles
import com.example.search.engine.RankedSearchResult
import com.example.search.engine.ScoreBreakdown
import com.example.search.engine.SimHash
import com.example.search.extraction.NoiseFilterSummary
import com.example.search.extraction.ResearchDossierExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpgradesSuiteTest {

    @Test
    fun simHashDetectsNearDuplicatesAndSeparatesDistinctDocs() {
        val base = "Hybrid BM25F reciprocal rank fusion improves precision on technical queries across academic web archives and research documentation pages with field weighting"
        val near = "Hybrid BM25F reciprocal rank fusion improves precision for technical queries across academic web archives and research documentation pages with field weighting"
        val diff = "Sourdough bread fermentation schedule flour hydration starter feeding oven temperature baking crust steam cooling kitchen recipe guide"

        val a = SimHash.fingerprint(base)
        val b = SimHash.fingerprint(near)
        val c = SimHash.fingerprint(diff)

        assertEquals(0, SimHash.hammingDistance(a, a))
        assertTrue("Expected near-duplicate distance < distinct distance", SimHash.hammingDistance(a, b) < SimHash.hammingDistance(a, c))
        assertTrue("Expected near-duplicate similarity", SimHash.isNearDuplicate(a, b, maxDistance = 12))
    }

    @Test
    fun robotsPolicyRespectsLongestMatchAndCrawlDelay() {
        val txt = """
            User-agent: *
            Disallow: /private/
            Allow: /private/public/
            Crawl-delay: 2
        """.trimIndent()
        val rules = RobotsPolicy.parse(txt)

        assertFalse(rules.isAllowed("/private/secret.html"))
        assertTrue(rules.isAllowed("/private/public/readme.html"))
        assertTrue(rules.isAllowed("/docs/index.html"))
        assertEquals(2000L, rules.crawlDelayMs)
    }

    @Test
    fun hostCircuitBreakerTripsAndRecoversAfterCooldown() {
        var fakeNow = 1_000L
        val breaker = HostCircuitBreaker(
            failureThreshold = 2,
            baseCooldownMs = 5_000L,
            clockMs = { fakeNow }
        )

        assertTrue(breaker.allowRequest("searx.example"))
        breaker.recordFailure("searx.example")
        assertTrue(breaker.allowRequest("searx.example"))
        breaker.recordFailure("searx.example")

        assertFalse("Circuit should open after threshold", breaker.allowRequest("searx.example"))
        assertTrue(breaker.openHosts().any { it.host == "searx.example" })

        fakeNow += 6_000L
        assertTrue("Circuit should transition to HALF_OPEN after cooldown", breaker.allowRequest("searx.example"))
        breaker.recordSuccess("searx.example")
        assertTrue(breaker.allowRequest("searx.example"))
        assertTrue(breaker.openHosts().isEmpty())
    }

    @Test
    fun operatorProfilesMergeAndAutocompleteCorrectly() {
        val profile = OperatorProfiles.builtInProfiles.first()
        val merged = OperatorProfiles.mergeQueryWithProfile("quantum computing", profile)
        assertTrue(merged.startsWith("quantum computing "))
        assertTrue(merged.contains("filetype:pdf"))

        val suggestions = OperatorProfiles.buildAutocomplete(
            currentInput = "file",
            recentHistory = listOf("filesystem benchmark", "bm25f ranking"),
            customProfiles = listOf(
                OperatorProfile("c1", "Docs", "filetype:pdf", "desc", isBuiltIn = false)
            )
        )
        assertTrue(suggestions.any { it.label.contains("filetype:") })
        assertTrue(suggestions.any { it.label.contains("filesystem benchmark") })
    }

    @Test
    fun researchDossierExporterEscapesXssAndUnsafeLinks() {
        val badResult = RankedSearchResult(
            id = "1",
            title = "<script>alert(1)</script>",
            url = "javascript:alert(1)",
            displayUrl = "javascript:alert(1)",
            rootDomain = "evil.example",
            content = "Snippet with <b>html</b> & \"quotes\"",
            engines = listOf("test"),
            engineRanks = mapOf("test" to 1),
            publishedDate = null,
            thumbnailUrl = null,
            imgSrc = null,
            resolution = null,
            fileExtension = "html",
            isDocument = false,
            breakdown = ScoreBreakdown(
                bm25f = 2.0,
                rrf = 0.5,
                coverageRatio = 1.0,
                coverageMultiplier = 1.0,
                proximityScore = 0.0,
                phraseBonus = 0.0,
                docModeBonus = 0.0,
                diversityMultiplier = 1.0,
                finalScore = 2.5,
                matchedTerms = 1,
                totalQueryTerms = 1,
                mergedDuplicateCount = 0
            )
        )
        val html = ResearchDossierExporter.buildHtmlDossier(
            query = "<img src=x onerror=alert(1)>",
            results = listOf(badResult),
            noiseSummary = NoiseFilterSummary(totalRemoved = 3, sponsoredCount = 2, trackerCount = 1)
        )
        assertFalse(html.contains("<script>alert(1)</script>"))
        assertFalse(html.contains("href=\"javascript:"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertTrue(html.contains("href=\"#\""))
        assertTrue(html.contains("Noise Shield cut: 3"))
    }

    @Test
    fun sanitizeFtsQueryBuildsSafePrefixQuery() {
        val out = CleanSearchDatabase.sanitizeFtsQuery("BM25F \"rank\" OR fusion* (test)")
        assertEquals("bm25f* rank* or* fusion* test*", out)
        assertEquals("", CleanSearchDatabase.sanitizeFtsQuery("!!! ---   "))
    }

    @Test
    fun robotsExtractPathAndCheckpointValidationWork() {
        assertEquals("/docs/page.html", RobotsPolicy.extractPath("https://example.org/docs/page.html#top"))
        assertEquals("/", RobotsPolicy.extractPath("https://example.org"))
        val cp = CrawlCheckpoint(
            seedUrl = "https://example.org",
            visitedUrls = listOf("https://example.org"),
            pendingQueue = listOf("https://example.org/b" to 1),
            simHashes = listOf(123456789L),
            savedAtMs = 42_000L
        )
        assertEquals("https://example.org", cp.seedUrl)
        assertEquals(1, cp.pendingQueue.size)
        val mergedTwice = OperatorProfiles.mergeQueryWithProfile(
            OperatorProfiles.mergeQueryWithProfile("search", OperatorProfiles.builtInProfiles.first()),
            OperatorProfiles.builtInProfiles.first()
        )
        val occurrences = mergedTwice.split("filetype:pdf").size - 1
        assertEquals("Profile merge should be idempotent", 1, occurrences)
    }
}
