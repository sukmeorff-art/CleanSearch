package com.example.desktop

import com.example.search.data.network.DemoDataset
import com.example.search.data.network.DirectUrlDetector
import com.example.search.data.network.DirectUrlSearchEngine
import com.example.search.data.network.SearxClient
import com.example.search.engine.HybridRanker
import com.example.search.engine.ParsedQuery
import com.example.search.engine.QueryParser
import com.example.search.engine.RankComparisonSummary
import com.example.search.engine.RankedSearchResult
import com.example.search.engine.RankingConfig
import com.example.search.engine.RankingPreset
import com.example.search.engine.RawSearchResult
import com.example.search.engine.SafeSearchLevel
import com.example.search.engine.SearchLanguage
import com.example.search.engine.SearchMode
import com.example.search.engine.SortOrder
import com.example.search.engine.TextAnalysis
import com.example.search.engine.TimeRange
import com.example.search.extraction.CorpusExtraction
import com.example.search.extraction.CorpusExtractionEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Desktop
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.UUID
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultListCellRenderer
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JComboBox
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JSplitPane
import javax.swing.JTabbedPane
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.ListSelectionModel
import javax.swing.SwingUtilities
import javax.swing.UIManager
import javax.swing.WindowConstants

data class DesktopMonitor(
    val id: String,
    val name: String,
    val queryOrUrl: String,
    val threshold: Double,
    val posCount: Int,
    val negCount: Int,
    val matchCount: Int
)

data class DesktopBookmark(
    val url: String,
    val title: String,
    val domain: String
)

private class DesktopLibraryStore {
    private val dir: File = run {
        val appData = System.getenv("APPDATA")
        val base = if (!appData.isNullOrBlank()) File(appData, "CleanSearch")
        else File(System.getProperty("user.home"), ".cleansearch")
        base.apply { mkdirs() }
    }
    private val file = File(dir, "library.json")

    fun load(): Pair<MutableList<DesktopBookmark>, MutableList<DesktopMonitor>> {
        val bookmarks = mutableListOf<DesktopBookmark>()
        val monitors = mutableListOf<DesktopMonitor>()
        if (!file.exists()) return bookmarks to monitors
        return try {
            val root = JSONObject(file.readText())
            val bArr = root.optJSONArray("bookmarks") ?: JSONArray()
            for (i in 0 until bArr.length()) {
                val o = bArr.getJSONObject(i)
                bookmarks.add(
                    DesktopBookmark(
                        url = o.optString("url"),
                        title = o.optString("title"),
                        domain = o.optString("domain")
                    )
                )
            }
            val mArr = root.optJSONArray("monitors") ?: JSONArray()
            for (i in 0 until mArr.length()) {
                val o = mArr.getJSONObject(i)
                monitors.add(
                    DesktopMonitor(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        name = o.optString("name"),
                        queryOrUrl = o.optString("queryOrUrl"),
                        threshold = o.optDouble("threshold", 0.45),
                        posCount = o.optInt("posCount", 0),
                        negCount = o.optInt("negCount", 0),
                        matchCount = o.optInt("matchCount", 0)
                    )
                )
            }
            bookmarks to monitors
        } catch (_: Exception) {
            bookmarks to monitors
        }
    }

    fun save(bookmarks: List<DesktopBookmark>, monitors: List<DesktopMonitor>) {
        try {
            val root = JSONObject()
            val bArr = JSONArray()
            bookmarks.forEach { b ->
                bArr.put(
                    JSONObject()
                        .put("url", b.url)
                        .put("title", b.title)
                        .put("domain", b.domain)
                )
            }
            val mArr = JSONArray()
            monitors.forEach { m ->
                mArr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("name", m.name)
                        .put("queryOrUrl", m.queryOrUrl)
                        .put("threshold", m.threshold)
                        .put("posCount", m.posCount)
                        .put("negCount", m.negCount)
                        .put("matchCount", m.matchCount)
                )
            }
            root.put("bookmarks", bArr)
            root.put("monitors", mArr)
            file.writeText(root.toString(2))
        } catch (_: Exception) {
            // Best-effort local persistence
        }
    }
}

