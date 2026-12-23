package com.example

import com.example.search.data.PdfTextExtractor
import com.example.search.data.WavAudioCombiner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class TtsReaderUtilsTest {

    private fun buildMinimalWav(pcmSamples: ByteArray, sampleRate: Int = 22050, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
        val blockAlign = channels * (bitsPerSample / 8)
        val byteRate = sampleRate * blockAlign
        val out = ByteArrayOutputStream(44 + pcmSamples.size)
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
        }
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLE(36 + pcmSamples.size)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLE(16)
        writeShortLE(1) // PCM
        writeShortLE(channels)
        writeIntLE(sampleRate)
        writeIntLE(byteRate)
        writeShortLE(blockAlign)
        writeShortLE(bitsPerSample)
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLE(pcmSamples.size)
        out.write(pcmSamples)
        return out.toByteArray()
    }

    private fun zlibCompress(input: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            out.write(buf, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }

    @Test
    fun extractsTextFromUncompressedPdfWithEscapesAndTjArray() {
        val streamContent = """
            BT
            /F1 12 Tf
            72 720 Td
            (Hello \(Australia\)!) Tj
            0 -14 Td
            [(Clean) -180 (Search) -180 (Reader)] TJ
            ET
        """.trimIndent()
        val pdf = """
            %PDF-1.4
            1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj
            2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj
            3 0 obj << /Type /Page /Parent 2 0 R /Contents 4 0 R >> endobj
            4 0 obj << /Length ${streamContent.length} >>
            stream
            $streamContent
            endstream
            endobj
            %%EOF
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val result = PdfTextExtractor.extractFromBytes(pdf)
        assertEquals(1, result.pageCountEstimate)
        assertTrue("Expected literal escape text, got: ${result.text}", result.text.contains("Hello (Australia)!"))
        assertTrue("Expected TJ spaced text, got: ${result.text}", result.text.contains("Clean Search Reader"))
        assertNull(result.notice)
    }

    @Test
    fun extractsTextFromFlateDecodeCompressedPdfStreamAndHexCMap() {
        val cmapStream = """
            /CIDInit /ProcSet findresource begin
            1 beginbfchar
            <0001> <005A>
            endbfchar
            endcmap
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val textStream = """
            BT
            /F1 12 Tf
            (Sydney research paper) Tj
            0 -14 Td
            <0001> Tj
            ET
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val compressedText = zlibCompress(textStream)
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.5\n".toByteArray(Charsets.ISO_8859_1))
        out.write("1 0 obj << /Type /Page >> endobj\n".toByteArray(Charsets.ISO_8859_1))
        out.write("2 0 obj << /Length ${cmapStream.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
        out.write(cmapStream)
        out.write("\nendstream\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        out.write("3 0 obj << /Filter /FlateDecode /Length ${compressedText.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
        out.write(compressedText)
        out.write("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))

        val result = PdfTextExtractor.extractFromBytes(out.toByteArray())
        assertEquals(1, result.decompressedStreams)
        assertTrue("Expected decompressed text, got: ${result.text}", result.text.contains("Sydney research paper"))
        assertTrue("Expected CMap decoded char 'Z', got: ${result.text}", result.text.contains("Z"))
    }

    @Test
    fun rejectsNonPdfInputGracefully() {
        val res = PdfTextExtractor.extractFromBytes("<html>not a pdf</html>".toByteArray(Charsets.UTF_8))
        assertTrue(res.text.isEmpty())
        assertNotNull(res.notice)
    }

    @Test
    fun concatenatesMultipleWavFilesWithValidHeadersAndSilencePadding() {
        val pcm1 = ByteArray(400) { 10 }
        val pcm2 = ByteArray(600) { 20 }
        val wav1 = buildMinimalWav(pcm1, sampleRate = 22050, channels = 1, bitsPerSample = 16)
        val wav2 = buildMinimalWav(pcm2, sampleRate = 22050, channels = 1, bitsPerSample = 16)

        val combined = WavAudioCombiner.concatenateWavFiles(listOf(wav1, wav2), pauseMsBetweenChunks = 100)
        assertNotNull(combined)
        val parsed = WavAudioCombiner.parseWaveData(combined!!)
        assertNotNull(parsed)
        assertEquals(22050, parsed!!.sampleRate)
        assertEquals(1, parsed.channels)
        // 100ms at 22050Hz * 2 bytes/sample = 4410 bytes silence
        assertEquals(400 + 4410 + 600, parsed.pcmData.size)
    }

    @Test
    fun splitsLongDocumentIntoCleanSentenceBoundedChunks() {
        val paragraph = (1..25).joinToString(" ") {
            "Sentence number $it discusses Australian speech synthesis and retrieval."
        }
        val chunks = WavAudioCombiner.splitForTts("## Heading\n\n$paragraph", maxChunkChars = 280)
        assertTrue("Expected multiple chunks", chunks.size > 3)
        assertTrue("Every chunk should respect maxChunkChars", chunks.all { it.length <= 280 })
        assertTrue("Markdown heading hashes should be stripped", !chunks.first().startsWith("##"))
    }
}
