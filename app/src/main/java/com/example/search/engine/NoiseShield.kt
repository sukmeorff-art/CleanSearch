package com.example.search.engine

import java.util.Locale

enum class NoiseShieldMode(val label: String, val shortLabel: String, val description: String) {
    OFF("Off (Flag only)", "Off", "Annotate ads and spam without hiding any results."),
    STRIP_SPONSORED("Strip Ads & Affiliates", "No Ads", "Hide confirmed ads, sponsored redirects, and affiliate traps."),
    STRICT_SIGNAL("Strict Anti-Noise", "Strict", "Also hide SEO content farms, coupon spam, dead v2 .onion links, and low-match false positives.")
}

enum class NoiseSignalKind(val label: String) {
    SPONSORED("Sponsored"),
    AD_REDIRECT("Ad Redirect"),
    AFFILIATE("Affiliate"),
    CONTENT_FARM("SEO Farm"),
    CLICKBAIT("Clickbait"),
    TRACKING("Tracking"),
    DEAD_ONION_V2("Dead v2 .onion"),
    LOW_RELEVANCE("False Positive")
}

data class NoiseAssessment(
    val score: Double, // 0.0 (clean) -> 1.0 (heavy noise)
    val signals: List<NoiseSignalKind>,
    val isHardSponsored: Boolean,
    val isLowSignalSpam: Boolean,
    val isTrackingHeavy: Boolean,
    val networkScope: String, // clearnet, onion, i2p, ipfs, gov, edu, academic
    val onionVersion: String? = null // "v3", "v2", or null
) {
    val isClean: Boolean get() = signals.isEmpty()
}

object NoiseShield {

