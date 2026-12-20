package com.echo.assistant.domain.skill

import android.Manifest
import com.echo.assistant.data.device.DeviceMediaGeoHelper
import com.echo.assistant.data.local.dao.ReminderDao
import com.echo.assistant.data.local.entity.ReminderEntity
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import com.echo.assistant.domain.model.UndoAction
import java.util.Calendar
import javax.inject.Inject

class CalendarRemindersSkill @Inject constructor(
    private val mediaGeoHelper: DeviceMediaGeoHelper,
    private val reminderDao: ReminderDao
) : EchoSkill {

    override val id = "calendar_reminders"
    override val name = "Calendar & Reminders"
    override val category = SkillCategory.CALENDAR_REMINDERS
    override val priority = 81
    override val examples = listOf(
        "Add dinner with Lisa Friday at 8 PM to my calendar",
        "What's on my schedule tomorrow?",
        "Move my 3 PM meeting",
        "Remind me to buy milk at 5 PM",
        "Remind me to check mail when I get home"
    )

    private val remindWhenRegex = Regex("""remind me to\s+(.+?)\s+(?:when i get to|when i get|at|in|tomorrow)\s*(.*)$""", RegexOption.IGNORE_CASE)

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.startsWith("remind me") ||
            lower.contains("to my calendar") ||
            lower.contains("add event") ||
            lower.contains("on my schedule") ||
            lower.contains("my calendar") ||
            lower.contains("move my ") && lower.contains("meeting")
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        // Reminders (time or location geofence)
        if (lower.startsWith("remind me")) {
            val match = remindWhenRegex.find(rawText.trim())
            val taskTitle = match?.groupValues?.get(1)?.trim()
                ?: rawText.removePrefix("Remind me to ").removePrefix("remind me to ").trim()
            val tail = match?.groupValues?.get(2)?.trim().orEmpty().lowercase()

            if (lower.contains("when i get home") || lower.contains("when i arrive")) {
                if (context.homeAddress.isBlank()) {
                    return SkillResult(
                        success = false,
                        spokenText = "Set your Home Address in Echo Settings first so I can attach a geofence reminder for \"$taskTitle\"."
                    )
                }
                if (!mediaGeoHelper.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                    return SkillResult(
                        success = false,
                        spokenText = "Echo needs Location permission to trigger reminders when you arrive home.",
                        missingPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION)
                    )
                }
                val coords = mediaGeoHelper.geocodeAddress(context.homeAddress)
                    ?: return SkillResult(false, "I couldn't locate your home address on the map.")
                val id = reminderDao.insert(
                    ReminderEntity(
                        title = taskTitle,
                        locationLabel = "Home",
                        latitude = coords.first,
                        longitude = coords.second
                    )
                )
                val geoRes = mediaGeoHelper.registerGeofenceReminder(id, taskTitle, coords.first, coords.second)
                return if (geoRes.isSuccess) {
                    SkillResult(
                        success = true,
                        spokenText = "Okay, I'll remind you to $taskTitle when you get home.",
                        undoAction = UndoAction.DeleteReminder(id)
                    )
                } else {
                    SkillResult(
                        success = false,
                        spokenText = "Saved the reminder locally, but Android blocked background geofencing: ${geoRes.exceptionOrNull()?.message}"
                    )
                }
            }

            // Time-based reminder
            val triggerMillis = parseReminderTime(lower, tail)
            val id = reminderDao.insert(
                ReminderEntity(
                    title = taskTitle,
                    triggerAtMillis = triggerMillis
                )
            )
            mediaGeoHelper.scheduleTimedReminder(id, taskTitle, triggerMillis)
            val formatted = mediaGeoHelper.formatTimeRange(triggerMillis)
            return SkillResult(
                success = true,
                spokenText = "Reminder set to $taskTitle for $formatted.",
                undoAction = UndoAction.DeleteReminder(id)
            )
        }

        // Read schedule
        if (lower.contains("schedule") || lower.contains("what's on my calendar") || lower.contains("what is on my calendar")) {
            if (!mediaGeoHelper.hasPermission(Manifest.permission.READ_CALENDAR)) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs Calendar permission to read your upcoming events.",
                    missingPermissions = listOf(Manifest.permission.READ_CALENDAR)
                )
            }
            val offset = if (lower.contains("tomorrow")) 1 else 0
            val (start, end) = mediaGeoHelper.dayRange(offset)
            val events = mediaGeoHelper.readCalendarEvents(start, end)
            val dayLabel = if (offset == 1) "tomorrow" else "today"
            if (events.isEmpty()) {
                return SkillResult(true, "Your schedule is clear $dayLabel.")
            }
            val first = events.first()
            val summary = events.joinToString("\n") {
                "${it.title} · ${mediaGeoHelper.formatTimeRange(it.startMillis)}"
            }
            return SkillResult(
                success = true,
                spokenText = "You have ${events.size} event${if (events.size > 1) "s" else ""} $dayLabel. First up: ${first.title} at ${mediaGeoHelper.formatTimeRange(first.startMillis)}.",
                displayText = summary,
                richCard = RichCard.CalendarEventCard(
                    title = first.title,
                    timeLabel = mediaGeoHelper.formatTimeRange(first.startMillis),
                    location = first.location
                )
            )
        }

        // Move meeting -> open calendar at today so user can edit safely
        if (lower.contains("move my") && lower.contains("meeting")) {
            mediaGeoHelper.openCalendarAt(System.currentTimeMillis())
            return SkillResult(
                success = true,
                spokenText = "Opening your Calendar so you can reschedule your meeting."
            )
        }

        // Add calendar event
        val title = rawText
            .replace(Regex("""^(?:add|schedule|create)\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+to my calendar$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val cal = Calendar.getInstance().apply {
            add(Calendar.HOUR_OF_DAY, 1)
            set(Calendar.MINUTE, 0)
        }
        val start = cal.timeInMillis
        val end = start + 60 * 60 * 1000L
        val opened = mediaGeoHelper.openInsertCalendarEvent(title, start, end)
        return SkillResult(
            success = opened,
            spokenText = if (opened) "Prepared calendar event: $title." else "Could not open Calendar.",
            richCard = RichCard.CalendarEventCard(title, mediaGeoHelper.formatTimeRange(start))
        )
    }

    private fun parseReminderTime(fullLower: String, tail: String): Long {
        val cal = Calendar.getInstance()
        if (fullLower.contains("tomorrow")) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            if (fullLower.contains("morning")) {
                cal.set(Calendar.HOUR_OF_DAY, 9)
                cal.set(Calendar.MINUTE, 0)
                return cal.timeInMillis
            }
        }
        val inMins = Regex("""in\s+(\d+)\s*min""").find(fullLower)?.groupValues?.get(1)?.toIntOrNull()
        if (inMins != null) {
            cal.add(Calendar.MINUTE, inMins)
            return cal.timeInMillis
        }
        val atTime = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""").find(tail.ifEmpty { fullLower })
        if (atTime != null) {
            var hr = atTime.groupValues[1].toIntOrNull() ?: 17
            val min = atTime.groupValues[2].toIntOrNull() ?: 0
            val ap = atTime.groupValues[3]
            if (ap == "pm" && hr < 12) hr += 12
            if (ap == "am" && hr == 12) hr = 0
            cal.set(Calendar.HOUR_OF_DAY, hr.coerceIn(0, 23))
            cal.set(Calendar.MINUTE, min.coerceIn(0, 59))
            cal.set(Calendar.SECOND, 0)
            if (cal.timeInMillis < System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return cal.timeInMillis
        }
        cal.add(Calendar.HOUR_OF_DAY, 1)
        return cal.timeInMillis
    }
}
