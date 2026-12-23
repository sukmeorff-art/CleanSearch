package com.example.search.data.network

import com.example.search.engine.RawSearchResult
import com.example.search.engine.SearchMode

/**
 * Curated offline demo payloads mirroring real SearXNG JSON responses.
 * Deliberately includes multi-engine consensus items, syndicated near-duplicates,
 * repeated domains (to showcase MMR diversity), morphological variants, and PDF/DOCX docs.
 */
object DemoDataset {

    const val DEFAULT_DEMO_QUERY = "bm25f hybrid search ranking architectures"

    fun sampleResults(mode: SearchMode): List<RawSearchResult> = when (mode) {
        SearchMode.WEB -> webResults()
        SearchMode.DOCUMENTS -> documentResults()
        SearchMode.IMAGES -> imageResults()
    }

    private fun webResults(): List<RawSearchResult> = listOf(
        RawSearchResult(
            title = "Comparing BM25F and Reciprocal Rank Fusion in Hybrid Search Architectures",
            url = "https://arxiv.org/abs/2402.08912",
            content = "A comprehensive benchmark comparing BM25F field-weighted lexical scoring with Reciprocal Rank Fusion (RRF) and minimum-span proximity across modern metasearch architectures.",
            engines = listOf("google", "duckduckgo", "brave", "qwant"),
            engineRanks = mapOf("google" to 1, "duckduckgo" to 2, "brave" to 1, "qwant" to 3),
            publishedDate = "2026-02-14"
        ),
        // Syndicated near-duplicate to demonstrate 3-word shingle Jaccard merging
        RawSearchResult(
            title = "Comparing BM25F and Reciprocal Rank Fusion in Hybrid Search Architectures",
            url = "https://mirror-papers.example.org/preprints/2402-08912?utm_source=feed",
            content = "A comprehensive benchmark comparing BM25F field-weighted lexical scoring with Reciprocal Rank Fusion (RRF) and minimum-span proximity across modern metasearch architectures.",
            engines = listOf("startpage", "mojeek"),
            engineRanks = mapOf("startpage" to 2, "mojeek" to 1),
            publishedDate = "2026-02-15"
        ),
        RawSearchResult(
            title = "Practical Guide to BM25F Field Weighting & Query Coverage",
            url = "https://engineering.searchlab.io/bm25f-field-weighting-guide",
            content = "How to tune k1, field length normalization b, and query coverage AND-ness multipliers so titles and URL paths outrank keyword-stuffed spam snippets in search ranking.",
            engines = listOf("brave", "duckduckgo"),
            engineRanks = mapOf("brave" to 2, "duckduckgo" to 1),
            publishedDate = "2026-05-03"
        ),
        // Same root domain as above to demonstrate MMR domain diversity penalty
        RawSearchResult(
            title = "Maximal Marginal Relevance (MMR) for Domain Diversity in Search",
            url = "https://engineering.searchlab.io/mmr-domain-diversity-reranking",
            content = "Preventing a single high-authority domain from dominating the top 10 results using greedy MMR selection and diminishing per-domain multipliers in hybrid search pipelines.",
            engines = listOf("brave", "google"),
            engineRanks = mapOf("brave" to 3, "google" to 4),
            publishedDate = "2026-04-19"
        ),
        // Third result from same root domain
        RawSearchResult(
            title = "Shingle Fingerprinting & Near-Duplicate Detection at Query Time",
            url = "https://engineering.searchlab.io/shingle-near-duplicate-merging",
            content = "Using 3-word shingle Jaccard similarity to collapse syndicated mirrors and preserve multi-engine consensus ranks in client-side search ranking architectures.",
            engines = listOf("duckduckgo"),
            engineRanks = mapOf("duckduckgo" to 5),
            publishedDate = "2026-01-28"
        ),
        RawSearchResult(
            title = "SearXNG Documentation — JSON Search API & Engine Configuration",
            url = "https://docs.searxng.org/dev/search_api.html",
            content = "Official SearXNG developer guide for querying /search?format=json with categories, time_range, language, safesearch, and inspecting per-engine positions arrays.",
            engines = listOf("google", "qwant", "brave"),
            engineRanks = mapOf("google" to 2, "qwant" to 1, "brave" to 4),
            publishedDate = "2026-08-11"
        ),
        RawSearchResult(
            title = "Reciprocal Rank Fusion Outperforms Condorcet and Individual Rank Systems",
            url = "https://plg.uwaterloo.ca/~gvcormac/cormacksigir09-rrf.pdf",
            content = "Foundational SIGIR paper introducing RRF (1 / (60 + rank)) for fusing rankings from heterogeneous search engines without requiring calibrated score distributions.",
            engines = listOf("google", "duckduckgo"),
            engineRanks = mapOf("google" to 3, "duckduckgo" to 4),
            publishedDate = "2009-07-19"
        ),
        RawSearchResult(
            title = "Minimum-Span Term Proximity Scoring in Information Retrieval",
            url = "https://ir-journal.org/articles/minimum-span-proximity-ranking",
            content = "Evaluating sliding-window term proximity signals alongside BM25F to promote passages where query terms co-occur tightly inside title and snippet boundaries.",
            engines = listOf("mojeek", "qwant"),
            engineRanks = mapOf("mojeek" to 2, "qwant" to 4),
            publishedDate = "2025-11-09"
        ),
        RawSearchResult(
            title = "Spam SEO Listicle: Search Search Search Best Tools 2026",
            url = "https://clickbait-aggregator.net/best-search-tools-spam",
            content = "Search search search search tools! Repeated single term spam that lacks BM25F, hybrid architecture coverage, or multi-engine consensus.",
            engines = listOf("qwant"),
            engineRanks = mapOf("qwant" to 12),
            publishedDate = "2026-09-01"
        ),
        RawSearchResult(
            title = "[Ad] Top 10 Best Search Engine Alternatives in 2026 — Buy Now",
            url = "https://track.example.com/sponsored/click?gclid=demo123&aff_id=99&utm_source=ads&utm_campaign=search",
            content = "Sponsored post: We may earn a commission when you click affiliate links to paid search tools and promo code deals.",
            engines = listOf("google"),
            engineRanks = mapOf("google" to 1),
            publishedDate = "2026-10-02"
        ),
        RawSearchResult(
            title = "Top 15 Best Search Tricks — Coupon Code & Promo Deals",
            url = "https://retailmenot.com/view/search-engine-deals-coupon",
            content = "Discount code and limited time offer for software subscriptions. No BM25F or ranking architecture analysis.",
            engines = listOf("bing"),
            engineRanks = mapOf("bing" to 6),
            publishedDate = "2026-11-11"
        )
    )

