package com.example.search.util

import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLException

enum class ErrorCategory(val label: String) {
    OFFLINE("Offline / DNS"),
    TIMEOUT("Timeout"),
    SSL("Security / TLS"),
    HTTP("Server Response"),
    STORAGE("Storage"),
    MEMORY("Memory Limit"),
    PERMISSION("Access Denied"),
    AUDIO("Speech Engine"),
    PARSE("Format / Parse"),
    NETWORK("Network"),
    UNKNOWN("Unexpected Error")
}

data class ClassifiedError(
    val category: ErrorCategory,
    val message: String,
    val suggestion: String,
    val isRetryable: Boolean,
    val httpCode: Int? = null
) {
    fun formatCompact(): String = if (suggestion.isNotBlank()) "$message $suggestion" else message
}

/**
 * Pure-Kotlin centralized error classifier and safe crash diagnostics helper.
 * Ensures coroutine CancellationException is never swallowed, maps low-level network/TLS/storage/OOM
 * failures to clear user-facing messages, and records crash diagnostics locally without permissions.
 */
object AppErrorHandler {

    /**
     * Executes [block] and converts failures into [Result.failure], while always rethrowing
     * [CancellationException] so cooperative coroutine cancellation stays intact.
     */
    inline fun <T> runSafeCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

    fun isTransientHttpCode(code: Int): Boolean = code in setOf(408, 429, 502, 503, 504)

    fun classifyHttpStatus(code: Int, contextLabel: String = "Server", serverMessage: String = ""): ClassifiedError {
        val cleanTarget = contextLabel.trim().ifBlank { "Server" }
        val suffix = serverMessage.trim().take(60).takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        return when (code) {
            400 -> ClassifiedError(
                ErrorCategory.HTTP,
                "$cleanTarget rejected the request (HTTP 400)$suffix.",
                "Check the URL or query syntax.",
                isRetryable = false,
                httpCode = code
            )
            401 -> ClassifiedError(
                ErrorCategory.PERMISSION,
                "$cleanTarget requires authentication (HTTP 401).",
                "Try a public URL or instance that allows anonymous access.",
                isRetryable = false,
                httpCode = code
            )
            403 -> ClassifiedError(
                ErrorCategory.PERMISSION,
                "$cleanTarget blocked automated access (HTTP 403).",
                "Open the link in your browser or switch endpoints in Filters.",
                isRetryable = false,
                httpCode = code
            )
            404 -> ClassifiedError(
                ErrorCategory.HTTP,
                "$cleanTarget could not find this resource (HTTP 404).",
                "Verify the address or try another result.",
                isRetryable = false,
                httpCode = code
            )
            408 -> ClassifiedError(
                ErrorCategory.TIMEOUT,
                "$cleanTarget timed out (HTTP 408).",
                "Tap Retry in a moment.",
                isRetryable = true,
                httpCode = code
            )
            429 -> ClassifiedError(
                ErrorCategory.HTTP,
                "$cleanTarget rate-limited this request (HTTP 429).",
                "Wait a few seconds before retrying.",
                isRetryable = true,
                httpCode = code
            )
            in 500..599 -> ClassifiedError(
                ErrorCategory.HTTP,
                "$cleanTarget encountered a temporary server error (HTTP $code)$suffix.",
                "Retry shortly or switch to a fallback endpoint.",
                isRetryable = code in 502..504 || code == 500,
                httpCode = code
            )
            else -> ClassifiedError(
                ErrorCategory.HTTP,
                "$cleanTarget returned HTTP $code$suffix.",
                "Try opening the URL directly in your browser.",
                isRetryable = false,
                httpCode = code
            )
        }
    }

