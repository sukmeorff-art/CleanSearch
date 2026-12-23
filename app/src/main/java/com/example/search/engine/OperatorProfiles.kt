package com.example.search.engine

import org.json.JSONArray
import org.json.JSONObject

data class OperatorProfile(
    val id: String,
    val name: String,
    val templateQuery: String,
    val description: String,
    val isBuiltIn: Boolean = false
)

enum class AutocompleteKind {
    HISTORY,
    PROFILE,
    OPERATOR
}

data class AutocompleteSuggestion(
    val label: String,
    val insertText: String,
    val kind: AutocompleteKind,
    val replaceQuery: Boolean = false
)

/**
 * Manages built-in and user-saved custom search operator profiles plus
 * fast inline autocomplete suggestions combining history, profiles, and operators.
 */
object OperatorProfiles {

    val builtInProfiles: List<OperatorProfile> = listOf(
        OperatorProfile(
            id = "builtin_academic_pdf",
            name = "Academic PDFs",
            templateQuery = "(site:.edu OR site:.ac.uk OR site:arxiv.org) filetype:pdf -sponsored",
            description = "University papers and preprints in PDF",
            isBuiltIn = true
        ),
        OperatorProfile(
            id = "builtin_clean_docs",
            name = "Clean Tech Docs",
            templateQuery = "-site:pinterest.com -site:quora.com -site:medium.com -site:w3schools.com",
            description = "Filters SEO farms and paywalled blogs",
            isBuiltIn = true
        ),
        OperatorProfile(
            id = "builtin_onion_index",
            name = "Privacy / Onion",
            templateQuery = "(site:.onion OR site:github.com OR site:archive.org) -tracker -ads",
            description = "Mirror archives and privacy resources",
            isBuiltIn = true
        ),
        OperatorProfile(
            id = "builtin_gov_data",
            name = "Gov Datasets",
            templateQuery = "(site:.gov OR site:.gov.au) (filetype:csv OR filetype:json OR filetype:pdf)",
            description = "Official public datasets and reports",
            isBuiltIn = true
        ),
        OperatorProfile(
            id = "builtin_source_assets",
            name = "Web Assets",
            templateQuery = "(filetype:js OR filetype:css OR filetype:json OR filetype:xml)",
            description = "Direct web scripts, styles, and feeds",
            isBuiltIn = true
        )
    )

    private val operatorTokens = listOf(
        "site:" to "Restrict to domain",
        "-site:" to "Exclude domain",
        "filetype:pdf" to "PDF documents",
        "filetype:csv" to "CSV datasets",
        "filetype:json" to "JSON data",
        "filetype:js" to "JavaScript files",
        "filetype:css" to "CSS stylesheets",
        "filetype:html" to "HTML pages",
        "intitle:" to "Match page title",
        "inurl:" to "Match URL path",
        "\"exact phrase\"" to "Exact phrase",
        "-sponsored" to "Drop sponsored terms",
        "before:" to "Before year/date",
        "after:" to "After year/date"
    )

    fun decodeCustomProfiles(json: String?): List<OperatorProfile> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            val list = ArrayList<OperatorProfile>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val name = obj.optString("name").trim()
                val tpl = obj.optString("templateQuery").trim()
                if (id.isNotBlank() && name.isNotBlank() && tpl.isNotBlank()) {
                    list.add(
                        OperatorProfile(
                            id = id,
                            name = name,
                            templateQuery = tpl,
                            description = obj.optString("description").trim(),
                            isBuiltIn = false
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    fun encodeCustomProfiles(profiles: List<OperatorProfile>): String {
        val arr = JSONArray()
        for (p in profiles.filter { !it.isBuiltIn }) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("templateQuery", p.templateQuery)
                    .put("description", p.description)
            )
        }
        return arr.toString()
    }

    fun mergeQueryWithProfile(currentQuery: String, profile: OperatorProfile): String {
        val base = currentQuery.trim()
        val tpl = profile.templateQuery.trim()
        if (base.isEmpty()) return tpl
        if (base.contains(tpl, ignoreCase = true)) return base
        return "$base $tpl"
    }

    fun buildAutocomplete(
        currentInput: String,
        recentHistory: List<String>,
        customProfiles: List<OperatorProfile>,
        maxItems: Int = 8
    ): List<AutocompleteSuggestion> {
        val trimmed = currentInput.trim()
        val lastToken = currentInput.substringAfterLast(' ').lowercase()
        val suggestions = ArrayList<AutocompleteSuggestion>()

        // 1. Recent history matches
        val historyMatches = if (trimmed.isEmpty()) {
            recentHistory.take(4)
        } else {
            recentHistory.filter {
                it.contains(trimmed, ignoreCase = true) && !it.equals(trimmed, ignoreCase = true)
            }.take(4)
        }
        historyMatches.forEach { h ->
            suggestions.add(
                AutocompleteSuggestion(
                    label = h,
                    insertText = h,
                    kind = AutocompleteKind.HISTORY,
                    replaceQuery = true
                )
            )
        }

        // 2. Saved/built-in operator profile matches
        val allProfiles = customProfiles + builtInProfiles
        val profileMatches = if (trimmed.isEmpty()) {
            allProfiles.take(3)
        } else {
            allProfiles.filter {
                it.name.contains(trimmed, ignoreCase = true) ||
                    (lastToken.isNotEmpty() && it.templateQuery.contains(lastToken, ignoreCase = true))
            }.take(3)
        }
        profileMatches.forEach { p ->
            suggestions.add(
                AutocompleteSuggestion(
                    label = p.name,
                    insertText = mergeQueryWithProfile(trimmed, p),
                    kind = AutocompleteKind.PROFILE,
                    replaceQuery = true
                )
            )
        }

        // 3. Operator token suggestions when user is typing a prefix like "file", "site", "-", "in"
        if (lastToken.isNotEmpty()) {
            operatorTokens.filter { (tok, _) ->
                tok.lowercase().startsWith(lastToken) || tok.lowercase().contains(lastToken)
            }.take(4).forEach { (tok, _) ->
                val prefix = currentInput.substringBeforeLast(currentInput.substringAfterLast(' '), "")
                val nextQuery = "$prefix$tok"
                suggestions.add(
                    AutocompleteSuggestion(
                        label = tok,
                        insertText = nextQuery,
                        kind = AutocompleteKind.OPERATOR,
                        replaceQuery = true
                    )
                )
            }
        }

        return suggestions.distinctBy { it.insertText.lowercase() }.take(maxItems)
    }
}
