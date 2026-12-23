package com.example

import com.example.search.data.network.DirectUrlSearchEngine
import com.example.search.engine.DoubleMetaphoneLite
import com.example.search.engine.HybridRanker
import com.example.search.engine.QueryParser
import com.example.search.engine.TextAnalysis
import com.example.search.engine.RankingConfig
import com.example.search.engine.RankingPreset
import com.example.search.engine.RawSearchResult
import com.example.search.engine.SearchMode
import com.example.search.engine.SortOrder
import com.example.search.engine.Trec7AdvancedEngines
import com.example.search.engine.Trec7RetrievalModels
import com.example.search.extraction.CorpusExtractionEngine
import com.example.search.extraction.Trec7ExtractionAlgorithms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Trec7AlgorithmsTest {

    @Test
    fun bbnHmmLanguageModel_prefersDocumentsConcentratedOnQueryTerms() {
        val docs = listOf(
            listOf("okapi", "bm25", "probabilist", "rank", "bm25", "saturat"),
            listOf("cook", "recip", "pasta", "tomato", "garlic", "basil"),
            listOf("okapi", "zoo", "animal", "habitat", "africa", "forest", "mammal", "nature", "wildlife")
        )
        val scores = Trec7RetrievalModels.computeHmmLanguageModelScores(listOf("okapi", "bm25"), docs)
        assertEquals(3, scores.size)
        assertTrue("Doc 0 should score highest under HMM LM", scores[0] > scores[2])
        assertTrue("Doc 2 should score above unrelated Doc 1", scores[2] > scores[1])
        assertEquals(0.0, scores[1], 1e-6)
    }

    @Test
    fun johnsHopkinsHybridNgram_matchesMorphologicalAndCompoundVariants() {
        val docs = listOf(
            "Information retrieval microarchitecture and multithreading benchmarks",
            "Weather forecast with sunny skies and coastal breezes"
        )
        val scores = Trec7RetrievalModels.computeHybridNgramScores("retrieving multithreaded", docs)
        assertTrue("Character n-gram score should match morphological variants", scores[0] > 0.3)
        assertTrue("Relevant morphological match should beat unrelated doc", scores[0] > scores[1] * 3.0)
    }

    @Test
    fun inqueryPivotedBeliefAndSpreadingActivationAndTwoStagePrf_boostTopicallyCohesiveDocs() {
        val docs = listOf(
            listOf("markov", "model", "retrieval", "smoothing", "dirichlet", "likelihood"),
            listOf("markov", "model", "language", "smoothing", "dirichlet", "probability"),
            listOf("smoothing", "dirichlet", "likelihood", "language", "probability", "corpus"),
            listOf("gardening", "tulips", "compost", "sunlight", "watering", "soil")
        )
        val inquery = Trec7RetrievalModels.computeInqueryPivotedScores(listOf("markov", "model"), docs)
        assertTrue(inquery[0] > inquery[3])

        val stage1 = listOf(4.2, 3.8, 0.5, 0.1)
        val twoStage = Trec7RetrievalModels.computeTwoStagePrfScores(stage1, docs, setOf("markov", "model"), topK = 2)
        assertTrue("Doc 2 shares PRF feedback terms (smoothing, dirichlet) and should be boosted", twoStage[2] > twoStage[3])

        val spreading = Trec7RetrievalModels.computeSpreadingActivationScores(stage1, docs, setOf("markov", "model"))
        assertTrue("Doc 2 should receive spreading activation from top docs", spreading[2] > spreading[3])
    }

    @Test
    fun claritCalibrationAndFeatureReduction_produceValidTelemetry() {
        val calibration = Trec7RetrievalModels.calibrateAdaptiveThreshold(listOf(9.5, 8.2, 5.1, 2.0, 0.8))
        assertEquals(5, calibration.probabilities.size)
        assertTrue(calibration.probabilities.first() > calibration.probabilities.last())
        assertTrue(calibration.highConfidenceCount >= 1)
        assertEquals("High Match", calibration.tiers.first())

        val docTokens = listOf(
            listOf("semantic", "forest", "hierarchy", "retrieval", "query"),
            listOf("semantic", "forest", "thesaurus", "expansion", "corpus"),
            listOf("adaptive", "filtering", "threshold", "calibration", "utility")
        )
        val space = Trec7RetrievalModels.normalizeInformationSpace(docTokens, listOf("semantic", "forest"), maxFeatures = 6)
        assertTrue(space.originalDimensions >= space.reducedDimensions)
        assertEquals(6, space.reducedDimensions)
        assertEquals(3, space.docNormScores.size)
    }

    @Test
    fun trec7ExtractionSuite_computesKlDivWordContribThesaurusForestShortQueryClickIrAndThumbnails() {
        val raw = listOf(
            RawSearchResult(
                title = "Hidden Markov Models and Dirichlet Smoothing in Retrieval",
                url = "https://ir.example.org/hmm-smoothing",
                content = "Hidden Markov retrieval models combine Dirichlet smoothing, statistical estimation, and query expansion for high precision.",
                engines = listOf("arxiv", "google"),
                engineRanks = mapOf("arxiv" to 1, "google" to 2)
            ),
            RawSearchResult(
                title = "Statistical Language Modeling with Dirichlet Smoothing",
                url = "https://nlp.example.edu/language-modeling",
                content = "Statistical language modeling uses Dirichlet smoothing and Kullback-Leibler divergence for automatic query expansion.",
                engines = listOf("arxiv", "duckduckgo"),
                engineRanks = mapOf("arxiv" to 2, "duckduckgo" to 1)
            ),
            RawSearchResult(
                title = "Automatic Query Expansion via Word Contribution and Thesauri",
                url = "https://research.example.com/word-contribution",
                content = "Query expansion with automatic thesauri, Dirichlet smoothing, and statistical estimation improves recall across collections.",
                engines = listOf("bing"),
                engineRanks = mapOf("bing" to 3)
            ),
            RawSearchResult(
                title = "CLARIT Adaptive Filtering Threshold Optimization",
                url = "https://clarit.example.org/adaptive-filtering",
                content = "Adaptive filtering calibrates dissemination thresholds using statistical estimation and utility curves.",
                engines = listOf("google"),
                engineRanks = mapOf("google" to 4)
            )
        )

        val parsed = QueryParser.parse("hidden markov retrieval models statistical language smoothing")
        val ranked = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = RankingPreset.TREC7_SUITE.config,
            sortOrder = SortOrder.HYBRID
        )

        assertEquals(4, ranked.size)
        assertTrue(ranked.first().breakdown.hmmLmScore > 0.0)
        assertTrue(ranked.first().breakdown.hybridNgramScore > 0.0)
        assertTrue(ranked.first().breakdown.calibratedProbability > 0.0)

        val extraction = CorpusExtractionEngine.analyze(ranked, parsed)
        val t7 = extraction.trec7Insights

        assertTrue("Expected KL-divergence terms", t7.klDivergenceTerms.isNotEmpty())
        assertTrue("Expected Word-Contribution terms", t7.wordContributionTerms.isNotEmpty())
        assertTrue("Expected automatic thesaurus entries", t7.autoThesaurus.isNotEmpty())
        assertTrue("Expected Semantic Forest trees", t7.semanticForest.isNotEmpty())
        assertNotNull("Expected MultiText short precision query for 7-term input", t7.shortPrecisionQuery)
        assertTrue("Expected ClickIR dynamic hypertext bridges", t7.clickIrLinks.isNotEmpty())
        assertEquals(4, t7.documentThumbnails.size)
        assertEquals(8, t7.documentThumbnails.values.first().segmentDensities.size)

        // Verify MultiText short query distillation directly
        val distilled = Trec7ExtractionAlgorithms.deriveShortPrecisionQuery(
            parsed.terms,
            ranked.map { com.example.search.engine.TextAnalysis.tokenize("${it.title} ${it.content}") }
        )
        assertNotNull(distilled)
        assertTrue(distilled!!.split(" ").size <= 3)

        // Verify Markdown brief includes TREC-7 telemetry
        val md = CorpusExtractionEngine.buildResearchBriefMarkdown(parsed.raw, ranked, extraction)
        assertTrue(md.contains("TREC-7 Algorithmic Lab Telemetry"))
    }

    @Test
    fun doubleMetaphoneLite_andPhoneticResilience_recoverSdrAndOcrMisspellings() {
        assertEquals(
            DoubleMetaphoneLite.encode("markov"),
            DoubleMetaphoneLite.encode("markoff")
        )
        assertEquals(
            DoubleMetaphoneLite.encode("dirichlet"),
            DoubleMetaphoneLite.encode("dirishlet")
        )

        val docs = listOf(
            listOf("hidden", "markov", "dirichlet", "smoothing", "retrieval"),
            listOf("sourdough", "baking", "yeast", "flour", "oven")
        )
        val scores = Trec7AdvancedEngines.computePhoneticResilienceScores(
            queryTerms = listOf("markoff", "dirishlet"),
            docTokensList = docs
        )
        assertEquals(2, scores.size)
        assertTrue("Phonetic resilience should recover markov/dirichlet from markoff/dirishlet", scores[0] > 1.0)
        assertEquals(0.0, scores[1], 1e-6)
    }

    @Test
    fun rocchioRelevanceFeedback_elevatesPositiveAndSemanticallyAlignedDocs() {
        val docIds = listOf("d1", "d2", "d3", "d4")
        val docTokens = listOf(
            listOf("bayes", "dirichlet", "smoothing", "markov", "probabilistic"),
            listOf("dirichlet", "smoothing", "probabilistic", "language", "posterior"),
            listOf("cooking", "pasta", "tomato", "basil", "garlic"),
            listOf("cooking", "marinara", "tomato", "olive", "kitchen")
        )
        val adjustments = Trec7AdvancedEngines.computeRocchioFeedbackAdjustments(
            docIds = docIds,
            docTokensList = docTokens,
            positiveIds = setOf("d1"),
            negativeIds = setOf("d3")
        )
        assertEquals(4, adjustments.size)
        assertTrue("Explicit positive doc d1 should receive strong positive delta", adjustments[0] > 1.5)
        assertTrue("Semantically aligned doc d2 should be boosted by positive centroid", adjustments[1] > 0.3)
        assertTrue("Explicit negative doc d3 should receive strong negative delta", adjustments[2] < -1.5)
        assertTrue("Semantically aligned negative doc d4 should be demoted", adjustments[3] < 0.0)
    }

    @Test
    fun kendallTauRankComparison_computesExactCorrelationAndRankDeltas() {
        val same = Trec7AdvancedEngines.computeRankComparison(
            currentIds = listOf("a", "b", "c", "d"),
            baselineIds = listOf("a", "b", "c", "d")
        )
        assertEquals(1.0, same.kendallTau, 1e-6)
        assertEquals(0, same.movedUpCount)
        assertEquals(0, same.movedDownCount)

        val reversed = Trec7AdvancedEngines.computeRankComparison(
            currentIds = listOf("d", "c", "b", "a"),
            baselineIds = listOf("a", "b", "c", "d")
        )
        assertEquals(-1.0, reversed.kendallTau, 1e-6)
        assertEquals(3, reversed.rankDeltas["d"])
        assertEquals(-3, reversed.rankDeltas["a"])
        assertEquals(2, reversed.movedUpCount)
        assertEquals(2, reversed.movedDownCount)
    }

    @Test
    fun hybridRankerWithComparison_integratesPhoneticRocchioAndRankDeltas() {
        val raw = listOf(
            RawSearchResult(
                title = "Gardening Tips for Spring Tulips",
                url = "https://garden.example.org/tulips",
                content = "Planting spring tulips with organic compost and sunlight.",
                engines = listOf("google", "bing"),
                engineRanks = mapOf("google" to 1, "bing" to 1)
            ),
            RawSearchResult(
                title = "Hidden Markov Models with Dirichlet Smoothing",
                url = "https://ir.example.org/markov",
                content = "Hidden Markov retrieval and Dirichlet smoothing improve probabilistic ranking.",
                engines = listOf("arxiv"),
                engineRanks = mapOf("arxiv" to 3)
            ),
            RawSearchResult(
                title = "Probabilistic Language Models and Dirichlet Posterior",
                url = "https://nlp.example.edu/dirichlet",
                content = "Probabilistic language models use Dirichlet smoothing and posterior estimation.",
                engines = listOf("arxiv"),
                engineRanks = mapOf("arxiv" to 4)
            )
        )
        val parsed = QueryParser.parse("markoff dirishlet")
        val config = RankingConfig(enablePhoneticMode = true, phoneticResilienceWeight = 1.6f)
        val initial = HybridRanker.rank(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = config,
            sortOrder = SortOrder.HYBRID
        )
        val markovId = initial.first { it.url == "https://ir.example.org/markov" }.id
        val tulipsId = initial.first { it.url == "https://garden.example.org/tulips" }.id

        val (rankedResults, comparison) = HybridRanker.rankWithComparison(
            rawResults = raw,
            parsedQuery = parsed,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = config,
            sortOrder = SortOrder.HYBRID,
            positiveFeedbackIds = setOf(markovId),
            negativeFeedbackIds = setOf(tulipsId)
        )

        assertEquals(3, rankedResults.size)
        val top = rankedResults.first()
        assertEquals("https://ir.example.org/markov", top.url)
        assertTrue("Expected positive phonetic score", top.breakdown.phoneticScore > 0.0)
        assertTrue("Expected positive Rocchio feedback delta", top.breakdown.rocchioFeedbackDelta > 0.0)
        assertTrue(
            "Expected Kendall tau in valid range [-1, 1]",
            comparison.kendallTau in -1.0..1.0
        )
    }

    @Test
    fun infiniteCrawlFrontier_preventsCyclesFiltersBinariesAndPrioritizesRelevantSameDomainLinks() {
        val discovered = listOf(
            RawSearchResult(
                title = "Already Visited Page",
                url = "https://docs.example.org/home",
                content = "Home page",
                engines = listOf("direct-link"),
                engineRanks = mapOf("direct-link" to 1)
            ),
            RawSearchResult(
                title = "Section Anchor",
                url = "https://docs.example.org/page#section-2",
                content = "Inline section",
                engines = listOf("direct-section"),
                engineRanks = mapOf("direct-section" to 2)
            ),
            RawSearchResult(
                title = "Offsite Link",
                url = "https://external.other.com/markov",
                content = "Hidden markov smoothing external",
                engines = listOf("direct-link"),
                engineRanks = mapOf("direct-link" to 3)
            ),
            RawSearchResult(
                title = "PDF Binary",
                url = "https://docs.example.org/paper.pdf",
                content = "Download PDF",
                engines = listOf("direct-link"),
                engineRanks = mapOf("direct-link" to 4)
            ),
            RawSearchResult(
                title = "General Overview",
                url = "https://docs.example.org/overview",
                content = "Introduction to documentation",
                engines = listOf("direct-link"),
                engineRanks = mapOf("direct-link" to 5)
            ),
            RawSearchResult(
                title = "Hidden Markov Smoothing Deep Dive",
                url = "https://docs.example.org/markov-smoothing",
                content = "Detailed markov dirichlet smoothing architecture",
                engines = listOf("direct-link"),
                engineRanks = mapOf("direct-link" to 6)
            )
        )

        val visited = setOf(TextAnalysis.canonicalizeUrl("https://docs.example.org/home"))
        val next = DirectUrlSearchEngine.selectNextFrontierLinks(
            discovered = discovered,
            seedRootDomain = "example.org",
            queryTerms = setOf("markov", "smoothing"),
            visitedCanonical = visited,
            queuedCanonical = emptySet(),
            sameDomainOnly = true
        )

        assertEquals(2, next.size)
        assertEquals("https://docs.example.org/markov-smoothing", next[0])
        assertEquals("https://docs.example.org/overview", next[1])
    }
}
