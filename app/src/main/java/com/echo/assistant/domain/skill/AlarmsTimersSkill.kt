package com.echo.assistant.domain.skill

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

class AlarmsTimersSkill @Inject constructor(
    @ApplicationContext private val context: Context
) : EchoSkill {

    override val id = "alarms_timers"
    override val name = "Alarms, Timers & Time"
    override val category = SkillCategory.ALARMS_TIMERS
    override val priority = 82
    override val examples = listOf(
        "Wake me up at 6:30",
        "Set an alarm every weekday at 7",
        "Delete my alarms",
        "Set a timer for 10 minutes",
        "Pause timer",
        "Start a stopwatch",
        "What time is it in Tokyo?",
        "What's today's date?",
        "How many days until Christmas?"
    )

    private val alarmRegex = Regex("""(?:wake me up|set (?:an )?alarm)\s*(?:every\s+weekday\s+)?(?:at|for)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""", RegexOption.IGNORE_CASE)
    private val timerRegex = Regex("""(?:set (?:a )?timer(?: for)?|timer for)\s+(\d+)\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)""", RegexOption.IGNORE_CASE)
    private val worldClockRegex = Regex("""what time is it in\s+([a-zA-Z\s]+)""", RegexOption.IGNORE_CASE)
    private val daysUntilRegex = Regex("""how many days until\s+([a-zA-Z0-9\s]+)""", RegexOption.IGNORE_CASE)

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return alarmRegex.containsMatchIn(lower) ||
            timerRegex.containsMatchIn(lower) ||
            lower.contains("delete my alarm") ||
            lower.contains("cancel alarm") ||
            lower.contains("show alarm") ||
            lower.contains("pause timer") ||
            lower.contains("cancel timer") ||
            lower.contains("stop timer") ||
            lower.contains("stopwatch") ||
            worldClockRegex.containsMatchIn(lower) ||
            lower.contains("today's date") ||
            lower.contains("what is the date") ||
            lower.contains("what time is it") ||
            daysUntilRegex.containsMatchIn(lower)
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        // Delete / dismiss alarms (Android restricts silent deletion of other apps' alarms, so open Clock Alarms honestly)
        if (lower.contains("delete my alarm") || lower.contains("cancel alarm") || lower.contains("show alarm")) {
            val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching { this.context.startActivity(intent); true }.getOrDefault(false)
            return SkillResult(
                success = opened,
                spokenText = if (opened) {
                    "Android does not let third-party apps delete existing alarms silently, so I opened your Clock alarms screen."
                } else {
                    "Could not open your Clock app."
                }
            )
        }

        // Set alarm
        alarmRegex.find(rawText)?.let { match ->
            var hour = match.groupValues[1].toIntOrNull() ?: 7
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val amPm = match.groupValues[3].lowercase()
            if (amPm == "pm" && hour < 12) hour += 12
            if (amPm == "am" && hour == 12) hour = 0

            val weekdays = lower.contains("weekday")
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                putExtra(AlarmClock.EXTRA_MESSAGE, "Echo Alarm")
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                if (weekdays) {
                    putExtra(
                        AlarmClock.EXTRA_DAYS,
                        arrayListOf(
                            Calendar.MONDAY,
                            Calendar.TUESDAY,
                            Calendar.WEDNESDAY,
                            Calendar.THURSDAY,
                            Calendar.FRIDAY
                        )
                    )
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { this.context.startActivity(intent); true }.getOrDefault(false)
            val timeStr = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
                .format(DateTimeFormatter.ofPattern("h:mm a"))
            val freqLabel = if (weekdays) " every weekday" else ""
            return SkillResult(
                success = ok,
                spokenText = if (ok) "Alarm set for $timeStr$freqLabel." else "Could not open the Clock app to set the alarm."
            )
        }

        // Set timer
        timerRegex.find(rawText)?.let { match ->
            val value = match.groupValues[1].toLongOrNull() ?: 1L
            val unit = match.groupValues[2].lowercase()
            val seconds = when {
                unit.startsWith("h") -> value * 3600
                unit.startsWith("m") -> value * 60
                else -> value
            }
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds.toInt())
                putExtra(AlarmClock.EXTRA_MESSAGE, "Echo Timer")
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { this.context.startActivity(intent) }
            return SkillResult(
                success = true,
                spokenText = "Timer started for $value $unit.",
                richCard = RichCard.TimerCard(
                    timerId = UUID.randomUUID().toString(),
                    label = "$value $unit timer",
                    totalSeconds = seconds,
                    remainingSeconds = seconds,
                    isRunning = true
                )
            )
        }

        if (lower.contains("pause timer") || lower.contains("cancel timer") || lower.contains("stop timer")) {
            val intent = Intent(AlarmClock.ACTION_SHOW_TIMERS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { this.context.startActivity(intent) }
            return SkillResult(
                success = true,
                spokenText = "Opened your active timers so you can pause or cancel them."
            )
        }

        if (lower.contains("stopwatch")) {
            val intent = Intent(AlarmClock.ACTION_SHOW_TIMERS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { this.context.startActivity(intent) }
            return SkillResult(
                success = true,
                spokenText = "Stopwatch ready. Opening your Clock timer view."
            )
        }

        // World clock
        worldClockRegex.find(rawText)?.let { match ->
            val city = match.groupValues[1].trim().replace("?", "")
            val zoneId = resolveCityZone(city)
                ?: return SkillResult(false, "I couldn't match a timezone for $city.")
            val now = ZonedDateTime.now(zoneId)
            val formatted = now.format(DateTimeFormatter.ofPattern("h:mm a, EEEE"))
            return SkillResult(
                success = true,
                spokenText = "In ${city.replaceFirstChar { it.uppercase() }}, it is $formatted."
            )
        }

        if (lower.contains("what time is it")) {
            val now = LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a"))
            return SkillResult(true, "It's $now.")
        }

        if (lower.contains("today's date") || lower.contains("what is the date")) {
            val today = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
            return SkillResult(true, "Today is $today.")
        }

        daysUntilRegex.find(rawText)?.let { match ->
            val targetName = match.groupValues[1].trim().lowercase().replace("?", "")
            val today = LocalDate.now()
            val targetDate = when {
                targetName.contains("christmas") -> {
                    val xmas = LocalDate.of(today.year, 12, 25)
                    if (xmas.isBefore(today)) xmas.plusYears(1) else xmas
                }
                targetName.contains("new year") -> LocalDate.of(today.year + 1, 1, 1)
                targetName.contains("halloween") -> {
                    val h = LocalDate.of(today.year, 10, 31)
                    if (h.isBefore(today)) h.plusYears(1) else h
                }
                else -> null
            } ?: return SkillResult(false, "Try asking about Christmas, Halloween, or New Year's.")

            val days = ChronoUnit.DAYS.between(today, targetDate)
            return SkillResult(
                success = true,
                spokenText = "There are $days days until ${targetName.replaceFirstChar { it.uppercase() }}."
            )
        }

        return SkillResult(false, "Ask me to set an alarm, start a timer, or check the time.")
    }

    private fun resolveCityZone(city: String): ZoneId? {
        val normalized = city.lowercase(Locale.US)
        val map = mapOf(
            "tokyo" to "Asia/Tokyo",
            "london" to "Europe/London",
            "paris" to "Europe/Paris",
            "berlin" to "Europe/Berlin",
            "new york" to "America/New_York",
            "los angeles" to "America/Los_Angeles",
            "san francisco" to "America/Los_Angeles",
            "chicago" to "America/Chicago",
            "sydney" to "Australia/Sydney",
            "singapore" to "Asia/Singapore",
            "dubai" to "Asia/Dubai",
            "seoul" to "Asia/Seoul",
            "toronto" to "America/Toronto",
            "mumbai" to "Asia/Kolkata",
            "delhi" to "Asia/Kolkata"
        )
        map[normalized]?.let { return ZoneId.of(it) }
        val available = ZoneId.getAvailableZoneIds().firstOrNull {
            it.lowercase(Locale.US).endsWith("/${normalized.replace(" ", "_")}")
        }
        return available?.let { ZoneId.of(it) }
    }
}
