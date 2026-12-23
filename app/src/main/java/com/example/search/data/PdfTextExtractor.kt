package com.example.search.data

import com.example.search.engine.TextAnalysis
import com.example.search.util.AppErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater

data class PdfExtractionResult(
    val text: String,
    val pageCountEstimate: Int,
    val streamCount: Int,
    val decompressedStreams: Int,
    val isLikelyEncrypted: Boolean = false,
    val notice: String? = null
)

/**
 * Pure-Kotlin, zero-dependency PDF text extractor.
 * Decodes uncompressed and FlateDecode-compressed content streams, parses ToUnicode CMaps
 * (bfchar/bfrange), and extracts literal (...) and hex <...> strings across Tj/TJ/'/" operators.
 * Bounded against oversized PDFs and zip bombs so it stays safe on mobile devices.
 */
object PdfTextExtractor {
    private const val MAX_PDF_BYTES = 12 * 1024 * 1024 // 12 MB
    private const val MAX_STREAM_OUT_BYTES = 4 * 1024 * 1024 // 4 MB per stream
    private const val MAX_TOTAL_OUT_BYTES = 16 * 1024 * 1024 // 16 MB total

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun fetchAndExtract(url: String): Result<PdfExtractionResult> = withContext(Dispatchers.IO) {
        val safeUrl = TextAnalysis.safeUrl(url)
            ?: return@withContext Result.failure(IllegalArgumentException("Blocked unsafe URL scheme."))

        try {
            val req = Request.Builder()
                .url(safeUrl)
                .header("User-Agent", "CleanSearch/2.0 (Android PDF Reader)")
                .header("Accept", "application/pdf,*/*")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val host = TextAnalysis.extractHost(safeUrl).ifBlank { "PDF host" }
                    val classified = AppErrorHandler.classifyHttpStatus(resp.code, host, resp.message)
                    return@withContext Result.failure(IOException(classified.formatCompact()))
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val body = resp.body ?: return@withContext Result.failure(IOException("Empty PDF response body."))
                val bytes = readBounded(body.byteStream(), MAX_PDF_BYTES)
                if (contentType.contains("text/html") && !String(bytes.take(256).toByteArray(), Charsets.ISO_8859_1).contains("%PDF-")) {
                    return@withContext Result.failure(
                        IOException("Server returned an HTML page instead of a PDF file (login wall or redirect).")
                    )
                }
                val result = extractFromBytes(bytes)
                if (result.text.isBlank()) {
                    return@withContext Result.failure(
                        IOException(result.notice ?: "No readable text found in this PDF.")
                    )
                }
                Result.success(result)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            Result.failure(IOException("PDF is too large to parse in memory. Save the file and open it in an external PDF reader.", oom))
        } catch (e: Exception) {
            val host = TextAnalysis.extractHost(safeUrl).ifBlank { "PDF server" }
            val classified = AppErrorHandler.classifyThrowable(e, host)
            Result.failure(IOException(classified.formatCompact(), e))
        }
    }

