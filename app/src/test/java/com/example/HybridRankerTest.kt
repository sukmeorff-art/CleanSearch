package com.example

import com.example.search.data.network.DemoDataset
import com.example.search.engine.HybridRanker
import com.example.search.engine.QueryParser
import com.example.search.engine.RankingConfig
import com.example.search.engine.RawSearchResult
import com.example.search.engine.SearchMode
import com.example.search.engine.SortOrder
import com.example.search.engine.TextAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridRankerTest {

    @Test
    fun porterLiteStemmer_normalizesMorphologicalVariants() {
        assertEquals(TextAnalysis.stemToken("comparing"), TextAnalysis.stemToken("compare"))
        assertEquals(TextAnalysis.stemToken("architectures"), TextAnalysis.stemToken("architecture"))
        assertEquals(TextAnalysis.stemToken("running"), TextAnalysis.stemToken("run"))
    }

    @Test
    fun queryParser_extractsOperatorsAndPhrases() {
        val parsed = QueryParser.parse(
            "\"hybrid search\" bm25f -spam site:arxiv.org -site:bad.net filetype:pdf intitle:fusion inurl:abs after:2024 before:2026"
        )
        assertEquals(listOf("hybrid search"), parsed.exactPhrases)
        assertEquals(listOf("spam"), parsed.excludedTerms)
        assertEquals(listOf("arxiv.org"), parsed.includeSites)
        assertEquals(listOf("bad.net"), parsed.excludeSites)
        assertEquals(listOf("pdf"), parsed.fileTypes)
        assertEquals(listOf("fusion"), parsed.inTitleTerms)
        assertEquals(listOf("abs"), parsed.inUrlTerms)
        assertEquals(2024, parsed.afterYear)
        assertEquals(2026, parsed.beforeYear)
        assertTrue(parsed.terms.contains("bm25f"))
    }

    @Test
    fun safeUrl_blocksNonHttpSchemes() {
        assertNotNull(TextAnalysis.safeUrl("https://arxiv.org/abs/2402.08912"))
        assertNotNull(TextAnalysis.safeUrl("http://127.0.0.1:8080/search"))
        assertNull(TextAnalysis.safeUrl("javascript:alert(1)"))
        assertNull(TextAnalysis.safeUrl("file:///etc/passwd"))
        assertNull(TextAnalysis.safeUrl("intent://foo#Intent;end"))
    }

    @Test
    fun hybridRanker_mergesShingleNearDuplicatesAndAppliesMmrDiversity() {
        val raw = DemoDataset.sampleResults(SearchMode.WEB)
        val parsed = QueryParser.parse(DemoDataset.DEFAULT_DEMO_QUERY)

        val ranked = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig()
        )

        // The syndicated mirror in DemoDataset should have merged into the primary arxiv paper
        val arxiv = ranked.firstOrNull { it.rootDomain == "arxiv.org" }
        assertNotNull("Expected arxiv result to be present", arxiv)
        assertEquals("Expected 1 near-duplicate merged into arxiv", 1, arxiv!!.breakdown.mergedDuplicateCount)
        assertTrue("Merged engines should include startpage", "startpage" in arxiv.engines)
        assertEquals("Arxiv multi-engine consensus + exact match should rank #1", "arxiv.org", ranked.first().rootDomain)

        // Repeated root domain engineering.searchlab.io should have diminishing diversity multipliers
        val searchlabResults = ranked.filter { it.rootDomain == "searchlab.io" }
        assertTrue("Expected multiple searchlab.io results", searchlabResults.size >= 2)
        assertTrue(
            "Second searchlab.io result should have diversity multiplier < 1.0",
            searchlabResults[1].breakdown.diversityMultiplier < 1.0
        )
    }

    @Test
    fun hybridRanker_respectsBlockedDomainsAndExcludedTerms() {
        val raw = DemoDataset.sampleResults(SearchMode.WEB)
        val parsed = QueryParser.parse("bm25f search -spam")
        val ranked = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = setOf("searchlab.io"),
            config = RankingConfig()
        )

        assertTrue(ranked.none { it.rootDomain == "searchlab.io" })
        assertTrue(ranked.none { it.url.contains("clickbait-aggregator.net") })
    }

    @Test
    fun damerauLevenshteinFuzzyMatch_recoversTyposAndTranspositions() {
        assertTrue(TextAnalysis.isFuzzyMatch("architecutre", "architecture"))
        assertTrue(TextAnalysis.isFuzzyMatch("fsuion", "fusion"))
        assertFalse(TextAnalysis.isFuzzyMatch("cat", "dog"))

        val raw = listOf(
            RawSearchResult(
                title = "Hybrid Search Architecture with Reciprocal Fusion",
                url = "https://ir-docs.example/architecture",
                content = "Evaluating lexical scoring in metasearch pipelines.",
                engines = listOf("brave"),
                engineRanks = mapOf("brave" to 1)
            )
        )
        val parsed = QueryParser.parse("architecutre fsuion")
        val ranked = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(enableFuzzyMatching = true)
        )

        assertEquals(1, ranked.size)
        assertTrue("Expected fuzzy match count > 0", ranked.first().breakdown.fuzzyMatches > 0)
        assertTrue("Expected positive BM25F score from fuzzy match", ranked.first().breakdown.bm25f > 0.0)
    }

    @Test
    fun extendedOperators_enforceInTitleInUrlAndYearBounds() {
        val raw = listOf(
            RawSearchResult(
                title = "BM25F Fusion Guide",
                url = "https://docs.example.org/guides/bm25f",
                content = "Modern ranking pipelines.",
                engines = listOf("duckduckgo"),
                engineRanks = mapOf("duckduckgo" to 1),
                publishedDate = "2026-03-10"
            ),
            RawSearchResult(
                title = "Legacy Retrieval Notes",
                url = "https://blog.example.org/posts/old",
                content = "BM25F fusion historical overview.",
                engines = listOf("duckduckgo"),
                engineRanks = mapOf("duckduckgo" to 2),
                publishedDate = "2021-06-15"
            )
        )

        val parsed = QueryParser.parse("bm25f intitle:fusion inurl:guides after:2025")
        val ranked = HybridRanker.rank(raw, parsed, SearchMode.WEB, emptySet(), RankingConfig())
        assertEquals(1, ranked.size)
        assertEquals("https://docs.example.org/guides/bm25f", ranked.first().url)
    }

    @Test
    fun domainBoostAndSortOrder_elevateBoostedDomainsAndSortByFreshness() {
        val raw = listOf(
            RawSearchResult(
                title = "Alpha Hybrid Search Overview",
                url = "https://alpha.example/post",
                content = "Overview of hybrid search ranking pipelines and inverted index scoring for web documents.",
                engines = listOf("brave", "duckduckgo"),
                engineRanks = mapOf("brave" to 1, "duckduckgo" to 1),
                publishedDate = "2022-01-10"
            ),
            RawSearchResult(
                title = "Trusted Reference on Hybrid Search Ranking",
                url = "https://trusted.org/reference",
                content = "Peer-reviewed benchmarks comparing reciprocal rank fusion and lexical BM25F hybrid search ranking.",
                engines = listOf("brave"),
                engineRanks = mapOf("brave" to 3),
                publishedDate = "2026-05-01"
            )
        )
        val parsed = QueryParser.parse("hybrid search ranking")
        val boostedRanked = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            boostedDomains = setOf("trusted.org"),
            sortOrder = SortOrder.HYBRID
        )
        val trusted = boostedRanked.first { it.rootDomain == "trusted.org" }
        assertTrue(trusted.isDomainBoosted)
        assertEquals(1.35, trusted.breakdown.domainBoostMultiplier, 0.01)

        val newestFirst = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            sortOrder = SortOrder.FRESHNESS
        )
        assertEquals("trusted.org", newestFirst.first().rootDomain)
        assertEquals(2026, newestFirst.first().publishedYear)
    }
}