class CleanSearchDesktopWindow : JFrame("CleanSearch Desktop — TREC-7 Hybrid Search & Extraction") {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val searxClient = SearxClient()
    private val directUrlEngine = DirectUrlSearchEngine()
    private val store = DesktopLibraryStore()

    // State
    private var rawResults: List<RawSearchResult> = emptyList()
    private var activeParsedQuery: ParsedQuery = QueryParser.parse("")
    private var activeDirectUrl: String? = null
    private var rankedResults: List<RankedSearchResult> = emptyList()
    private var rankComparison: RankComparisonSummary = RankComparisonSummary()
    private var corpusExtraction: CorpusExtraction = CorpusExtraction()
    private var lastLatencyMs: Long = 0L
    private val positiveFeedbackIds = linkedSetOf<String>()
    private val negativeFeedbackIds = linkedSetOf<String>()
    private val bookmarks = mutableListOf<DesktopBookmark>()
    private val monitors = mutableListOf<DesktopMonitor>()

    // Controls
    private val queryField = JTextField(DemoDataset.DEFAULT_DEMO_QUERY)
    private val instanceField = JTextField("https://searx.be")
    private val presetCombo = JComboBox(RankingPreset.entries.toTypedArray())
    private val sortCombo = JComboBox(SortOrder.entries.toTypedArray())
    private val phoneticCheck = JCheckBox("Phonetic SDR/OCR", true)
    private val highMatchCheck = JCheckBox("CLARIT High Match", false)
    private val infiniteDepthCheck = JCheckBox("Infinite Depth (∞)", true)
    private val crawlSiteButton = JButton("Crawl ∞")
    private var crawlJob: Job? = null
    private val statusLabel = JLabel("Ready — enter any search query, direct URL, or click Demo.")

    private val resultsModel = DefaultListModel<RankedSearchResult>()
    private val resultsList = JList(resultsModel)

    private val scoreDetailArea = createReadOnlyArea()
    private val trec7LabArea = createReadOnlyArea()
    private val briefArea = createReadOnlyArea()
    private val libraryListModel = DefaultListModel<String>()
    private val libraryList = JList(libraryListModel)

    init {
        defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        minimumSize = Dimension(1080, 720)
        preferredSize = Dimension(1260, 800)

        val (loadedBookmarks, loadedMonitors) = store.load()
        bookmarks.addAll(loadedBookmarks)
        monitors.addAll(loadedMonitors)

        presetCombo.selectedItem = RankingPreset.TREC7_SUITE
        crawlSiteButton.isEnabled = false

        layout = BorderLayout(8, 8)
        add(buildTopToolbar(), BorderLayout.NORTH)
        add(buildMainSplitPane(), BorderLayout.CENTER)
        add(buildStatusBar(), BorderLayout.SOUTH)

        wireEvents()
        refreshLibraryList()
        pack()
        setLocationRelativeTo(null)

        // Load Demo corpus immediately so the app opens populated and interactive
        runDemoSearch()
    }