    fun extractFromBytes(bytes: ByteArray): PdfExtractionResult {
        if (bytes.size < 8) {
            return PdfExtractionResult("", 0, 0, 0, notice = "PDF file is too small or empty.")
        }

        val latin = String(bytes, Charsets.ISO_8859_1)
        val hasPdfMagic = latin.take(1024).contains("%PDF-")
        if (!hasPdfMagic) {
            return PdfExtractionResult("", 0, 0, 0, notice = "File does not contain a valid PDF header.")
        }

        val isEncrypted = Regex("/Encrypt\\s+\\d+\\s+\\d+\\s+R|/Encrypt\\s*<<").containsMatchIn(latin)
        val pageMatches = Regex("/Type\\s*/Page(?![sA-Za-z])").findAll(latin).count()
        val pageCount = pageMatches.coerceAtLeast(1)

        val decodedStreams = ArrayList<String>()
        var streamCount = 0
        var flateDecoded = 0
        var totalDecodedBytes = 0

        val streamKeyword = "stream".toByteArray(Charsets.ISO_8859_1)
        val endStreamKeyword = "endstream".toByteArray(Charsets.ISO_8859_1)

        var pos = 0
        while (pos < bytes.size) {
            val sIdx = indexOfBytes(bytes, streamKeyword, pos)
            if (sIdx < 0) break

            // Ensure keyword boundary (not part of "endstream" or another token)
            val prevByte = if (sIdx > 0) bytes[sIdx - 1].toInt() and 0xFF else ' '.code
            val afterStream = sIdx + streamKeyword.size
            if (prevByte == 'd'.code || afterStream >= bytes.size) {
                pos = afterStream
                continue
            }
            val dataStart = when {
                bytes[afterStream] == '\r'.code.toByte() &&
                    afterStream + 1 < bytes.size &&
                    bytes[afterStream + 1] == '\n'.code.toByte() -> afterStream + 2
                bytes[afterStream] == '\n'.code.toByte() || bytes[afterStream] == '\r'.code.toByte() -> afterStream + 1
                else -> {
                    pos = afterStream
                    continue
                }
            }

            val eIdx = indexOfBytes(bytes, endStreamKeyword, dataStart)
            if (eIdx < 0) break

            streamCount++

            // Trim trailing EOL immediately before endstream
            var dataEnd = eIdx
            if (dataEnd > dataStart && bytes[dataEnd - 1] == '\n'.code.toByte()) dataEnd--
            if (dataEnd > dataStart && bytes[dataEnd - 1] == '\r'.code.toByte()) dataEnd--

            // Inspect preceding dictionary
            val dictWindowStart = (sIdx - 1024).coerceAtLeast(0)
            val dictText = String(bytes, dictWindowStart, sIdx - dictWindowStart, Charsets.ISO_8859_1)
            val lastDictStart = dictText.lastIndexOf("<<")
            val dictSlice = if (lastDictStart >= 0) dictText.substring(lastDictStart) else dictText
            val isFlate = dictSlice.contains("/FlateDecode") || Regex("/Filter\\s*/Fl\\b").containsMatchIn(dictSlice)
            val isBinaryMedia = dictSlice.contains("/Subtype /Image") ||
                dictSlice.contains("/Subtype/Image") ||
                dictSlice.contains("/DCTDecode") ||
                dictSlice.contains("/JPXDecode")

            if (!isBinaryMedia && dataEnd > dataStart && totalDecodedBytes < MAX_TOTAL_OUT_BYTES) {
                val rawSlice = bytes.copyOfRange(dataStart, dataEnd)
                val decoded = if (isFlate) {
                    val inf = inflateBounded(rawSlice, MAX_STREAM_OUT_BYTES)
                    if (inf != null) {
                        flateDecoded++
                        inf
                    } else {
                        null
                    }
                } else {
                    rawSlice
                }

                if (decoded != null && decoded.isNotEmpty()) {
                    totalDecodedBytes += decoded.size
                    val str = String(decoded, Charsets.ISO_8859_1)
                    if (str.contains("BT") || str.contains("beginbfchar") || str.contains("beginbfrange")) {
                        decodedStreams.add(str)
                    }
                }
            }

            pos = eIdx + endStreamKeyword.size
        }

        // First pass: collect any ToUnicode CMap mappings across decoded streams
        val cmap = HashMap<Int, String>()
        for (stream in decodedStreams) {
            if (stream.contains("beginbfchar") || stream.contains("beginbfrange")) {
                parseToUnicodeCMap(stream, cmap)
            }
        }

        // Second pass: extract readable text from BT..ET blocks
        val out = StringBuilder()
        for (stream in decodedStreams) {
            if (stream.contains("BT") && stream.contains("ET")) {
                extractTextOperators(stream, cmap, out)
            }
        }

        val cleaned = normalizeExtractedText(out.toString())
        val notice = when {
            cleaned.isNotBlank() -> null
            isEncrypted -> "This PDF appears to be encrypted or password-protected."
            streamCount > 0 && flateDecoded == 0 -> "PDF contains compressed or image-only pages with no readable text layer."
            else -> "No embedded text layer found (the PDF may contain scanned images)."
        }

        return PdfExtractionResult(
            text = cleaned,
            pageCountEstimate = pageCount,
            streamCount = streamCount,
            decompressedStreams = flateDecoded,
            isLikelyEncrypted = isEncrypted,
            notice = notice
        )
    }

