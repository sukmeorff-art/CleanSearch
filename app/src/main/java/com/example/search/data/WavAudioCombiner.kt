package com.example.search.data

import java.io.ByteArrayOutputStream

data class ParsedWave(
    val formatTag: Int,
    val channels: Int,
    val sampleRate: Int,
    val byteRate: Int,
    val blockAlign: Int,
    val bitsPerSample: Int,
    val fmtChunkPayload: ByteArray,
    val pcmData: ByteArray
)

/**
 * Pure-Kotlin helper for splitting long documents into natural TTS chunks and merging
 * synthesized RIFF/WAVE PCM segments into one valid downloadable .wav audio file.
 */
object WavAudioCombiner {

    fun splitForTts(rawText: String, maxChunkChars: Int = 1800): List<String> {
        val limit = maxChunkChars.coerceIn(120, 3600)
        val cleaned = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            // Lightly strip noisy markdown syntax so TTS reads naturally
            .replace(Regex("(?m)^#{1,6}\\s+"), "")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("`([^`]+)`"), "$1")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

        if (cleaned.isEmpty()) return emptyList()

        val paragraphs = cleaned.split(Regex("\\n{2,}|\\n"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = ArrayList<String>()
        val current = StringBuilder()

        fun flushCurrent() {
            val s = current.toString().trim()
            if (s.isNotEmpty()) chunks.add(s)
            current.setLength(0)
        }

        for (para in paragraphs) {
            if (para.length <= limit) {
                if (current.isNotEmpty() && current.length + 1 + para.length > limit) {
                    flushCurrent()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(para)
            } else {
                // Split long paragraph on sentence boundaries
                val sentences = para.split(Regex("(?<=[.!?])\\s+"))
                for (sentence in sentences) {
                    val trimmed = sentence.trim()
                    if (trimmed.isEmpty()) continue
                    if (trimmed.length <= limit) {
                        if (current.isNotEmpty() && current.length + 1 + trimmed.length > limit) {
                            flushCurrent()
                        }
                        if (current.isNotEmpty()) current.append(' ')
                        current.append(trimmed)
                    } else {
                        // Last-resort split on word boundaries
                        flushCurrent()
                        var start = 0
                        while (start < trimmed.length) {
                            val end = (start + limit).coerceAtMost(trimmed.length)
                            val cut = if (end < trimmed.length) {
                                val space = trimmed.lastIndexOf(' ', end)
                                if (space > start) space else end
                            } else {
                                end
                            }
                            val piece = trimmed.substring(start, cut).trim()
                            if (piece.isNotEmpty()) chunks.add(piece)
                            start = if (cut == start) end else cut
                        }
                    }
                }
            }
        }
        flushCurrent()
        return chunks
    }

    fun parseWaveData(bytes: ByteArray): ParsedWave? {
        if (bytes.size < 44) return null
        if (!matchesAscii(bytes, 0, "RIFF") || !matchesAscii(bytes, 8, "WAVE")) return null

        var pos = 12
        var fmtPayload: ByteArray? = null
        var pcmData: ByteArray? = null

        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = readIntLE(bytes, pos + 4)
            val payloadStart = pos + 8L
            if (size < 0 || size.toLong() > bytes.size.toLong() || payloadStart + size.toLong() > bytes.size.toLong()) break

            when (id) {
                "fmt " -> if (size >= 16) {
                    fmtPayload = bytes.copyOfRange(payloadStart.toInt(), (payloadStart + 16L).toInt())
                }
                "data" -> {
                    pcmData = bytes.copyOfRange(payloadStart.toInt(), (payloadStart + size.toLong()).toInt())
                }
            }

            // RIFF chunks are padded to even byte boundaries
            val padded = if (size % 2 == 1) size.toLong() + 1L else size.toLong()
            val nextPos = payloadStart + padded
            if (nextPos > Int.MAX_VALUE.toLong() || nextPos <= pos.toLong()) break
            pos = nextPos.toInt()
        }

        val fmt = fmtPayload ?: return null
        val data = pcmData ?: return null
        val channels = readShortLE(fmt, 2)
        val sampleRate = readIntLE(fmt, 4)
        val byteRate = readIntLE(fmt, 8)
        val blockAlign = readShortLE(fmt, 12)
        val bitsPerSample = readShortLE(fmt, 14)
        if (channels <= 0 || sampleRate <= 0 || bitsPerSample <= 0 || blockAlign <= 0) return null

        return ParsedWave(
            formatTag = readShortLE(fmt, 0),
            channels = channels,
            sampleRate = sampleRate,
            byteRate = byteRate.coerceAtLeast(sampleRate * blockAlign),
            blockAlign = blockAlign,
            bitsPerSample = bitsPerSample,
            fmtChunkPayload = fmt,
            pcmData = data
        )
    }

    private const val MAX_COMBINED_AUDIO_BYTES = 48L * 1024L * 1024L // 48 MB safety cap

    fun concatenateWavFiles(
        wavChunks: List<ByteArray>,
        pauseMsBetweenChunks: Int = 220
    ): ByteArray? {
        val parsed = wavChunks.mapNotNull { parseWaveData(it) }.filter { it.pcmData.isNotEmpty() }
        if (parsed.isEmpty()) return null

        val primary = parsed.first()
        val align = primary.blockAlign.coerceAtLeast(1)
        val compatible = parsed.filter {
            it.formatTag == primary.formatTag &&
                it.channels == primary.channels &&
                it.sampleRate == primary.sampleRate &&
                it.bitsPerSample == primary.bitsPerSample
        }
        if (compatible.isEmpty()) return null

        val rawSilenceBytes = ((primary.byteRate.toLong() * pauseMsBetweenChunks.coerceIn(0, 2000)) / 1000L)
        val silenceBytesLong = (rawSilenceBytes / align) * align
        val silenceCount = (compatible.size - 1).coerceAtLeast(0).toLong()

        var totalDataBytesLong = 0L
        for (wave in compatible) {
            totalDataBytesLong += wave.pcmData.size.toLong()
        }
        totalDataBytesLong += silenceBytesLong * silenceCount
        if (totalDataBytesLong <= 0L || totalDataBytesLong > MAX_COMBINED_AUDIO_BYTES || totalDataBytesLong + 44L > Int.MAX_VALUE.toLong()) {
            return null
        }

        val totalDataBytes = totalDataBytesLong.toInt()
        val silenceBytes = silenceBytesLong.toInt()

        val out = try {
            ByteArrayOutputStream(44 + totalDataBytes)
        } catch (_: OutOfMemoryError) {
            return null
        }
        // RIFF header
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLE(out, 36 + totalDataBytes)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))

        // fmt subchunk (16 bytes PCM)
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLE(out, 16)
        out.write(primary.fmtChunkPayload)

        // data subchunk
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLE(out, totalDataBytes)

        val silence = if (silenceBytes > 0) ByteArray(silenceBytes) else null
        for ((idx, wave) in compatible.withIndex()) {
            out.write(wave.pcmData)
            if (silence != null && idx < compatible.lastIndex) {
                out.write(silence)
            }
        }
        return out.toByteArray()
    }

    private fun matchesAscii(bytes: ByteArray, offset: Int, text: String): Boolean {
        if (offset + text.length > bytes.size) return false
        for (i in text.indices) {
            if (bytes[offset + i] != text[i].code.toByte()) return false
        }
        return true
    }

    private fun readShortLE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readIntLE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun writeIntLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }
}