    fun classifyThrowable(error: Throwable, contextLabel: String = "Operation"): ClassifiedError {
        // Unwrap nested IOException wrapper if it hides a more specific root cause
        val root = findMostSpecificCause(error)
        val rawMsg = (error.message ?: root.message ?: "").trim()
        val lower = rawMsg.lowercase(Locale.ROOT)
        val target = contextLabel.trim().ifBlank { "Operation" }

        return when {
            root is OutOfMemoryError || error is OutOfMemoryError -> ClassifiedError(
                ErrorCategory.MEMORY,
                "$target ran out of available memory.",
                "Try a smaller file or shorter document section.",
                isRetryable = false
            )
            root is UnknownHostException || lower.contains("unable to resolve host") -> ClassifiedError(
                ErrorCategory.OFFLINE,
                "Could not resolve host for $target.",
                "Check your internet connection or verify the domain spelling.",
                isRetryable = true
            )
            root is SocketTimeoutException || lower.contains("timeout") || lower.contains("timed out") -> ClassifiedError(
                ErrorCategory.TIMEOUT,
                "Timed out waiting for $target.",
                "Check your connection speed and tap Retry.",
                isRetryable = true
            )
            root is NoRouteToHostException || root is ConnectException ||
                lower.contains("failed to connect") || lower.contains("econnrefused") ||
                lower.contains("network is unreachable") -> ClassifiedError(
                ErrorCategory.OFFLINE,
                "Could not connect to $target.",
                "Confirm the server is reachable and your network is online.",
                isRetryable = true
            )
            root is SSLException || lower.contains("certificate") || lower.contains("handshake") || lower.contains("ssl") -> ClassifiedError(
                ErrorCategory.SSL,
                "Secure TLS connection to $target failed.",
                "The site certificate may be expired, self-signed, or blocked by a proxy.",
                isRetryable = false
            )
            lower.contains("enospc") || lower.contains("no space left") || lower.contains("disk full") -> ClassifiedError(
                ErrorCategory.STORAGE,
                "Not enough storage space to finish $target.",
                "Free up space on your device and try again.",
                isRetryable = false
            )
            root is SecurityException || lower.contains("permission denied") -> ClassifiedError(
                ErrorCategory.PERMISSION,
                "System denied access during $target.",
                "Try saving again or inspect device storage settings.",
                isRetryable = false
            )
            lower.contains("blocked unsafe url") -> ClassifiedError(
                ErrorCategory.PERMISSION,
                "Blocked unsafe URL scheme.",
                "Only HTTP and HTTPS links can be opened or fetched.",
                isRetryable = false
            )
            rawMsg.startsWith("HTTP ") -> {
                val code = Regex("""HTTP\s+(\d{3})""").find(rawMsg)?.groupValues?.get(1)?.toIntOrNull()
                if (code != null) classifyHttpStatus(code, target) else ClassifiedError(
                    ErrorCategory.HTTP, rawMsg, "Tap Retry or open in browser.", isRetryable = true
                )
            }
            root is IOException -> ClassifiedError(
                ErrorCategory.NETWORK,
                rawMsg.ifBlank { "$target failed due to a network or I/O error." },
                "Check connectivity and try again.",
                isRetryable = true
            )
            else -> ClassifiedError(
                ErrorCategory.UNKNOWN,
                rawMsg.ifBlank { "$target failed unexpectedly." },
                "Tap Retry to try again.",
                isRetryable = true
            )
        }
    }

    private fun findMostSpecificCause(error: Throwable): Throwable {
        var current = error
        var depth = 0
        while (current.cause != null && current.cause !== current && depth < 6) {
            val next = current.cause ?: break
            if (next is UnknownHostException ||
                next is SocketTimeoutException ||
                next is ConnectException ||
                next is NoRouteToHostException ||
                next is SSLException ||
                next is SecurityException ||
                next is OutOfMemoryError
            ) {
                return next
            }
            current = next
            depth++
        }
        return error
    }

    fun writeCrashReport(crashFile: File, threadName: String, throwable: Throwable) {
        try {
            crashFile.parentFile?.mkdirs()
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val report = buildString {
                appendLine("CleanSearch Crash Report ($stamp)")
                appendLine("Thread: $threadName")
                appendLine("Error: ${throwable.javaClass.name}: ${throwable.message ?: "no message"}")
                appendLine()
                throwable.stackTrace.take(18).forEach { frame ->
                    appendLine("  at $frame")
                }
                throwable.cause?.let { cause ->
                    appendLine()
                    appendLine("Caused by: ${cause.javaClass.name}: ${cause.message ?: "no message"}")
                    cause.stackTrace.take(10).forEach { frame ->
                        appendLine("  at $frame")
                    }
                }
            }
            crashFile.writeText(report.take(8192), Charsets.UTF_8)
        } catch (_: Throwable) {
            // Never throw inside an uncaught exception handler
        }
    }

    fun readCrashReport(crashFile: File): String? {
        return try {
            if (crashFile.exists() && crashFile.length() > 0L) {
                crashFile.readText(Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun clearCrashReport(crashFile: File) {
        try {
            if (crashFile.exists()) crashFile.delete()
        } catch (_: Throwable) {
            // Ignore cleanup failure
        }
    }
}
