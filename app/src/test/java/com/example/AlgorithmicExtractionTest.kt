package com.example

import com.example.search.data.network.DemoDataset
import com.example.search.engine.HybridRanker
import com.example.search.engine.QueryParser
import com.example.search.engine.RankingConfig
import com.example.search.engine.SearchMode
import com.example.search.extraction.AlgorithmicExtractors
import com.example.search.extraction.CorpusExtractionEngine
import com.example.search.extraction.EntityKind
import com.example.search.extraction.HtmlReadabilityExtractor
import com.example.search.extraction.RelationTripleExtractor
import com.example.search.extraction.TextQualityAnalyzer
import com.example.search.extraction.YakeAndConsensusExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlgorithmicExtractionTest {

    @Test
    fun textRankRakeYakeAndConsensus_agreeOnCoreKeyphrases() {
        val docs = listOf(
            "Reciprocal rank fusion combines lexical BM25F scores with per-engine rank positions.",
            "Hybrid search pipelines pair BM25F field weighting with reciprocal rank fusion and MMR diversity.",
            "Evaluating reciprocal rank fusion against Condorcet voting in metasearch engines."
        )

        val textRank = AlgorithmicExtractors.extractTextRankKeyphrases(docs, maxPhrases = 6)
        val rake = AlgorithmicExtractors.extractRakeKeyphrases(docs, maxPhrases = 6)
        val yake = YakeAndConsensusExtractor.extractYakeKeyphrases(docs, maxPhrases = 6)
        val consensus = YakeAndConsensusExtractor.fuseConsensusKeyphrases(textRank, rake, yake, maxPhrases = 6)

        assertTrue("TextRank should extract phrases", textRank.isNotEmpty())
        assertTrue("RAKE should extract phrases", rake.isNotEmpty())
        assertTrue("YAKE should extract phrases", yake.isNotEmpty())
        assertTrue("Consensus should fuse algorithms", consensus.isNotEmpty())
        assertTrue(
            "At least one consensus phrase should have multi-algorithm agreement",
            consensus.any { it.agreedAlgorithms.size >= 2 }
        )
    }

    @Test
    fun relationTripleExtractor_extractsStructuredSvoFacts() {
        val tagged = listOf(
            Triple(
                "Reciprocal Rank Fusion outperforms Condorcet voting across heterogeneous search engines. " +
                    "CleanSearch combines BM25F lexical scoring with MMR domain diversity.",
                1,
                "arxiv.org"
            )
        )
        val triples = RelationTripleExtractor.extractTriples(tagged, maxTriples = 5)
        assertTrue("Expected at least 2 SVO triples, got ${triples.size}", triples.size >= 2)
        assertTrue(triples.any { it.predicate.contains("outperform") && it.subject.contains("Reciprocal", ignoreCase = true) })
        assertTrue(triples.any { it.predicate.contains("combine") && it.obj.contains("BM25F", ignoreCase = true) })
    }

    @Test
    fun rm3Expansion_excludesExistingQueryTermsAndProposesRelevantExpansions() {
        val topDocs = listOf(
            "BM25F field weighting improves reciprocal rank fusion and shingle deduplication." to 4.5,
            "Reciprocal rank fusion and shingle deduplication reduce syndicated mirror spam." to 3.8
        )
        val expansions = AlgorithmicExtractors.extractRm3ExpansionTerms(
            topDocuments = topDocs,
            existingQueryTerms = listOf("bm25f"),
            maxTerms = 5
        )

        assertTrue(expansions.isNotEmpty())
        assertTrue("RM3 should not repeat existing query term bm25f", expansions.none { it.phrase.equals("bm25f", true) })
        assertTrue(
            "RM3 should surface shared high-weight expansion terms",
            expansions.any { it.phrase in setOf("reciprocal", "fusion", "shingle", "deduplication", "rank") }
        )
    }

    @Test
    fun entityExtractor_identifiesArxivDoiRfcCveMetricsAndAcronyms() {
        val text = "See arXiv:2402.08912 and DOI 10.1145/1571941.1572114 alongside RFC 9110 and CVE-2026-12345. " +
            "RRF uses k=60 with 94.5% recall and 12ms latency on BM25F."

        val entities = AlgorithmicExtractors.extractEntities(listOf(text), maxEntities = 15)
        val kinds = entities.map { it.kind }.toSet()

        assertTrue(EntityKind.ARXIV in kinds)
        assertTrue(EntityKind.DOI in kinds)
        assertTrue(EntityKind.RFC in kinds)
        assertTrue(EntityKind.CVE in kinds)
        assertTrue(EntityKind.METRIC in kinds)
        assertTrue(EntityKind.ACRONYM in kinds)
    }

    @Test
    fun htmlReadabilityExtractor_parsesJsonLdTablesCodeBlocksCitationsAndStripsBoilerplate() {
        val html = """
            <html>
              <head>
                <title>Fallback Title</title>
                <script type="application/ld+json">
                  {
                    "@context": "https://schema.org",
                    "@type": "ScholarlyArticle",
                    "headline": "Deep Dive into Hybrid Search Ranking",
                    "author": {"@type": "Person", "name": "Dr. Elena Vance"},
                    "publisher": {"@type": "Organization", "name": "IR Observatory"},
                    "datePublished": "2026-04-12",
                    "keywords": ["BM25F", "Reciprocal Rank Fusion", "MMR"]
                  }
                </script>
                <style>.nav { display: flex; }</style>
                <script>console.log("tracking script");</script>
              </head>
              <body>
                <nav><a href="/home">Home</a> <a href="/about">About</a></nav>
                <main>
                  <h1>Hybrid Search Ranking Architecture</h1>
                  <h2>BM25F and Reciprocal Rank Fusion</h2>
                  <p>Modern private metasearch engines combine BM25F field-weighted lexical scoring with Reciprocal Rank Fusion across heterogeneous upstream search indices.</p>
                  <p>CleanSearch prevents single-domain flooding by applying greedy MMR domain diversity re-ranking as documented in <a href="https://arxiv.org/abs/2402.08912">arXiv Hybrid Benchmark</a>.</p>
                  <table>
                    <tr><th>Algorithm</th><th>nDCG@10</th><th>Latency</th></tr>
                    <tr><td>BM25F</td><td>0.742</td><td>1.8ms</td></tr>
                    <tr><td>BM25F + RRF + MMR</td><td>0.831</td><td>2.4ms</td></tr>
                  </table>
                  <pre><code class="language-kotlin">val rrf = ranks.values.sumOf { 1.0 / (60.0 + it) }</code></pre>
                  <p><a href="/a">Link One</a> <a href="/b">Link Two</a> <a href="/c">Link Three</a> <a href="/d">Link Four</a></p>
                </main>
                <footer>Copyright 2026 Example Corp Privacy Terms</footer>
              </body>
            </html>
        """.trimIndent()

        val extracted = HtmlReadabilityExtractor.extractFromHtml(
            html = html,
            sourceUrl = "https://ir-research.org/hybrid-ranking",
            fallbackTitle = "Fallback",
            queryTerms = listOf("bm25f", "hybrid", "ranking")
        )

        assertEquals("Deep Dive into Hybrid Search Ranking", extracted.metadata.title)
        assertEquals("Dr. Elena Vance", extracted.metadata.author)
        assertEquals("ScholarlyArticle", extracted.metadata.schemaType)
        assertEquals("IR Observatory", extracted.metadata.publisher)
        assertEquals(3, extracted.metadata.jsonLdKeywords.size)
        assertEquals(2, extracted.headings.size)
        assertEquals(1, extracted.tables.size)
        assertEquals(listOf("Algorithm", "nDCG@10", "Latency"), extracted.tables.first().headers)
        assertEquals(2, extracted.tables.first().rows.size)
        assertEquals(1, extracted.codeBlocks.size)
        assertEquals("kotlin", extracted.codeBlocks.first().languageHint)
        assertTrue(extracted.outboundCitations.any { it.rootDomain == "arxiv.org" })
        assertTrue(extracted.knowledgeTriples.isNotEmpty())
        assertFalse("Script content must be stripped", extracted.cleanParagraphs.any { it.contains("tracking script") })
        assertFalse("High link-density block must be stripped", extracted.cleanParagraphs.any { it.contains("Link Four") })
    }

    @Test
    fun corpusExtractionEngine_producesFullExtractionAndMarkdownBrief() {
        val raw = DemoDataset.sampleResults(SearchMode.WEB)
        val parsed = QueryParser.parse(DemoDataset.DEFAULT_DEMO_QUERY)
        val ranked = HybridRanker.rank(raw, parsed, SearchMode.WEB, emptySet(), RankingConfig())

        val corpus = CorpusExtractionEngine.analyze(ranked, parsed)
        val brief = CorpusExtractionEngine.buildResearchBriefMarkdown(DemoDataset.DEFAULT_DEMO_QUERY, ranked, corpus)

        assertTrue(corpus.summarySentences.isNotEmpty())
        assertTrue(corpus.consensusKeyphrases.isNotEmpty())
        assertTrue(corpus.yakeKeyphrases.isNotEmpty())
        assertTrue(corpus.knowledgeTriples.isNotEmpty())
        assertTrue(corpus.qualityMetrics != null)
        assertEquals("Academic / Research", TextQualityAnalyzer.classifySource(listOf("arxiv.org")))
        assertTrue(brief.contains("# CleanSearch Algorithmic Research Brief"))
        assertTrue(brief.contains("## Extracted Knowledge Triples"))
    }

    @Test
    fun crossDocSynthesizer_extractsCorroboratedClaimsAndMetricMatrix() {
        val raw = listOf(
            com.example.search.engine.RawSearchResult(
                title = "BM25F + RRF Benchmarks",
                url = "https://arxiv.org/abs/2601.00001",
                content = "Reciprocal Rank Fusion with k=60 consistently outperforms individual engines by 14.2% nDCG while keeping latency under 4ms.",
                engines = listOf("brave"),
                engineRanks = mapOf("brave" to 1)
            ),
            com.example.search.engine.RawSearchResult(
                title = "Production Metasearch Evaluation",
                url = "https://engineering.searchlab.io/rrf-eval",
                content = "Using Reciprocal Rank Fusion with k=60 outperforms single search engines and achieves 12.8% higher recall at 6ms latency.",
                engines = listOf("duckduckgo"),
                engineRanks = mapOf("duckduckgo" to 1)
            )
        )
        val parsed = QueryParser.parse("reciprocal rank fusion")
        val ranked = HybridRanker.rank(raw, parsed, SearchMode.WEB, emptySet(), RankingConfig())
        val corpus = CorpusExtractionEngine.analyze(ranked, parsed)

        assertTrue(
            "Expected corroborated claim across arxiv.org and searchlab.io",
            corpus.corroboratedClaims.any { it.supportingDomains.size >= 2 }
        )
        assertTrue(
            "Expected quantitative metrics extracted (k=60, %, ms)",
            corpus.metricComparisons.size >= 3
        )
        val brief = CorpusExtractionEngine.buildResearchBriefMarkdown("reciprocal rank fusion", ranked, corpus)
        assertTrue(brief.contains("## Cross-Domain Corroborated Claims"))
        assertTrue(brief.contains("## Quantitative Metrics Across Sources"))
    }
}
