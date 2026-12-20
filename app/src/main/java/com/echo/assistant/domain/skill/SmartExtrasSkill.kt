package com.echo.assistant.domain.skill

import com.echo.assistant.data.device.DeviceMediaGeoHelper
import com.echo.assistant.data.device.DeviceSystemHelper
import com.echo.assistant.data.remote.PublicApiClient
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.random.Random

class SmartExtrasSkill @Inject constructor(
    private val publicApi: PublicApiClient,
    private val mediaGeoHelper: DeviceMediaGeoHelper,
    private val systemHelper: DeviceSystemHelper
) : EchoSkill {

    override val id = "smart_extras"
    override val name = "Help, Briefings & Fun"
    override val category = SkillCategory.ROUTINES_EXTRAS
    override val priority = 65
    override val examples = listOf(
        "What can you do?",
        "What can I do with Spotify?",
        "Morning briefing",
        "Tell me a joke",
        "Sing me something",
        "Tell me a fun fact"
    )

    private val jokes = listOf(
        "Why do programmers prefer dark mode? Because light attracts bugs.",
        "I told my phone a joke about Wi-Fi, and it finally connected.",
        "Why did the smartphone need glasses? It lost all its contacts."
    )

    private val funFacts = listOf(
        "Octopuses have three hearts and blue copper-based blood.",
        "Honey never spoils—archaeologists have found 3,000-year-old edible honey in tombs.",
        "A day on Venus is longer than a year on Venus."
    )

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.contains("what can you do") ||
            lower == "help" ||
            lower.startsWith("what can i do with") ||
            lower.contains("morning briefing") ||
            lower.contains("tell me a joke") ||
            lower.contains("sing me") ||
            lower.contains("fun fact") ||
            lower == "hello" || lower == "hi echo" || lower == "hey echo" ||
            lower.contains("who made you")
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        if (lower.contains("what can you do") || lower == "help") {
            return SkillResult(
                success = true,
                spokenText = "Here is everything I can help you with on your phone. Tap any command to try it.",
                openSheetHelp = true
            )
        }

        if (lower.startsWith("what can i do with")) {
            val appName = rawText.replaceFirst(Regex("""^what can i do with\s+""", RegexOption.IGNORE_CASE), "")
                .replace("?", "").trim()
            val suggestion = when {
                appName.contains("spotify", true) -> "With Spotify, say \"Play lo-fi beats on Spotify\", \"Next song\", or \"Pause music\"."
                appName.contains("whatsapp", true) -> "With WhatsApp, say \"WhatsApp Alex: I'll be there at 6\"."
                appName.contains("maps", true) -> "With Maps, say \"Navigate home\", \"Find coffee near me\", or \"Add a stop\"."
                else -> "You can say \"Open $appName\" to launch it, or control active playback if it's a media app."
            }
            return SkillResult(true, suggestion)
        }

        if (lower.contains("morning briefing")) {
            val dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d"))
            val (battery, _) = systemHelper.getBatteryInfo()
            val loc = mediaGeoHelper.getCurrentLocation()
            val weatherPart = if (loc != null) {
                publicApi.fetchWeather(loc.latitude, loc.longitude, loc.readableAddress).getOrNull()?.let {
                    "Currently ${it.currentTempC.roundToInt()} degrees and ${it.conditionText.lowercase()} in ${it.locationLabel}."
                } ?: ""
            } else ""
            val (start, end) = mediaGeoHelper.dayRange(0)
            val events = mediaGeoHelper.readCalendarEvents(start, end)
            val calPart = if (events.isEmpty()) "Your calendar is clear today."
            else "You have ${events.size} event${if (events.size > 1) "s" else ""} today, starting with ${events.first().title}."
            val text = "Good morning, ${context.userName}. Today is $dateStr. Battery is at $battery%. $weatherPart $calPart".trim()
            return SkillResult(true, text)
        }

        if (lower.contains("joke")) {
            return SkillResult(true, jokes[Random.nextInt(jokes.size)])
        }

        if (lower.contains("fun fact")) {
            return SkillResult(true, funFacts[Random.nextInt(funFacts.size)])
        }

        if (lower.contains("sing me")) {
            return SkillResult(true, "La la la, running on your phone, private and light, from morning till night!")
        }

        if (lower.contains("who made you")) {
            return SkillResult(true, "I'm ${context.assistantName}, an open-source MIT-licensed Android assistant built to respect your battery and privacy.")
        }

        return SkillResult(true, "Hey ${context.userName}! Ask me to call someone, set a timer, check the weather, or toggle your flashlight.")
    }
}