    private fun buildTopToolbar(): JPanel {
        val root = JPanel()
        root.layout = BoxLayout(root, BoxLayout.Y_AXIS)
        root.border = BorderFactory.createEmptyBorder(10, 12, 6, 12)

        // Row 1: Query / URL Bar + Primary Actions
        val row1 = JPanel(BorderLayout(8, 0))
        queryField.font = Font(Font.SANS_SERIF, Font.PLAIN, 14)
        queryField.toolTipText = "Enter keywords, operators (site:, filetype:), or any URL (https://...)"

        val actions = JPanel(FlowLayout(FlowLayout.RIGHT, 6, 0))
        val searchBtn = JButton("Search / Fetch").apply {
            addActionListener { executeSearch() }
        }
        val demoBtn = JButton("Demo Corpus").apply {
            addActionListener { runDemoSearch() }
        }
        crawlSiteButton.addActionListener { crawlActiveDirectUrl() }
        val saveMonitorBtn = JButton("Save Monitor").apply {
            addActionListener { saveCurrentMonitor() }
        }
        actions.add(searchBtn)
        actions.add(demoBtn)
        actions.add(crawlSiteButton)
        actions.add(saveMonitorBtn)

        row1.add(JLabel("Query / URL:"), BorderLayout.WEST)
        row1.add(queryField, BorderLayout.CENTER)
        row1.add(actions, BorderLayout.EAST)

        // Row 2: Ranking Preset, Sort, Phonetic, CLARIT High Match, Endpoint
        val row2 = JPanel(FlowLayout(FlowLayout.LEFT, 8, 4))
        row2.add(JLabel("Preset:"))
        row2.add(presetCombo)
        row2.add(JLabel("Sort:"))
        row2.add(sortCombo)
        row2.add(phoneticCheck)
        row2.add(highMatchCheck)
        row2.add(infiniteDepthCheck)
        row2.add(Box.createHorizontalStrut(12))
        row2.add(JLabel("Endpoint:"))
        instanceField.preferredSize = Dimension(210, 26)
        instanceField.toolTipText = "SearXNG base URL or custom search template containing {query}"
        row2.add(instanceField)

        root.add(row1)
        root.add(Box.createVerticalStrut(6))
        root.add(row2)
        return root
    }

