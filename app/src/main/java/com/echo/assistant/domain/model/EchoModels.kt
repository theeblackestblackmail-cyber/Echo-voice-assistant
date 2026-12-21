package com.echo.assistant.domain.model

import android.net.Uri

enum class VoiceState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

enum class SkillCategory(val title: String) {
    CALLS_MESSAGES("Calls & Messages"),
    CONTACTS("Contacts"),
    ALARMS_TIMERS("Alarms, Timers & Time"),
    CALENDAR_REMINDERS("Calendar & Reminders"),
    NOTES_LISTS("Notes & Lists"),
    MEDIA("Music & Media"),
    NAVIGATION("Navigation & Places"),
    KNOWLEDGE_MATH("Web, Knowledge & Math"),
    PHOTOS_FILES("Photos & Files"),
    PHONE_CONTROLS("Phone Controls"),
    ROUTINES_EXTRAS("Routines & Extras")
}

sealed interface RichCard {
    data class WeatherCard(
        val location: String,
        val temperatureC: Double,
        val condition: String,
        val precipitationChance: Int,
        val highC: Double,
        val lowC: Double,
        val summary: String
    ) : RichCard

    data class ContactCard(
        val name: String,
        val phoneNumber: String?,
        val email: String? = null
    ) : RichCard

    data class MapLinkCard(
        val title: String,
        val subtitle: String,
        val latitude: Double?,
        val longitude: Double?,
        val mapsUri: String
    ) : RichCard

    data class PhotoGridCard(
        val queryTitle: String,
        val photoUris: List<String>
    ) : RichCard

    data class CalendarEventCard(
        val title: String,
        val timeLabel: String,
        val location: String? = null
    ) : RichCard

    data class TimerCard(
        val timerId: String,
        val label: String,
        val totalSeconds: Long,
        val remainingSeconds: Long,
        val isRunning: Boolean
    ) : RichCard

    data class NoteListCard(
        val title: String,
        val items: List<String>,
        val isChecklist: Boolean
    ) : RichCard

    data class DeviceStatusCard(
        val title: String,
        val metrics: List<Pair<String, String>>
    ) : RichCard

    data class HelpCatalogCard(
        val categories: List<Pair<SkillCategory, List<String>>>
    ) : RichCard

    data class WebSearchCard(
        val query: String,
        val title: String,
        val snippet: String,
        val url: String
    ) : RichCard
}

data class PendingConfirmation(
    val id: String,
    val title: String,
    val message: String,
    val confirmLabel: String = "Send",
    val cancelLabel: String = "Cancel",
    val onConfirm: suspend () -> SkillResult
)

data class PendingFollowUp(
    val skillId: String,
    val slotName: String,
    val prompt: String,
    val originalText: String
)

sealed interface UndoAction {
    val label: String
    data class DeleteNote(val noteId: Long, override val label: String = "Undo note") : UndoAction
    data class RemoveChecklistItem(val noteId: Long, val item: String, override val label: String = "Undo item") : UndoAction
    data class DeleteReminder(val reminderId: Long, override val label: String = "Undo reminder") : UndoAction
    data class RevertFlashlight(val previousState: Boolean, override val label: String = "Turn flashlight back") : UndoAction
    data class RevertRingerMode(val previousMode: Int, override val label: String = "Restore ringer mode") : UndoAction
}

data class SkillResult(
    val success: Boolean,
    val spokenText: String,
    val displayText: String = spokenText,
    val richCard: RichCard? = null,
    val pendingConfirmation: PendingConfirmation? = null,
    val pendingFollowUp: PendingFollowUp? = null,
    val missingPermissions: List<String> = emptyList(),
    val undoAction: UndoAction? = null,
    val openSheetHelp: Boolean = false,
    val openNotesDictation: Boolean = false,
    val dictationSeedText: String = "",
    val detectedTranslation: String? = null
)

data class SkillContext(
    val assistantName: String = "Echo",
    val userName: String = "Friend",
    val homeAddress: String = "",
    val speechLanguageTag: String = "en-US",
    val autoTranslateCommands: Boolean = true,
    val smartModeEnabled: Boolean = false,
    val smartApiKey: String = "",
    val smartApiEndpoint: String = "",
    val smartModel: String = "",
    val lastIncomingSender: String? = null,
    val lastIncomingNumber: String? = null,
    val followUpSlotValue: String? = null,
    val followUpOriginalText: String? = null
)

object EchoCommands {
    const val ACTION_DICTATE_NOTES = "@DICTATE_NOTES"
}

interface EchoSkill {
    val id: String
    val name: String
    val category: SkillCategory
    val priority: Int get() = 50
    val examples: List<String>
    val requiredPermissions: List<String> get() = emptyList()

    fun canHandle(text: String): Boolean
    suspend fun execute(context: SkillContext, rawText: String): SkillResult
}

data class ConversationMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val richCard: RichCard? = null,
    val isError: Boolean = false,
    val undoAction: UndoAction? = null,
    val missingPermissions: List<String> = emptyList(),
    val detectedTranslation: String? = null
)

data class AppLaunchTarget(
    val label: String,
    val packageName: String
)

data class DeviceContact(
    val id: Long,
    val name: String,
    val phoneNumber: String?,
    val email: String? = null
)