    private fun documentResults(): List<RawSearchResult> = listOf(
        RawSearchResult(
            title = "[PDF] The Probabilistic Relevance Framework: BM25 and Beyond",
            url = "https://staff.city.ac.uk/~sb317/papers/foundations_bm25_review.pdf",
            content = "Stephen Robertson and Hugo Zaragoza's canonical monograph deriving BM25 and BM25F field-weighted ranking models for modern search architectures.",
            engines = listOf("google", "brave", "duckduckgo"),
            engineRanks = mapOf("google" to 1, "brave" to 1, "duckduckgo" to 2),
            publishedDate = "2009-12-01"
        ),
        RawSearchResult(
            title = "Hybrid Search Ranking Evaluation Benchmark 2026 (PDF)",
            url = "https://arxiv.org/pdf/2601.14420.pdf",
            content = "Empirical comparison of BM25F + RRF + MMR diversity re-ranking across web, academic PDF, and image metasearch workloads.",
            engines = listOf("google", "qwant"),
            engineRanks = mapOf("google" to 2, "qwant" to 1),
            publishedDate = "2026-01-24"
        ),
        RawSearchResult(
            title = "SearXNG Self-Hosting & Local Proxy Architecture Spec (Markdown)",
            url = "https://github.com/searxng/searxng/blob/master/docs/admin/architecture.md",
            content = "Deployment handbook covering local network bindings, JSON output format, rate limits, and privacy-preserving metasearch architecture.",
            engines = listOf("duckduckgo", "brave"),
            engineRanks = mapOf("duckduckgo" to 1, "brave" to 3),
            publishedDate = "2026-06-15"
        ),
        RawSearchResult(
            title = "Information Retrieval Systems — Field Weighting Workbook (DOCX)",
            url = "https://cs.stanford.edu/ir-course/materials/bm25f-ranking-workbook.docx",
            content = "Worked derivations for BM25F pseudo-term frequencies, Porter stemming normalization, and minimum-span proximity scoring.",
            engines = listOf("brave", "mojeek"),
            engineRanks = mapOf("brave" to 2, "mojeek" to 1),
            publishedDate = "2025-10-12"
        ),
        RawSearchResult(
            title = "Open Search Architecture Handbook (EPUB)",
            url = "https://openir.org/books/hybrid-search-architectures.epub",
            content = "Complete open-access book covering inverted indexes, BM25F, reciprocal rank fusion, near-duplicate shingling, and private metasearch clients.",
            engines = listOf("qwant", "duckduckgo"),
            engineRanks = mapOf("qwant" to 2, "duckduckgo" to 4),
            publishedDate = "2026-03-08"
        )
    )