    private fun buildMainSplitPane(): JSplitPane {
        // Left: Results + Rocchio Feedback Bar
        val leftPanel = JPanel(BorderLayout(6, 6))
        leftPanel.border = BorderFactory.createEmptyBorder(0, 12, 8, 4)

        resultsList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        resultsList.cellRenderer = ResultCellRenderer()

        val actionBar = JPanel(FlowLayout(FlowLayout.LEFT, 6, 4))
        val openBtn = JButton("Open URL").apply { addActionListener { openSelectedUrl() } }
        val posBtn = JButton("Relevant (+)").apply { addActionListener { toggleFeedback(positive = true) } }
        val negBtn = JButton("Irrelevant (-)").apply { addActionListener { toggleFeedback(positive = false) } }
        val clearFbBtn = JButton("Clear Feedback").apply {
            addActionListener {
                positiveFeedbackIds.clear()
                negativeFeedbackIds.clear()
                rerankAndRender()
            }
        }
        val bookmarkBtn = JButton("Bookmark").apply { addActionListener { bookmarkSelected() } }
        actionBar.add(openBtn)
        actionBar.add(posBtn)
        actionBar.add(negBtn)
        actionBar.add(clearFbBtn)
        actionBar.add(bookmarkBtn)

        leftPanel.add(JScrollPane(resultsList), BorderLayout.CENTER)
        leftPanel.add(actionBar, BorderLayout.SOUTH)

        // Right: Inspector Tabs
        val tabs = JTabbedPane()
        tabs.addTab("Score Breakdown", JScrollPane(scoreDetailArea))
        tabs.addTab("TREC-7 & Extraction Lab", JScrollPane(trec7LabArea))

        val briefPanel = JPanel(BorderLayout(6, 6))
        briefPanel.add(JScrollPane(briefArea), BorderLayout.CENTER)
        val copyBriefBtn = JButton("Copy Markdown Brief").apply {
            addActionListener {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(
                    StringSelection(briefArea.text),
                    null
                )
                statusLabel.text = "Copied Markdown Research Brief to clipboard."
            }
        }
        briefPanel.add(copyBriefBtn, BorderLayout.SOUTH)
        tabs.addTab("Markdown Brief", briefPanel)

        val libraryPanel = JPanel(BorderLayout(6, 6))
        libraryPanel.add(JScrollPane(libraryList), BorderLayout.CENTER)
        val libActions = JPanel(FlowLayout(FlowLayout.LEFT, 6, 4))
        libActions.add(JButton("Run Selected Monitor / Open Bookmark").apply {
            addActionListener { activateSelectedLibraryItem() }
        })
        libActions.add(JButton("Delete Selected").apply {
            addActionListener { deleteSelectedLibraryItem() }
        })
        libraryPanel.add(libActions, BorderLayout.SOUTH)
        tabs.addTab("Monitors & Bookmarks", libraryPanel)

        val rightWrapper = JPanel(BorderLayout())
        rightWrapper.border = BorderFactory.createEmptyBorder(0, 4, 8, 12)
        rightWrapper.add(tabs, BorderLayout.CENTER)

        return JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPanel, rightWrapper).apply {
            resizeWeight = 0.56
            dividerLocation = 680
        }
    }

    private fun buildStatusBar(): JPanel {
        val bar = JPanel(BorderLayout())
        bar.border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Color(200, 205, 215)),
            BorderFactory.createEmptyBorder(6, 12, 6, 12)
        )
        statusLabel.font = Font(Font.MONOSPACED, Font.PLAIN, 12)
        bar.add(statusLabel, BorderLayout.CENTER)
        return bar
    }

    private fun wireEvents() {
        queryField.addActionListener { executeSearch() }
        presetCombo.addActionListener { rerankAndRender() }
        sortCombo.addActionListener { rerankAndRender() }
        phoneticCheck.addActionListener { rerankAndRender() }
        highMatchCheck.addActionListener { rerankAndRender() }
        resultsList.addListSelectionListener {
            if (!it.valueIsAdjusting) {
                renderSelectedScoreBreakdown()
            }
        }
    }

    private fun currentConfig(): RankingConfig {
        val preset = (presetCombo.selectedItem as? RankingPreset) ?: RankingPreset.TREC7_SUITE
        return preset.config.copy(enablePhoneticMode = phoneticCheck.isSelected)
    }

    private fun executeSearch() {
        val input = queryField.text.trim()
        if (input.isEmpty()) return

        positiveFeedbackIds.clear()
        negativeFeedbackIds.clear()
        statusLabel.text = "Searching \"$input\"..."

        val detectedUrl = DirectUrlDetector.detect(input)
        scope.launch {
            val startMs = System.currentTimeMillis()
            if (detectedUrl != null) {
                val res = directUrlEngine.searchUrl(detectedUrl)
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                SwingUtilities.invokeLater {
                    res.onSuccess { directResp ->
                        activeDirectUrl = detectedUrl.normalizedUrl
                        crawlSiteButton.isEnabled = true
                        rawResults = directResp.searxResponse.results
                        activeParsedQuery = QueryParser.parse(detectedUrl.inPageQuery.ifBlank { detectedUrl.displayHost })
                        lastLatencyMs = elapsed
                        rerankAndRender()
                    }.onFailure { err ->
                        statusLabel.text = "Direct URL error: ${err.message}"
                    }
                }
            } else {
                val parsed = QueryParser.parse(input)
                val res = searxClient.search(
                    instanceUrl = instanceField.text.trim(),
                    parsedQuery = parsed,
                    mode = SearchMode.WEB,
                    timeRange = TimeRange.ANY,
                    language = SearchLanguage.AUTO,
                    safeSearch = SafeSearchLevel.MODERATE
                )
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                SwingUtilities.invokeLater {
                    res.onSuccess { searxResp ->
                        activeDirectUrl = null
                        crawlSiteButton.isEnabled = false
                        rawResults = searxResp.results
                        activeParsedQuery = parsed
                        lastLatencyMs = elapsed
                        rerankAndRender()
                    }.onFailure { err ->
                        statusLabel.text = "Search failed: ${err.message} (Tip: click Demo Corpus or enter any direct URL)"
                    }
                }
            }
        }
    }

    private fun crawlActiveDirectUrl() {
        val activeJob = crawlJob
        if (activeJob != null && activeJob.isActive) {
            activeJob.cancel()
            crawlJob = null
            crawlSiteButton.text = if (infiniteDepthCheck.isSelected) "Crawl ∞" else "Crawl Site"
            statusLabel.text = "Stopped site crawl (${rawResults.size} indexed entries kept)."
            return
        }
        val url = activeDirectUrl ?: return
        val infinite = infiniteDepthCheck.isSelected
        crawlSiteButton.text = "Stop Crawl"
        statusLabel.text = "Crawling ${if (infinite) "∞ depth" else "1-hop"} from $url..."
        crawlJob = scope.launch {
            try {
                if (infinite) {
                    val res = directUrlEngine.crawlInfiniteDepth(
                        seedUrl = url,
                        inPageQuery = activeParsedQuery.raw,
                        sameDomainOnly = true,
                        maxDepth = null
                    ) { progress ->
                        SwingUtilities.invokeLater {
                            rawResults = progress.resultsSnapshot
                            lastLatencyMs = progress.elapsedMs
                            rerankAndRender()
                            statusLabel.text = "Crawling ∞ · Depth ${progress.maxDepthReached} · ${progress.pagesCrawled} pages · ${progress.queueSize} queued"
                        }
                    }
                    SwingUtilities.invokeLater {
                        crawlJob = null
                        crawlSiteButton.text = if (infiniteDepthCheck.isSelected) "Crawl ∞" else "Crawl Site"
                        res.onFailure { err -> statusLabel.text = "Site crawl error: ${err.message}" }
                    }
                } else {
                    val res = directUrlEngine.crawlSiteFromUrl(seedUrl = url, inPageQuery = activeParsedQuery.raw, maxHops = 5)
                    SwingUtilities.invokeLater {
                        crawlJob = null
                        crawlSiteButton.text = if (infiniteDepthCheck.isSelected) "Crawl ∞" else "Crawl Site"
                        res.onSuccess { crawlResp ->
                            rawResults = crawlResp.searxResponse.results
                            lastLatencyMs = crawlResp.searxResponse.latencyMs
                            rerankAndRender()
                        }.onFailure { err ->
                            statusLabel.text = "Site crawl error: ${err.message}"
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun runDemoSearch() {
        crawlJob?.cancel()
        crawlJob = null
        activeDirectUrl = null
        crawlSiteButton.isEnabled = false
        crawlSiteButton.text = if (infiniteDepthCheck.isSelected) "Crawl ∞" else "Crawl Site"
        positiveFeedbackIds.clear()
        negativeFeedbackIds.clear()
        queryField.text = DemoDataset.DEFAULT_DEMO_QUERY
        activeParsedQuery = QueryParser.parse(DemoDataset.DEFAULT_DEMO_QUERY)
        rawResults = DemoDataset.sampleResults(SearchMode.WEB)
        lastLatencyMs = 4L
        rerankAndRender()
    }

    private fun rerankAndRender() {
        if (rawResults.isEmpty()) return
        val sort = (sortCombo.selectedItem as? SortOrder) ?: SortOrder.HYBRID
        val (allRanked, comparison) = HybridRanker.rankWithComparison(
            rawResults = rawResults,
            parsedQuery = activeParsedQuery,
            mode = SearchMode.WEB,
            blockedDomains = emptySet(),
            config = currentConfig(),
            sortOrder = sort,
            positiveFeedbackIds = positiveFeedbackIds,
            negativeFeedbackIds = negativeFeedbackIds
        )
        rankComparison = comparison
        rankedResults = if (highMatchCheck.isSelected) {
            allRanked.filter { it.breakdown.calibratedProbability >= 0.45 }
        } else {
            allRanked
        }
        corpusExtraction = CorpusExtractionEngine.analyze(rankedResults, activeParsedQuery)

        val prevSelectedId = resultsList.selectedValue?.id
        resultsModel.clear()
        rankedResults.forEach { resultsModel.addElement(it) }
        if (rankedResults.isNotEmpty()) {
            val idx = rankedResults.indexOfFirst { it.id == prevSelectedId }.takeIf { it >= 0 } ?: 0
            resultsList.selectedIndex = idx
        }

        renderSelectedScoreBreakdown()
        renderTrec7Lab()
        briefArea.text = CorpusExtractionEngine.buildResearchBriefMarkdown(
            query = activeParsedQuery.raw,
            results = rankedResults,
            extraction = corpusExtraction
        )
        briefArea.caretPosition = 0

        val fbSummary = if (positiveFeedbackIds.isNotEmpty() || negativeFeedbackIds.isNotEmpty()) {
            " | Rocchio +${positiveFeedbackIds.size}/-${negativeFeedbackIds.size}"
        } else ""
        statusLabel.text = String.format(
            Locale.US,
            "%d ranked (from %d raw) · %dms · Kendall τ=%.2f (↑%d ↓%d vs %s)%s",
            rankedResults.size,
            rawResults.size,
            lastLatencyMs,
            rankComparison.kendallTau,
            rankComparison.movedUpCount,
            rankComparison.movedDownCount,
            rankComparison.baselineLabel,
            fbSummary
        )
    }

    private fun renderSelectedScoreBreakdown() {
        val r = resultsList.selectedValue
        if (r == null) {
            scoreDetailArea.text = "Select a search result to inspect its BM25F, RRF, TREC-7, and Rocchio score breakdown."
            return
        }
        val b = r.breakdown
        val deltaText = when {
            b.rankDeltaVsBaseline > 0 -> "+${b.rankDeltaVsBaseline}↑ vs BM25F+RRF"
            b.rankDeltaVsBaseline < 0 -> "${b.rankDeltaVsBaseline}↓ vs BM25F+RRF"
            else -> "0 (unchanged vs BM25F+RRF)"
        }
        scoreDetailArea.text = buildString {
            appendLine(r.title)
            appendLine(r.url)
            appendLine("Engines: ${r.engines.joinToString(", ")}")
            appendLine("Rank Movement: $deltaText")
            appendLine("CLARIT Tier: ${b.relevanceTier} (P(rel)=${String.format(Locale.US, "%.1f%%", b.calibratedProbability * 100.0)})")
            appendLine()
            appendLine("── Score Telemetry ──────────────────────────────")
            appendLine(String.format(Locale.US, "Final Hybrid Score : %.3f", b.finalScore))
            appendLine(String.format(Locale.US, "BM25F Lexical      : %.3f", b.bm25f))
            appendLine(String.format(Locale.US, "RRF Consensus      : %.3f", b.rrf))
            appendLine(String.format(Locale.US, "BBN HMM LM         : %.3f", b.hmmLmScore))
            appendLine(String.format(Locale.US, "JHU Char N-Gram    : %.3f", b.hybridNgramScore))
            appendLine(String.format(Locale.US, "UMass INQUERY      : %.3f", b.inqueryBeliefScore))
            appendLine(String.format(Locale.US, "SNU 2-Stage PRF    : %.3f", b.twoStagePrfBonus))
            appendLine(String.format(Locale.US, "Spreading Act.     : %.3f", b.spreadingActivationScore))
            appendLine(String.format(Locale.US, "Phonetic SDR/OCR   : %.3f", b.phoneticScore))
            appendLine(String.format(Locale.US, "Rocchio Feedback Δ : %+.3f", b.rocchioFeedbackDelta))
            appendLine(String.format(Locale.US, "Coverage           : %d/%d (×%.2f)", b.matchedTerms, b.totalQueryTerms, b.coverageMultiplier))
            appendLine(String.format(Locale.US, "MMR Diversity      : ×%.2f", b.diversityMultiplier))
            appendLine()
            appendLine("── Snippet ──────────────────────────────────────")
            appendLine(r.content)
        }
        scoreDetailArea.caretPosition = 0
    }

    private fun renderTrec7Lab() {
        val ext = corpusExtraction
        val t7 = ext.trec7Insights
        trec7LabArea.text = buildString {
            appendLine("══ LEXRANK MULTI-DOCUMENT SUMMARY ══")
            if (ext.summarySentences.isEmpty()) appendLine("(No summary sentences)")
            ext.summarySentences.forEachIndexed { idx, s ->
                appendLine("${idx + 1}. ${s.text} [${s.sourceDomain ?: ""}]")
            }
            appendLine()
            appendLine("══ CONSENSUS KEYPHRASES (TextRank + RAKE + YAKE!) ══")
            appendLine(ext.consensusKeyphrases.joinToString(" · ") { "${it.phrase} (${String.format(Locale.US, "%.2f", it.score)})" })
            appendLine()
            appendLine("══ TREC-7 ALGORITHMIC LAB ══")
            appendLine("CLARIT Calibrated Threshold τ*: ${String.format(Locale.US, "%.2f", t7.adaptiveThreshold)} | High-Confidence Matches: ${t7.highConfidenceDocs}")
            t7.shortPrecisionQuery?.let { appendLine("Waterloo MultiText Short Precision Query: $it") }
            if (t7.klDivergenceTerms.isNotEmpty()) {
                appendLine("FUB KL-Divergence Expansion: ${t7.klDivergenceTerms.joinToString(", ") { it.phrase }}")
            }
            if (t7.wordContributionTerms.isNotEmpty()) {
                appendLine("KDD Word Contribution: ${t7.wordContributionTerms.joinToString(", ") { it.phrase }}")
            }
            if (t7.semanticForest.isNotEmpty()) {
                appendLine()
                appendLine("DoD Semantic Forests:")
                t7.semanticForest.forEach { tree ->
                    appendLine("  • ${tree.rootConcept} → ${tree.childConcepts.joinToString(", ")} (${tree.documentRanks.size} docs)")
                }
            }
            if (t7.clickIrLinks.isNotEmpty()) {
                appendLine()
                appendLine("ClickIR Dynamic Hypertext Bridges:")
                t7.clickIrLinks.forEach { link ->
                    appendLine("  • \"${link.concept}\" bridges ranks ${link.linkedRanks.joinToString(", ") { "#$it" }}")
                }
            }
            if (ext.knowledgeTriples.isNotEmpty()) {
                appendLine()
                appendLine("══ KNOWLEDGE TRIPLES (Open-IE SVO) ══")
                ext.knowledgeTriples.forEach { tr ->
                    appendLine("  (${tr.subject}) —[${tr.predicate}]→ (${tr.obj})")
                }
            }
        }
        trec7LabArea.caretPosition = 0
    }

    private fun toggleFeedback(positive: Boolean) {
        val selected = resultsList.selectedValue ?: return
        if (positive) {
            if (!positiveFeedbackIds.add(selected.id)) positiveFeedbackIds.remove(selected.id)
            negativeFeedbackIds.remove(selected.id)
        } else {
            if (!negativeFeedbackIds.add(selected.id)) negativeFeedbackIds.remove(selected.id)
            positiveFeedbackIds.remove(selected.id)
        }
        rerankAndRender()
    }

    private fun openSelectedUrl() {
        val selected = resultsList.selectedValue ?: return
        val safe = TextAnalysis.safeUrl(selected.url) ?: return
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI(safe))
            }
        } catch (e: Exception) {
            JOptionPane.showMessageDialog(this, "Could not open browser: ${e.message}")
        }
    }

    private fun bookmarkSelected() {
        val selected = resultsList.selectedValue ?: return
        if (bookmarks.none { it.url == selected.url }) {
            bookmarks.add(0, DesktopBookmark(selected.url, selected.title, selected.rootDomain))
            store.save(bookmarks, monitors)
            refreshLibraryList()
            statusLabel.text = "Saved bookmark: ${selected.title}"
        }
    }

    private fun saveCurrentMonitor() {
        val q = activeDirectUrl ?: activeParsedQuery.raw
        if (q.isBlank()) return
        val monitor = DesktopMonitor(
            id = UUID.randomUUID().toString(),
            name = q.take(48),
            queryOrUrl = q,
            threshold = corpusExtraction.trec7Insights.adaptiveThreshold,
            posCount = positiveFeedbackIds.size,
            negCount = negativeFeedbackIds.size,
            matchCount = corpusExtraction.trec7Insights.highConfidenceDocs
        )
        monitors.removeAll { it.queryOrUrl == q }
        monitors.add(0, monitor)
        store.save(bookmarks, monitors)
        refreshLibraryList()
        statusLabel.text = "Saved CLARIT Topic Monitor: ${monitor.name}"
    }

    private fun refreshLibraryList() {
        libraryListModel.clear()
        monitors.forEach { m ->
            libraryListModel.addElement(
                "[MONITOR] ${m.name} | τ*=${String.format(Locale.US, "%.2f", m.threshold)} | ${m.matchCount} matches"
            )
        }
        bookmarks.forEach { b ->
            libraryListModel.addElement("[BOOKMARK] ${b.title} (${b.domain})")
        }
    }

    private fun activateSelectedLibraryItem() {
        val idx = libraryList.selectedIndex
        if (idx < 0) return
        if (idx < monitors.size) {
            val monitor = monitors[idx]
            queryField.text = monitor.queryOrUrl
            executeSearch()
        } else {
            val b = bookmarks.getOrNull(idx - monitors.size) ?: return
            try {
                if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(b.url))
            } catch (_: Exception) {
            }
        }
    }

    private fun deleteSelectedLibraryItem() {
        val idx = libraryList.selectedIndex
        if (idx < 0) return
        if (idx < monitors.size) {
            monitors.removeAt(idx)
        } else {
            val bIdx = idx - monitors.size
            if (bIdx in bookmarks.indices) bookmarks.removeAt(bIdx)
        }
        store.save(bookmarks, monitors)
        refreshLibraryList()
    }

    private fun createReadOnlyArea(): JTextArea = JTextArea().apply {
        isEditable = false
        lineWrap = true
        wrapStyleWord = true
        font = Font(Font.MONOSPACED, Font.PLAIN, 12)
        border = BorderFactory.createEmptyBorder(8, 8, 8, 8)
    }

    private inner class ResultCellRenderer : DefaultListCellRenderer() {
        override fun getListCellRendererComponent(
            list: JList<*>,
            value: Any?,
            index: Int,
            isSelected: Boolean,
            cellHasFocus: Boolean
        ): Component {
            val lbl = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus) as JLabel
            val r = value as? RankedSearchResult ?: return lbl
            val delta = r.breakdown.rankDeltaVsBaseline
            val deltaTag = when {
                delta > 0 -> " [+$delta↑]"
                delta < 0 -> " [$delta↓]"
                else -> ""
            }
            val fbTag = when {
                r.id in positiveFeedbackIds -> " [👍]"
                r.id in negativeFeedbackIds -> " [👎]"
                else -> ""
            }
            val scoreStr = String.format(Locale.US, "%.2f", r.breakdown.finalScore)
            val probStr = String.format(Locale.US, "%.0f%%", r.breakdown.calibratedProbability * 100.0)
            lbl.text = "<html><b>#${index + 1}$deltaTag$fbTag ${escapeHtml(r.title)}</b><br/>" +
                "<span style='color:#556;'>${escapeHtml(r.displayUrl)} · Score $scoreStr · CLARIT $probStr</span></html>"
            lbl.border = BorderFactory.createEmptyBorder(6, 8, 6, 8)
            return lbl
        }

        private fun escapeHtml(s: String): String =
            s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }
}

fun main() {
    SwingUtilities.invokeLater {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
        } catch (_: Exception) {
        }
        CleanSearchDesktopWindow().isVisible = true
    }
}
