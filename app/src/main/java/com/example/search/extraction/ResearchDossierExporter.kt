package com.example.search.extraction

import com.example.search.engine.RankedSearchResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NoiseFilterSummary(
    val totalRemoved: Int = 0,
    val sponsoredCount: Int = 0,
    val trackerCount: Int = 0
)

/**
 * Pure-Kotlin generator for self-contained, responsive HTML research dossiers.
 * All dynamic text and URLs are strictly HTML-escaped to prevent XSS inside exported reports.
 */
object ResearchDossierExporter {

    fun buildHtmlDossier(
        query: String,
        results: List<RankedSearchResult>,
        corpusExtraction: CorpusExtraction? = null,
        noiseSummary: NoiseFilterSummary? = null,
        generatedAtMs: Long = System.currentTimeMillis()
    ): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(generatedAtMs))
        val escQuery = escapeHtml(query.ifBlank { "CleanSearch Research" })
        val sb = StringBuilder(8192)

        sb.append(
            """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1" />
              <title>CleanSearch Dossier — $escQuery</title>
              <style>
                :root { color-scheme: light dark; --bg: #0f172a; --card: #1e293b; --fg: #f1f5f9; --muted: #94a3b8; --accent: #38bdf8; --border: #334155; }
                @media (prefers-color-scheme: light) { :root { --bg: #f8fafc; --card: #ffffff; --fg: #0f172a; --muted: #475569; --accent: #0284c7; --border: #cbd5e1; } }
                * { box-sizing: border-box; }
                body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: var(--bg); color: var(--fg); line-height: 1.55; padding: 24px 16px; }
                .wrap { max-width: 960px; margin: 0 auto; }
                header { border-bottom: 2px solid var(--border); padding-bottom: 16px; margin-bottom: 20px; }
                h1 { margin: 0 0 6px; font-size: 1.65rem; }
                h2 { margin: 22px 0 10px; font-size: 1.2rem; color: var(--accent); }
                .meta { color: var(--muted); font-size: 0.9rem; }
                .stats { display: flex; flex-wrap: wrap; gap: 10px; margin: 14px 0 0; }
                .pill { background: var(--card); border: 1px solid var(--border); border-radius: 999px; padding: 4px 12px; font-size: 0.82rem; }
                .card { background: var(--card); border: 1px solid var(--border); border-radius: 12px; padding: 14px 16px; margin-bottom: 12px; }
                .card a { color: var(--accent); text-decoration: none; font-weight: 600; font-size: 1.02rem; }
                .card a:hover { text-decoration: underline; }
                .url { font-family: ui-monospace, SFMono-Regular, monospace; font-size: 0.78rem; color: var(--muted); word-break: break-all; margin: 2px 0 6px; }
                .bar-wrap { background: var(--border); height: 6px; border-radius: 4px; overflow: hidden; margin-top: 8px; }
                .bar { background: var(--accent); height: 100%; }
                ul { margin: 8px 0; padding-left: 20px; }
                table { width: 100%; border-collapse: collapse; margin-top: 8px; font-size: 0.88rem; }
                th, td { border: 1px solid var(--border); padding: 6px 8px; text-align: left; }
                th { background: rgba(56, 189, 248, 0.14); }
              </style>
            </head>
            <body>
              <div class="wrap">
                <header>
                  <h1>$escQuery</h1>
                  <div class="meta">Exported from CleanSearch · $dateStr · ${results.size} ranked sources</div>
                  <div class="stats">
                    <span class="pill">Sources: ${results.size}</span>
            """.trimIndent()
        )

        val uniqueDomains = results.map { it.rootDomain }.filter { it.isNotBlank() }.toSet().size
        sb.append("<span class=\"pill\">Unique domains: $uniqueDomains</span>")
        if (noiseSummary != null && noiseSummary.totalRemoved > 0) {
            sb.append("<span class=\"pill\">Noise Shield cut: ${noiseSummary.totalRemoved} (${noiseSummary.sponsoredCount} ads, ${noiseSummary.trackerCount} trackers)</span>")
        }
        sb.append("</div></header>")

        if (corpusExtraction != null) {
            if (corpusExtraction.summarySentences.isNotEmpty()) {
                sb.append("<section class=\"card\"><h2>Algorithmic Executive Summary</h2><ul>")
                corpusExtraction.summarySentences.forEach { sentence ->
                    sb.append("<li>").append(escapeHtml(sentence.text)).append("</li>")
                }
                sb.append("</ul></section>")
            }
            if (corpusExtraction.entities.isNotEmpty()) {
                sb.append("<section class=\"card\"><h2>Extracted Key Entities</h2><div class=\"stats\">")
                corpusExtraction.entities.take(18).forEach { ent ->
                    sb.append("<span class=\"pill\">")
                        .append(escapeHtml(ent.text))
                        .append(" (")
                        .append(escapeHtml(ent.kind.label))
                        .append(")</span>")
                }
                sb.append("</div></section>")
            }
            if (corpusExtraction.knowledgeTriples.isNotEmpty()) {
                sb.append("<section class=\"card\"><h2>Structured Facts &amp; Claims</h2><table><thead><tr><th>Subject</th><th>Predicate</th><th>Object</th></tr></thead><tbody>")
                corpusExtraction.knowledgeTriples.take(15).forEach { fact ->
                    sb.append("<tr><td>").append(escapeHtml(fact.subject))
                        .append("</td><td>").append(escapeHtml(fact.predicate))
                        .append("</td><td>").append(escapeHtml(fact.obj))
                        .append("</td></tr>")
                }
                sb.append("</tbody></table></section>")
            }
        }

        sb.append("<h2>Ranked Sources</h2>")
        val maxScore = results.maxOfOrNull { it.breakdown.finalScore }?.coerceAtLeast(0.01) ?: 1.0
        results.forEachIndexed { idx, res ->
            val pct = ((res.breakdown.finalScore / maxScore) * 100.0).coerceIn(2.0, 100.0).toInt()
            val safeHref = safeHrefUrl(res.url)
            val titleEsc = escapeHtml(res.title.ifBlank { res.url })
            val urlEsc = escapeHtml(res.url)
            val snippetEsc = escapeHtml(res.content)
            val scoreStr = String.format(Locale.US, "%.2f", res.breakdown.finalScore)
            val bm25Str = String.format(Locale.US, "%.2f", res.breakdown.bm25f)
            sb.append("<article class=\"card\">")
            sb.append("<a href=\"").append(escapeHtml(safeHref)).append("\" target=\"_blank\" rel=\"noopener noreferrer\">")
                .append("${idx + 1}. ").append(titleEsc).append("</a>")
            sb.append("<div class=\"url\">").append(urlEsc).append(" · Score ").append(scoreStr).append(" (BM25F ").append(bm25Str).append(")</div>")
            if (snippetEsc.isNotBlank()) {
                sb.append("<div>").append(snippetEsc).append("</div>")
            }
            sb.append("<div class=\"bar-wrap\"><div class=\"bar\" style=\"width:${pct}%\"></div></div>")
            sb.append("</article>")
        }

        sb.append("</div></body></html>")
        return sb.toString()
    }

    fun escapeHtml(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun safeHrefUrl(url: String): String {
        val trimmed = url.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        return if (lower.startsWith("https://") || lower.startsWith("http://")) trimmed else "#"
    }
}