    private fun parseToUnicodeCMap(stream: String, cmap: MutableMap<Int, String>) {
        // beginbfchar ... endbfchar: <0041> <0041>
        val bfCharBlock = Regex("beginbfchar([\\s\\S]*?)endbfchar").findAll(stream)
        val pairRegex = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
        for (block in bfCharBlock) {
            for (m in pairRegex.findAll(block.groupValues[1])) {
                val src = m.groupValues[1].toIntOrNull(16) ?: continue
                val dst = decodeHexToUnicode(m.groupValues[2])
                if (dst.isNotEmpty()) cmap[src] = dst
            }
        }

        // beginbfrange ... endbfrange: <0001> <0005> <0041>
        val bfRangeBlock = Regex("beginbfrange([\\s\\S]*?)endbfrange").findAll(stream)
        val rangeRegex = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
        for (block in bfRangeBlock) {
            for (m in rangeRegex.findAll(block.groupValues[1])) {
                val start = m.groupValues[1].toIntOrNull(16) ?: continue
                val end = m.groupValues[2].toIntOrNull(16) ?: continue
                val destStart = m.groupValues[3].toIntOrNull(16) ?: continue
                val count = (end - start).coerceIn(0, 512)
                for (offset in 0..count) {
                    val codePoint = destStart + offset
                    if (codePoint in 0..0x10FFFF) {
                        cmap[start + offset] = String(Character.toChars(codePoint))
                    }
                }
            }
        }
    }