    private val AD_REDIRECT_DOMAINS = setOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com",
        "adservice.google.com", "taboola.com", "outbrain.com", "criteo.com",
        "amazon-adsystem.com", "clickbank.net", "clickbank.com", "skimresources.com",
        "go.skimresources.com", "shareasale.com", "cj.com", "anrdoezrs.net",
        "dpbolvw.net", "jdoqocy.com", "kqzyfj.com", "tkqlhce.com", "awin1.com",
        "impact.com", "impactradius.com", "pepperjam.com", "rakutenadvertising.com",
        "linksynergy.com", "partnerize.com", "adroll.com", "bingads.microsoft.com",
        "bat.bing.com", "tradedoubler.com", "avantlink.com", "viglink.com", "redirectingat.com"
    )

    private val CONTENT_FARM_DOMAINS = setOf(
        "pinterest.com", "pinterest.co.uk", "pinterest.ca", "pinterest.de",
        "ehow.com", "answers.com", "buzzfeed.com", "screenrant.com",
        "gamerant.com", "cbr.com", "thethings.com", "listverse.com",
        "retailmenot.com", "coupons.com", "groupon.com", "honey.com",
        "slickdeals.net", "dealnews.com", "quora.com", "softonic.com",
        "cnetdownload.com", "download.cnet.com", "copytrans.net"
    )

    private val SCRAPER_MIRROR_DOMAINS = setOf(
        "ampproject.org", "webcache.googleusercontent.com", "translate.goog",
        "12ft.io", "archive.is", "archive.today", "archive.ph"
    )

    private val ACADEMIC_DOMAINS = setOf(
        "arxiv.org", "semanticscholar.org", "dl.acm.org", "ieeexplore.ieee.org",
        "pubmed.ncbi.nlm.nih.gov", "ncbi.nlm.nih.gov", "pmc.ncbi.nlm.nih.gov",
        "scholar.google.com", "springer.com", "link.springer.com",
        "nature.com", "science.org", "cell.com", "sciencedirect.com",
        "wiley.com", "onlinelibrary.wiley.com", "tandfonline.com", "jstor.org",
        "zenodo.org", "osf.io", "biorxiv.org", "medrxiv.org", "ssrn.com",
        "nist.gov", "trec.nist.gov", "aclanthology.org", "openreview.net",
        "core.ac.uk", "hal.science", "researchgate.net", "mit.edu", "stanford.edu"
    )

    private val SPONSORED_URL_SEGMENTS = listOf(
        "/sponsored/", "/sponsor/", "/advertorial/", "/advertisement/",
        "/ads/", "/adclick", "/clicktrack", "/track/click", "/affiliate/",
        "/promo-code", "/coupon-code", "/paid-content/", "/partner-content/",
        "/out?", "/go/offer", "/redirect?url="
    )

    private val AFFILIATE_QUERY_KEYS = setOf(
        "aff", "aff_id", "affiliate", "affiliate_id", "affid", "partner",
        "partner_id", "sponsored", "sponsor", "campaign_id", "ad_id", "adgroup",
        "tag", "ascsubtag", "smid", "clickid", "irclickid", "cjevent", "sscid",
        "gclid", "gclsrc", "msclkid", "fbclid", "dclid", "wbraid", "gbraid"
    )

    private val TRACKING_QUERY_KEYS = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "mc_cid", "mc_eid", "igshid", "yclid", "_hsenc", "_hsmi", "mkt_tok"
    )

    private val SPONSORED_TEXT_PATTERNS = listOf(
        Regex("\\b(sponsored\\s+(?:post|content|article|by|result|listing|link)|paid\\s+partnership|paid\\s+promotion|advertisement)\\b", RegexOption.IGNORE_CASE),
        Regex("\\[(?:ad|sponsored|promoted)]", RegexOption.IGNORE_CASE),
        Regex("\\b(we\\s+(?:may\\s+)?earn\\s+(?:a\\s+)?commission|affiliate\\s+links?|affiliate\\s+disclosure|commissions\\s+earned)\\b", RegexOption.IGNORE_CASE)
    )

    private val CLICKBAIT_TITLE_PATTERNS = listOf(
        Regex("\\b(top\\s+(?:5|7|10|12|15|20|25|50)\\s+best|best\\s+.*\\s+(?:in|for)\\s+202\\d|you\\s+won'?t\\s+believe|shocking\\s+truth|doctors\\s+hate|buy\\s+now|limited\\s+time\\s+offer)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(coupon\\s+code|promo\\s+code|discount\\s+code|%\\s*off\\s+promo|free\\s+download\\s+crack|keygen|nulled|serial\\s+key)\\b", RegexOption.IGNORE_CASE)
    )

    private val ONION_V3_REGEX = Regex("^(?:.+\\.)?([a-z2-7]{56})\\.onion$", RegexOption.IGNORE_CASE)
    private val ONION_V2_REGEX = Regex("^(?:.+\\.)?([a-z2-7]{16})\\.onion$", RegexOption.IGNORE_CASE)

    fun classifyOnionVersion(host: String): String? {
        val h = host.trim().lowercase(Locale.ROOT).substringBefore(':')
        if (!h.endsWith(".onion")) return null
        return when {
            ONION_V3_REGEX.matches(h) -> "v3"
            ONION_V2_REGEX.matches(h) -> "v2"
            else -> "unknown"
        }
    }

    fun isDarknetOrPrivacyHost(host: String): Boolean {
        val h = host.trim().lowercase(Locale.ROOT).substringBefore(':')
        return h.endsWith(".onion") || h.endsWith(".i2p") || h.endsWith(".loki") ||
            h.endsWith(".bit") || h.endsWith(".ipfs") || h.contains("ipfs.io") || h.contains("dweb.link")
    }

    fun classifyNetworkScope(url: String, host: String, rootDomain: String): String {
        val h = host.trim().lowercase(Locale.ROOT).substringBefore(':')
        val lowerUrl = url.lowercase(Locale.ROOT)
        return when {
            h.endsWith(".onion") -> "onion"
            h.endsWith(".i2p") -> "i2p"
            h.endsWith(".loki") -> "loki"
            h.endsWith(".ipfs") || lowerUrl.contains("/ipfs/") || lowerUrl.contains("/ipns/") || h.endsWith(".ipfs.dweb.link") -> "ipfs"
            h.endsWith(".gov") || h.endsWith(".mil") || h.contains(".gov.") || h.endsWith(".gc.ca") -> "gov"
            h.endsWith(".edu") || h.contains(".ac.") || h.endsWith(".edu.") -> "edu"
            rootDomain in ACADEMIC_DOMAINS || ACADEMIC_DOMAINS.any { h == it || h.endsWith(".$it") } -> "academic"
            else -> "clearnet"
        }
    }

    fun extractTld(host: String): String {
        val h = host.trim().lowercase(Locale.ROOT).substringBefore(':').trimEnd('.')
        val dot = h.lastIndexOf('.')
        return if (dot >= 0 && dot < h.length - 1) h.substring(dot + 1) else ""
    }

    fun isMirrorOrScraper(host: String, rootDomain: String): Boolean {
        val h = host.lowercase(Locale.ROOT)
        return rootDomain in SCRAPER_MIRROR_DOMAINS ||
            SCRAPER_MIRROR_DOMAINS.any { h == it || h.endsWith(".$it") } ||
            h.startsWith("amp.") ||
            h.endsWith(".amp.cloudflare.com")
    }

    fun assess(
        url: String,
        host: String,
        rootDomain: String,
        title: String,
        snippet: String,
        coverageRatio: Double = 1.0,
        queryTermCount: Int = 0
    ): NoiseAssessment {
        val lowerUrl = url.lowercase(Locale.ROOT)
        val lowerHost = host.lowercase(Locale.ROOT).substringBefore(':')
        val signals = LinkedHashSet<NoiseSignalKind>()
        var penaltyScore = 0.0
        var hardSponsored = false
        var lowSignalSpam = false
        var trackingHeavy = false

        val onionVersion = classifyOnionVersion(lowerHost)
        val networkScope = classifyNetworkScope(lowerUrl, lowerHost, rootDomain)

        if (onionVersion == "v2") {
            signals.add(NoiseSignalKind.DEAD_ONION_V2)
            lowSignalSpam = true
            penaltyScore += 0.65
        }

        // 1. Confirmed Ad / Redirect network domains
        if (rootDomain in AD_REDIRECT_DOMAINS || AD_REDIRECT_DOMAINS.any { lowerHost == it || lowerHost.endsWith(".$it") }) {
            signals.add(NoiseSignalKind.AD_REDIRECT)
            hardSponsored = true
            penaltyScore += 0.85
        }

        // 2. Sponsored URL paths
        if (SPONSORED_URL_SEGMENTS.any { lowerUrl.contains(it) }) {
            signals.add(NoiseSignalKind.SPONSORED)
            hardSponsored = true
            penaltyScore += 0.65
        }

        // 3. Affiliate & tracking query parameters
        val queryPart = lowerUrl.substringAfter('?', "")
        if (queryPart.isNotEmpty()) {
            val keys = queryPart.substringBefore('#').split('&')
                .map { it.substringBefore('=').trim() }
                .filter { it.isNotEmpty() }
            val hasAffiliateParam = keys.any { it in AFFILIATE_QUERY_KEYS }
            val trackingCount = keys.count { it in TRACKING_QUERY_KEYS || it.startsWith("utm_") }
            if (hasAffiliateParam) {
                signals.add(NoiseSignalKind.AFFILIATE)
                if (keys.any { it == "sponsored" || it == "gclid" || it == "msclkid" || it == "ad_id" || it == "aff_id" || it == "affiliate" }) {
                    hardSponsored = true
                }
                penaltyScore += 0.45
            }
            if (trackingCount >= 2) {
                signals.add(NoiseSignalKind.TRACKING)
                trackingHeavy = true
                penaltyScore += 0.15
            }
        }

        // 4. Explicit sponsored / affiliate disclosure text
        val combinedText = "$title $snippet"
        if (SPONSORED_TEXT_PATTERNS.any { it.containsMatchIn(combinedText) }) {
            signals.add(NoiseSignalKind.SPONSORED)
            hardSponsored = true
            penaltyScore += 0.60
        }

        // 5. Known SEO content farm / coupon aggregator domains
        if (rootDomain in CONTENT_FARM_DOMAINS || CONTENT_FARM_DOMAINS.any { lowerHost == it || lowerHost.endsWith(".$it") }) {
            signals.add(NoiseSignalKind.CONTENT_FARM)
            lowSignalSpam = true
            penaltyScore += 0.45
        }

        // 6. Clickbait / promo / coupon title heuristics
        val titleWords = TextAnalysis.tokenize(title)
        val hasKeywordStuffing = titleWords.size >= 8 &&
            titleWords.groupingBy { it }.eachCount().values.any { it >= 3 }
        if (CLICKBAIT_TITLE_PATTERNS.any { it.containsMatchIn(title) } || hasKeywordStuffing) {
            signals.add(NoiseSignalKind.CLICKBAIT)
            lowSignalSpam = true
            penaltyScore += 0.40
        }

        // 7. False-positive risk: multi-term query with very low coverage
        if (queryTermCount >= 3 && coverageRatio < 0.34) {
            signals.add(NoiseSignalKind.LOW_RELEVANCE)
            penaltyScore += 0.35
        }

        return NoiseAssessment(
            score = penaltyScore.coerceIn(0.0, 1.0),
            signals = signals.toList(),
            isHardSponsored = hardSponsored,
            isLowSignalSpam = lowSignalSpam,
            isTrackingHeavy = trackingHeavy,
            networkScope = networkScope,
            onionVersion = onionVersion
        )
    }

    fun shouldDrop(assessment: NoiseAssessment, mode: NoiseShieldMode): Boolean = when (mode) {
        NoiseShieldMode.OFF -> false
        NoiseShieldMode.STRIP_SPONSORED -> assessment.isHardSponsored
        NoiseShieldMode.STRICT_SIGNAL -> assessment.isHardSponsored ||
            assessment.isLowSignalSpam ||
            NoiseSignalKind.LOW_RELEVANCE in assessment.signals ||
            NoiseSignalKind.DEAD_ONION_V2 in assessment.signals
    }
}
