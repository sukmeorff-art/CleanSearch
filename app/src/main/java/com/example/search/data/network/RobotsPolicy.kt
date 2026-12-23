package com.example.search.data.network

/**
 * Lightweight, pure-Kotlin robots.txt parser supporting User-agent: *,
 * Allow, Disallow prefix rules (longest-match wins), and Crawl-delay directives.
 */
data class RobotsRules(
    val allowPrefixes: List<String> = emptyList(),
    val disallowPrefixes: List<String> = emptyList(),
    val crawlDelayMs: Long = 0L
) {
    fun isAllowed(path: String): Boolean {
        val target = if (path.startsWith("/")) path else "/$path"
        var bestAllowLen = -1
        for (allow in allowPrefixes) {
            if (allow.isNotEmpty() && target.startsWith(allow) && allow.length > bestAllowLen) {
                bestAllowLen = allow.length
            }
        }
        var bestDisallowLen = -1
        for (disallow in disallowPrefixes) {
            if (disallow.isNotEmpty() && target.startsWith(disallow) && disallow.length > bestDisallowLen) {
                bestDisallowLen = disallow.length
            }
        }
        if (bestDisallowLen < 0) return true
        return bestAllowLen >= bestDisallowLen
    }
}

object RobotsPolicy {
    fun parse(robotsTxt: String, userAgentToken: String = "cleansearch"): RobotsRules {
        val agentLower = userAgentToken.lowercase()
        val starAllow = ArrayList<String>()
        val starDisallow = ArrayList<String>()
        var starDelay = 0L

        val specificAllow = ArrayList<String>()
        val specificDisallow = ArrayList<String>()
        var specificDelay = 0L
        var sawSpecific = false

        var currentMatchesStar = false
        var currentMatchesSpecific = false

        for (rawLine in robotsTxt.lineSequence()) {
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue

            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()

            when (key) {
                "user-agent" -> {
                    val ua = value.lowercase()
                    currentMatchesStar = ua == "*"
                    currentMatchesSpecific = ua.contains(agentLower)
                    if (currentMatchesSpecific) sawSpecific = true
                }
                "disallow" -> if (value.isNotEmpty()) {
                    if (currentMatchesSpecific) specificDisallow.add(value)
                    else if (currentMatchesStar) starDisallow.add(value)
                }
                "allow" -> if (value.isNotEmpty()) {
                    if (currentMatchesSpecific) specificAllow.add(value)
                    else if (currentMatchesStar) starAllow.add(value)
                }
                "crawl-delay" -> {
                    val sec = value.toDoubleOrNull()
                    if (sec != null && sec > 0.0) {
                        val ms = (sec * 1000.0).toLong().coerceIn(0L, 10_000L)
                        if (currentMatchesSpecific) specificDelay = ms
                        else if (currentMatchesStar) starDelay = ms
                    }
                }
            }
        }

        return if (sawSpecific) {
            RobotsRules(specificAllow, specificDisallow, specificDelay)
        } else {
            RobotsRules(starAllow, starDisallow, starDelay)
        }
    }

    fun extractPath(url: String): String {
        val afterScheme = url.substringAfter("://", missingDelimiterValue = url)
        val slashIdx = afterScheme.indexOf('/')
        if (slashIdx < 0) return "/"
        return afterScheme.substring(slashIdx).substringBefore('#').ifBlank { "/" }
    }
}