    private fun extractTextOperators(
        stream: String,
        cmap: Map<Int, String>,
        out: StringBuilder
    ) {
        var i = 0
        val len = stream.length
        var inTextBlock = false
        val pendingTokens = ArrayList<Any>() // String or Double
        var inArray = false
        val arrayItems = ArrayList<String>()
        var lastLineY: Double? = null

        fun appendLineBreak() {
            if (out.isNotEmpty() && out.last() != '\n') {
                out.append('\n')
            }
        }

        fun appendText(chunk: String) {
            if (chunk.isEmpty()) return
            out.append(chunk)
        }

        while (i < len) {
            val ch = stream[i]

            if (ch.isWhitespace()) {
                i++
                continue
            }

            // Skip PDF comment to EOL
            if (ch == '%') {
                while (i < len && stream[i] != '\n' && stream[i] != '\r') i++
                continue
            }

            // Literal string (...)
            if (ch == '(' && inTextBlock) {
                val (parsed, nextIdx) = readLiteralString(stream, i)
                i = nextIdx
                if (inArray) {
                    arrayItems.add(parsed)
                } else {
                    pendingTokens.add(parsed)
                }
                continue
            }

            // Hex string <...> or dictionary <<...>>
            if (ch == '<' && inTextBlock) {
                if (i + 1 < len && stream[i + 1] == '<') {
                    // skip dict start
                    i += 2
                    continue
                }
                val endHex = stream.indexOf('>', i + 1)
                if (endHex > i) {
                    val hex = stream.substring(i + 1, endHex)
                    val decoded = decodePdfHexString(hex, cmap)
                    if (inArray) {
                        arrayItems.add(decoded)
                    } else {
                        pendingTokens.add(decoded)
                    }
                    i = endHex + 1
                    continue
                }
            }

            // Array start/end for TJ
            if (ch == '[' && inTextBlock) {
                inArray = true
                arrayItems.clear()
                i++
                continue
            }
            if (ch == ']' && inTextBlock) {
                inArray = false
                i++
                continue
            }

            // Inside TJ array, read spacing adjustment numbers
            if (inArray && (ch.isDigit() || ch == '-' || ch == '+' || ch == '.')) {
                val start = i
                i++
                while (i < len && (stream[i].isDigit() || stream[i] == '.' || stream[i] == '-')) i++
                val num = stream.substring(start, i).toDoubleOrNull()
                if (num != null && num < -120.0) {
                    arrayItems.add(" ")
                }
                continue
            }

            // Operator quotes ' and "
            if ((ch == '\'' || ch == '"') && inTextBlock) {
                appendLineBreak()
                val text = pendingTokens.filterIsInstance<String>().joinToString("")
                appendText(text)
                pendingTokens.clear()
                i++
                continue
            }

            // Number token outside array (for Td, TD, Tm tracking)
            if (ch.isDigit() || ch == '-' || ch == '+' || ch == '.') {
                val start = i
                i++
                while (i < len && (stream[i].isDigit() || stream[i] == '.' || stream[i] == 'e' || stream[i] == 'E')) i++
                if (inTextBlock) {
                    stream.substring(start, i).toDoubleOrNull()?.let { pendingTokens.add(it) }
                }
                continue
            }

            // Word / operator token
            val start = i
            while (i < len && !stream[i].isWhitespace() && stream[i] !in "()<>[]{}/%") i++
            if (start == i) {
                i++
                continue
            }
            val op = stream.substring(start, i)

            when (op) {
                "BT" -> {
                    inTextBlock = true
                    pendingTokens.clear()
                    arrayItems.clear()
                    inArray = false
                }
                "ET" -> {
                    if (inTextBlock) {
                        appendLineBreak()
                    }
                    inTextBlock = false
                    pendingTokens.clear()
                    arrayItems.clear()
                    inArray = false
                }
                "Tj" -> if (inTextBlock) {
                    val text = pendingTokens.filterIsInstance<String>().lastOrNull().orEmpty()
                    appendText(text)
                    pendingTokens.clear()
                }
                "TJ" -> if (inTextBlock) {
                    if (arrayItems.isNotEmpty()) {
                        appendText(arrayItems.joinToString(""))
                        arrayItems.clear()
                    }
                    pendingTokens.clear()
                }
                "T*" -> if (inTextBlock) {
                    appendLineBreak()
                    pendingTokens.clear()
                }
                "Td", "TD" -> if (inTextBlock) {
                    val nums = pendingTokens.filterIsInstance<Double>()
                    val dy = nums.getOrNull(1) ?: 0.0
                    val dx = nums.getOrNull(0) ?: 0.0
                    if (kotlin.math.abs(dy) >= 2.0) {
                        appendLineBreak()
                    } else if (dx > 2.5 && out.isNotEmpty() && !out.last().isWhitespace()) {
                        out.append(' ')
                    }
                    pendingTokens.clear()
                }
                "Tm" -> if (inTextBlock) {
                    val nums = pendingTokens.filterIsInstance<Double>()
                    val ty = nums.getOrNull(5)
                    if (ty != null) {
                        val prevY = lastLineY
                        if (prevY != null && kotlin.math.abs(ty - prevY) >= 2.0) {
                            appendLineBreak()
                        } else if (prevY != null && out.isNotEmpty() && !out.last().isWhitespace()) {
                            out.append(' ')
                        }
                        lastLineY = ty
                    }
                    pendingTokens.clear()
                }
                else -> if (inTextBlock) {
                    pendingTokens.clear()
                }
            }
        }
    }

