package com.echo.assistant.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class WeatherForecast(
    val locationLabel: String,
    val currentTempC: Double,
    val weatherCode: Int,
    val conditionText: String,
    val highC: Double,
    val lowC: Double,
    val precipitationProb: Int,
    val tomorrowRainProb: Int,
    val tomorrowHighC: Double
)

data class WikiSummary(
    val title: String,
    val extract: String,
    val pageUrl: String
)

@Singleton
class PublicApiClient @Inject constructor() {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchWeather(lat: Double, lon: Double, locationName: String): Result<WeatherForecast> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code" +
                    "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code" +
                    "&timezone=auto&forecast_days=3"
                val raw = getJson(url)
                val root = json.parseToJsonElement(raw).jsonObject
                val current = root["current"]!!.jsonObject
                val daily = root["daily"]!!.jsonObject

                val temp = current["temperature_2m"]!!.jsonPrimitive.double
                val code = current["weather_code"]!!.jsonPrimitive.int
                val highs = daily["temperature_2m_max"]!!.jsonArray
                val lows = daily["temperature_2m_min"]!!.jsonArray
                val rainProbs = daily["precipitation_probability_max"]!!.jsonArray

                WeatherForecast(
                    locationLabel = locationName,
                    currentTempC = temp,
                    weatherCode = code,
                    conditionText = wmoCodeToDescription(code),
                    highC = highs.first().jsonPrimitive.double,
                    lowC = lows.first().jsonPrimitive.double,
                    precipitationProb = rainProbs.first().jsonPrimitive.int,
                    tomorrowRainProb = rainProbs.getOrNull(1)?.jsonPrimitive?.int ?: 0,
                    tomorrowHighC = highs.getOrNull(1)?.jsonPrimitive?.double ?: temp
                )
            }
        }

    suspend fun geocodeCity(city: String): Result<Triple<Double, Double, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode(city, "UTF-8")
                val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
                val raw = getJson(url)
                val root = json.parseToJsonElement(raw).jsonObject
                val first = root["results"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?: error("City not found")
                val lat = first["latitude"]!!.jsonPrimitive.double
                val lon = first["longitude"]!!.jsonPrimitive.double
                val name = first["name"]!!.jsonPrimitive.content
                val country = first["country"]?.jsonPrimitive?.content.orEmpty()
                Triple(lat, lon, if (country.isNotBlank()) "$name, $country" else name)
            }
        }

    suspend fun fetchWikipediaSummary(query: String): Result<WikiSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode(query.trim().replace(" ", "_"), "UTF-8")
                val url = "https://en.wikipedia.org/api/rest_v1/page/summary/$encoded"
                val raw = getJson(url)
                val root = json.parseToJsonElement(raw).jsonObject
                val title = root["title"]!!.jsonPrimitive.content
                val extract = root["extract"]!!.jsonPrimitive.content
                val pageUrl = root["content_urls"]?.jsonObject
                    ?.get("desktop")?.jsonObject
                    ?.get("page")?.jsonPrimitive?.content
                    ?: "https://en.wikipedia.org/wiki/$encoded"
                WikiSummary(title = title, extract = extract, pageUrl = pageUrl)
            }
        }

    suspend fun convertCurrency(amount: Double, from: String, to: String): Result<Double> =
        withContext(Dispatchers.IO) {
            runCatching {
                val f = from.uppercase()
                val t = to.uppercase()
                if (f == t) return@runCatching amount
                val url = "https://api.frankfurter.app/latest?amount=$amount&from=$f&to=$t"
                val raw = getJson(url)
                val root = json.parseToJsonElement(raw).jsonObject
                root["rates"]!!.jsonObject[t]!!.jsonPrimitive.double
            }
        }

    private fun getJson(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 8000
            setRequestProperty("User-Agent", "EchoAndroidAssistant/1.0 (MIT Open Source)")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            throw IllegalStateException("HTTP $code")
        }
        return conn.inputStream.bufferedReader().readText()
    }

    private fun wmoCodeToDescription(code: Int): String = when (code) {
        0 -> "Clear sky"
        1, 2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Foggy"
        51, 53, 55 -> "Light drizzle"
        61, 63, 65 -> "Rain"
        71, 73, 75 -> "Snow"
        80, 81, 82 -> "Rain showers"
        95, 96, 99 -> "Thunderstorms"
        else -> "Mixed conditions"
    }
}
