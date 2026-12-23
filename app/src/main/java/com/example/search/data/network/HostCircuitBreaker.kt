package com.example.search.data.network

import java.util.concurrent.ConcurrentHashMap

enum class CircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN
}

data class CircuitSnapshot(
    val host: String,
    val state: CircuitState,
    val consecutiveFailures: Int,
    val retryAfterMs: Long
)

/**
 * Per-host Circuit Breaker preventing repeated timeouts against dead, overloaded,
 * or unresponsive search instances and crawler hosts.
 * Uses CLOSED -> OPEN -> HALF_OPEN state transitions with exponential backoff.
 */
class HostCircuitBreaker(
    private val failureThreshold: Int = 3,
    private val baseCooldownMs: Long = 15_000L,
    private val maxCooldownMs: Long = 180_000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private class Entry(
        var state: CircuitState = CircuitState.CLOSED,
        var consecutiveFailures: Int = 0,
        var openUntilMs: Long = 0L,
        var openCount: Int = 0
    )

    private val entries = ConcurrentHashMap<String, Entry>()

    fun allowRequest(host: String): Boolean {
        val key = normalizeHost(host) ?: return true
        val entry = entries[key] ?: return true
        synchronized(entry) {
            return when (entry.state) {
                CircuitState.CLOSED -> true
                CircuitState.HALF_OPEN -> true
                CircuitState.OPEN -> {
                    if (clockMs() >= entry.openUntilMs) {
                        entry.state = CircuitState.HALF_OPEN
                        true
                    } else {
                        false
                    }
                }
            }
        }
    }

    fun recordSuccess(host: String) {
        val key = normalizeHost(host) ?: return
        val entry = entries[key] ?: return
        synchronized(entry) {
            entry.state = CircuitState.CLOSED
            entry.consecutiveFailures = 0
            entry.openUntilMs = 0L
            entry.openCount = 0
        }
    }

    fun recordFailure(host: String) {
        val key = normalizeHost(host) ?: return
        val entry = entries.getOrPut(key) { Entry() }
        synchronized(entry) {
            entry.consecutiveFailures++
            if (entry.state == CircuitState.HALF_OPEN || entry.consecutiveFailures >= failureThreshold) {
                entry.state = CircuitState.OPEN
                val shift = entry.openCount.coerceAtMost(4)
                val cooldown = (baseCooldownMs * (1L shl shift)).coerceAtMost(maxCooldownMs)
                entry.openUntilMs = clockMs() + cooldown
                entry.openCount = (entry.openCount + 1).coerceAtMost(5)
            }
        }
    }

    fun snapshot(host: String): CircuitSnapshot {
        val key = normalizeHost(host) ?: return CircuitSnapshot("", CircuitState.CLOSED, 0, 0L)
        val entry = entries[key] ?: return CircuitSnapshot(key, CircuitState.CLOSED, 0, 0L)
        synchronized(entry) {
            val now = clockMs()
            val retryAfter = if (entry.state == CircuitState.OPEN) (entry.openUntilMs - now).coerceAtLeast(0L) else 0L
            val effectiveState = if (entry.state == CircuitState.OPEN && retryAfter == 0L) CircuitState.HALF_OPEN else entry.state
            return CircuitSnapshot(key, effectiveState, entry.consecutiveFailures, retryAfter)
        }
    }

    fun reset(host: String? = null) {
        if (host == null) entries.clear() else normalizeHost(host)?.let { entries.remove(it) }
    }

    fun openHosts(): List<CircuitSnapshot> {
        val now = clockMs()
        return entries.entries.mapNotNull { (k, entry) ->
            synchronized(entry) {
                if (entry.state == CircuitState.OPEN && entry.openUntilMs > now) {
                    CircuitSnapshot(k, entry.state, entry.consecutiveFailures, entry.openUntilMs - now)
                } else null
            }
        }
    }

    private fun normalizeHost(raw: String): String? {
        val trimmed = raw.trim().lowercase()
        return trimmed.ifBlank { null }
    }
}
