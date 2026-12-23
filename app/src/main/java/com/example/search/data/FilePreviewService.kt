package com.example.search.data

import com.example.search.engine.FileCatalog
import com.example.search.engine.FileCategory
import com.example.search.engine.FileLinkItem
import com.example.search.engine.TextAnalysis
import com.example.search.extraction.HtmlReadabilityExtractor
import com.example.search.util.AppErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class FilePreviewMeta(
    val url: String,
    val fileName: String,
    val extension: String,
    val category: FileCategory,
    val mimeType: String,
    val statusCode: Int? = null,
    val contentLengthBytes: Long? = null,
    val lastModified: String? = null,
    val eTag: String? = null,
    val magicSignature: String? = null
)

data class CsvTableData(
    val headers: List<String>,
    val rows: List<List<String>>,
    val totalRowsApprox: Int
)

sealed interface FilePreviewContent {
    val item: FileLinkItem

    data class Loading(
        override val item: FileLinkItem
    ) : FilePreviewContent

    data class Image(
        override val item: FileLinkItem,
        val meta: FilePreviewMeta,
        val isSvg: Boolean = false,
        val svgSource: String? = null
    ) : FilePreviewContent

    data class CodeOrText(
        override val item: FileLinkItem,
        val meta: FilePreviewMeta,
        val rawText: String,
        val formattedJson: String? = null,
        val csvTable: CsvTableData? = null,
        val languageLabel: String,
        val lineCount: Int,
        val charCount: Int,
        val isTruncated: Boolean
    ) : FilePreviewContent

    data class HtmlDocument(
        override val item: FileLinkItem,
        val meta: FilePreviewMeta,
        val sourceText: String,
        val extractedTitle: String,
        val extractedText: String,
        val headings: List<String>,
        val lineCount: Int,
        val isTruncated: Boolean
    ) : FilePreviewContent

    data class BinaryMeta(
        override val item: FileLinkItem,
        val meta: FilePreviewMeta,
        val kindLabel: String,
        val hintText: String,
        val hexHeader: String? = null
    ) : FilePreviewContent

    data class Error(
        override val item: FileLinkItem,
        val message: String,
        val meta: FilePreviewMeta? = null
    ) : FilePreviewContent
}

/**
 * Fetches safe, bounded previews and HTTP metadata for images, SVG, HTML, JS/TS, CSS,
 * JSON, XML/RSS, CSV/TSV, Markdown/text, and binary files (PDF, ZIP, WASM, audio, video, fonts).
 * Never executes downloaded code or untrusted scripts.
 */