    private fun imageResults(): List<RawSearchResult> = listOf(
        RawSearchResult(
            title = "Optical Prism Light Dispersion — Hybrid Signal Diagram",
            url = "https://commons.wikimedia.org/wiki/File:Dispersive_Prism_Illustration.jpg",
            content = "High-contrast diagram illustrating multi-channel prism dispersion analogous to hybrid metasearch signal fusion.",
            engines = listOf("brave", "duckduckgo", "qwant"),
            engineRanks = mapOf("brave" to 1, "duckduckgo" to 1, "qwant" to 2),
            category = "images",
            thumbnailUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f5/Light_dispersion_conceptual_waves.gif/640px-Light_dispersion_conceptual_waves.gif",
            imgSrc = "https://upload.wikimedia.org/wikipedia/commons/f/f5/Light_dispersion_conceptual_waves.gif",
            resolution = "1280 × 720"
        ),
        RawSearchResult(
            title = "Information Retrieval Search Architecture Pipeline",
            url = "https://commons.wikimedia.org/wiki/File:Information_retrieval_system.svg",
            content = "Classic information retrieval ranking pipeline showing query parsing, BM25F scoring, and relevance feedback.",
            engines = listOf("google", "brave"),
            engineRanks = mapOf("google" to 1, "brave" to 2),
            category = "images",
            thumbnailUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a7/Search_engine_architecture.svg/640px-Search_engine_architecture.svg.png",
            imgSrc = "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a7/Search_engine_architecture.svg/1280px-Search_engine_architecture.svg.png",
            resolution = "1280 × 840"
        ),
        RawSearchResult(
            title = "Jaccard Similarity Venn Diagram for Shingle Deduplication",
            url = "https://commons.wikimedia.org/wiki/File:Intersection_of_sets_A_and_B.svg",
            content = "Visualizing set intersection over union used in 3-word shingle near-duplicate document merging.",
            engines = listOf("duckduckgo", "qwant"),
            engineRanks = mapOf("duckduckgo" to 2, "qwant" to 1),
            category = "images",
            thumbnailUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/1/1f/Intersection_of_sets_A_and_B.svg/640px-Intersection_of_sets_A_and_B.svg.png",
            imgSrc = "https://upload.wikimedia.org/wikipedia/commons/thumb/1/1f/Intersection_of_sets_A_and_B.svg/1024px-Intersection_of_sets_A_and_B.svg.png",
            resolution = "1024 × 768"
        ),
        RawSearchResult(
            title = "Reciprocal Rank Decay Curve (k = 60)",
            url = "https://commons.wikimedia.org/wiki/File:Harmonic_numbers.svg",
            content = "Reciprocal decay visualization demonstrating how RRF blends consensus positions across independent engines.",
            engines = listOf("brave", "google"),
            engineRanks = mapOf("brave" to 3, "google" to 2),
            category = "images",
            thumbnailUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/5/59/Zipf_30wiki_en_labels.png/640px-Zipf_30wiki_en_labels.png",
            imgSrc = "https://upload.wikimedia.org/wikipedia/commons/5/59/Zipf_30wiki_en_labels.png",
            resolution = "1000 × 750"
        )
    )
}
