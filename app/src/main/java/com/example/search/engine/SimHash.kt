package com.example.search.engine

/**
 * 64-bit Charikar SimHash implementation for fast O(1) near-duplicate page detection
 * during web crawling and result deduplication.
 */
object SimHash {

    private val NON_WORD_REGEX = Regex("[^a-z0-9]+")

    fun fingerprint(text: String): Long {
        val tokens = text.lowercase()
            .split(NON_WORD_REGEX)
            .filter { it.length >= 2 }
        if (tokens.isEmpty()) return 0L

        val weights = IntArray(64)
        for (token in tokens) {
            val h = fnv1a64(token)
            for (bit in 0 until 64) {
                if ((h ushr bit) and 1L == 1L) weights[bit]++ else weights[bit]--
            }
        }

        var result = 0L
        for (bit in 0 until 64) {
            if (weights[bit] > 0) {
                result = result or (1L shl bit)
            }
        }
        return result
    }

    fun hammingDistance(a: Long, b: Long): Int {
        return java.lang.Long.bitCount(a xor b)
    }

    fun isNearDuplicate(a: Long, b: Long, maxDistance: Int = 6): Boolean {
        if (a == 0L || b == 0L) return false
        return hammingDistance(a, b) <= maxDistance
    }

    private fun fnv1a64(input: String): Long {
        var hash = -0x340d631b7bdddcdbL // 14695981039346656037 unsigned
        val prime = 0x100000001b3L
        for (ch in input) {
            hash = hash xor (ch.code.toLong() and 0xFFL)
            hash *= prime
        }
        return hash
    }
}
