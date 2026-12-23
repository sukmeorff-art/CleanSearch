package com.example

import com.example.search.data.network.DirectUrlDetector
import com.example.search.data.network.DirectUrlSearchEngine
import com.example.search.data.network.SearxClient
import com.example.search.data.network.UniversalDocumentParser
import com.example.search.engine.SafeSearchLevel
import com.example.search.engine.SearchLanguage
import com.example.search.engine.SearchMode
import com.example.search.engine.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnyUrlSearchTest {

    @Test
    fun directUrlDetector_recognizesFullBareLocalAndInPageQueries() {
        val full = DirectUrlDetector.detect("https://en.wikipedia.org/wiki/Okapi_BM25")
        assertNotNull(full)
        assertEquals("https://en.wikipedia.org/wiki/Okapi_BM25", full!!.normalizedUrl)
        assertEquals("en.wikipedia.org", full.displayHost)
        assertEquals("", full.inPageQuery)

        val bareWithInPage = DirectUrlDetector.detect("arxiv.org/abs/2402.08912 reciprocal fusion")
        assertNotNull(bareWithInPage)
        assertEquals("https://arxiv.org/abs/2402.08912", bareWithInPage!!.normalizedUrl)
        assertEquals("arxiv.org", bareWithInPage.displayHost)
        assertEquals("reciprocal fusion", bareWithInPage.inPageQuery)

        val local = DirectUrlDetector.detect("localhost:8080/docs")
        assertNotNull(local)
        assertEquals("http://localhost:8080/docs", local!!.normalizedUrl)
        assertEquals("localhost", local.displayHost)

        val ipv4 = DirectUrlDetector.detect("192.168.1.50:8080/search")
        assertNotNull(ipv4)
        assertEquals("http://192.168.1.50:8080/search", ipv4!!.normalizedUrl)
    }

    @Test
    fun directUrlDetector_ignoresOperatorsQuotesDecimalsAndPlainText() {
        assertNull(DirectUrlDetector.detect("site:arxiv.org bm25"))
        assertNull(DirectUrlDetector.detect("-site:pinterest.com design"))
        assertNull(DirectUrlDetector.detect("filetype:pdf attention"))
        assertNull(DirectUrlDetector.detect("intitle:bm25 ranking"))
        assertNull(DirectUrlDetector.detect("\"https://example.com\" exact phrase"))
        assertNull(DirectUrlDetector.detect("3.14 pi approximation"))
        assertNull(DirectUrlDetector.detect("2.0 release notes"))
        assertNull(DirectUrlDetector.detect("hybrid ranking algorithms"))
        assertNull(DirectUrlDetector.detect("javascript:alert(1)"))
    }

    @Test
    fun searxClient_buildsCustomTemplateQueryAndStandardSearxUrls() {
        val client = SearxClient()

        assertTrue(client.isCustomSearchEndpoint("https://html.duckduckgo.com/html/?q={query}"))
        assertTrue(client.isCustomSearchEndpoint("https://example.org/search?s=%s"))
        assertTrue(client.isCustomSearchEndpoint("https://hn.algolia.com/api/v1/search?query="))
        assertFalse(client.isCustomSearchEndpoint("http://127.0.0.1:8080"))

        val ddgUrl = client.buildSearchRequestUrl(
            rawBase = "https://html.duckduckgo.com/html/?q={query}&p={page}",
            query = "okapi bm25",
            mode = SearchMode.WEB,
            timeRange = TimeRange.ANY,
            language = SearchLanguage.AUTO,
            safeSearch = SafeSearchLevel.OFF,
            page = 2
        )
        assertNotNull(ddgUrl)
        assertEquals("https://html.duckduckgo.com/html/?q=okapi+bm25&p=2", ddgUrl.toString())

        val percentSUrl = client.buildSearchRequestUrl(
            rawBase = "https://example.org/find?term=%s",
            query = "rank fusion",
            mode = SearchMode.WEB,
            timeRange = TimeRange.ANY,
            language = SearchLanguage.AUTO,
            safeSearch = SafeSearchLevel.OFF,
            page = 1
        )
        assertNotNull(percentSUrl)
        assertEquals("https://example.org/find?term=rank+fusion", percentSUrl.toString())

        val querySuffixUrl = client.buildSearchRequestUrl(
            rawBase = "https://hn.algolia.com/api/v1/search?query=",
            query = "kotlin",
            mode = SearchMode.WEB,
            timeRange = TimeRange.ANY,
            language = SearchLanguage.AUTO,
            safeSearch = SafeSearchLevel.OFF,
            page = 1
        )
        assertNotNull(querySuffixUrl)
        assertEquals("https://hn.algolia.com/api/v1/search?query=kotlin", querySuffixUrl.toString())

        val searxUrl = client.buildSearchRequestUrl(
            rawBase = "http://127.0.0.1:8080",
            query = "bm25f",
            mode = SearchMode.WEB,
            timeRange = TimeRange.MONTH,
            language = SearchLanguage.EN,
            safeSearch = SafeSearchLevel.MODERATE,
            page = 3
        )
        assertNotNull(searxUrl)
        assertEquals("/search", searxUrl!!.encodedPath)
        assertEquals("json", searxUrl.queryParameter("format"))
        assertEquals("bm25f", searxUrl.queryParameter("q"))
        assertEquals("month", searxUrl.queryParameter("time_range"))
        assertEquals("en", searxUrl.queryParameter("language"))
        assertEquals("3", searxUrl.queryParameter("pageno"))
    }

    @Test
    fun universalDocumentParser_extractsHtmlLinksUnwrapsDdgAndFiltersChrome() {
        val sampleHtml = """
            <html>
              <body>
                <nav><a href="/home">Home</a><a href="/privacy">Privacy Policy</a></nav>
                <div class="result">
                  <a href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fen.wikipedia.org%2Fwiki%2FOkapi_BM25">Okapi BM25 Ranking Formula</a>
                  <p>Probabilistic relevance framework used in modern search engines.</p>
                </div>
                <div class="result">
                  <a href="/papers/rrf-2009.pdf">Reciprocal Rank Fusion Paper</a>
                  <p>Combining rankings from multiple retrieval systems cleanly.</p>
                </div>
              </body>
            </html>
        """.trimIndent()

        val links = UniversalDocumentParser.extractHtmlLinksAsResults(
            html = sampleHtml,
            baseUrl = "https://html.duckduckgo.com/html/?q=bm25",
            engineName = "ddg-html"
        )

        assertEquals(2, links.size)
        assertEquals("https://en.wikipedia.org/wiki/Okapi_BM25", links[0].url)
        assertEquals("Okapi BM25 Ranking Formula", links[0].title)
        assertEquals("https://html.duckduckgo.com/papers/rrf-2009.pdf", links[1].url)
        assertTrue(links.none { it.title.equals("Home", ignoreCase = true) || it.title.equals("Privacy Policy", ignoreCase = true) })
    }

    @Test
    fun universalDocumentParser_parsesRssAndAtomFeeds() {
        val rssXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <item>
                  <title><![CDATA[BM25F Field Weighting Guide]]></title>
                  <link>https://ir.example.org/bm25f-guide</link>
                  <description>Deep dive into field-weighted term frequency saturation.</description>
                  <pubDate>2025-11-10</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val rssResults = UniversalDocumentParser.parseRssOrAtom(rssXml, "https://ir.example.org/feed.xml")
        assertEquals(1, rssResults.size)
        assertEquals("BM25F Field Weighting Guide", rssResults[0].title)
        assertEquals("https://ir.example.org/bm25f-guide", rssResults[0].url)
        assertEquals("2025-11-10", rssResults[0].publishedDate)

        val atomXml = """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <title>LexRank Extractive Summarization</title>
                <link href="/articles/lexrank" />
                <summary>Graph centrality based sentence ranking over cosine similarity matrices.</summary>
                <updated>2026-01-15T10:00:00Z</updated>
              </entry>
            </feed>
        """.trimIndent()

        val atomResults = UniversalDocumentParser.parseRssOrAtom(atomXml, "https://nlp.example.org/atom.xml")
        assertEquals(1, atomResults.size)
        assertEquals("https://nlp.example.org/articles/lexrank", atomResults[0].url)
        assertEquals("LexRank Extractive Summarization", atomResults[0].title)
    }

    @Test
    fun directUrlSearchEngine_synthesizesHtmlPageInPageSectionsAndLinks() {
        val html = """
            <!doctype html>
            <html>
              <head>
                <title>Okapi BM25 Deep Dive</title>
                <meta name="description" content="Complete mathematical analysis of BM25 saturation and length normalization." />
              </head>
              <body>
                <article>
                  <h1>Okapi BM25 Deep Dive</h1>
                  <p>Okapi BM25 is a probabilistic ranking function widely used by search engines to estimate the relevance of documents to a search query.</p>
                  <h2>Term Frequency Saturation</h2>
                  <p>Unlike raw TF-IDF, BM25 introduces a saturation parameter k1 so repeated query occurrences exhibit diminishing returns rather than unbounded score growth.</p>
                  <h2>Document Length Normalization</h2>
                  <p>The parameter b controls document length normalization relative to the average document length across the corpus, preventing long pages from dominating rankings.</p>
                  <p>Explore further reading on <a href="https://arxiv.org/abs/2402.08912">Reciprocal Rank Fusion Experiments</a> and <a href="/wiki/TF-IDF">TF-IDF Weighting Overview</a>.</p>
                </article>
              </body>
            </html>
        """.trimIndent()

        val engine = DirectUrlSearchEngine()
        val response = engine.parseAnyBodyToResults(
            body = html,
            contentType = "text/html; charset=utf-8",
            finalUrl = "https://en.wikipedia.org/wiki/Okapi_BM25",
            queryTerms = listOf("saturation", "normalization")
        )

        assertNotNull(response.pageExtraction)
        assertEquals("Okapi BM25 Deep Dive", response.pageExtraction!!.metadata.title)

        val results = response.searxResponse.results
        assertTrue("Expected primary page + in-page hits + discovered links", results.size >= 4)
        assertEquals("https://en.wikipedia.org/wiki/Okapi_BM25", results.first().url)
        assertTrue(results.any { "in-page" in it.engines && it.url.contains("#section-") })
        assertTrue(results.any { it.url == "https://arxiv.org/abs/2402.08912" })
        assertTrue(results.any { it.url == "https://en.wikipedia.org/wiki/TF-IDF" })
    }
}
