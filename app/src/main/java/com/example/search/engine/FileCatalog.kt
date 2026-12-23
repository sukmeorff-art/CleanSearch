package com.example.search.engine

import java.net.URI
import java.util.Locale

enum class FileCategory(val label: String) {
    ALL("All"),
    WEB_HTML("HTML"),
    SCRIPT_JS("JS/TS"),
    STYLE_CSS("CSS"),
    DATA_CONFIG("Data"),
    DOCUMENT("Docs"),
    MEDIA("Media"),
    ARCHIVE("Archives"),
    OTHER("Other")
}

enum class FileSortOrder(val label: String) {
    RELEVANCE("Order"),
    CATEGORY("Category"),
    EXTENSION("Ext A-Z"),
    FILENAME("Name A-Z"),
    DOMAIN("Domain A-Z"),
    SOURCE_TAG("HTML Tag")
}

data class FileLinkItem(
    val url: String,
    val fileName: String,
    val extension: String,
    val category: FileCategory,
    val sourceTag: String,
    val anchorText: String = "",
    val domain: String = "",
    val discoveredOrder: Int = 0
)

/**
 * Comprehensive filetype classifier covering web assets (HTML, JS, CSS, WASM, source maps),
 * structured data/feeds, documents, images/video/audio/fonts, archives, and executables.
 */
object FileCatalog {

    val HTML_EXTENSIONS: Set<String> = setOf(
        "html", "htm", "xhtml", "shtml", "mhtml", "php", "asp", "aspx", "jsp", "cfm"
    )

    val SCRIPT_EXTENSIONS: Set<String> = setOf(
        "js", "mjs", "cjs", "ts", "mts", "cts", "jsx", "tsx", "wasm", "coffee", "vue", "svelte"
    )

    val STYLE_EXTENSIONS: Set<String> = setOf(
        "css", "scss", "sass", "less", "styl"
    )

    val DATA_EXTENSIONS: Set<String> = setOf(
        "json", "jsonld", "geojson", "map", "xml", "xsl", "xslt", "yaml", "yml",
        "toml", "ini", "cfg", "conf", "env", "csv", "tsv", "sql", "graphql",
        "rss", "atom", "webmanifest", "manifest", "har", "log", "properties"
    )

    val DOCUMENT_EXTENSIONS: Set<String> = setOf(
        "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "epub", "mobi",
        "txt", "md", "markdown", "rst", "rtf", "odt", "ods", "odp", "tex",
        "latex", "ps", "pages", "numbers", "key"
    )

    val MEDIA_EXTENSIONS: Set<String> = setOf(
        // Images & vector graphics
        "png", "jpg", "jpeg", "webp", "gif", "svg", "ico", "avif", "bmp", "tif", "tiff", "heic", "heif", "psd",
        // Audio
        "mp3", "wav", "ogg", "oga", "flac", "m4a", "aac", "opus", "weba", "mid", "midi",
        // Video
        "mp4", "webm", "mov", "avi", "mkv", "m4v", "ogv", "m3u8", "ts",
        // Fonts
        "woff", "woff2", "ttf", "otf", "eot"
    )

    // Note: "ts" is ambiguous (TypeScript vs MPEG-TS); classify as SCRIPT_JS when checking script first.
    val ARCHIVE_EXTENSIONS: Set<String> = setOf(
        "zip", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz", "7z", "rar",
        "zst", "iso", "dmg", "pkg", "deb", "rpm", "apk", "aab", "exe", "msi",
        "bat", "ps1", "sh", "bin", "jar", "war", "whl", "nupkg"
    )

    val ALL_KNOWN_EXTENSIONS: Set<String> =
        HTML_EXTENSIONS + SCRIPT_EXTENSIONS + STYLE_EXTENSIONS + DATA_EXTENSIONS +
            DOCUMENT_EXTENSIONS + MEDIA_EXTENSIONS + ARCHIVE_EXTENSIONS

    private val EXT_TOKEN_REGEX = Regex("""\.([a-z0-9]{1,10})(?:$|[?#])""", RegexOption.IGNORE_CASE)

