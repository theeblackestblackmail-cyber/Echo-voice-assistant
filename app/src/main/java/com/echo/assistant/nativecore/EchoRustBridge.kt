package com.echo.assistant.nativecore

import org.json.JSONArray

/**
 * JNI bridge to Echo's native Rust core library (`libecho_core.so`).
 *
 * Gracefully degrades when running in local JVM unit tests (where Android native `.so` binaries
 * are unavailable), while executing directly in compiled Rust on Android devices.
 */
object EchoRustBridge {

    val isNativeLoaded: Boolean = runCatching {
        System.loadLibrary("echo_core")
        true
    }.getOrDefault(false)

    private external fun nativeNormalize(input: String): String
    private external fun nativeSimilarity(query: String, candidate: String): Double
    private external fun nativeBestMatchIndex(query: String, candidatesJson: String, threshold: Double): Int
    private external fun nativeExtractVoiceSignature(pcm: ShortArray, sampleRate: Int): FloatArray
    private external fun nativeCosineSimilarity(a: FloatArray, b: FloatArray): Float
    private external fun nativeClassifyCommandJson(rawCommand: String): String
    private external fun nativeVersion(): String

    fun normalize(input: String): String? =
        if (isNativeLoaded) runCatching { nativeNormalize(input) }.getOrNull() else null

    fun similarity(query: String, candidate: String): Double? =
        if (isNativeLoaded) runCatching { nativeSimilarity(query, candidate) }.getOrNull() else null

    fun bestMatchIndex(query: String, candidates: List<String>, threshold: Double): Int? {
        if (!isNativeLoaded || candidates.isEmpty()) return null
        return runCatching {
            val json = JSONArray(candidates).toString()
            nativeBestMatchIndex(query, json, threshold)
        }.getOrNull()
    }

    fun extractVoiceSignature(pcm: ShortArray, sampleRate: Int): FloatArray? =
        if (isNativeLoaded) runCatching { nativeExtractVoiceSignature(pcm, sampleRate) }.getOrNull() else null

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float? =
        if (isNativeLoaded) runCatching { nativeCosineSimilarity(a, b) }.getOrNull() else null

    fun classifyCommandJson(rawCommand: String): String? =
        if (isNativeLoaded) runCatching { nativeClassifyCommandJson(rawCommand) }.getOrNull() else null

    fun coreVersion(): String? =
        if (isNativeLoaded) runCatching { nativeVersion() }.getOrNull() else null
}