class FilePreviewService(
    @Volatile private var client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    fun updateClient(newClient: OkHttpClient) {
        client = newClient
    }

    private val maxTextPreviewBytes = 384 * 1024 // 384 KB bounded text inspection
    private val maxBinaryHeaderBytes = 256       // Sniff magic bytes + hex header only

    suspend fun loadPreview(item: FileLinkItem): FilePreviewContent = withContext(Dispatchers.IO) {
        val safeUrl = TextAnalysis.safeUrl(item.url)
            ?: return@withContext FilePreviewContent.Error(item, "Blocked unsafe URL scheme.")

        val ext = item.extension.lowercase(Locale.ROOT).trimStart('.')
            .ifBlank { FileCatalog.inferExtension(safeUrl, item.sourceTag) }

        val isRasterImage = ext in RASTER_IMAGE_EXTENSIONS
        val isSvg = ext == "svg"
        val isKnownBinary = ext in BINARY_PREVIEW_EXTENSIONS

        try {
            // For raster images, do a lightweight HEAD first so Coil handles streaming display
            if (isRasterImage) {
                val meta = fetchHeadMeta(safeUrl, item, ext)
                return@withContext FilePreviewContent.Image(
                    item = item,
                    meta = meta,
                    isSvg = false
                )
            }

            // For known large binaries (PDF, ZIP, video, audio, fonts, executables), request only the first bytes
            val reqBuilder = Request.Builder()
                .url(safeUrl)
                .header("User-Agent", "CleanSearch/2.0 (Android File Previewer)")
                .header("Accept", "*/*")
            if (isKnownBinary) {
                reqBuilder.header("Range", "bytes=0-${maxBinaryHeaderBytes - 1}")
            }

            client.newCall(reqBuilder.build()).execute().use { response ->
                val rawCt = response.header("Content-Type").orEmpty()
                val mime = rawCt.substringBefore(';').trim().lowercase(Locale.ROOT)
                    .ifBlank { FileCatalog.mimeTypeForExtension(ext) }
                val totalLen = parseContentLength(response.header("Content-Range"), response.header("Content-Length"))
                val lastMod = response.header("Last-Modified")?.takeIf { it.isNotBlank() }
                val eTag = response.header("ETag")?.takeIf { it.isNotBlank() }

                if (!response.isSuccessful && response.code != 206) {
                    val errMeta = FilePreviewMeta(
                        url = safeUrl,
                        fileName = item.fileName,
                        extension = ext,
                        category = item.category,
                        mimeType = mime,
                        statusCode = response.code,
                        contentLengthBytes = totalLen,
                        lastModified = lastMod,
                        eTag = eTag
                    )
                    val host = TextAnalysis.extractHost(safeUrl).ifBlank { "Server" }
                    val classified = AppErrorHandler.classifyHttpStatus(response.code, host, response.message)
                    return@withContext FilePreviewContent.Error(
                        item = item,
                        message = classified.formatCompact(),
                        meta = errMeta
                    )
                }

                // Server responded with an image MIME type even if URL had no extension
                if (mime.startsWith("image/") && mime != "image/svg+xml") {
                    val imgMeta = FilePreviewMeta(
                        url = safeUrl,
                        fileName = item.fileName,
                        extension = ext,
                        category = FileCategory.MEDIA,
                        mimeType = mime,
                        statusCode = response.code,
                        contentLengthBytes = totalLen,
                        lastModified = lastMod,
                        eTag = eTag
                    )
                    return@withContext FilePreviewContent.Image(
                        item = item,
                        meta = imgMeta,
                        isSvg = false
                    )
                }

                val body = response.body
                if (body == null) {
                    return@withContext FilePreviewContent.Error(item, "Empty response body from server.")
                }

                // Handle binary MIME / extension via magic-byte header sniff
                if (isKnownBinary || isBinaryMimeType(mime)) {
                    val headerBytes = readUpTo(body.byteStream(), maxBinaryHeaderBytes).first
                    val magic = inspectMagicBytes(headerBytes)
                    val hex = headerBytes.take(48).joinToString(" ") { b ->
                        String.format(Locale.ROOT, "%02X", b.toInt() and 0xFF)
                    }.takeIf { it.isNotBlank() }
                    val binMeta = FilePreviewMeta(
                        url = safeUrl,
                        fileName = item.fileName,
                        extension = ext,
                        category = item.category,
                        mimeType = mime,
                        statusCode = response.code,
                        contentLengthBytes = totalLen,
                        lastModified = lastMod,
                        eTag = eTag,
                        magicSignature = magic
                    )
                    return@withContext FilePreviewContent.BinaryMeta(
                        item = item,
                        meta = binMeta,
                        kindLabel = binaryKindLabel(ext, mime),
                        hintText = binaryHintText(ext, mime),
                        hexHeader = hex
                    )
                }

                // Text / code / SVG / HTML / JSON / CSV bounded fetch
                val (bytes, truncated) = readUpTo(body.byteStream(), maxTextPreviewBytes)
                val magic = inspectMagicBytes(bytes)
                val text = bytes.toString(Charsets.UTF_8)
                val meta = FilePreviewMeta(
                    url = safeUrl,
                    fileName = item.fileName,
                    extension = ext,
                    category = item.category,
                    mimeType = mime,
                    statusCode = response.code,
                    contentLengthBytes = totalLen ?: bytes.size.toLong(),
                    lastModified = lastMod,
                    eTag = eTag,
                    magicSignature = magic
                )

                // SVG: offer visual preview + source inspection
                if (isSvg || mime == "image/svg+xml") {
                    return@withContext FilePreviewContent.Image(
                        item = item,
                        meta = meta,
                        isSvg = true,
                        svgSource = text
                    )
                }

                // HTML document: offer clean Reader View + syntax-highlighted Source View
                val looksLikeHtml = ext in FileCatalog.HTML_EXTENSIONS ||
                    mime == "text/html" ||
                    mime == "application/xhtml+xml" ||
                    text.trimStart().startsWith("<!doctype html", ignoreCase = true) ||
                    text.trimStart().startsWith("<html", ignoreCase = true)

                if (looksLikeHtml) {
                    val summary = buildHtmlPreviewSummary(text, safeUrl, item.fileName)
                    val lineCount = text.count { it == '\n' } + 1
                    return@withContext FilePreviewContent.HtmlDocument(
                        item = item,
                        meta = meta,
                        sourceText = text,
                        extractedTitle = summary.title,
                        extractedText = summary.bodyText,
                        headings = summary.headings,
                        lineCount = lineCount,
                        isTruncated = truncated
                    )
                }

                // Code / JSON / CSV / XML / Plain text
                val prettyJson = if (ext in JSON_EXTENSIONS || mime.contains("json")) {
                    prettyPrintJson(text)
                } else {
                    null
                }
                val csvTable = if (ext == "csv" || ext == "tsv" || mime == "text/csv" || mime == "text/tab-separated-values") {
                    val delimiter = if (ext == "tsv" || mime == "text/tab-separated-values") '\t' else ','
                    parseCsvRows(text, delimiter = delimiter, maxRows = 45)
                } else {
                    null
                }
                val lineCount = text.count { it == '\n' } + 1
                FilePreviewContent.CodeOrText(
                    item = item,
                    meta = meta,
                    rawText = text,
                    formattedJson = prettyJson,
                    csvTable = csvTable,
                    languageLabel = detectLanguageLabel(ext, mime),
                    lineCount = lineCount,
                    charCount = text.length,
                    isTruncated = truncated
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            FilePreviewContent.Error(
                item = item,
                message = "File preview exceeded available memory. Try saving the file to view it externally."
            )
        } catch (e: Exception) {
            val host = TextAnalysis.extractHost(safeUrl).ifBlank { "Server" }
            FilePreviewContent.Error(
                item = item,
                message = AppErrorHandler.classifyThrowable(e, host).formatCompact()
            )
        }
    }

    private fun fetchHeadMeta(safeUrl: String, item: FileLinkItem, ext: String): FilePreviewMeta {
        return try {
            val req = Request.Builder()
                .url(safeUrl)
                .header("User-Agent", "CleanSearch/2.0 (Android Image Inspector)")
                .head()
                .build()
            client.newCall(req).execute().use { resp ->
                val rawCt = resp.header("Content-Type").orEmpty()
                val mime = rawCt.substringBefore(';').trim().lowercase(Locale.ROOT)
                    .ifBlank { FileCatalog.mimeTypeForExtension(ext) }
                FilePreviewMeta(
                    url = safeUrl,
                    fileName = item.fileName,
                    extension = ext,
                    category = FileCategory.MEDIA,
                    mimeType = mime,
                    statusCode = resp.code,
                    contentLengthBytes = resp.header("Content-Length")?.toLongOrNull(),
                    lastModified = resp.header("Last-Modified")?.takeIf { it.isNotBlank() },
                    eTag = resp.header("ETag")?.takeIf { it.isNotBlank() }
                )
            }
        } catch (_: Exception) {
            FilePreviewMeta(
                url = safeUrl,
                fileName = item.fileName,
                extension = ext,
                category = FileCategory.MEDIA,
                mimeType = FileCatalog.mimeTypeForExtension(ext)
            )
        }
    }

    private fun readUpTo(stream: java.io.InputStream, maxBytes: Int): Pair<ByteArray, Boolean> {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        var truncated = false
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        if (total >= maxBytes) {
            // Peek one extra byte to know whether more data remained
            val extra = runCatching { stream.read() }.getOrDefault(-1)
            if (extra != -1) truncated = true
        }
        return out.toByteArray() to truncated
    }

    private fun parseContentLength(contentRange: String?, contentLength: String?): Long? {
        if (!contentRange.isNullOrBlank()) {
            val totalPart = contentRange.substringAfterLast('/', "").trim()
            totalPart.toLongOrNull()?.let { return it }
        }
        return contentLength?.toLongOrNull()
    }

    private fun isBinaryMimeType(mime: String): Boolean =
        mime.startsWith("video/") ||
            mime.startsWith("audio/") ||
            mime.startsWith("font/") ||
            mime == "application/pdf" ||
            mime == "application/zip" ||
            mime == "application/gzip" ||
            mime == "application/x-tar" ||
            mime == "application/x-7z-compressed" ||
            mime == "application/vnd.rar" ||
            mime == "application/wasm" ||
            mime == "application/octet-stream" ||
            mime.contains("msword") ||
            mime.contains("openxmlformats") ||
            mime.contains("epub")

    data class HtmlPreviewSummary(
        val title: String,
        val bodyText: String,
        val headings: List<String>
    )

    companion object {
        private val RASTER_IMAGE_EXTENSIONS = setOf(
            "png", "jpg", "jpeg", "webp", "gif", "ico", "avif", "bmp", "tif", "tiff", "heic", "heif"
        )
        private val JSON_EXTENSIONS = setOf("json", "jsonld", "geojson", "map", "webmanifest", "har")
        private val BINARY_PREVIEW_EXTENSIONS = setOf(
            "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "epub", "mobi", "odt", "ods", "odp",
            "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "zst", "iso", "dmg", "pkg", "deb",
            "rpm", "apk", "aab", "exe", "msi", "bin", "jar", "war", "whl", "nupkg", "wasm",
            "mp3", "wav", "ogg", "oga", "flac", "m4a", "aac", "opus", "weba", "mid", "midi",
            "mp4", "webm", "mov", "avi", "mkv", "m4v", "ogv", "m3u8",
            "woff", "woff2", "ttf", "otf", "eot", "psd"
        )

        fun inspectMagicBytes(bytes: ByteArray): String? {
            if (bytes.size < 4) return null
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            val ascii4 = bytes.take(4).map { it.toInt().toChar() }.joinToString("")
            return when {
                b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47 -> "PNG Image"
                b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF -> "JPEG Image"
                ascii4 == "GIF8" -> "GIF Image"
                ascii4 == "RIFF" && bytes.size >= 12 &&
                    bytes.slice(8..11).map { it.toInt().toChar() }.joinToString("") == "WEBP" -> "WebP Image"
                ascii4 == "%PDF" -> "PDF Document"
                b0 == 0x50 && b1 == 0x4B && (b2 == 0x03 || b2 == 0x05) -> "ZIP / Office Archive"
                b0 == 0x1F && b1 == 0x8B -> "GZIP Archive"
                b0 == 0x00 && b1 == 0x61 && b2 == 0x73 && b3 == 0x6D -> "WebAssembly (WASM)"
                ascii4 == "wOF2" -> "WOFF2 Font"
                ascii4 == "wOFF" -> "WOFF Font"
                ascii4 == "OTTO" -> "OpenType Font"
                b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00 -> "TrueType Font"
                ascii4.startsWith("ID3") -> "MP3 Audio (ID3)"
                ascii4 == "fLaC" -> "FLAC Audio"
                ascii4 == "OggS" -> "Ogg Media"
                bytes.size >= 8 && bytes.slice(4..7).map { it.toInt().toChar() }.joinToString("") == "ftyp" -> "MP4 / ISO Media"
                b0 == 0x4D && b1 == 0x5A -> "Windows PE Binary"
                b0 == 0x7F && ascii4.substring(1) == "ELF" -> "Linux ELF Binary"
                else -> null
            }
        }

        fun prettyPrintJson(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > 260_000) return null
            val first = trimmed.first()
            if (first != '{' && first != '[') return null
            val out = StringBuilder(trimmed.length + 128)
            var indent = 0
            var inString = false
            var escaped = false
            val stack = ArrayDeque<Char>()

            for (i in trimmed.indices) {
                val ch = trimmed[i]
                if (inString) {
                    out.append(ch)
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> {
                        inString = true
                        out.append(ch)
                    }
                    '{', '[' -> {
                        stack.addLast(ch)
                        out.append(ch)
                        val nextNonWs = nextNonWhitespaceChar(trimmed, i + 1)
                        if ((ch == '{' && nextNonWs == '}') || (ch == '[' && nextNonWs == ']')) {
                            // Keep empty objects/arrays compact
                        } else {
                            indent++
                            out.append('\n')
                            repeat(indent) { out.append("  ") }
                        }
                    }
                    '}', ']' -> {
                        val expected = if (ch == '}') '{' else '['
                        if (stack.isEmpty() || stack.removeLast() != expected) return null
                        val prevNonWs = prevNonWhitespaceChar(trimmed, i - 1)
                        if ((ch == '}' && prevNonWs == '{') || (ch == ']' && prevNonWs == '[')) {
                            out.append(ch)
                        } else {
                            indent = (indent - 1).coerceAtLeast(0)
                            out.append('\n')
                            repeat(indent) { out.append("  ") }
                            out.append(ch)
                        }
                    }
                    ',' -> {
                        out.append(",\n")
                        repeat(indent) { out.append("  ") }
                    }
                    ':' -> out.append(": ")
                    ' ', '\t', '\r', '\n' -> Unit
                    else -> out.append(ch)
                }
            }
            return if (!inString && stack.isEmpty()) out.toString() else null
        }

        private fun nextNonWhitespaceChar(s: String, start: Int): Char? {
            var idx = start
            while (idx < s.length) {
                val c = s[idx]
                if (c != ' ' && c != '\t' && c != '\r' && c != '\n') return c
                idx++
            }
            return null
        }

        private fun prevNonWhitespaceChar(s: String, start: Int): Char? {
            var idx = start
            while (idx >= 0) {
                val c = s[idx]
                if (c != ' ' && c != '\t' && c != '\r' && c != '\n') return c
                idx--
            }
            return null
        }

        fun parseCsvRows(raw: String, delimiter: Char = ',', maxRows: Int = 45): CsvTableData? {
            val parsedRows = mutableListOf<List<String>>()
            var totalLines = 0
            val lines = raw.lineSequence().iterator()
            while (lines.hasNext()) {
                val line = lines.next()
                if (line.isBlank()) continue
                totalLines++
                if (parsedRows.size < maxRows + 1) {
                    parsedRows.add(splitCsvLine(line, delimiter))
                }
            }
            if (parsedRows.size < 2) return null
            val headers = parsedRows.first()
            val maxCols = headers.size.coerceAtLeast(1)
            val rows = parsedRows.drop(1).map { row ->
                if (row.size >= maxCols) row.take(maxCols)
                else row + List(maxCols - row.size) { "" }
            }
            return CsvTableData(
                headers = headers,
                rows = rows,
                totalRowsApprox = (totalLines - 1).coerceAtLeast(rows.size)
            )
        }

        private fun splitCsvLine(line: String, delimiter: Char): List<String> {
            val cols = mutableListOf<String>()
            val current = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '"' -> {
                        if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                            current.append('"')
                            i++
                        } else {
                            inQuotes = !inQuotes
                        }
                    }
                    ch == delimiter && !inQuotes -> {
                        cols.add(current.toString().trim())
                        current.setLength(0)
                    }
                    else -> current.append(ch)
                }
                i++
            }
            cols.add(current.toString().trim())
            return cols
        }

        fun detectLanguageLabel(ext: String, mime: String): String = when (ext.lowercase(Locale.ROOT)) {
            "js", "mjs", "cjs", "jsx" -> "JavaScript"
            "ts", "mts", "cts", "tsx" -> "TypeScript"
            "css" -> "CSS"
            "scss", "sass" -> "SCSS"
            "less" -> "Less"
            "html", "htm", "xhtml", "shtml" -> "HTML"
            "json", "jsonld", "geojson", "webmanifest", "har" -> "JSON"
            "map" -> "Source Map"
            "xml", "xsl", "xslt", "rss", "atom" -> "XML / Feed"
            "svg" -> "SVG"
            "csv" -> "CSV"
            "tsv" -> "TSV"
            "md", "markdown" -> "Markdown"
            "yaml", "yml" -> "YAML"
            "toml" -> "TOML"
            "ini", "cfg", "conf", "properties" -> "Config"
            "sql" -> "SQL"
            "graphql" -> "GraphQL"
            "sh" -> "Shell"
            "ps1" -> "PowerShell"
            "bat" -> "Batch"
            "py" -> "Python"
            "kt" -> "Kotlin"
            "cs" -> "C#"
            "txt", "log" -> "Plain Text"
            else -> when {
                mime.contains("javascript") -> "JavaScript"
                mime.contains("css") -> "CSS"
                mime.contains("json") -> "JSON"
                mime.contains("xml") -> "XML"
                mime.contains("html") -> "HTML"
                else -> ext.uppercase(Locale.ROOT).ifBlank { "Text" }
            }
        }

        fun formatFileSize(bytes: Long?): String {
            if (bytes == null || bytes < 0L) return "Unknown size"
            return when {
                bytes < 1024L -> "$bytes B"
                bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
                bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
                else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
            }
        }

        fun buildHtmlPreviewSummary(html: String, url: String, fallbackTitle: String): HtmlPreviewSummary {
            val extracted = HtmlReadabilityExtractor.extractFromHtml(
                html = html,
                sourceUrl = url,
                fallbackTitle = fallbackTitle,
                queryTerms = emptyList()
            )
            val body = buildString {
                extracted.metadata.description?.takeIf { it.isNotBlank() }?.let {
                    appendLine(it)
                    appendLine()
                }
                if (extracted.cleanParagraphs.isNotEmpty()) {
                    extracted.cleanParagraphs.take(40).forEach { para ->
                        appendLine(para)
                        appendLine()
                    }
                } else if (extracted.summarySentences.isNotEmpty()) {
                    extracted.summarySentences.forEach { s ->
                        appendLine(s.text)
                        appendLine()
                    }
                }
            }.trim().ifBlank { "No readable article paragraphs detected. Switch to Source to inspect raw HTML." }

            return HtmlPreviewSummary(
                title = extracted.metadata.title.ifBlank { fallbackTitle },
                bodyText = body,
                headings = extracted.headings.map { it.text }.take(24)
            )
        }

        private fun binaryKindLabel(ext: String, mime: String): String = when {
            ext == "pdf" || mime == "application/pdf" -> "PDF Document"
            ext in setOf("doc", "docx", "odt", "rtf") -> "Word Document"
            ext in setOf("xls", "xlsx", "ods") -> "Spreadsheet"
            ext in setOf("ppt", "pptx", "odp") -> "Presentation"
            ext == "epub" || ext == "mobi" -> "E-Book"
            ext in setOf("woff", "woff2", "ttf", "otf", "eot") || mime.startsWith("font/") -> "Web Font"
            ext in setOf("mp3", "wav", "ogg", "oga", "flac", "m4a", "aac", "opus") || mime.startsWith("audio/") -> "Audio File"
            ext in setOf("mp4", "webm", "mov", "avi", "mkv", "m4v", "ogv", "m3u8") || mime.startsWith("video/") -> "Video File"
            ext == "wasm" || mime == "application/wasm" -> "WebAssembly Binary"
            ext in setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "zst") -> "Compressed Archive"
            ext in setOf("apk", "aab", "exe", "msi", "dmg", "deb", "rpm", "pkg", "jar", "war") -> "Package / Binary"
            else -> "Binary File (.${ext.uppercase(Locale.ROOT)})"
        }

        private fun binaryHintText(ext: String, mime: String): String = when {
            ext == "pdf" || mime == "application/pdf" -> "Save this PDF locally or tap Open to view it in your device's PDF reader."
            ext in setOf("mp3", "wav", "ogg", "flac", "m4a", "aac", "mp4", "webm", "mov") || mime.startsWith("audio/") || mime.startsWith("video/") ->
                "Save locally or tap Open to stream/play in your default media player."
            ext in setOf("woff", "woff2", "ttf", "otf", "eot") || mime.startsWith("font/") ->
                "Inspect the magic-byte font header above or save the font file to your Downloads folder."
            ext in setOf("zip", "tar", "gz", "7z", "rar", "apk", "exe", "msi", "jar") ->
                "Binary archives and packages are saved passively to Downloads without executing."
            else -> "This file uses a binary format. Save it locally or open it with a compatible app."
        }
    }
}
