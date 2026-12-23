package com.example

import com.example.search.engine.HybridRanker
import com.example.search.engine.NoiseShield
import com.example.search.engine.NoiseShieldMode
import com.example.search.engine.NoiseSignalKind
import com.example.search.engine.QueryParser
import com.example.search.engine.RankingConfig
import com.example.search.engine.RawSearchResult
import com.example.search.engine.SearchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseShieldAndOperatorsTest {

    @Test
    fun parsesAdvancedWebAndDarknetOperators() {
        val parsed = QueryParser.parse(
            """bm25 AROUND(4) ranking -intitle:"top 10" -inurl:sponsored -tld:shop (net:academic OR net:edu) onion:v3 source:primary filetype:pdf mime:pdf index:marginalia"""
        )

        assertTrue(parsed.hasAnyOperators)
        assertEquals(listOf("top 10"), parsed.excludeTitleTerms)
        assertEquals(listOf("sponsored"), parsed.excludeUrlTerms)
        assertEquals(listOf("shop"), parsed.excludeTlds)
        assertEquals(listOf("onion"), parsed.networkScopes)
        assertEquals("v3", parsed.onionVersionFilter)
        assertTrue(parsed.primarySourceOnly)
        assertEquals(listOf("pdf"), parsed.fileTypes)
        assertEquals(listOf("pdf"), parsed.mimeFilters)
        assertEquals(listOf("marginalia"), parsed.indexHints)
        assertEquals(1, parsed.proximityClauses.size)
        assertEquals("bm25", parsed.proximityClauses.first().termA)
        assertEquals("ranking", parsed.proximityClauses.first().termB)
        assertEquals(4, parsed.proximityClauses.first().maxDistance)
        assertEquals(1, parsed.orGroups.size)
        assertEquals(listOf("net:academic", "net:edu"), parsed.orGroups.first())

        val removed = QueryParser.removeToken("bm25 net:onion onion:v3 -coupon", "onion:v3")
        assertEquals("bm25 net:onion -coupon", removed)
    }

    @Test
    fun classifiesOnionVersionsAndNetworkScopes() {
        val v3Host = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwx.onion"
        val v2Host = "abcdefghijkl2345.onion"

        assertEquals("v3", NoiseShield.classifyOnionVersion(v3Host))
        assertEquals("v2", NoiseShield.classifyOnionVersion(v2Host))
        assertEquals("onion", NoiseShield.classifyNetworkScope("http://$v3Host/index.html", v3Host, v3Host))
        assertEquals("i2p", NoiseShield.classifyNetworkScope("http://search.i2p/", "search.i2p", "search.i2p"))
        assertEquals("ipfs", NoiseShield.classifyNetworkScope("https://ipfs.io/ipfs/QmTest", "ipfs.io", "ipfs.io"))
        assertEquals("gov", NoiseShield.classifyNetworkScope("https://www.nist.gov/trec", "nist.gov", "nist.gov"))
        assertEquals("edu", NoiseShield.classifyNetworkScope("https://cs.stanford.edu/ir", "cs.stanford.edu", "stanford.edu"))
        assertEquals("academic", NoiseShield.classifyNetworkScope("https://arxiv.org/abs/2402.08912", "arxiv.org", "arxiv.org"))
        assertEquals("clearnet", NoiseShield.classifyNetworkScope("https://example.org/post", "example.org", "example.org"))
    }

    @Test
    fun noiseShieldDetectsSponsoredFarmsAndDeadOnionV2() {
        val ad = NoiseShield.assess(
            url = "https://track.example.com/sponsored/click?gclid=abc&aff_id=42&utm_source=ads&utm_campaign=x",
            host = "track.example.com",
            rootDomain = "example.com",
            title = "[Ad] Top 10 Best Search Engines — Buy Now",
            snippet = "Sponsored post. We may earn a commission from affiliate links."
        )
        assertTrue(ad.isHardSponsored)
        assertTrue(NoiseShield.shouldDrop(ad, NoiseShieldMode.STRIP_SPONSORED))
        assertFalse(NoiseShield.shouldDrop(ad, NoiseShieldMode.OFF))

        val farm = NoiseShield.assess(
            url = "https://retailmenot.com/view/coupon-deals",
            host = "retailmenot.com",
            rootDomain = "retailmenot.com",
            title = "Top 15 Best Deals — Coupon Code",
            snippet = "Promo codes and discounts."
        )
        assertTrue(farm.isLowSignalSpam)
        assertTrue(NoiseSignalKind.CONTENT_FARM in farm.signals)
        assertTrue(NoiseShield.shouldDrop(farm, NoiseShieldMode.STRICT_SIGNAL))

        val deadV2 = NoiseShield.assess(
            url = "http://abcdefghijkl2345.onion/mirror",
            host = "abcdefghijkl2345.onion",
            rootDomain = "abcdefghijkl2345.onion",
            title = "Legacy Mirror",
            snippet = "Old address"
        )
        assertTrue(NoiseSignalKind.DEAD_ONION_V2 in deadV2.signals)
        assertTrue(NoiseShield.shouldDrop(deadV2, NoiseShieldMode.STRICT_SIGNAL))
    }

    @Test
    fun hybridRankerEnforcesNoiseShieldAndAdvancedOperators() {
        val v3Host = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwx.onion"
        val v2Host = "abcdefghijkl2345.onion"

        val corpus = listOf(
            RawSearchResult(
                title = "BM25F Search Ranking Specification",
                url = "https://arxiv.org/pdf/2601.00001.pdf",
                content = "BM25F lexical ranking improves precision over baseline retrieval.",
                engines = listOf("brave"),
                engineRanks = mapOf("brave" to 1),
                publishedDate = "2026-01-10"
            ),
            RawSearchResult(
                title = "[Ad] Top 10 Best Ranking Tools",
                url = "https://ads.example.com/sponsored/offer?gclid=123",
                content = "Sponsored post with affiliate links about ranking.",
                engines = listOf("google"),
                engineRanks = mapOf("google" to 1),
                publishedDate = "2026-02-01"
            ),
            RawSearchResult(
                title = "Top 10 Best Search Coupon Deals",
                url = "https://retailmenot.com/view/search-coupon",
                content = "Coupon code and deals.",
                engines = listOf("bing"),
                engineRanks = mapOf("bing" to 3),
                publishedDate = "2026-02-02"
            ),
            RawSearchResult(
                title = "BM25F Mirror Index",
                url = "http://$v3Host/bm25f-ranking",
                content = "BM25F ranking research index mirror.",
                engines = listOf("ahmia"),
                engineRanks = mapOf("ahmia" to 1),
                publishedDate = "2026-03-01"
            ),
            RawSearchResult(
                title = "Deprecated v2 Mirror",
                url = "http://$v2Host/old",
                content = "BM25F ranking old node.",
                engines = listOf("ahmia"),
                engineRanks = mapOf("ahmia" to 2),
                publishedDate = "2021-01-01"
            )
        )

        val offRanked = HybridRanker.rank(
            rawResults = corpus,
            parsedQuery = QueryParser.parse("bm25f ranking"),
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            noiseShieldMode = NoiseShieldMode.OFF
        )
        assertEquals(5, offRanked.size)

        val noAdsRanked = HybridRanker.rank(
            rawResults = corpus,
            parsedQuery = QueryParser.parse("bm25f ranking"),
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            noiseShieldMode = NoiseShieldMode.STRIP_SPONSORED
        )
        assertEquals(4, noAdsRanked.size)

        val strictRanked = HybridRanker.rank(
            rawResults = corpus,
            parsedQuery = QueryParser.parse("bm25f ranking"),
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            noiseShieldMode = NoiseShieldMode.STRICT_SIGNAL
        )
        assertEquals(2, strictRanked.size)
        assertTrue(strictRanked.all { it.noiseSignals.isEmpty() })

        val onionV3Only = HybridRanker.rank(
            rawResults = corpus,
            parsedQuery = QueryParser.parse("bm25f onion:v3"),
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            noiseShieldMode = NoiseShieldMode.STRIP_SPONSORED
        )
        assertEquals(1, onionV3Only.size)
        assertEquals("v3", onionV3Only.first().onionVersion)
        assertEquals("onion", onionV3Only.first().networkScope)

        val proxFiltered = HybridRanker.rank(
            rawResults = corpus,
            parsedQuery = QueryParser.parse("bm25f AROUND(2) ranking"),
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            noiseShieldMode = NoiseShieldMode.OFF
        )
        assertTrue(proxFiltered.any { it.rootDomain == "arxiv.org" })
    }
}
