package com.echo.assistant.domain.parser

import com.echo.assistant.data.local.dao.RoutineDao
import com.echo.assistant.data.remote.SmartModeClient
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.FuzzyMatcher
import com.echo.assistant.domain.model.PendingConfirmation
import com.echo.assistant.domain.model.PendingFollowUp
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IntentRouter @Inject constructor(
    private val skills: Set<@JvmSuppressWildcards EchoSkill>,
    private val routineDao: RoutineDao,
    private val smartModeClient: SmartModeClient,
    private val translator: MultilingualTranslator
) {
    private val sortedSkills: List<EchoSkill> by lazy {
        skills.sortedByDescending { it.priority }
    }

    suspend fun route(
        rawText: String,
        context: SkillContext,
        pendingConfirmation: PendingConfirmation? = null,
        pendingFollowUp: PendingFollowUp? = null
    ): SkillResult {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) {
            return SkillResult(
                success = false,
                spokenText = "I didn't catch that. Tap the mic and try again."
            )
        }

        // Auto-translate spoken non-English commands to English when enabled
        val translatedEnglish = if (context.autoTranslateCommands) {
            runCatching { translator.translateToEnglish(cleaned, context.speechLanguageTag) }.getOrNull()
        } else null
        val effectiveText = translatedEnglish?.takeIf { it.isNotBlank() } ?: cleaned
        val translationLabel = translatedEnglish?.takeIf { it.isNotBlank() && !it.equals(cleaned, ignoreCase = true) }

        // 1. Handle pending risky action confirmation
        if (pendingConfirmation != null) {
            val lower = FuzzyMatcher.normalize(effectiveText)
            val result = when {
                lower in YES_TOKENS || lower.startsWith("yes ") || lower.contains("go ahead") -> {
                    pendingConfirmation.onConfirm()
                }
                lower in NO_TOKENS || lower.startsWith("no ") || lower.contains("stop") -> {
                    SkillResult(success = true, spokenText = "Okay, cancelled.")
                }
                else -> {
                    routeFreshCommand(effectiveText, context)
                }
            }
            return result.withTranslation(translationLabel)
        }

        // 2. Handle pending follow-up slot response
        if (pendingFollowUp != null) {
            val skill = sortedSkills.firstOrNull { it.id == pendingFollowUp.skillId }
            if (skill != null) {
                val followUpCtx = context.copy(
                    followUpSlotValue = effectiveText,
                    followUpOriginalText = pendingFollowUp.originalText
                )
                return skill.execute(followUpCtx, "${pendingFollowUp.originalText} $effectiveText")
                    .withTranslation(translationLabel)
            }
        }

        return routeFreshCommand(effectiveText, context).withTranslation(translationLabel)
    }

    private suspend fun routeFreshCommand(
        cleaned: String,
        context: SkillContext
    ): SkillResult {
        // 3. Check user-saved custom commands & routines first
        val normalized = FuzzyMatcher.normalize(cleaned)
        val routines = runCatching { routineDao.getAllSync() }.getOrDefault(emptyList())
        val matchedRoutine = FuzzyMatcher.bestMatch(normalized, routines, threshold = 0.72) { it.triggerPhrase }
        if (matchedRoutine != null) {
            val steps = matchedRoutine.actionsJson
                .split("||")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (steps.isNotEmpty()) {
                val wantsDictation = steps.any {
                    it.equals(com.echo.assistant.domain.model.EchoCommands.ACTION_DICTATE_NOTES, ignoreCase = true) ||
                        it.contains("start dictating", ignoreCase = true) ||
                        it.contains("open notes and dictate", ignoreCase = true)
                }
                val otherSteps = steps.filterNot {
                    it.equals(com.echo.assistant.domain.model.EchoCommands.ACTION_DICTATE_NOTES, ignoreCase = true)
                }
                val results = otherSteps.map { step -> executeSingleSkillOrSearch(step, context) }
                val combinedSpeech = when {
                    wantsDictation && results.isEmpty() -> "Opening Notes and starting live dictation."
                    wantsDictation -> "${results.joinToString(" ") { it.spokenText }} Opening Notes and starting dictation."
                    else -> results.joinToString(" ") { it.spokenText }
                }
                val firstCard = results.firstNotNullOfOrNull { it.richCard }
                val seed = results.firstNotNullOfOrNull { r -> r.dictationSeedText.takeIf { it.isNotBlank() } }.orEmpty()
                return SkillResult(
                    success = wantsDictation || results.any { it.success },
                    spokenText = combinedSpeech,
                    displayText = "Custom Command: ${matchedRoutine.name}\n$combinedSpeech",
                    richCard = firstCard,
                    openNotesDictation = wantsDictation || results.any { it.openNotesDictation },
                    dictationSeedText = seed
                )
            }
        }

        return executeSingleSkillOrSearch(cleaned, context)
    }

    suspend fun executeSingleSkillOrSearch(
        cleaned: String,
        context: SkillContext
    ): SkillResult {
        val matched = sortedSkills.firstOrNull { it.canHandle(cleaned) }
        if (matched != null) {
            return matched.execute(context, cleaned)
        }

        // 5. Optional Smart Mode (user BYO key)
        if (context.smartModeEnabled && context.smartApiKey.isNotBlank()) {
            val smartResponse = smartModeClient.askSmartModel(
                prompt = cleaned,
                apiKey = context.smartApiKey,
                endpoint = context.smartApiEndpoint,
                model = context.smartModel
            )
            smartResponse.onSuccess { answer ->
                return SkillResult(
                    success = true,
                    spokenText = answer,
                    displayText = answer
                )
            }.onFailure { err ->
                return SkillResult(
                    success = false,
                    spokenText = "Smart mode couldn't reach your AI endpoint (${err.message ?: "network error"}). Opening a web search instead.",
                    richCard = buildWebSearchCard(cleaned)
                )
            }
        }

        // 6. Honest web search fallback
        return SkillResult(
            success = true,
            spokenText = "Here is a web search for $cleaned.",
            displayText = "I didn't recognize a device command for \"$cleaned\", so I prepared a web search.",
            richCard = buildWebSearchCard(cleaned)
        )
    }

    private fun SkillResult.withTranslation(translation: String?): SkillResult =
        if (translation.isNullOrBlank()) this else copy(detectedTranslation = translation)

    private fun buildWebSearchCard(query: String): RichCard.WebSearchCard {
        val encoded = URLEncoder.encode(query, "UTF-8")
        return RichCard.WebSearchCard(
            query = query,
            title = "Search: $query",
            snippet = "Tap to open DuckDuckGo / Google search in your browser.",
            url = "https://duckduckgo.com/?q=$encoded"
        )
    }

    companion object {
        private val YES_TOKENS = setOf("yes", "yeah", "yep", "sure", "ok", "okay", "confirm", "send", "send it", "do it")
        private val NO_TOKENS = setOf("no", "nope", "cancel", "never mind", "nevermind", "dont", "don't")
    }
}