    fun detectExtensionFromUrl(url: String): String? {
        val clean = url.substringBefore('#').substringBefore('?')
        val lastSeg = clean.substringAfterLast('/')
        val match = EXT_TOKEN_REGEX.find(lastSeg) ?: return null
        val ext = match.groupValues[1].lowercase(Locale.ROOT)
        return if (ext in ALL_KNOWN_EXTENSIONS) ext else null
    }

    fun inferExtension(url: String, sourceTag: String = ""): String {
        detectExtensionFromUrl(url)?.let { return it }
        val lowerUrl = url.lowercase(Locale.ROOT)
        if (lowerUrl.contains("/pdf/") || lowerUrl.contains("format=pdf")) return "pdf"
        if (lowerUrl.contains("format=json")) return "json"
        if (lowerUrl.contains("format=xml") || lowerUrl.contains("/rss") || lowerUrl.contains("/feed")) return "xml"
        if (lowerUrl.contains("format=csv")) return "csv"
        return when (sourceTag.lowercase(Locale.ROOT)) {
            "script" -> "js"
            "stylesheet", "css-import" -> "css"
            "img", "source-img" -> "png"
            "font" -> "woff2"
            "audio", "source-audio" -> "mp3"
            "video", "source-video" -> "mp4"
            "manifest" -> "json"
            "feed" -> "xml"
            "icon" -> "ico"
            "a", "iframe" -> "html"
            else -> "html"
        }
    }

    fun categorize(extension: String, sourceTag: String = ""): FileCategory {
        val ext = extension.lowercase(Locale.ROOT).trimStart('.')
        return when {
            ext in SCRIPT_EXTENSIONS -> FileCategory.SCRIPT_JS
            ext in STYLE_EXTENSIONS -> FileCategory.STYLE_CSS
            ext in HTML_EXTENSIONS -> FileCategory.WEB_HTML
            ext in DATA_EXTENSIONS -> FileCategory.DATA_CONFIG
            ext in DOCUMENT_EXTENSIONS -> FileCategory.DOCUMENT
            ext in ARCHIVE_EXTENSIONS -> FileCategory.ARCHIVE
            ext in MEDIA_EXTENSIONS -> FileCategory.MEDIA
            sourceTag.equals("script", true) -> FileCategory.SCRIPT_JS
            sourceTag.equals("stylesheet", true) || sourceTag.equals("css-import", true) -> FileCategory.STYLE_CSS
            sourceTag.equals("img", true) || sourceTag.equals("font", true) ||
                sourceTag.equals("video", true) || sourceTag.equals("audio", true) ||
                sourceTag.equals("icon", true) || sourceTag.equals("style-url", true) -> FileCategory.MEDIA
            sourceTag.equals("a", true) || sourceTag.equals("iframe", true) -> FileCategory.WEB_HTML
            else -> FileCategory.OTHER
        }
    }

    fun suggestFileName(url: String, fallbackExt: String = "html"): String {
        val rawPath = try {
            URI(url).path.orEmpty()
        } catch (_: Exception) {
            url.substringBefore('#').substringBefore('?').substringAfter("://").substringAfter('/', "")
        }
        val segment = rawPath.trimEnd('/').substringAfterLast('/').trim()
        val ext = detectExtensionFromUrl(url) ?: fallbackExt.lowercase(Locale.ROOT).trimStart('.').ifBlank { "html" }
        val base = if (segment.isBlank()) {
            val host = TextAnalysis.extractHost(url).ifBlank { "page" }
            "${host}_index"
        } else {
            segment
        }
        val sanitized = base.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(96).trim('_').ifBlank { "file" }
        return if (sanitized.contains('.')) sanitized else "$sanitized.$ext"
    }