    private fun readLiteralString(stream: String, startParen: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var depth = 0
        var i = startParen
        val len = stream.length
        while (i < len) {
            val c = stream[i]
            if (c == '\\' && i + 1 < len) {
                val next = stream[i + 1]
                when (next) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\n'); i += 2 }
                    't' -> { sb.append(' '); i += 2 }
                    'b', 'f' -> { i += 2 }
                    '(', ')', '\\' -> { sb.append(next); i += 2 }
                    '\r' -> {
                        i += if (i + 2 < len && stream[i + 2] == '\n') 3 else 2
                    }
                    '\n' -> { i += 2 }
                    in '0'..'7' -> {
                        var oct = ""
                        var j = i + 1
                        while (j < len && j < i + 4 && stream[j] in '0'..'7') {
                            oct += stream[j]
                            j++
                        }
                        val code = oct.toIntOrNull(8) ?: 32
                        sb.append(code.toChar())
                        i = j
                    }
                    else -> { sb.append(next); i += 2 }
                }
                continue
            }
            if (c == '(') {
                depth++
                if (depth > 1) sb.append(c)
                i++
                continue
            }
            if (c == ')') {
                depth--
                i++
                if (depth == 0) break
                sb.append(c)
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString() to i
    }

    private fun decodePdfHexString(rawHex: String, cmap: Map<Int, String>): String {
        val hex = rawHex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (hex.isEmpty()) return ""
        val padded = if (hex.length % 2 == 1) "${hex}0" else hex

        // UTF-16BE with BOM
        if (padded.startsWith("FEFF", ignoreCase = true) && padded.length >= 8) {
            return decodeHexToUnicode(padded.substring(4))
        }

        // Try 2-byte ToUnicode CMap lookup when present
        if (cmap.isNotEmpty() && padded.length % 4 == 0) {
            val sb = StringBuilder()
            var hits = 0
            val units = padded.length / 4
            for (u in 0 until units) {
                val code = padded.substring(u * 4, u * 4 + 4).toIntOrNull(16) ?: continue
                val mapped = cmap[code]
                if (mapped != null) {
                    sb.append(mapped)
                    hits++
                } else if (code in 32..126) {
                    sb.append(code.toChar())
                }
            }
            if (hits > 0) return sb.toString()
        }

        // Try 1-byte ToUnicode or ASCII/Latin-1
        val sb = StringBuilder()
        var idx = 0
        while (idx + 1 < padded.length) {
            val byteVal = padded.substring(idx, idx + 2).toIntOrNull(16) ?: 0
            val mapped = cmap[byteVal]
            if (mapped != null) {
                sb.append(mapped)
            } else if (byteVal in 32..126 || byteVal in 160..255) {
                sb.append(byteVal.toChar())
            } else if (byteVal == 9 || byteVal == 10 || byteVal == 13) {
                sb.append(' ')
            }
            idx += 2
        }
        return sb.toString()
    }

    private fun decodeHexToUnicode(hex: String): String {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (clean.length < 4) {
            val cp = clean.toIntOrNull(16) ?: return ""
            return if (cp in 32..0x10FFFF) String(Character.toChars(cp)) else ""
        }
        val sb = StringBuilder()
        var i = 0
        while (i + 3 < clean.length) {
            val codeUnit = clean.substring(i, i + 4).toIntOrNull(16) ?: 0
            if (codeUnit != 0) sb.append(codeUnit.toChar())
            i += 4
        }
        return sb.toString()
    }

    private fun normalizeExtractedText(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), "")
            .replace(Regex("[ \\t\\u00A0]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun inflateBounded(data: ByteArray, maxOutBytes: Int): ByteArray? {
        return try {
            val inflater = Inflater()
            try {
                inflater.setInput(data)
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (!inflater.finished()) {
                    val count = inflater.inflate(buf)
                    if (count == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) break
                        break
                    }
                    total += count
                    if (total > maxOutBytes) return null
                    out.write(buf, 0, count)
                }
                out.toByteArray()
            } finally {
                inflater.end()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int): Int {
        if (needle.isEmpty() || fromIndex < 0) return -1
        val limit = haystack.size - needle.size
        var i = fromIndex
        while (i <= limit) {
            var matched = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
            i++
        }
        return -1
    }

    private fun readBounded(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IOException("PDF exceeds ${maxBytes / (1024 * 1024)} MB safety cap.")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }
}
