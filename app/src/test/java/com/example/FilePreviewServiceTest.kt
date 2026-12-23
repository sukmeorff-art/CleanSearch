package com.example

import com.example.search.data.FilePreviewService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilePreviewServiceTest {

    @Test
    fun inspectMagicBytesRecognizesCommonBinaryFormats() {
        assertEquals("PNG Image", FilePreviewService.inspectMagicBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
        assertEquals("JPEG Image", FilePreviewService.inspectMagicBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals("GIF Image", FilePreviewService.inspectMagicBytes("GIF89a".toByteArray()))
        assertEquals("PDF Document", FilePreviewService.inspectMagicBytes("%PDF-1.7".toByteArray()))
        assertEquals("ZIP / Office Archive", FilePreviewService.inspectMagicBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertEquals("WebAssembly (WASM)", FilePreviewService.inspectMagicBytes(byteArrayOf(0x00, 0x61, 0x73, 0x6D, 0x01, 0x00)))
        assertEquals("WOFF2 Font", FilePreviewService.inspectMagicBytes("wOF2\u0000\u0001".toByteArray()))
        assertNull(FilePreviewService.inspectMagicBytes("hello world".toByteArray()))
    }

    @Test
    fun prettyPrintJsonFormatsObjectsAndArrays() {
        val objPretty = FilePreviewService.prettyPrintJson("""{"name":"CleanSearch","count":3}""")
        assertNotNull(objPretty)
        assertTrue(objPretty!!.contains("\n"))
        assertTrue(objPretty.contains("  \"name\": \"CleanSearch\""))

        val arrPretty = FilePreviewService.prettyPrintJson("""[1,2,3]""")
        assertNotNull(arrPretty)
        assertTrue(arrPretty!!.contains("\n"))

        assertNull(FilePreviewService.prettyPrintJson("not valid json"))
    }

    @Test
    fun parseCsvRowsHandlesQuotedCommasAndEscapedQuotes() {
        val csv = "name,role,note\n\"Alice, Dr.\",Lead,\"Uses \"\"BM25F\"\" engine\"\nBob,Engineer,Indexes HTML and CSS"
        val table = FilePreviewService.parseCsvRows(csv)
        assertNotNull(table)
        assertEquals(listOf("name", "role", "note"), table!!.headers)
        assertEquals(2, table.rows.size)
        assertEquals("Alice, Dr.", table.rows[0][0])
        assertEquals("Uses \"BM25F\" engine", table.rows[0][2])
        assertEquals("Bob", table.rows[1][0])
    }

    @Test
    fun formatFileSizeAndDetectLanguageLabels() {
        assertEquals("512 B", FilePreviewService.formatFileSize(512L))
        assertEquals("2.0 KB", FilePreviewService.formatFileSize(2048L))
        assertEquals("1.50 MB", FilePreviewService.formatFileSize(1572864L))
        assertEquals("Unknown size", FilePreviewService.formatFileSize(null))

        assertEquals("JavaScript", FilePreviewService.detectLanguageLabel("js", ""))
        assertEquals("CSS", FilePreviewService.detectLanguageLabel("css", ""))
        assertEquals("JSON", FilePreviewService.detectLanguageLabel("json", ""))
        assertEquals("SVG", FilePreviewService.detectLanguageLabel("svg", "image/svg+xml"))
    }

    @Test
    fun buildHtmlPreviewSummaryExtractsTitleHeadingsAndBody() {
        val html = """
            <html>
              <head><title>Search Architecture Notes</title></head>
              <body>
                <h1>Overview</h1>
                <p>Hybrid search combines BM25F lexical scoring with reciprocal rank fusion for high precision.</p>
                <script>alert('never execute')</script>
              </body>
            </html>
        """.trimIndent()
        val summary = FilePreviewService.buildHtmlPreviewSummary(html, "https://example.org/notes.html", "notes.html")
        assertEquals("Search Architecture Notes", summary.title)
        assertTrue(summary.bodyText.contains("BM25F"))
        assertTrue(!summary.bodyText.contains("never execute"))
    }
}
