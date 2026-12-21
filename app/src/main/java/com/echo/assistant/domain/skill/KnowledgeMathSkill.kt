package com.echo.assistant.domain.skill

import com.echo.assistant.data.device.DeviceMediaGeoHelper
import com.echo.assistant.data.remote.PublicApiClient
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import com.echo.assistant.domain.parser.MultilingualTranslator
import java.net.URLEncoder
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.random.Random

class KnowledgeMathSkill @Inject constructor(
    private val publicApi: PublicApiClient,
    private val mediaGeoHelper: DeviceMediaGeoHelper,
    private val multilingualTranslator: MultilingualTranslator
) : EchoSkill {

    override val id = "knowledge_math"
    override val name = "Web, Knowledge & Math"
    override val category = SkillCategory.KNOWLEDGE_MATH
    override val priority = 70
    override val examples = listOf(
        "What's the weather today?",
        "Will it rain tomorrow?",
        "Who is Ada Lovelace?",
        "What's 18% tip on $64?",
        "Convert 10 miles to km",
        "Convert 50 USD to EUR",
        "Flip a coin",
        "Roll a dice",
        "Pick a number 1 to 10",
        "How do you say where is the bathroom in Spanish?",
        "Lakers score"
    )

    private val tipRegex = Regex("""(\d+(?:\.\d+)?)\s*%\s*(?:tip\s+)?(?:on|of)\s*\$?(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val currencyRegex = Regex("""convert\s+(\d+(?:\.\d+)?)\s+([a-zA-Z]{3})\s+to\s+([a-zA-Z]{3})""", RegexOption.IGNORE_CASE)
    private val unitRegex = Regex("""convert\s+(\d+(?:\.\d+)?)\s+(miles?|mi|km|kilometers?|lbs?|pounds?|kg|kilograms?|c|celsius|f|fahrenheit)\s+to\s+(miles?|mi|km|kilometers?|lbs?|pounds?|kg|kilograms?|c|celsius|f|fahrenheit)""", RegexOption.IGNORE_CASE)
    private val pickNumberRegex = Regex("""pick a number\s+(?:between\s+)?(\d+)\s+(?:to|and)\s+(\d+)""", RegexOption.IGNORE_CASE)
    private val translateRegex = Regex("""how do you say\s+['"]?(.+?)['"]?\s+in\s+([a-zA-Z]+)""", RegexOption.IGNORE_CASE)
    private val directTranslateRegex = Regex("""^translate\s+['"]?(.+?)['"]?\s+(?:from\s+([a-zA-Z]+)\s+)?(?:to|into)\s+([a-zA-Z]+)$""", RegexOption.IGNORE_CASE)
    private val mathExprRegex = Regex("""(?:what(?:'s| is)\s+)?(\d+(?:\.\d+)?)\s*([+\-*/x×÷])\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val wikiRegex = Regex("""^(?:who is|who was|what is|what are|tell me about)\s+(.+)$""", RegexOption.IGNORE_CASE)

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.contains("weather") ||
            lower.contains("rain tomorrow") ||
            lower.contains("forecast") ||
            lower.contains("flip a coin") ||
            lower.contains("roll a dice") ||
            lower.contains("roll a die") ||
            pickNumberRegex.containsMatchIn(lower) ||
            tipRegex.containsMatchIn(lower) ||
            currencyRegex.containsMatchIn(lower) ||
            unitRegex.containsMatchIn(lower) ||
            mathExprRegex.containsMatchIn(lower) ||
            translateRegex.containsMatchIn(lower) ||
            directTranslateRegex.containsMatchIn(lower) ||
            lower.contains("stock price") ||
            lower.contains("score") ||
            wikiRegex.containsMatchIn(lower)
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        // 1. Coin / Dice / Random number
        if (lower.contains("flip a coin")) {
            val face = if (Random.nextBoolean()) "Heads" else "Tails"
            return SkillResult(true, "It landed on $face.")
        }
        if (lower.contains("roll a dice") || lower.contains("roll a die")) {
            val n = Random.nextInt(1, 7)
            return SkillResult(true, "You rolled a $n.")
        }
        pickNumberRegex.find(lower)?.let { m ->
            val a = m.groupValues[1].toIntOrNull() ?: 1
            val b = m.groupValues[2].toIntOrNull() ?: 10
            val min = minOf(a, b)
            val max = maxOf(a, b)
            val picked = Random.nextInt(min, max + 1)
            return SkillResult(true, "I picked $picked.")
        }

        // 2. Tip / Percentage
        tipRegex.find(rawText)?.let { m ->
            val pct = m.groupValues[1].toDouble()
            val base = m.groupValues[2].toDouble()
            val tip = base * (pct / 100.0)
            val total = base + tip
            return SkillResult(
                success = true,
                spokenText = "An ${pct.toInt()}% tip on $${"%.2f".format(base)} is $${"%.2f".format(tip)}, making the total $${"%.2f".format(total)}."
            )
        }

        // 3. Basic math
        mathExprRegex.find(rawText)?.let { m ->
            val a = m.groupValues[1].toDouble()
            val op = m.groupValues[2]
            val b = m.groupValues[3].toDouble()
            val res = when (op) {
                "+" -> a + b
                "-" -> a - b
                "*", "x", "×" -> a * b
                "/", "÷" -> if (b == 0.0) Double.NaN else a / b
                else -> Double.NaN
            }
            if (res.isNaN()) return SkillResult(false, "You cannot divide by zero.")
            val formatted = if (res % 1.0 == 0.0) res.toLong().toString() else "%.2f".format(res)
            return SkillResult(true, "The answer is $formatted.")
        }

        // 4. Unit conversion
        unitRegex.find(lower)?.let { m ->
            val amount = m.groupValues[1].toDouble()
            val from = normalizeUnit(m.groupValues[2])
            val to = normalizeUnit(m.groupValues[3])
            val converted = convertUnits(amount, from, to)
            if (converted != null) {
                return SkillResult(true, "$amount $from is ${"%.2f".format(converted)} $to.")
            }
        }

        // 5. Currency conversion (free Frankfurter API)
        currencyRegex.find(rawText)?.let { m ->
            val amount = m.groupValues[1].toDouble()
            val from = m.groupValues[2].uppercase()
            val to = m.groupValues[3].uppercase()
            val res = publicApi.convertCurrency(amount, from, to)
            return res.fold(
                onSuccess = { out ->
                    SkillResult(true, "$amount $from is ${"%.2f".format(out)} $to.")
                },
                onFailure = {
                    SkillResult(false, "I couldn't reach the free exchange-rate service while offline.")
                }
            )
        }

        // 6. On-device ML Kit translation (both English -> target and source -> English/target)
        directTranslateRegex.find(rawText.trim())?.let { m ->
            val phrase = m.groupValues[1].trim()
            val explicitSource = m.groupValues[2].trim().lowercase()
            val targetName = m.groupValues[3].trim().lowercase()
            val targetLang = multilingualTranslator.mlKitCodeForName(targetName)
                ?: return SkillResult(false, "I support translating Spanish, French, German, Italian, Portuguese, Swahili, Arabic, Hindi, Japanese, Korean, Chinese, Russian, Turkish, Dutch, and Polish.")
            val rawSourceLang: String? = when {
                explicitSource.isNotBlank() -> multilingualTranslator.mlKitCodeForName(explicitSource)
                targetName == "english" -> multilingualTranslator.mlKitCodeForTag(context.speechLanguageTag)
                else -> multilingualTranslator.mlKitCodeForName("english")
            }
            val sourceLang: String = rawSourceLang
                ?: return SkillResult(false, "Pick a source language in Settings or say \"translate '...' from French to English\".")

            return multilingualTranslator.translate(phrase, sourceLang, targetLang).fold(
                onSuccess = { translated ->
                    SkillResult(
                        success = true,
                        spokenText = "In ${targetName.replaceFirstChar { it.uppercase() }}, \"$phrase\" is: $translated."
                    )
                },
                onFailure = {
                    SkillResult(false, "The on-device $targetName translation pack isn't downloaded yet. Connect briefly to Wi-Fi once to download it.")
                }
            )
        }

        translateRegex.find(rawText)?.let { m ->
            val phrase = m.groupValues[1].trim()
            val langName = m.groupValues[2].trim().lowercase()
            val targetLang = multilingualTranslator.mlKitCodeForName(langName)
                ?: return SkillResult(false, "On-device translation supports Spanish, French, German, Italian, Portuguese, Swahili, Arabic, Hindi, Japanese, Korean, Chinese, Russian, and Turkish.")
            val sourceLang = multilingualTranslator.mlKitCodeForName("english")!!
            return multilingualTranslator.translate(phrase, sourceLang, targetLang).fold(
                onSuccess = { translated ->
                    SkillResult(
                        success = true,
                        spokenText = "In ${langName.replaceFirstChar { it.uppercase() }}, \"$phrase\" is: $translated."
                    )
                },
                onFailure = {
                    SkillResult(false, "The on-device $langName translation pack isn't downloaded yet. Connect briefly to Wi-Fi once to download it.")
                }
            )
        }

        // 7. Weather (Open-Meteo, key-free)
        if (lower.contains("weather") || lower.contains("rain tomorrow") || lower.contains("forecast")) {
            val cityMatch = Regex("""weather\s+(?:in|for)\s+([a-zA-Z\s]+)""", RegexOption.IGNORE_CASE).find(rawText)
            val coordsAndLabel = if (cityMatch != null) {
                val city = cityMatch.groupValues[1].trim().replace("?", "")
                publicApi.geocodeCity(city).getOrNull()
            } else {
                val loc = mediaGeoHelper.getCurrentLocation()
                if (loc != null) Triple(loc.latitude, loc.longitude, loc.readableAddress)
                else if (context.homeAddress.isNotBlank()) {
                    publicApi.geocodeCity(context.homeAddress).getOrNull()
                } else {
                    Triple(51.5072, -0.1276, "London (grant Location or set Home for local weather)")
                }
            } ?: return SkillResult(false, "I couldn't find that city for the weather forecast.")

            val forecastRes = publicApi.fetchWeather(coordsAndLabel.first, coordsAndLabel.second, coordsAndLabel.third)
            return forecastRes.fold(
                onSuccess = { wf ->
                    val spoken = if (lower.contains("rain tomorrow")) {
                        "There is a ${wf.tomorrowRainProb}% chance of rain tomorrow in ${wf.locationLabel}, with a high of ${wf.tomorrowHighC.roundToInt()} degrees Celsius."
                    } else {
                        "In ${wf.locationLabel}, it's ${wf.currentTempC.roundToInt()} degrees Celsius and ${wf.conditionText.lowercase()}, with a high of ${wf.highC.roundToInt()} and low of ${wf.lowC.roundToInt()}."
                    }
                    SkillResult(
                        success = true,
                        spokenText = spoken,
                        richCard = RichCard.WeatherCard(
                            location = wf.locationLabel,
                            temperatureC = wf.currentTempC,
                            condition = wf.conditionText,
                            precipitationChance = wf.precipitationProb,
                            highC = wf.highC,
                            lowC = wf.lowC,
                            summary = spoken
                        )
                    )
                },
                onFailure = {
                    SkillResult(false, "I couldn't fetch the weather right now. Check your internet connection.")
                }
            )
        }

        // 8. Sports scores / Stock prices -> web search card
        if (lower.contains("score") || lower.contains("stock price")) {
            val encoded = URLEncoder.encode(rawText.trim(), "UTF-8")
            return SkillResult(
                success = true,
                spokenText = "Here are live web results for $rawText.",
                richCard = RichCard.WebSearchCard(
                    query = rawText,
                    title = "Live Results: $rawText",
                    snippet = "Tap to view current scores or market quotes in your browser.",
                    url = "https://duckduckgo.com/?q=$encoded"
                )
            )
        }

        // 9. Wikipedia quick facts
        wikiRegex.find(rawText.trim())?.let { m ->
            val topic = m.groupValues[1].trim().replace("?", "")
            val wiki = publicApi.fetchWikipediaSummary(topic)
            return wiki.fold(
                onSuccess = { summary ->
                    val shortSpoken = summary.extract.split(". ").take(2).joinToString(". ")
                    SkillResult(
                        success = true,
                        spokenText = shortSpoken,
                        displayText = summary.extract,
                        richCard = RichCard.WebSearchCard(
                            query = topic,
                            title = summary.title,
                            snippet = summary.extract,
                            url = summary.pageUrl
                        )
                    )
                },
                onFailure = {
                    val encoded = URLEncoder.encode(topic, "UTF-8")
                    SkillResult(
                        success = true,
                        spokenText = "I couldn't find a quick Wikipedia summary for $topic, so I prepared a web search.",
                        richCard = RichCard.WebSearchCard(
                            query = topic,
                            title = "Search: $topic",
                            snippet = "Tap to open web search results.",
                            url = "https://duckduckgo.com/?q=$encoded"
                        )
                    )
                }
            )
        }

        return SkillResult(false, "Ask me about the weather, conversions, translations, or quick facts.")
    }

    private fun normalizeUnit(u: String): String = when (u.lowercase()) {
        "mi", "mile", "miles" -> "miles"
        "km", "kilometer", "kilometers" -> "km"
        "lb", "lbs", "pound", "pounds" -> "lbs"
        "kg", "kilogram", "kilograms" -> "kg"
        "c", "celsius" -> "°C"
        "f", "fahrenheit" -> "°F"
        else -> u
    }

    private fun convertUnits(v: Double, from: String, to: String): Double? = when {
        from == "miles" && to == "km" -> v * 1.60934
        from == "km" && to == "miles" -> v / 1.60934
        from == "lbs" && to == "kg" -> v * 0.453592
        from == "kg" && to == "lbs" -> v / 0.453592
        from == "°C" && to == "°F" -> (v * 9.0 / 5.0) + 32.0
        from == "°F" && to == "°C" -> (v - 32.0) * 5.0 / 9.0
        else -> null
    }
}
