package com.example

import com.example.search.data.network.WebAssetExtractor
import com.example.search.engine.FileCatalog
import com.example.search.engine.FileCategory
import com.example.search.engine.FileLinkItem
import com.example.search.engine.FileSortOrder
import com.example.search.engine.HybridRanker
import com.example.search.engine.QueryParser
import com.example.search.engine.RankingConfig
import com.example.search.engine.RawSearchResult
import com.example.search.engine.SearchMode
import com.example.search.engine.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileCatalogTest {

    @Test
    fun detectExtensionAndCategorizeWebAndBinaryAssets() {
        assertEquals("js", FileCatalog.detectExtensionFromUrl("https://cdn.example.com/app.bundle.js?v=123"))
        assertEquals("css", FileCatalog.detectExtensionFromUrl("https://example.com/styles/main.css#top"))
        assertEquals("html", FileCatalog.detectExtensionFromUrl("https://example.com/docs/index.html"))
        assertEquals("woff2", FileCatalog.detectExtensionFromUrl("https://example.com/fonts/inter.woff2"))
        assertEquals("zip", FileCatalog.detectExtensionFromUrl("https://example.com/releases/app.zip"))
        assertEquals("pdf", FileCatalog.detectExtensionFromUrl("https://arxiv.org/pdf/2402.08912.pdf"))
        assertNull(FileCatalog.detectExtensionFromUrl("https://example.com/articles/no-extension"))

        assertEquals(FileCategory.SCRIPT_JS, FileCatalog.categorize("ts"))
        assertEquals(FileCategory.SCRIPT_JS, FileCatalog.categorize("mjs"))
        assertEquals(FileCategory.STYLE_CSS, FileCatalog.categorize("css"))
        assertEquals(FileCategory.WEB_HTML, FileCatalog.categorize("html"))
        assertEquals(FileCategory.DATA_CONFIG, FileCatalog.categorize("json"))
        assertEquals(FileCategory.DOCUMENT, FileCatalog.categorize("pdf"))
        assertEquals(FileCategory.MEDIA, FileCatalog.categorize("webp"))
        assertEquals(FileCategory.MEDIA, FileCatalog.categorize("woff2"))
        assertEquals(FileCategory.ARCHIVE, FileCatalog.categorize("zip"))
    }

    @Test
    fun webAssetExtractorDiscoversHtmlJsCssMediaFontsImportsAndAllLinks() {
        val html = """
            <!doctype html>
            <html>
            <head>
              <link rel="stylesheet" href="/assets/site.css">
              <link rel="preload" as="font" href="https://cdn.example.org/fonts/inter.woff2" type="font/woff2">
              <link rel="manifest" href="/manifest.webmanifest">
              <script src="/assets/app.js"></script>
              <style>
                @import url("/assets/theme.css");
                .hero { background: url('/images/bg.webp'); }
              </style>
            </head>
            <body>
              <img src="/images/logo.png" srcset="/images/logo@2x.png 2x" alt="Logo">
              <a href="/docs/guide.html">Guide</a>
              <a href="/papers/report.pdf">Download PDF</a>
              <a href="/downloads/source.zip">Download Source</a>
              <a href="javascript:void(0)">Ignore JS</a>
              <a href="data:text/plain;base64,abc">Ignore Data</a>
            </body>
            </html>
        """.trimIndent()

        val assets = WebAssetExtractor.extractAllLinksAndAssets(html, "https://example.org/index.html")
        val urls = assets.map { it.url }.toSet()

        assertTrue("Expected current page HTML", "https://example.org/index.html" in urls)
        assertTrue("Expected JS asset", "https://example.org/assets/app.js" in urls)
        assertTrue("Expected CSS asset", "https://example.org/assets/site.css" in urls)
        assertTrue("Expected CSS @import", "https://example.org/assets/theme.css" in urls)
        assertTrue("Expected CSS url() image", "https://example.org/images/bg.webp" in urls)
        assertTrue("Expected font asset", "https://cdn.example.org/fonts/inter.woff2" in urls)
        assertTrue("Expected manifest asset", "https://example.org/manifest.webmanifest" in urls)
        assertTrue("Expected img src", "https://example.org/images/logo.png" in urls)
        assertTrue("Expected img srcset", "https://example.org/images/logo@2x.png" in urls)
        assertTrue("Expected linked HTML", "https://example.org/docs/guide.html" in urls)
        assertTrue("Expected linked PDF", "https://example.org/papers/report.pdf" in urls)
        assertTrue("Expected linked ZIP", "https://example.org/downloads/source.zip" in urls)
        assertTrue("Should ignore javascript: links", assets.none { it.url.startsWith("javascript:") })
        assertTrue("Should ignore data: links", assets.none { it.url.startsWith("data:") })

        val jsItem = assets.firstOrNull { it.url.endsWith("/app.js") }
        assertNotNull(jsItem)
        assertEquals(FileCategory.SCRIPT_JS, jsItem?.category)
        assertEquals("script", jsItem?.sourceTag)
    }

    @Test
    fun fileCatalogSortAndCsvExportWorkProperly() {
        val items = listOf(
            FileLinkItem("https://zeta.org/archive.zip", "archive.zip", "zip", FileCategory.ARCHIVE, "a", "Zip", "zeta.org", 0),
            FileLinkItem("https://alpha.org/style.css", "style.css", "css", FileCategory.STYLE_CSS, "stylesheet", "CSS", "alpha.org", 1),
            FileLinkItem("https://beta.org/app.js", "app.js", "js", FileCategory.SCRIPT_JS, "script", "JS", "beta.org", 2),
            FileLinkItem("https://gamma.org/index.html", "index.html", "html", FileCategory.WEB_HTML, "page-html", "Home", "gamma.org", 3)
        )

        val byCat = FileCatalog.sortItems(items, FileSortOrder.CATEGORY)
        assertEquals(listOf("html", "js", "css", "zip"), byCat.map { it.extension })

        val byExt = FileCatalog.sortItems(items, FileSortOrder.EXTENSION)
        assertEquals(listOf("css", "html", "js", "zip"), byExt.map { it.extension })

        val byDomain = FileCatalog.sortItems(items, FileSortOrder.DOMAIN)
        assertEquals(listOf("alpha.org", "beta.org", "gamma.org", "zeta.org"), byDomain.map { it.domain })

        val csv = FileCatalog.toCsv(byExt)
        assertTrue(csv.startsWith("filename,extension,category,source_tag,domain,anchor_text,url"))
        assertTrue(csv.contains("\"app.js\",\"js\",\"JS/TS\",\"script\",\"beta.org\""))
    }

    @Test
    fun hybridRankerSupportsFiletypeAndDomainSorting() {
        val raw = listOf(
            RawSearchResult("Archive Bundle", "https://zeta.org/data.zip", "search archive bundle", listOf("google"), mapOf("google" to 1)),
            RawSearchResult("App Script", "https://beta.org/main.js", "search app script", listOf("google"), mapOf("google" to 2)),
            RawSearchResult("Theme Sheet", "https://alpha.org/theme.css", "search theme sheet", listOf("google"), mapOf("google" to 3)),
            RawSearchResult("Guide Page", "https://gamma.org/index.html", "search guide page", listOf("google"), mapOf("google" to 4))
        )
        val parsed = QueryParser.parse("search")

        val byFiletype = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            sortOrder = SortOrder.FILETYPE
        )
        assertEquals(listOf("html", "js", "css", "zip"), byFiletype.map { it.fileExtension })

        val byDomain = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingConfig(),
            sortOrder = SortOrder.DOMAIN
        )
        assertEquals(listOf("alpha.org", "beta.org", "gamma.org", "zeta.org"), byDomain.map { it.rootDomain })
    }
}
