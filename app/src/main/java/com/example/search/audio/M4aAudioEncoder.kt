package com.example.search.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.example.search.data.ParsedWave
import java.io.File
import java.util.UUID

/**
 * Zero-dependency AAC-LC (.m4a) audio encoder built on Android's native MediaCodec + MediaMuxer.
 * Compresses synthesized 16-bit PCM WAV segments into compact .m4a audio (~8–10x smaller than WAV).
 * Returns null cleanly on unsupported device codecs so callers can fall back to .wav export.
 */
object M4aAudioEncoder {

    fun encodePcmToM4a(
        context: Context,
        wave: ParsedWave,
        bitRateBps: Int = 64_000
    ): ByteArray? {
        if (wave.bitsPerSample != 16 || wave.channels !in 1..2 || wave.sampleRate < 8000 || wave.pcmData.isEmpty()) {
            return null
        }

        val outFile = File(context.cacheDir, "tts_enc_${UUID.randomUUID()}.m4a")
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            val mime = MediaFormat.MIMETYPE_AUDIO_AAC
            val format = MediaFormat.createAudioFormat(mime, wave.sampleRate, wave.channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }

            codec = MediaCodec.createEncoderByType(mime)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1

            val bufferInfo = MediaCodec.BufferInfo()
            val pcm = wave.pcmData
            val bytesPerSampleFrame = wave.channels * 2
            var inputOffset = 0
            var inputDone = false
            var outputDone = false
            var samplesSubmitted = 0L
            val timeoutUs = 10_000L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val remaining = pcm.size - inputOffset
                            if (remaining <= 0) {
                                val ptsUs = (samplesSubmitted * 1_000_000L) / wave.sampleRate.toLong()
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    ptsUs,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val maxCopy = minOf(inBuf.remaining(), remaining)
                                val alignedCopy = (maxCopy / bytesPerSampleFrame) * bytesPerSampleFrame
                                val copySize = if (alignedCopy > 0) alignedCopy else remaining
                                val ptsUs = (samplesSubmitted * 1_000_000L) / wave.sampleRate.toLong()
                                inBuf.put(pcm, inputOffset, copySize)
                                codec.queueInputBuffer(inIdx, 0, copySize, ptsUs, 0)
                                inputOffset += copySize
                                samplesSubmitted += (copySize / bytesPerSampleFrame).toLong()
                            }
                        }
                    }
                }

                var outIdx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                while (outIdx != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (muxerStarted) {
                                throw IllegalStateException("MediaCodec output format changed twice")
                            }
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                                if (!isConfig && bufferInfo.size > 0 && muxerStarted) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                                break
                            }
                        }
                    }
                    outIdx = codec.dequeueOutputBuffer(bufferInfo, 0L)
                }
            }

            if (muxerStarted) {
                muxer.stop()
                muxerStarted = false
            }
            muxer.release()
            muxer = null

            codec.stop()
            codec.release()
            codec = null

            if (outFile.exists() && outFile.length() > 128L) outFile.readBytes() else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { outFile.delete() }
        }
    }
}
