package com.echo.assistant.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmartModeClient @Inject constructor() {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun askSmartModel(
        prompt: String,
        apiKey: String,
        endpoint: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedKey = apiKey.trim()
            require(trimmedKey.isNotEmpty()) { "Missing Smart Mode API key." }

            val cleanEndpoint = endpoint.trim().ifEmpty {
                "https://generativelanguage.googleapis.com/v1beta/models"
            }

            if (cleanEndpoint.contains("generativelanguage.googleapis.com")) {
                callGeminiRest(prompt, trimmedKey, cleanEndpoint, model.ifBlank { "gemini-2.5-flash" })
            } else {
                callOpenAiCompatible(prompt, trimmedKey, cleanEndpoint, model.ifBlank { "gpt-4o-mini" })
            }
        }
    }

    private fun callGeminiRest(
        prompt: String,
        apiKey: String,
        baseEndpoint: String,
        model: String
    ): String {
        val urlStr = if (baseEndpoint.contains(":generateContent")) {
            "$baseEndpoint?key=$apiKey"
        } else {
            "${baseEndpoint.trimEnd('/')}/$model:generateContent?key=$apiKey"
        }
        val body = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject {
                        put("text", "You are Echo, a concise, helpful, privacy-first Android voice assistant. Reply in 1-3 short spoken sentences.")
                    })
                })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", prompt) })
                    })
                })
            })
        }.toString()

        val response = postJson(urlStr, body, emptyMap())
        val root = json.parseToJsonElement(response).jsonObject
        val candidates = root["candidates"]?.jsonArray ?: JsonArray(emptyList())
        val first = candidates.firstOrNull()?.jsonObject
        val text = first?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.content
        return text?.trim() ?: "I didn't receive a clear answer from the model."
    }

    private fun callOpenAiCompatible(
        prompt: String,
        apiKey: String,
        endpoint: String,
        model: String
    ): String {
        val urlStr = if (endpoint.endsWith("/chat/completions")) {
            endpoint
        } else {
            "${endpoint.trimEnd('/')}/chat/completions"
        }
        val body = buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "You are Echo, a concise Android voice assistant. Answer in 1-3 short spoken sentences.")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt)
                })
            })
            put("max_tokens", 220)
        }.toString()

        val response = postJson(
            urlStr,
            body,
            mapOf("Authorization" to "Bearer $apiKey")
        )
        val root: JsonObject = json.parseToJsonElement(response).jsonObject
        val choices = root["choices"]?.jsonArray ?: JsonArray(emptyList())
        val text = choices.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject
            ?.get("content")?.jsonPrimitive?.content
        return text?.trim() ?: "I didn't receive a clear answer from the model."
    }

    private fun postJson(urlStr: String, body: String, headers: Map<String, String>): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        OutputStreamWriter(conn.outputStream).use { it.write(body) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("Smart mode HTTP $code: ${text.take(180)}")
        }
        return text
    }
}
