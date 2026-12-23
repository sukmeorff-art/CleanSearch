package com.example.search.engine

import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object HybridRanker {

    private const val BM25_K1 = 1.35
    private const val B_TITLE = 0.55
    private const val B_URL = 0.40
    private const val B_CONTENT = 0.75
    private const val RRF_K = 60.0
    private const val STEM_MATCH_WEIGHT = 0.65
    private const val FUZZY_MATCH_WEIGHT = 0.40
    private const val FRESHNESS_HALF_LIFE_DAYS = 365.0
    private const val DOMAIN_BOOST_FACTOR = 1.35

    private data class MergedDoc(
        val id: String,
        var title: String,
        val url: String,
        val rootDomain: String,
        val host: String,
        var content: String,
        val engines: LinkedHashSet<String>,
        val engineRanks: MutableMap<String, Int>,
        var publishedDate: String?,
        var thumbnailUrl: String?,
        var imgSrc: String?,
        var resolution: String?,
        var fileExtension: String?,
        val mergedSources: MutableList<String>,
        val shingles: Set<String>
    )

    private data class ScoredCandidate(
        val doc: MergedDoc,
        val bm25f: Double,
        val rrf: Double,
        val hmmLmScore: Double,
        val hybridNgramScore: Double,
        val inqueryBeliefScore: Double,
        val twoStagePrfBonus: Double,
        val spreadingActivationScore: Double,
        val phoneticScore: Double,
        val rocchioFeedbackDelta: Double,
        val baselineCoreScore: Double,
        val coverageRatio: Double,
        val coverageMultiplier: Double,
        val proximityScore: Double,
        val phraseBonus: Double,
        val freshnessBonus: Double,
        val domainBoostMultiplier: Double,
        val docModeBonus: Double,
        val baseScore: Double,
        val matchedTerms: Int,
        val totalQueryTerms: Int,
        val fuzzyMatches: Int,
        val publishedYear: Int?
    )

    fun rank(
        rawResults: List<RawSearchResult>,
        parsedQuery: ParsedQuery,
        mode: SearchMode,
        blockedDomains: Set<String>,
        config: RankingConfig,
        boostedDomains: Set<String> = emptySet(),
        sortOrder: SortOrder = SortOrder.HYBRID,
        positiveFeedbackIds: Set<String> = emptySet(),
        negativeFeedbackIds: Set<String> = emptySet(),
        noiseShieldMode: NoiseShieldMode = NoiseShieldMode.STRIP_SPONSORED
    ): List<RankedSearchResult> = rankWithComparison(
        rawResults = rawResults,
        parsedQuery = parsedQuery,
        mode = mode,
        blockedDomains = blockedDomains,
        config = config,
        boostedDomains = boostedDomains,
        sortOrder = sortOrder,
        positiveFeedbackIds = positiveFeedbackIds,
        negativeFeedbackIds = negativeFeedbackIds,
        noiseShieldMode = noiseShieldMode
    ).first

    fun rankWithComparison(
        rawResults: List<RawSearchResult>,
        parsedQuery: ParsedQuery,
        mode: SearchMode,
        blockedDomains: Set<String>,
        config: RankingConfig,
        boostedDomains: Set<String> = emptySet(),
        sortOrder: SortOrder = SortOrder.HYBRID,
        positiveFeedbackIds: Set<String> = emptySet(),
        negativeFeedbackIds: Set<String> = emptySet(),
        noiseShieldMode: NoiseShieldMode = NoiseShieldMode.STRIP_SPONSORED
    ): Pair<List<RankedSearchResult>, RankComparisonSummary> {
        if (rawResults.isEmpty()) return emptyList<RankedSearchResult>() to RankComparisonSummary()

        val normalizedBlocked = blockedDomains.map { it.lowercase(Locale.ROOT).removePrefix("www.") }.toSet()
        val normalizedBoosted = boostedDomains.map { it.lowercase(Locale.ROOT).removePrefix("www.") }.toSet()

        // 1. Validate URLs, apply domain blocklist, and enforce all web & darknet/network query operators
        val filtered = rawResults.mapNotNull { raw ->
            val safe = TextAnalysis.safeUrl(raw.url) ?: return@mapNotNull null
            val host = TextAnalysis.extractHost(safe)
            val root = TextAnalysis.extractRootDomain(safe)
            if (isDomainMatched(host, root, normalizedBlocked)) return@mapNotNull null

            val titleLower = raw.title.lowercase(Locale.ROOT)
            val contentLower = raw.content.lowercase(Locale.ROOT)
            val urlLower = safe.lowercase(Locale.ROOT)
            val combinedLower = "$titleLower $contentLower $urlLower"
            val fileExt = TextAnalysis.detectFileExtension(safe, raw.title, raw.content)
            val pubYear = TextAnalysis.extractPublishedYear(raw.publishedDate, raw.title)
            val tld = NoiseShield.extractTld(host)
            val netScope = NoiseShield.classifyNetworkScope(urlLower, host, root)
            val onionVer = NoiseShield.classifyOnionVersion(host)

            if (parsedQuery.includeSites.isNotEmpty() &&
                parsedQuery.includeSites.none { site -> host == site || host.endsWith(".$site") || root == site }
            ) return@mapNotNull null

            if (parsedQuery.excludeSites.any { site -> host == site || host.endsWith(".$site") || root == site }) {
                return@mapNotNull null
            }

            if (parsedQuery.includeTlds.isNotEmpty() &&
                parsedQuery.includeTlds.none { t -> tld == t || host.endsWith(".$t") }
            ) return@mapNotNull null

            if (parsedQuery.excludeTlds.any { t -> tld == t || host.endsWith(".$t") }) {
                return@mapNotNull null
            }

            if (parsedQuery.networkScopes.isNotEmpty()) {
                val scopeMatched = parsedQuery.networkScopes.any { req ->
                    when (req) {
                        "clearnet" -> !NoiseShield.isDarknetOrPrivacyHost(host)
                        "darknet", "privacy" -> NoiseShield.isDarknetOrPrivacyHost(host)
                        else -> netScope == req
                    }
                }
                if (!scopeMatched) return@mapNotNull null
            }

            if (parsedQuery.onionVersionFilter != null && onionVer != parsedQuery.onionVersionFilter) {
                return@mapNotNull null
            }

            if (parsedQuery.primarySourceOnly && NoiseShield.isMirrorOrScraper(host, root)) {
                return@mapNotNull null
            }

            if (parsedQuery.inTitleTerms.any { t -> !titleLower.contains(t) }) return@mapNotNull null
            if (parsedQuery.excludeTitleTerms.any { t -> titleLower.contains(t) }) return@mapNotNull null
            if (parsedQuery.inUrlTerms.any { u -> !urlLower.contains(u) }) return@mapNotNull null
            if (parsedQuery.excludeUrlTerms.any { u -> urlLower.contains(u) }) return@mapNotNull null
            if (parsedQuery.inTextTerms.any { t -> !contentLower.contains(t) }) return@mapNotNull null
            if (parsedQuery.excludeTextTerms.any { t -> combinedLower.contains(t) }) return@mapNotNull null

            if (parsedQuery.mimeFilters.isNotEmpty()) {
                val guessedMime = fileExt?.let { FileCatalog.mimeTypeForExtension(it).lowercase(Locale.ROOT) }.orEmpty()
                val mimeOk = parsedQuery.mimeFilters.any { mf ->
                    guessedMime.contains(mf) || fileExt?.equals(mf.substringAfter('/'), ignoreCase = true) == true
                }
                if (!mimeOk) return@mapNotNull null
            }

            if (parsedQuery.afterYear != null && (pubYear == null || pubYear < parsedQuery.afterYear)) {
                return@mapNotNull null
            }
            if (parsedQuery.beforeYear != null && (pubYear == null || pubYear > parsedQuery.beforeYear)) {
                return@mapNotNull null
            }

            if (parsedQuery.excludedTerms.any { excl ->
                    val exclStem = TextAnalysis.stemToken(excl)
                    combinedLower.contains(excl) || TextAnalysis.tokenize(combinedLower).any { TextAnalysis.stemToken(it) == exclStem }
                }
            ) return@mapNotNull null

            if (parsedQuery.fileTypes.isNotEmpty()) {
                val matchesExt = fileExt != null && parsedQuery.fileTypes.any { ft ->
                    fileExt.equals(ft, ignoreCase = true) || urlLower.contains(".$ft")
                }
                if (!matchesExt) return@mapNotNull null
            }

            if (parsedQuery.exactPhrases.isNotEmpty()) {
                val allPhrasesPresent = parsedQuery.exactPhrases.all { phrase -> combinedLower.contains(phrase) }
                if (!allPhrasesPresent) return@mapNotNull null
            }

            if (parsedQuery.orGroups.isNotEmpty()) {
                val allGroupsOk = parsedQuery.orGroups.all { group ->
                    group.any { branch ->
                        matchesOrBranch(
                            branch = branch,
                            host = host,
                            root = root,
                            tld = tld,
                            netScope = netScope,
                            fileExt = fileExt,
                            urlLower = urlLower,
                            titleLower = titleLower,
                            combinedLower = combinedLower
                        )
                    }
                }
                if (!allGroupsOk) return@mapNotNull null
            }

            if (parsedQuery.proximityClauses.isNotEmpty()) {
                val tokens = TextAnalysis.tokenize("$titleLower $contentLower")
                val allProxOk = parsedQuery.proximityClauses.all { clause ->
                    satisfiesProximity(tokens, clause.termA, clause.termB, clause.maxDistance)
                }
                if (!allProxOk) return@mapNotNull null
            }

            // Early drop for confirmed hard-sponsored / dead v2 onion / SEO farm spam when NoiseShield is active
            val earlyNoise = NoiseShield.assess(
                url = safe,
                host = host,
                rootDomain = root,
                title = raw.title,
                snippet = raw.content,
                coverageRatio = 1.0,
                queryTermCount = 0
            )
            if (noiseShieldMode != NoiseShieldMode.OFF && earlyNoise.isHardSponsored) {
                return@mapNotNull null
            }
            if (noiseShieldMode == NoiseShieldMode.STRICT_SIGNAL &&
                (earlyNoise.isLowSignalSpam || NoiseSignalKind.DEAD_ONION_V2 in earlyNoise.signals)
            ) {
                return@mapNotNull null
            }

            Triple(raw.copy(url = safe), Triple(host, root, fileExt), TextAnalysis.canonicalizeUrl(safe))
        }

        if (filtered.isEmpty()) return emptyList<RankedSearchResult>() to RankComparisonSummary()

        // 2. Canonical URL deduplication
        val canonicalMap = LinkedHashMap<String, MergedDoc>()
        for ((raw, meta, canonicalId) in filtered) {
            val (host, root, fileExt) = meta
            val existing = canonicalMap[canonicalId]
            if (existing == null) {
                val ranks = LinkedHashMap<String, Int>()
                raw.engineRanks.forEach { (eng, rank) -> ranks[eng] = rank }
                raw.engines.forEachIndexed { idx, eng ->
                    ranks.putIfAbsent(eng, idx + 1)
                }
                canonicalMap[canonicalId] = MergedDoc(
                    id = canonicalId,
                    title = raw.title.ifBlank { host },
                    url = raw.url,
                    rootDomain = root,
                    host = host,
                    content = raw.content,
                    engines = LinkedHashSet(raw.engines.ifEmpty { listOf("searxng") }),
                    engineRanks = ranks,
                    publishedDate = raw.publishedDate,
                    thumbnailUrl = TextAnalysis.safeUrl(raw.thumbnailUrl),
                    imgSrc = TextAnalysis.safeUrl(raw.imgSrc),
                    resolution = raw.resolution,
                    fileExtension = fileExt,
                    mergedSources = mutableListOf(),
                    shingles = TextAnalysis.buildShingles("${raw.title} ${raw.content}")
                )
            } else {
                mergeInto(existing, raw, fileExt, isNearDuplicate = false)
            }
        }

        // 3. Shingle Near-Duplicate Merging (3-word Jaccard >= threshold)
        val dedupedDocs = mutableListOf<MergedDoc>()
        val threshold = config.shingleThreshold.toDouble().coerceIn(0.5, 0.99)
        for (doc in canonicalMap.values) {
            if (mode == SearchMode.IMAGES || doc.shingles.size < 3) {
                dedupedDocs.add(doc)
                continue
            }
            val nearMatch = dedupedDocs.firstOrNull { existing ->
                existing.shingles.size >= 3 &&
                    TextAnalysis.jaccardSimilarity(existing.shingles, doc.shingles) >= threshold
            }
            if (nearMatch != null) {
                doc.engines.forEach { nearMatch.engines.add(it) }
                doc.engineRanks.forEach { (eng, rank) ->
                    val cur = nearMatch.engineRanks[eng]
                    if (cur == null || rank < cur) nearMatch.engineRanks[eng] = rank
                }
                if (doc.content.length > nearMatch.content.length) {
                    nearMatch.content = doc.content
                }
                nearMatch.mergedSources.add(doc.rootDomain)
            } else {
                dedupedDocs.add(doc)
            }
        }

        // 4. Tokenize fields & compute corpus statistics for BM25F
        val n = dedupedDocs.size.toDouble()
        val titleTokensList = dedupedDocs.map { TextAnalysis.tokenize(it.title) }
        val urlTokensList = dedupedDocs.map { TextAnalysis.tokenize("${it.host} ${TextAnalysis.formatDisplayUrl(it.url)}") }
        val contentTokensList = dedupedDocs.map { TextAnalysis.tokenize(it.content) }

        val titleStemsList = titleTokensList.map { tokens -> tokens.map { TextAnalysis.stemToken(it) } }
        val urlStemsList = urlTokensList.map { tokens -> tokens.map { TextAnalysis.stemToken(it) } }
        val contentStemsList = contentTokensList.map { tokens -> tokens.map { TextAnalysis.stemToken(it) } }

        val avgTitleLen = max(1.0, titleTokensList.sumOf { it.size } / n)
        val avgUrlLen = max(1.0, urlTokensList.sumOf { it.size } / n)
        val avgContentLen = max(1.0, contentTokensList.sumOf { it.size } / n)

        val queryPairs = parsedQuery.terms.zip(parsedQuery.stemmedTerms)

        val dfMap = HashMap<String, Int>()
        for ((exactTerm, stemTerm) in queryPairs) {
            var count = 0
            for (i in dedupedDocs.indices) {
                val hasTerm = exactTerm in titleTokensList[i] ||
                    exactTerm in urlTokensList[i] ||
                    exactTerm in contentTokensList[i] ||
                    stemTerm in titleStemsList[i] ||
                    stemTerm in urlStemsList[i] ||
                    stemTerm in contentStemsList[i] ||
                    (config.enableFuzzyMatching && (
                        titleTokensList[i].any { TextAnalysis.isFuzzyMatch(exactTerm, it) } ||
                            contentTokensList[i].any { TextAnalysis.isFuzzyMatch(exactTerm, it) }
                        ))
                if (hasTerm) count++
            }
            dfMap[stemTerm] = count
        }

        // 4B. Precompute TREC-7 Stage-1 retrieval signals (HMM Language Model, Hybrid N-Gram, INQUERY Pivoted)
        val combinedDocStems = dedupedDocs.indices.map { i -> titleStemsList[i] + contentStemsList[i] }
        val combinedDocTokens = dedupedDocs.indices.map { i -> titleTokensList[i] + contentTokensList[i] }
        val combinedDocTexts = dedupedDocs.map { "${it.title} ${it.content}" }

        val hmmScores = if (config.hmmLanguageModelWeight > 0f) {
            Trec7RetrievalModels.computeHmmLanguageModelScores(parsedQuery.stemmedTerms, combinedDocStems)
        } else {
            List(dedupedDocs.size) { 0.0 }
        }

        val ngramScores = if (config.hybridNgramWeight > 0f) {
            Trec7RetrievalModels.computeHybridNgramScores(parsedQuery.terms.joinToString(" "), combinedDocTexts)
        } else {
            List(dedupedDocs.size) { 0.0 }
        }

        val inqueryScores = if (config.inqueryBeliefWeight > 0f) {
            Trec7RetrievalModels.computeInqueryPivotedScores(parsedQuery.stemmedTerms, combinedDocStems)
        } else {
            List(dedupedDocs.size) { 0.0 }
        }

        val phoneticScores = if (config.enablePhoneticMode && config.phoneticResilienceWeight > 0f) {
            Trec7AdvancedEngines.computePhoneticResilienceScores(parsedQuery.terms, combinedDocTokens)
        } else {
            List(dedupedDocs.size) { 0.0 }
        }

        val rocchioDeltas = if (positiveFeedbackIds.isNotEmpty() || negativeFeedbackIds.isNotEmpty()) {
            Trec7AdvancedEngines.computeRocchioFeedbackAdjustments(
                docIds = dedupedDocs.map { it.id },
                docTokensList = combinedDocTokens,
                positiveIds = positiveFeedbackIds,
                negativeIds = negativeFeedbackIds
            )
        } else {
            List(dedupedDocs.size) { 0.0 }
        }

        // 5. Stage-1 Score every deduplicated candidate
        val stage1Candidates = dedupedDocs.mapIndexed { idx, doc ->
            val tExact = titleTokensList[idx]
            val uExact = urlTokensList[idx]
            val cExact = contentTokensList[idx]
            val tStem = titleStemsList[idx]
            val uStem = urlStemsList[idx]
            val cStem = contentStemsList[idx]

            var bm25fSum = 0.0
            var matchedUnique = 0
            var fuzzyCount = 0

            for ((exactTerm, stemTerm) in queryPairs) {
                val (tfTitle, fuzzyT) = weightedTf(exactTerm, stemTerm, tExact, tStem, config.enableFuzzyMatching)
                val (tfUrl, fuzzyU) = weightedTf(exactTerm, stemTerm, uExact, uStem, config.enableFuzzyMatching)
                val (tfContent, fuzzyC) = weightedTf(exactTerm, stemTerm, cExact, cStem, config.enableFuzzyMatching)

                if (tfTitle > 0.0 || tfUrl > 0.0 || tfContent > 0.0) {
                    matchedUnique++
                    if (fuzzyT || fuzzyU || fuzzyC) fuzzyCount++
                }

                val normTitle = tfTitle / ((1.0 - B_TITLE) + B_TITLE * (tExact.size / avgTitleLen))
                val normUrl = tfUrl / ((1.0 - B_URL) + B_URL * (uExact.size / avgUrlLen))
                val normContent = tfContent / ((1.0 - B_CONTENT) + B_CONTENT * (cExact.size / avgContentLen))

                val pseudoTf = config.titleFieldWeight * normTitle +
                    config.urlFieldWeight * normUrl +
                    config.contentFieldWeight * normContent

                if (pseudoTf > 0.0) {
                    val df = (dfMap[stemTerm] ?: 0).toDouble()
                    val idf = ln(1.0 + ((n - df + 0.5) / (df + 0.5)).coerceAtLeast(0.01))
                    bm25fSum += idf * ((pseudoTf * (BM25_K1 + 1.0)) / (pseudoTf + BM25_K1))
                }
            }

            // Reciprocal Rank Fusion (RRF)
            val rrfRaw = doc.engineRanks.values.sumOf { rank -> 1.0 / (RRF_K + rank.coerceAtLeast(1)) }
            val rrfScaled = rrfRaw * RRF_K

            // Query Coverage (AND-ness)
            val totalQ = queryPairs.size
            val coverageRatio = if (totalQ == 0) 1.0 else matchedUnique.toDouble() / totalQ.toDouble()
            val coverageMultiplier = if (totalQ <= 1) {
                1.0
            } else {
                (1.0 + config.coverageBoost * (coverageRatio - 0.5)).coerceAtLeast(0.35)
            }

            // Minimum-Span Proximity
            val combinedStems = tStem + cStem
            val proximityScore = computeProximityScore(parsedQuery.stemmedTerms, combinedStems) * config.proximityWeight

            // Exact Phrase & Full-Query Contiguous Bonus
            val lowerTitle = doc.title.lowercase(Locale.ROOT)
            val lowerContent = doc.content.lowercase(Locale.ROOT)
            var phraseRaw = 0.0
            for (phrase in parsedQuery.exactPhrases) {
                if (lowerTitle.contains(phrase)) phraseRaw += 1.6
                if (lowerContent.contains(phrase)) phraseRaw += 0.9
            }
            val fullClean = parsedQuery.terms.joinToString(" ")
            if (parsedQuery.terms.size >= 2 && fullClean.isNotBlank()) {
                if (lowerTitle.contains(fullClean)) phraseRaw += 1.4
                else if (lowerContent.contains(fullClean)) phraseRaw += 0.7
            }
            val phraseBonus = phraseRaw * config.phraseBoost

            // Exponential Freshness Decay Bonus
            val pubYear = TextAnalysis.extractPublishedYear(doc.publishedDate, doc.title)
            val ageDays = TextAnalysis.estimateAgeDays(doc.publishedDate)
            val freshnessBonus = if (ageDays != null && config.freshnessWeight > 0f) {
                val decay = exp(-ln(2.0) * (ageDays / FRESHNESS_HALF_LIFE_DAYS))
                decay * config.freshnessWeight.toDouble() * 1.4
            } else {
                0.0
            }

            // Document Mode Bonus
            val isDoc = doc.fileExtension != null && doc.fileExtension in TextAnalysis.DOCUMENT_EXTENSIONS
            val docModeBonus = when (mode) {
                SearchMode.DOCUMENTS -> if (isDoc) 2.5 else -1.5
                else -> 0.0
            }

            // Trusted Domain Boost Multiplier
            val isBoosted = isDomainMatched(doc.host, doc.rootDomain, normalizedBoosted)
            val boostMult = if (isBoosted) DOMAIN_BOOST_FACTOR else 1.0

            val hmmSignal = hmmScores[idx] * config.hmmLanguageModelWeight
            val ngramSignal = ngramScores[idx] * config.hybridNgramWeight
            val inquerySignal = inqueryScores[idx] * config.inqueryBeliefWeight
            val phoneticSignal = phoneticScores[idx] * config.phoneticResilienceWeight
            val rocchioDelta = rocchioDeltas[idx]

            val baselineCore = (bm25fSum * config.bm25fWeight) * coverageMultiplier +
                (rrfScaled * config.rrfWeight) +
                docModeBonus

            val stage1Core = (
                baselineCore +
                    hmmSignal +
                    ngramSignal +
                    inquerySignal +
                    phoneticSignal +
                    proximityScore +
                    phraseBonus +
                    freshnessBonus +
                    rocchioDelta
                ) * boostMult

            ScoredCandidate(
                doc = doc,
                bm25f = bm25fSum,
                rrf = rrfScaled,
                hmmLmScore = hmmScores[idx],
                hybridNgramScore = ngramScores[idx],
                inqueryBeliefScore = inqueryScores[idx],
                twoStagePrfBonus = 0.0,
                spreadingActivationScore = 0.0,
                phoneticScore = phoneticScores[idx],
                rocchioFeedbackDelta = rocchioDelta,
                baselineCoreScore = baselineCore,
                coverageRatio = coverageRatio,
                coverageMultiplier = coverageMultiplier,
                proximityScore = proximityScore,
                phraseBonus = phraseBonus,
                freshnessBonus = freshnessBonus,
                domainBoostMultiplier = boostMult,
                docModeBonus = docModeBonus,
                baseScore = max(0.01, stage1Core),
                matchedTerms = matchedUnique,
                totalQueryTerms = totalQ,
                fuzzyMatches = fuzzyCount,
                publishedYear = pubYear
            )
        }

        // 5B. TREC-7 Stage-2 Re-Ranking: Two-Stage PRF (SNU) + Spreading Activation (PIRCS/Mercure)
        val stage1ScoreList = stage1Candidates.map { it.baseScore }
        val twoStageScores = if (config.twoStagePrfWeight > 0f && mode != SearchMode.IMAGES) {
            Trec7RetrievalModels.computeTwoStagePrfScores(
                stage1Scores = stage1ScoreList,
                docTokensList = combinedDocTokens,
                queryTerms = parsedQuery.terms.toSet()
            )
        } else {
            List(stage1Candidates.size) { 0.0 }
        }

        val spreadingScores = if (config.spreadingActivationWeight > 0f && mode != SearchMode.IMAGES) {
            Trec7RetrievalModels.computeSpreadingActivationScores(
                stage1Scores = stage1ScoreList,
                docStemsList = combinedDocStems,
                queryStems = parsedQuery.stemmedTerms.toSet()
            )
        } else {
            List(stage1Candidates.size) { 0.0 }
        }

        val candidates = stage1Candidates.mapIndexed { idx, cand ->
            val prfBonus = twoStageScores[idx] * config.twoStagePrfWeight
            val spreadBonus = spreadingScores[idx] * config.spreadingActivationWeight
            cand.copy(
                twoStagePrfBonus = twoStageScores[idx],
                spreadingActivationScore = spreadingScores[idx],
                baseScore = max(0.01, cand.baseScore + (prfBonus + spreadBonus) * cand.domainBoostMultiplier)
            )
        }

        // 6. Greedy MMR / Domain Diversity Re-Ranking
        val remaining = candidates.toMutableList()
        val domainCounts = HashMap<String, Int>()
        val finalRanked = ArrayList<RankedSearchResult>(remaining.size)
        val penalty = config.diversityPenalty.toDouble().coerceIn(0.0, 0.85)

        while (remaining.isNotEmpty()) {
            var bestIdx = 0
            var bestAdjusted = Double.NEGATIVE_INFINITY
            var bestMult = 1.0

            for (i in remaining.indices) {
                val cand = remaining[i]
                val countSoFar = domainCounts[cand.doc.rootDomain] ?: 0
                val mult = (1.0 - penalty).pow(countSoFar.toDouble())
                val adjusted = cand.baseScore * mult
                if (adjusted > bestAdjusted) {
                    bestAdjusted = adjusted
                    bestIdx = i
                    bestMult = mult
                }
            }

            val winner = remaining.removeAt(bestIdx)
            val doc = winner.doc
            val noise = NoiseShield.assess(
                url = doc.url,
                host = doc.host,
                rootDomain = doc.rootDomain,
                title = doc.title,
                snippet = doc.content,
                coverageRatio = winner.coverageRatio,
                queryTermCount = winner.totalQueryTerms
            )
            if (noiseShieldMode == NoiseShieldMode.STRICT_SIGNAL &&
                NoiseSignalKind.LOW_RELEVANCE in noise.signals
            ) {
                continue
            }
            val noisePenaltyFactor = (1.0 - noise.score * 0.55).coerceIn(0.2, 1.0)
            val penalizedScore = max(0.01, bestAdjusted * noisePenaltyFactor)
            val penaltyApplied = bestAdjusted - penalizedScore

            domainCounts[doc.rootDomain] = (domainCounts[doc.rootDomain] ?: 0) + 1
            val isDoc = doc.fileExtension != null && doc.fileExtension in TextAnalysis.DOCUMENT_EXTENSIONS

            finalRanked.add(
                RankedSearchResult(
                    id = doc.id,
                    title = doc.title,
                    url = doc.url,
                    displayUrl = TextAnalysis.formatDisplayUrl(doc.url),
                    rootDomain = doc.rootDomain,
                    content = doc.content,
                    engines = doc.engines.toList(),
                    engineRanks = doc.engineRanks.toMap(),
                    publishedDate = doc.publishedDate,
                    publishedYear = winner.publishedYear,
                    thumbnailUrl = doc.thumbnailUrl,
                    imgSrc = doc.imgSrc,
                    resolution = doc.resolution,
                    fileExtension = doc.fileExtension,
                    isDocument = isDoc,
                    isDomainBoosted = winner.domainBoostMultiplier > 1.01,
                    breakdown = ScoreBreakdown(
                        bm25f = winner.bm25f,
                        rrf = winner.rrf,
                        coverageRatio = winner.coverageRatio,
                        coverageMultiplier = winner.coverageMultiplier,
                        proximityScore = winner.proximityScore,
                        phraseBonus = winner.phraseBonus,
                        freshnessBonus = winner.freshnessBonus,
                        domainBoostMultiplier = winner.domainBoostMultiplier,
                        docModeBonus = winner.docModeBonus,
                        diversityMultiplier = bestMult,
                        finalScore = penalizedScore,
                        matchedTerms = winner.matchedTerms,
                        totalQueryTerms = winner.totalQueryTerms,
                        fuzzyMatches = winner.fuzzyMatches,
                        mergedDuplicateCount = doc.mergedSources.size,
                        hmmLmScore = winner.hmmLmScore,
                        hybridNgramScore = winner.hybridNgramScore,
                        inqueryBeliefScore = winner.inqueryBeliefScore,
                        twoStagePrfBonus = winner.twoStagePrfBonus,
                        spreadingActivationScore = winner.spreadingActivationScore,
                        phoneticScore = winner.phoneticScore,
                        rocchioFeedbackDelta = winner.rocchioFeedbackDelta,
                        noiseScore = noise.score,
                        noisePenaltyApplied = penaltyApplied
                    ),
                    mergedSources = doc.mergedSources.toList(),
                    noiseSignals = noise.signals,
                    networkScope = noise.networkScope,
                    onionVersion = noise.onionVersion
                )
            )
        }

        // 6B. CLARIT Adaptive Filtering Threshold Calibration & Document Relevance Classification
        val calibration = Trec7RetrievalModels.calibrateAdaptiveThreshold(
            finalRanked.map { it.breakdown.finalScore }
        )
        val calibratedRanked = finalRanked.mapIndexed { idx, item ->
            item.copy(
                breakdown = item.breakdown.copy(
                    calibratedProbability = calibration.probabilities.getOrElse(idx) { 0.5 },
                    relevanceTier = calibration.tiers.getOrElse(idx) { "Relevant" }
                )
            )
        }

        // 7. Apply secondary sort order when requested by user
        val ordered = when (sortOrder) {
            SortOrder.HYBRID -> calibratedRanked
            SortOrder.HMM_LM -> calibratedRanked.sortedWith(
                compareByDescending<RankedSearchResult> { it.breakdown.hmmLmScore }
                    .thenByDescending { it.breakdown.finalScore }
            )
            SortOrder.CALIBRATED -> calibratedRanked.sortedWith(
                compareByDescending<RankedSearchResult> { it.breakdown.calibratedProbability }
                    .thenByDescending { it.breakdown.finalScore }
            )
            SortOrder.CONSENSUS -> calibratedRanked.sortedByDescending { it.breakdown.rrf }
            SortOrder.FRESHNESS -> calibratedRanked.sortedWith(
                compareByDescending<RankedSearchResult> { it.publishedDate ?: "" }
                    .thenByDescending { it.breakdown.finalScore }
            )
            SortOrder.COVERAGE -> calibratedRanked.sortedWith(
                compareByDescending<RankedSearchResult> { it.breakdown.coverageRatio }
                    .thenByDescending { it.breakdown.finalScore }
            )
            SortOrder.FILETYPE -> calibratedRanked.sortedWith(
                compareBy<RankedSearchResult> {
                    val ext = it.fileExtension ?: FileCatalog.inferExtension(it.url, "a")
                    FileCatalog.categorize(ext, "a").ordinal
                }
                    .thenBy { (it.fileExtension ?: FileCatalog.inferExtension(it.url, "a")).lowercase(Locale.ROOT) }
                    .thenByDescending { it.breakdown.finalScore }
            )
            SortOrder.DOMAIN -> calibratedRanked.sortedWith(
                compareBy<RankedSearchResult> { it.rootDomain.lowercase(Locale.ROOT) }
                    .thenByDescending { it.breakdown.finalScore }
            )
        }

        // 8. TREC Evaluation Lab: Compute Rank-Diff & Kendall-Tau vs pure BM25F+RRF baseline
        val baselineIds = stage1Candidates
            .sortedByDescending { it.baselineCoreScore }
            .map { it.doc.id }
        val comparison = Trec7AdvancedEngines.computeRankComparison(
            currentIds = ordered.map { it.id },
            baselineIds = baselineIds,
            baselineLabel = "BM25F+RRF"
        )
        val withRankDeltas = ordered.map { item ->
            item.copy(
                breakdown = item.breakdown.copy(
                    rankDeltaVsBaseline = comparison.rankDeltas[item.id] ?: 0
                )
            )
        }
        return withRankDeltas to comparison
    }

    private fun weightedTf(
        exactTerm: String,
        stemTerm: String,
        exactTokens: List<String>,
        stemTokens: List<String>,
        enableFuzzy: Boolean
    ): Pair<Double, Boolean> {
        var score = 0.0
        var usedFuzzy = false
        for (i in exactTokens.indices) {
            when {
                exactTokens[i] == exactTerm -> score += 1.0
                stemTokens[i] == stemTerm -> score += STEM_MATCH_WEIGHT
                enableFuzzy && TextAnalysis.isFuzzyMatch(exactTerm, exactTokens[i]) -> {
                    score += FUZZY_MATCH_WEIGHT
                    usedFuzzy = true
                }
            }
        }
        return score to usedFuzzy
    }

    private fun computeProximityScore(queryStems: List<String>, docStems: List<String>): Double {
        val uniqueTargets = queryStems.distinct().toSet()
        if (uniqueTargets.size < 2 || docStems.size < 2) return 0.0

        val positions = mutableListOf<Pair<Int, String>>()
        for (i in docStems.indices) {
            val token = docStems[i]
            if (token in uniqueTargets) {
                positions.add(i to token)
            }
        }

        val presentTerms = positions.map { it.second }.toSet()
        if (presentTerms.size < 2) return 0.0

        val needed = presentTerms.size
        val windowCounts = HashMap<String, Int>()
        var formed = 0
        var left = 0
        var minSpan = Int.MAX_VALUE

        for (right in positions.indices) {
            val (rightPos, rightTerm) = positions[right]
            val c = (windowCounts[rightTerm] ?: 0) + 1
            windowCounts[rightTerm] = c
            if (c == 1) formed++

            while (formed == needed && left <= right) {
                val (leftPos, leftTerm) = positions[left]
                val span = (rightPos - leftPos) + 1
                if (span < minSpan) minSpan = span
                val lc = (windowCounts[leftTerm] ?: 1) - 1
                windowCounts[leftTerm] = lc
                if (lc == 0) formed--
                left++
            }
        }

        if (minSpan == Int.MAX_VALUE) return 0.0
        val density = min(1.0, needed.toDouble() / minSpan.toDouble())
        val coverageWeight = needed.toDouble() / uniqueTargets.size.toDouble()
        return density * coverageWeight * 2.0
    }

    private fun mergeInto(
        target: MergedDoc,
        incoming: RawSearchResult,
        fileExt: String?,
        isNearDuplicate: Boolean
    ) {
        incoming.engines.forEach { target.engines.add(it) }
        incoming.engineRanks.forEach { (eng, rank) ->
            val current = target.engineRanks[eng]
            if (current == null || rank < current) target.engineRanks[eng] = rank
        }
        if (incoming.content.length > target.content.length) {
            target.content = incoming.content
        }
        if (target.title.length < incoming.title.length && incoming.title.isNotBlank()) {
            target.title = incoming.title
        }
        if (target.thumbnailUrl == null) target.thumbnailUrl = TextAnalysis.safeUrl(incoming.thumbnailUrl)
        if (target.imgSrc == null) target.imgSrc = TextAnalysis.safeUrl(incoming.imgSrc)
        if (target.resolution == null) target.resolution = incoming.resolution
        if (target.publishedDate == null) target.publishedDate = incoming.publishedDate
        if (target.fileExtension == null) target.fileExtension = fileExt
        if (isNearDuplicate) target.mergedSources.add(TextAnalysis.extractRootDomain(incoming.url))
    }

    private fun isDomainMatched(host: String, root: String, list: Set<String>): Boolean {
        if (list.isEmpty()) return false
        return list.any { b ->
            host == b || root == b || host.endsWith(".$b")
        }
    }

    private fun matchesOrBranch(
        branch: String,
        host: String,
        root: String,
        tld: String,
        netScope: String,
        fileExt: String?,
        urlLower: String,
        titleLower: String,
        combinedLower: String
    ): Boolean {
        val clean = branch.trim().lowercase(Locale.ROOT)
        return when {
            clean.startsWith("site:") -> {
                val target = clean.removePrefix("site:").removePrefix("www.")
                host == target || host.endsWith(".$target") || root == target
            }
            clean.startsWith("tld:") -> {
                val target = clean.removePrefix("tld:").removePrefix(".")
                tld == target || host.endsWith(".$target")
            }
            clean.startsWith("net:") -> {
                val target = clean.removePrefix("net:").removePrefix(".")
                when (target) {
                    "clearnet" -> !NoiseShield.isDarknetOrPrivacyHost(host)
                    "darknet", "privacy" -> NoiseShield.isDarknetOrPrivacyHost(host)
                    else -> netScope == target
                }
            }
            clean.startsWith("filetype:") || clean.startsWith("ext:") -> {
                val target = clean.substringAfter(':').removePrefix(".")
                fileExt?.equals(target, ignoreCase = true) == true || urlLower.contains(".$target")
            }
            clean.startsWith("inurl:") -> urlLower.contains(clean.removePrefix("inurl:"))
            clean.startsWith("intitle:") -> titleLower.contains(clean.removePrefix("intitle:"))
            else -> combinedLower.contains(clean.trim('"'))
        }
    }

    private fun satisfiesProximity(
        tokens: List<String>,
        termA: String,
        termB: String,
        maxDistance: Int
    ): Boolean {
        val stemA = TextAnalysis.stemToken(termA)
        val stemB = TextAnalysis.stemToken(termB)
        var lastA = -1
        var lastB = -1
        for (i in tokens.indices) {
            val tok = tokens[i]
            val stem = TextAnalysis.stemToken(tok)
            if (tok == termA || stem == stemA) {
                lastA = i
                if (lastB >= 0 && (lastA - lastB) <= maxDistance) return true
            }
            if (tok == termB || stem == stemB) {
                lastB = i
                if (lastA >= 0 && (lastB - lastA) <= maxDistance) return true
            }
        }
        return false
    }
}
