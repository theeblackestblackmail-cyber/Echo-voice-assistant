package com.echo.assistant.domain.model

import com.echo.assistant.nativecore.EchoRustBridge
import kotlin.math.min

object FuzzyMatcher {

    fun normalize(input: String): String {
        EchoRustBridge.normalize(input)?.let { return it }
        return input.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    fun similarity(query: String, candidate: String): Double {
        EchoRustBridge.similarity(query, candidate)?.let { return it }
        val q = normalize(query)
        val c = normalize(candidate)
        if (q.isEmpty() || c.isEmpty()) return 0.0
        if (q == c) return 1.0
        if (c.startsWith(q) || q.startsWith(c)) return 0.92
        if (c.contains(q) || q.contains(c)) return 0.86

        val qTokens = q.split(" ")
        val cTokens = c.split(" ")
        val tokenOverlap = qTokens.count { qt ->
            cTokens.any { ct -> ct == qt || (qt.length >= 3 && levenshtein(qt, ct) <= 1) }
        }
        if (tokenOverlap > 0) {
            val ratio = tokenOverlap.toDouble() / maxOf(qTokens.size, cTokens.size)
            if (ratio >= 0.5) return 0.78 + ratio * 0.15
        }

        val maxLen = maxOf(q.length, c.length)
        val dist = levenshtein(q, c)
        return (1.0 - dist.toDouble() / maxLen).coerceIn(0.0, 1.0)
    }

    fun <T> bestMatch(
        query: String,
        items: List<T>,
        threshold: Double = 0.58,
        labelSelector: (T) -> String
    ): T? {
        if (query.isBlank() || items.isEmpty()) return null
        val labels = items.map(labelSelector)
        EchoRustBridge.bestMatchIndex(query, labels, threshold)?.let { idx ->
            return if (idx in items.indices) items[idx] else null
        }
        return items
            .mapIndexed { idx, item -> item to similarity(query, labels[idx]) }
            .filter { it.second >= threshold }
            .maxByOrNull { it.second }
            ?.first
    }
}