    fun mimeTypeForExtension(extension: String): String = when (extension.lowercase(Locale.ROOT).trimStart('.')) {
        "html", "htm", "xhtml", "shtml" -> "text/html"
        "js", "mjs", "cjs" -> "application/javascript"
        "ts", "tsx", "jsx" -> "text/plain"
        "css", "scss", "sass", "less" -> "text/css"
        "json", "jsonld", "geojson", "map", "webmanifest" -> "application/json"
        "xml", "xsl", "rss", "atom" -> "application/xml"
        "svg" -> "image/svg+xml"
        "csv" -> "text/csv"
        "tsv" -> "text/tab-separated-values"
        "txt", "md", "markdown", "log", "yaml", "yml", "toml", "ini", "conf", "sql" -> "text/plain"
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "epub" -> "application/epub+zip"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "avif" -> "image/avif"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "ogg", "oga" -> "audio/ogg"
        "flac" -> "audio/flac"
        "m4a" -> "audio/mp4"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "wasm" -> "application/wasm"
        "zip" -> "application/zip"
        "gz", "tgz" -> "application/gzip"
        "tar" -> "application/x-tar"
        "7z" -> "application/x-7z-compressed"
        "rar" -> "application/vnd.rar"
        else -> "application/octet-stream"
    }

    fun sortItems(items: List<FileLinkItem>, order: FileSortOrder): List<FileLinkItem> = when (order) {
        FileSortOrder.RELEVANCE -> items.sortedBy { it.discoveredOrder }
        FileSortOrder.CATEGORY -> items.sortedWith(
            compareBy<FileLinkItem> { it.category.ordinal }
                .thenBy { it.extension }
                .thenBy { it.fileName.lowercase(Locale.ROOT) }
        )
        FileSortOrder.EXTENSION -> items.sortedWith(
            compareBy<FileLinkItem> { it.extension.lowercase(Locale.ROOT) }
                .thenBy { it.fileName.lowercase(Locale.ROOT) }
        )
        FileSortOrder.FILENAME -> items.sortedBy { it.fileName.lowercase(Locale.ROOT) }
        FileSortOrder.DOMAIN -> items.sortedWith(
            compareBy<FileLinkItem> { it.domain.lowercase(Locale.ROOT) }
                .thenBy { it.extension }
                .thenBy { it.fileName.lowercase(Locale.ROOT) }
        )
        FileSortOrder.SOURCE_TAG -> items.sortedWith(
            compareBy<FileLinkItem> { it.sourceTag.lowercase(Locale.ROOT) }
                .thenBy { it.extension }
                .thenBy { it.fileName.lowercase(Locale.ROOT) }
        )
    }

    fun toCsv(items: List<FileLinkItem>): String = buildString {
        appendLine("filename,extension,category,source_tag,domain,anchor_text,url")
        items.forEach { item ->
            fun esc(s: String) = "\"${s.replace("\"", "\"\"").replace('\n', ' ').replace('\r', ' ')}\""
            appendLine(
                listOf(
                    esc(item.fileName),
                    esc(item.extension),
                    esc(item.category.label),
                    esc(item.sourceTag),
                    esc(item.domain),
                    esc(item.anchorText),
                    esc(item.url)
                ).joinToString(",")
            )
        }
    }

    fun fromRankedResults(results: List<RankedSearchResult>): List<FileLinkItem> {
        val seen = HashSet<String>()
        val out = mutableListOf<FileLinkItem>()
        results.forEachIndexed { idx, r ->
            val safe = TextAnalysis.safeUrl(r.url) ?: return@forEachIndexed
            val canon = TextAnalysis.canonicalizeUrl(safe)
            if (!seen.add(canon)) return@forEachIndexed
            val ext = r.fileExtension?.lowercase(Locale.ROOT) ?: inferExtension(safe, "a")
            out.add(
                FileLinkItem(
                    url = safe,
                    fileName = suggestFileName(safe, ext),
                    extension = ext,
                    category = categorize(ext, "a"),
                    sourceTag = "result",
                    anchorText = r.title,
                    domain = r.rootDomain.ifBlank { TextAnalysis.extractHost(safe) },
                    discoveredOrder = idx
                )
            )
        }
        return out
    }
}
