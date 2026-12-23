package com.example.search.data.network

import com.example.search.engine.FileCatalog
import com.example.search.engine.FileLinkItem
import com.example.search.engine.TextAnalysis
import java.net.URI
import java.util.Locale

/**
 * Extracts EVERY discoverable hyperlink and web asset from HTML and inline CSS:
 * - <a href> (pages, documents, archives, downloads — no chrome/24-link truncation)
 * - <script src> (JS, MJS, TS bundles)
 * - <link href> (CSS stylesheets, icons, preloads, manifests, RSS/Atom feeds, canonical)
 * - <img src / srcset / data-src>
 * - <source src / srcset>, <video src / poster>, <audio src>
 * - <iframe src>, <embed src>, <object data>
 * - Inline CSS url(...) and @import rules inside <style> blocks
 */
object WebAssetExtractor {

    private val ANCHOR_REGEX = Regex(
        """<a\b[^>]*\bhref\s*=\s*["']([^"'#][^"']*)["'][^>]*>([\s\S]*?)</a>""",
        RegexOption.IGNORE_CASE
    )
    private val SCRIPT_SRC_REGEX = Regex(
        """<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_TAG_REGEX = Regex(
        """<link\b([^>]+)>""",
        RegexOption.IGNORE_CASE
    )
    private val IMG_TAG_REGEX = Regex(
        """<img\b([^>]+)>""",
        RegexOption.IGNORE_CASE
    )
    private val SOURCE_TAG_REGEX = Regex(
        """<source\b([^>]+)>""",
        RegexOption.IGNORE_CASE
    )
    private val MEDIA_SRC_REGEX = Regex(
        """<(video|audio|iframe|embed)\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val VIDEO_POSTER_REGEX = Regex(
        """<video\b[^>]*\bposter\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val OBJECT_DATA_REGEX = Regex(
        """<object\b[^>]*\bdata\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val STYLE_BLOCK_REGEX = Regex(
        """<style\b[^>]*>([\s\S]*?)</style>""",
        RegexOption.IGNORE_CASE
    )
    private val CSS_URL_REGEX = Regex(
        """url\(\s*["']?([^"')]+)["']?\s*\)""",
        RegexOption.IGNORE_CASE
    )
    private val CSS_IMPORT_REGEX = Regex(
        """@import\s+(?:url\(\s*)?["']([^"')]+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val ATTR_HREF_REGEX = Regex("""\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_REL_REGEX = Regex("""\brel\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_AS_REGEX = Regex("""\bas\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_TYPE_REGEX = Regex("""\btype\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_SRC_REGEX = Regex("""\b(?:data-)?src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_SRCSET_REGEX = Regex("""\b(?:data-)?srcset\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_ALT_REGEX = Regex("""\balt\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val STRIP_TAGS_REGEX = Regex("<[^>]+>")

    fun extractAllLinksAndAssets(
        html: String,
        baseUrl: String,
        maxItems: Int = 500
    ): List<FileLinkItem> {
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        val seen = HashSet<String>()
        val items = mutableListOf<FileLinkItem>()
        var order = 0

        fun addAsset(rawUrl: String, sourceTag: String, label: String = "", extHint: String? = null) {
            if (items.size >= maxItems) return
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return
            if (trimmed.startsWith("data:", true) ||
                trimmed.startsWith("javascript:", true) ||
                trimmed.startsWith("mailto:", true) ||
                trimmed.startsWith("tel:", true) ||
                trimmed.startsWith("blob:", true) ||
                trimmed.startsWith("#")
            ) return

            val resolved = resolveUrl(trimmed, baseUri) ?: return
            val safe = TextAnalysis.safeUrl(resolved) ?: return
            val canon = TextAnalysis.canonicalizeUrl(safe)
            if (!seen.add(canon)) return

            val ext = FileCatalog.detectExtensionFromUrl(safe)
                ?: extHint?.lowercase(Locale.ROOT)
                ?: FileCatalog.inferExtension(safe, sourceTag)
            val category = FileCatalog.categorize(ext, sourceTag)
            val domain = TextAnalysis.extractHost(safe)
            items.add(
                FileLinkItem(
                    url = safe,
                    fileName = FileCatalog.suggestFileName(safe, ext),
                    extension = ext,
                    category = category,
                    sourceTag = sourceTag,
                    anchorText = label.trim().take(120),
                    domain = domain,
                    discoveredOrder = order++
                )
            )
        }

        // 0. Include the fetched HTML page itself so it is always downloadable as HTML
        addAsset(baseUrl, sourceTag = "page-html", label = "Current Page HTML", extHint = "html")

        // 1. <script src="..."> (JavaScript / ES Modules / TS bundles)
        for (m in SCRIPT_SRC_REGEX.findAll(html)) {
            addAsset(m.groupValues[1], sourceTag = "script", label = "JavaScript asset")
        }

        // 2. <link ...> (CSS, preloads, fonts, icons, manifests, RSS/Atom feeds)
        for (m in LINK_TAG_REGEX.findAll(html)) {
            val attrs = m.groupValues[1]
            val href = ATTR_HREF_REGEX.find(attrs)?.groupValues?.get(1) ?: continue
            val rel = ATTR_REL_REGEX.find(attrs)?.groupValues?.get(1)?.lowercase(Locale.ROOT).orEmpty()
            val asType = ATTR_AS_REGEX.find(attrs)?.groupValues?.get(1)?.lowercase(Locale.ROOT).orEmpty()
            val mimeType = ATTR_TYPE_REGEX.find(attrs)?.groupValues?.get(1)?.lowercase(Locale.ROOT).orEmpty()
            val (tag, hint) = when {
                rel.contains("stylesheet") || asType == "style" || mimeType.contains("css") -> "stylesheet" to "css"
                asType == "script" || mimeType.contains("javascript") -> "script" to "js"
                asType == "font" || mimeType.contains("font") -> "font" to "woff2"
                rel.contains("icon") -> "icon" to "ico"
                rel.contains("manifest") -> "manifest" to "json"
                mimeType.contains("rss") || mimeType.contains("atom") || mimeType.contains("xml") -> "feed" to "xml"
                rel.contains("canonical") || rel.contains("alternate") -> "link" to "html"
                else -> "link" to null
            }
            addAsset(href, sourceTag = tag, label = rel.ifBlank { asType }.ifBlank { "link" }, extHint = hint)
        }

        // 3. Inline <style> blocks: @import and url(...)
        for (styleMatch in STYLE_BLOCK_REGEX.findAll(html)) {
            val css = styleMatch.groupValues[1]
            for (imp in CSS_IMPORT_REGEX.findAll(css)) {
                addAsset(imp.groupValues[1], sourceTag = "css-import", label = "CSS @import", extHint = "css")
            }
            for (u in CSS_URL_REGEX.findAll(css)) {
                addAsset(u.groupValues[1], sourceTag = "style-url", label = "CSS url() resource")
            }
        }

        // 4. <img src="..." srcset="...">
        for (imgMatch in IMG_TAG_REGEX.findAll(html)) {
            val attrs = imgMatch.groupValues[1]
            val alt = ATTR_ALT_REGEX.find(attrs)?.groupValues?.get(1).orEmpty()
            ATTR_SRC_REGEX.find(attrs)?.groupValues?.get(1)?.let { src ->
                addAsset(src, sourceTag = "img", label = alt)
            }
            ATTR_SRCSET_REGEX.find(attrs)?.groupValues?.get(1)?.let { srcset ->
                parseSrcsetUrls(srcset).forEach { src ->
                    addAsset(src, sourceTag = "img", label = alt)
                }
            }
        }

        // 5. <source src="..." srcset="...">
        for (srcMatch in SOURCE_TAG_REGEX.findAll(html)) {
            val attrs = srcMatch.groupValues[1]
            val mimeType = ATTR_TYPE_REGEX.find(attrs)?.groupValues?.get(1)?.lowercase(Locale.ROOT).orEmpty()
            val tag = when {
                mimeType.startsWith("video/") -> "source-video"
                mimeType.startsWith("audio/") -> "source-audio"
                else -> "source-img"
            }
            ATTR_SRC_REGEX.find(attrs)?.groupValues?.get(1)?.let { addAsset(it, sourceTag = tag) }
            ATTR_SRCSET_REGEX.find(attrs)?.groupValues?.get(1)?.let { srcset ->
                parseSrcsetUrls(srcset).forEach { addAsset(it, sourceTag = tag) }
            }
        }

        // 6. <video>, <audio>, <iframe>, <embed>, <object data>
        for (m in MEDIA_SRC_REGEX.findAll(html)) {
            val tag = m.groupValues[1].lowercase(Locale.ROOT)
            addAsset(m.groupValues[2], sourceTag = tag, label = tag.uppercase(Locale.ROOT))
        }
        for (m in VIDEO_POSTER_REGEX.findAll(html)) {
            addAsset(m.groupValues[1], sourceTag = "img", label = "video poster")
        }
        for (m in OBJECT_DATA_REGEX.findAll(html)) {
            addAsset(m.groupValues[1], sourceTag = "object", label = "embedded object")
        }

        // 7. All <a href="..."> hyperlinks (comprehensive — includes docs, archives, JS/CSS/HTML downloads)
        for (m in ANCHOR_REGEX.findAll(html)) {
            val href = m.groupValues[1]
            val anchorText = STRIP_TAGS_REGEX.replace(m.groupValues[2], " ")
                .replace("&amp;", "&")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            addAsset(href, sourceTag = "a", label = anchorText)
        }

        return items
    }

    private fun parseSrcsetUrls(srcset: String): List<String> =
        srcset.split(',')
            .map { entry -> entry.trim().substringBefore(' ').substringBefore('\t') }
            .filter { it.isNotBlank() }

    private fun resolveUrl(href: String, baseUri: URI?): String? = try {
        when {
            href.startsWith("http://", true) || href.startsWith("https://", true) -> href
            href.startsWith("//") -> "https:$href"
            baseUri != null -> baseUri.resolve(href).toString()
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}
