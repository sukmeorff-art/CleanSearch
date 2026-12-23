package com.example

import com.example.search.data.WavAudioCombiner
import com.example.search.util.AppErrorHandler
import com.example.search.util.ErrorCategory
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class ErrorHandlingTest {

    @Test
    fun classifiesHttpStatusesWithRetryabilityFlags() {
        val e401 = AppErrorHandler.classifyHttpStatus(401, "example.com")
        assertEquals(ErrorCategory.PERMISSION, e401.category)
        assertFalse(e401.isRetryable)

        val e403 = AppErrorHandler.classifyHttpStatus(403, "example.com")
        assertEquals(ErrorCategory.PERMISSION, e403.category)
        assertFalse(e403.isRetryable)

        val e404 = AppErrorHandler.classifyHttpStatus(404, "example.com")
        assertEquals(ErrorCategory.HTTP, e404.category)
        assertFalse(e404.isRetryable)

        val e429 = AppErrorHandler.classifyHttpStatus(429, "example.com")
        assertTrue(e429.isRetryable)
        assertTrue(AppErrorHandler.isTransientHttpCode(429))

        val e503 = AppErrorHandler.classifyHttpStatus(503, "example.com")
        assertTrue(e503.isRetryable)
        assertTrue(AppErrorHandler.isTransientHttpCode(503))
        assertFalse(AppErrorHandler.isTransientHttpCode(404))
    }

    @Test
    fun classifiesNetworkTlsStorageMemoryAndWrappedCauses() {
        val dns = AppErrorHandler.classifyThrowable(IOException("wrap", UnknownHostException("bad.host")), "bad.host")
        assertEquals(ErrorCategory.OFFLINE, dns.category)
        assertTrue(dns.isRetryable)

        val timeout = AppErrorHandler.classifyThrowable(SocketTimeoutException("read timed out"), "api.example")
        assertEquals(ErrorCategory.TIMEOUT, timeout.category)
        assertTrue(timeout.isRetryable)

        val conn = AppErrorHandler.classifyThrowable(ConnectException("ECONNREFUSED"), "localhost:8080")
        assertEquals(ErrorCategory.OFFLINE, conn.category)

        val ssl = AppErrorHandler.classifyThrowable(SSLHandshakeException("cert expired"), "secure.example")
        assertEquals(ErrorCategory.SSL, ssl.category)
        assertFalse(ssl.isRetryable)

        val diskFull = AppErrorHandler.classifyThrowable(IOException("write failed: ENOSPC (No space left on device)"), "WAV export")
        assertEquals(ErrorCategory.STORAGE, diskFull.category)
        assertFalse(diskFull.isRetryable)

        val oom = AppErrorHandler.classifyThrowable(OutOfMemoryError("heap exhausted"), "PDF reader")
        assertEquals(ErrorCategory.MEMORY, oom.category)
        assertFalse(oom.isRetryable)

        val sec = AppErrorHandler.classifyThrowable(SecurityException("denied"), "Downloads")
        assertEquals(ErrorCategory.PERMISSION, sec.category)
        assertFalse(sec.isRetryable)
    }

    @Test(expected = CancellationException::class)
    fun runSafeCatchingRethrowsCancellationException() {
        AppErrorHandler.runSafeCatching<Unit> {
            throw CancellationException("user cancelled")
        }
    }

    @Test
    fun runSafeCatchingWrapsRegularException() {
        val res = AppErrorHandler.runSafeCatching<Int> {
            throw IllegalStateException("boom")
        }
        assertTrue(res.isFailure)
        assertEquals("boom", res.exceptionOrNull()?.message)
    }

    @Test
    fun crashReportWritesReadsAndClearsCleanly() {
        val tmpFile = File.createTempFile("cleansearch_crash_test", ".txt")
        try {
            AppErrorHandler.writeCrashReport(tmpFile, "main", IllegalStateException("sample crash"))
            val text = AppErrorHandler.readCrashReport(tmpFile)
            assertNotNull(text)
            assertTrue(text!!.contains("CleanSearch Crash Report"))
            assertTrue(text.contains("sample crash"))
            assertTrue(text.contains("Thread: main"))

            AppErrorHandler.clearCrashReport(tmpFile)
            assertNull(AppErrorHandler.readCrashReport(tmpFile))
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun wavParserRejectsMalformedNegativeOrOverflowChunkLengthsSafely() {
        val malformed = ByteArray(48)
        "RIFF".toByteArray(Charsets.US_ASCII).copyInto(malformed, 0)
        "WAVE".toByteArray(Charsets.US_ASCII).copyInto(malformed, 8)
        "fmt ".toByteArray(Charsets.US_ASCII).copyInto(malformed, 12)
        // Set chunk size to 0x7FFFFFFF (huge overflow attempt)
        malformed[16] = 0xFF.toByte()
        malformed[17] = 0xFF.toByte()
        malformed[18] = 0xFF.toByte()
        malformed[19] = 0x7F.toByte()
        assertNull(WavAudioCombiner.parseWaveData(malformed))
    }
}
