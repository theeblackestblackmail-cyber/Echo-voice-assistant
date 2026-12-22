package com.echo.assistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echo.assistant.data.device.DeviceSystemHelper
import com.echo.assistant.data.local.dao.HistoryDao
import com.echo.assistant.data.local.dao.NoteDao
import com.echo.assistant.data.local.dao.ReminderDao
import com.echo.assistant.data.local.dao.RoutineDao
import com.echo.assistant.data.local.entity.HistoryEntity
import com.echo.assistant.data.local.entity.NoteEntity
import com.echo.assistant.data.local.entity.ReminderEntity
import com.echo.assistant.data.local.entity.RoutineEntity
import com.echo.assistant.data.repository.EchoSettings
import com.echo.assistant.data.repository.SettingsRepository
import com.echo.assistant.domain.model.ConversationMessage
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.PendingConfirmation
import com.echo.assistant.domain.model.PendingFollowUp
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.UndoAction
import com.echo.assistant.domain.model.VoiceState
import com.echo.assistant.domain.parser.IntentRouter
import com.echo.assistant.domain.parser.MultilingualTranslator
import com.echo.assistant.domain.parser.SupportedLanguage
import com.echo.assistant.service.FloatingOrbService
import com.echo.assistant.service.WakeWordService
import com.echo.assistant.voice.OwnerVoiceProfileManager
import com.echo.assistant.voice.SpeechAndTtsManager
import com.echo.assistant.voice.WakeWordModelManager
import com.echo.assistant.voice.WakeWordModelState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class EchoUiState(
    val voiceState: VoiceState = VoiceState.IDLE,
    val partialTranscript: String = "",
    val audioLevel: Float = 0f,
    val messages: List<ConversationMessage> = emptyList(),
    val pendingConfirmation: PendingConfirmation? = null,
    val pendingFollowUp: PendingFollowUp? = null,
    val showHelpSheet: Boolean = false,
    val settings: EchoSettings = EchoSettings(),
    val notes: List<NoteEntity> = emptyList(),
    val routines: List<RoutineEntity> = emptyList(),
    val history: List<HistoryEntity> = emptyList(),
    val reminders: List<ReminderEntity> = emptyList(),
    val availableVoices: List<Voice> = emptyList(),
    val isDictating: Boolean = false,
    val dictationText: String = "",
    val dictationPartial: String = "",
    val pendingOpenNotesDictation: Boolean = false,
    val wakeWordModelState: WakeWordModelState = WakeWordModelState.NotDownloaded
)

@HiltViewModel
class EchoViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val intentRouter: IntentRouter,
    private val multilingualTranslator: MultilingualTranslator,
    private val speechAndTts: SpeechAndTtsManager,
    private val voiceProfileManager: OwnerVoiceProfileManager,
    private val wakeWordModelManager: WakeWordModelManager,
    private val settingsRepository: SettingsRepository,
    private val noteDao: NoteDao,
    private val routineDao: RoutineDao,
    private val historyDao: HistoryDao,
    private val reminderDao: ReminderDao,
    private val systemHelper: DeviceSystemHelper,
    private val skills: Set<@JvmSuppressWildcards EchoSkill>
) : ViewModel() {

    private val _voiceState = MutableStateFlow(VoiceState.IDLE)
    private val _messages = MutableStateFlow<List<ConversationMessage>>(emptyList())
    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    private val _pendingFollowUp = MutableStateFlow<PendingFollowUp?>(null)
    private val _showHelpSheet = MutableStateFlow(false)
    private val _dictationText = MutableStateFlow("")
    private val _dictationPartial = MutableStateFlow("")
    private val _pendingOpenNotesDictation = MutableStateFlow(false)

    val supportedLanguages: List<SupportedLanguage> get() = multilingualTranslator.supportedLanguages

    private data class CoreVoiceSlice(
        val voiceState: VoiceState,
        val partialTranscript: String,
        val audioLevel: Float,
        val messages: List<ConversationMessage>,
        val pendingConfirmation: PendingConfirmation?
    )

    private data class MetaSlice(
        val pendingFollowUp: PendingFollowUp?,
        val showHelpSheet: Boolean,
        val settings: EchoSettings,
        val availableVoices: List<Voice>
    )

    private data class DataSlice(
        val notes: List<NoteEntity>,
        val routines: List<RoutineEntity>,
        val history: List<HistoryEntity>,
        val reminders: List<ReminderEntity>
    )

    private data class DictationSlice(
        val isDictating: Boolean,
        val dictationText: String,
        val dictationPartial: String,
        val pendingOpenNotesDictation: Boolean,
        val wakeWordModelState: WakeWordModelState
    )

    private val coreVoiceFlow = combine(
        _voiceState,
        speechAndTts.partialText,
        speechAndTts.audioLevel,
        _messages,
        _pendingConfirmation,
        ::CoreVoiceSlice
    )

    private val metaFlow = combine(
        _pendingFollowUp,
        _showHelpSheet,
        settingsRepository.settingsFlow,
        speechAndTts.availableVoices,
        ::MetaSlice
    )

    private val dataFlow = combine(
        noteDao.observeAll(),
        routineDao.observeAll(),
        historyDao.observeRecent(),
        reminderDao.observeAll(),
        ::DataSlice
    )

    private val dictationFlow = combine(
        speechAndTts.isDictating,
        _dictationText,
        _dictationPartial,
        _pendingOpenNotesDictation,
        wakeWordModelManager.modelState,
        ::DictationSlice
    )

    val uiState: StateFlow<EchoUiState> = combine(
        coreVoiceFlow,
        metaFlow,
        dataFlow,
        dictationFlow
    ) { core, meta, data, dict ->
        EchoUiState(
            voiceState = core.voiceState,
            partialTranscript = core.partialTranscript,
            audioLevel = core.audioLevel,
            messages = core.messages,
            pendingConfirmation = core.pendingConfirmation,
            pendingFollowUp = meta.pendingFollowUp,
            showHelpSheet = meta.showHelpSheet,
            settings = meta.settings,
            notes = data.notes,
            routines = data.routines,
            history = data.history,
            reminders = data.reminders,
            availableVoices = meta.availableVoices,
            isDictating = dict.isDictating,
            dictationText = dict.dictationText,
            dictationPartial = dict.dictationPartial,
            pendingOpenNotesDictation = dict.pendingOpenNotesDictation,
            wakeWordModelState = dict.wakeWordModelState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = EchoUiState()
    )

    val skillCatalog: List<Pair<SkillCategory, List<String>>> by lazy {
        skills.groupBy { it.category }
            .toSortedMap(compareBy { it.ordinal })
            .map { (cat, list) -> cat to list.flatMap { it.examples } }
    }

    init {
        viewModelScope.launch {
            speechAndTts.isSpeaking.collect { speaking ->
                if (speaking) {
                    _voiceState.value = VoiceState.SPEAKING
                } else if (_voiceState.value == VoiceState.SPEAKING) {
                    _voiceState.value = VoiceState.IDLE
                    if (!speechAndTts.isDictating.value) {
                        WakeWordService.setPausedForForegroundMic(appContext, false)
                    }
                }
            }
        }
        // Live countdown ticker for TimerCards in conversation
        viewModelScope.launch {
            while (true) {
                delay(1000L)
                val current = _messages.value
                val hasRunningTimer = current.any {
                    val card = it.richCard as? RichCard.TimerCard
                    card != null && card.isRunning && card.remainingSeconds > 0
                }
                if (hasRunningTimer) {
                    _messages.value = current.map { msg ->
                        val card = msg.richCard as? RichCard.TimerCard
                        if (card != null && card.isRunning && card.remainingSeconds > 0) {
                            val next = card.remainingSeconds - 1
                            msg.copy(
                                richCard = card.copy(
                                    remainingSeconds = next,
                                    isRunning = next > 0
                                )
                            )
                        } else msg
                    }
                }
            }
        }
    }

    fun startListening() {
        val settings = uiState.value.settings
        WakeWordService.setPausedForForegroundMic(appContext, true)
        speechAndTts.stopSpeaking()
        if (settings.soundFeedbackEnabled) speechAndTts.playTone(start = true)
        _voiceState.value = VoiceState.LISTENING
        speechAndTts.startListening(
            languageTag = settings.languageTag,
            preferOffline = false,
            onFinalResult = { text ->
                if (settings.soundFeedbackEnabled) speechAndTts.playTone(start = false)
                submitCommand(text)
            },
            onError = { errMsg ->
                _voiceState.value = VoiceState.IDLE
                if (!speechAndTts.isDictating.value) {
                    WakeWordService.setPausedForForegroundMic(appContext, false)
                }
                appendAssistantMessage(errMsg, isError = true)
            }
        )
    }

    fun stopListening() {
        speechAndTts.stopListening()
        _voiceState.value = VoiceState.IDLE
        if (!speechAndTts.isDictating.value) {
            WakeWordService.setPausedForForegroundMic(appContext, false)
        }
    }

    fun submitCommand(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        _messages.value = _messages.value + ConversationMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = trimmed
        )
        _voiceState.value = VoiceState.THINKING

        viewModelScope.launch {
            val state = uiState.value
            val ctx = SkillContext(
                assistantName = state.settings.assistantName,
                userName = state.settings.userName,
                homeAddress = state.settings.homeAddress,
                speechLanguageTag = state.settings.languageTag,
                autoTranslateCommands = state.settings.autoTranslateCommands,
                smartModeEnabled = state.settings.smartModeEnabled,
                smartApiKey = state.settings.smartApiKey,
                smartApiEndpoint = state.settings.smartApiEndpoint,
                smartModel = state.settings.smartModel
            )

            val result = intentRouter.route(
                rawText = trimmed,
                context = ctx,
                pendingConfirmation = state.pendingConfirmation,
                pendingFollowUp = state.pendingFollowUp
            )

            _pendingConfirmation.value = result.pendingConfirmation
            _pendingFollowUp.value = result.pendingFollowUp
            if (result.openSheetHelp) {
                _showHelpSheet.value = true
            }
            if (result.openNotesDictation) {
                if (result.dictationSeedText.isNotBlank()) {
                    val cur = _dictationText.value.trim()
                    _dictationText.value = if (cur.isBlank()) result.dictationSeedText else "$cur ${result.dictationSeedText}"
                }
                _pendingOpenNotesDictation.value = true
            }

            appendAssistantMessage(
                text = result.displayText,
                richCard = result.richCard,
                isError = !result.success,
                undoAction = result.undoAction,
                missingPermissions = result.missingPermissions,
                detectedTranslation = result.detectedTranslation
            )

            historyDao.insert(
                HistoryEntity(
                    commandText = trimmed,
                    responseText = result.spokenText,
                    skillId = if (result.success) "resolved" else "fallback"
                )
            )

            _voiceState.value = VoiceState.SPEAKING
            speechAndTts.speak(
                text = result.spokenText,
                speed = state.settings.ttsSpeed,
                pitch = state.settings.ttsPitch,
                voiceName = state.settings.ttsVoiceName,
                languageTag = state.settings.languageTag
            )
            // Fallback reset if TTS is muted or unavailable
            delay(400)
            if (!speechAndTts.isSpeaking.value) {
                _voiceState.value = VoiceState.IDLE
                if (!speechAndTts.isDictating.value) {
                    WakeWordService.setPausedForForegroundMic(appContext, false)
                }
            }
        }
    }

    fun confirmPendingAction(accepted: Boolean) {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        viewModelScope.launch {
            val result = if (accepted) pending.onConfirm()
            else com.echo.assistant.domain.model.SkillResult(true, "Cancelled.")
            appendAssistantMessage(result.displayText, result.richCard, !result.success)
            val s = uiState.value.settings
            speechAndTts.speak(result.spokenText, s.ttsSpeed, s.ttsPitch, s.ttsVoiceName, s.languageTag)
        }
    }

    fun executeUndo(undo: UndoAction) {
        viewModelScope.launch {
            when (undo) {
                is UndoAction.DeleteNote -> {
                    noteDao.deleteById(undo.noteId)
                    appendAssistantMessage("Undone: deleted the saved note or list.")
                }
                is UndoAction.RemoveChecklistItem -> {
                    val note = noteDao.getById(undo.noteId)
                    if (note != null) {
                        val remaining = note.content.lines().filter { it != undo.item && it.isNotBlank() }
                        noteDao.update(note.copy(content = remaining.joinToString("\n")))
                    }
                    appendAssistantMessage("Removed \"${undo.item}\" from list.")
                }
                is UndoAction.DeleteReminder -> {
                    reminderDao.deleteById(undo.reminderId)
                    appendAssistantMessage("Reminder removed.")
                }
                is UndoAction.RevertFlashlight -> {
                    systemHelper.setFlashlight(undo.previousState)
                    appendAssistantMessage("Flashlight restored.")
                }
                is UndoAction.RevertRingerMode -> {
                    systemHelper.setRingerMode(undo.previousMode)
                    appendAssistantMessage("Ringer mode restored.")
                }
            }
        }
    }

    fun toggleTimerCard(timerId: String) {
        _messages.value = _messages.value.map { msg ->
            val card = msg.richCard as? RichCard.TimerCard
            if (card != null && card.timerId == timerId) {
                msg.copy(richCard = card.copy(isRunning = !card.isRunning))
            } else msg
        }
    }

    fun setHelpSheetVisible(visible: Boolean) {
        _showHelpSheet.value = visible
    }

    fun updateSettings(transform: (EchoSettings) -> EchoSettings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun setWakeWordEnabled(enabled: Boolean) {
        updateSettings { it.copy(wakeWordEnabled = enabled) }
        val intent = Intent(appContext, WakeWordService::class.java)
        if (enabled) {
            if (hasMicPermission()) {
                runCatching { ContextCompat.startForegroundService(appContext, intent) }
            }
        } else {
            runCatching { appContext.stopService(intent) }
        }
    }

    fun downloadWakeWordModel() {
        wakeWordModelManager.startDownload {
            if (uiState.value.settings.wakeWordEnabled && hasMicPermission()) {
                if (WakeWordService.isRunning) {
                    WakeWordService.reloadModel(appContext)
                } else {
                    runCatching {
                        ContextCompat.startForegroundService(
                            appContext,
                            Intent(appContext, WakeWordService::class.java)
                        )
                    }
                }
            }
        }
    }

    fun cancelWakeWordModelDownload() {
        wakeWordModelManager.cancelDownload()
    }

    fun deleteWakeWordModel() {
        wakeWordModelManager.deleteModel()
        if (WakeWordService.isRunning) {
            WakeWordService.reloadModel(appContext)
        }
    }

    fun setNowBarEnabled(enabled: Boolean) {
        updateSettings { it.copy(nowBarEnabled = enabled) }
        val intent = Intent(appContext, FloatingOrbService::class.java)
        if (enabled) appContext.startService(intent) else appContext.stopService(intent)
    }

    suspend fun recordVoiceSample(): Result<FloatArray> =
        voiceProfileManager.recordSampleSignature()

    fun saveVoiceProfile(samples: List<FloatArray>) {
        val saved = voiceProfileManager.saveEnrolledSamples(samples)
        if (saved) {
            updateSettings { it.copy(ownerVoiceEnrolled = true, ownerVoiceOnly = true) }
        }
    }

    fun clearVoiceProfile() {
        voiceProfileManager.clearProfile()
        updateSettings { it.copy(ownerVoiceEnrolled = false) }
    }

    fun isOwnerVoiceEnrolled(): Boolean = voiceProfileManager.isEnrolled()

    fun saveNoteOrList(title: String, content: String, isChecklist: Boolean) {
        viewModelScope.launch {
            noteDao.insert(NoteEntity(title = title, content = content, isChecklist = isChecklist))
        }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { noteDao.deleteById(id) }
    }

    fun saveRoutine(name: String, triggerPhrase: String, actions: List<String>) {
        viewModelScope.launch {
            routineDao.insert(
                RoutineEntity(
                    name = name,
                    triggerPhrase = triggerPhrase.trim(),
                    actionsJson = actions.joinToString("||"),
                    isEnabled = true
                )
            )
        }
    }

    fun deleteRoutine(id: Long) {
        viewModelScope.launch { routineDao.deleteById(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyDao.clearAll() }
    }

    fun clearConversation() {
        _messages.value = emptyList()
        _pendingConfirmation.value = null
        _pendingFollowUp.value = null
    }

    fun startNotesDictation() {
        val lang = uiState.value.settings.languageTag
        WakeWordService.setPausedForForegroundMic(appContext, true)
        _voiceState.value = VoiceState.IDLE
        speechAndTts.startDictation(
            languageTag = lang,
            onPartial = { partial ->
                _dictationPartial.value = partial
            },
            onFinalChunk = { chunk ->
                val cur = _dictationText.value.trim()
                _dictationText.value = if (cur.isBlank()) chunk else "$cur $chunk"
            },
            onError = { msg ->
                appendAssistantMessage(msg, isError = true)
            }
        )
    }

    fun stopNotesDictation() {
        speechAndTts.stopDictation()
        _dictationPartial.value = ""
        if (_voiceState.value == VoiceState.IDLE) {
            WakeWordService.setPausedForForegroundMic(appContext, false)
        }
    }

    fun updateDictationText(text: String) {
        _dictationText.value = text
    }

    fun clearDictationText() {
        _dictationText.value = ""
        _dictationPartial.value = ""
    }

    fun consumeOpenNotesDictation() {
        _pendingOpenNotesDictation.value = false
    }

    private fun appendAssistantMessage(
        text: String,
        richCard: RichCard? = null,
        isError: Boolean = false,
        undoAction: UndoAction? = null,
        missingPermissions: List<String> = emptyList(),
        detectedTranslation: String? = null
    ) {
        _messages.value = _messages.value + ConversationMessage(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = text,
            richCard = richCard,
            isError = isError,
            undoAction = undoAction,
            missingPermissions = missingPermissions,
            detectedTranslation = detectedTranslation
        )
    }

    override fun onCleared() {
        speechAndTts.release()
        super.onCleared()
    }
}
