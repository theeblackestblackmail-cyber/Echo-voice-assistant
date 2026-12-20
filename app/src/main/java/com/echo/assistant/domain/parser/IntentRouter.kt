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
    private val smartModeClient: SmartModeClient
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

        // 1. Handle pending risky action confirmation
        if (pendingConfirmation != null) {
            val lower = FuzzyMatcher.normalize(cleaned)
            return when {
                lower in YES_TOKENS || lower.startsWith("yes ") || lower.contains("go ahead") -> {
                    pendingConfirmation.onConfirm()
                }
                lower in NO_TOKENS || lower.startsWith("no ") || lower.contains("stop") -> {
                    SkillResult(success = true, spokenText = "Okay, cancelled.")
                }
                else -> {
                    // User issued a completely different command; fall through
                    routeFreshCommand(cleaned, context)
                }
            }
        }

        // 2. Handle pending follow-up slot response
        if (pendingFollowUp != null) {
            val skill = sortedSkills.firstOrNull { it.id == pendingFollowUp.skillId }
            if (skill != null) {
                val followUpCtx = context.copy(
                    followUpSlotValue = cleaned,
                    followUpOriginalText = pendingFollowUp.originalText
                )
                return skill.execute(followUpCtx, "${pendingFollowUp.originalText} $cleaned")
            }
        }

        return routeFreshCommand(cleaned, context)
    }

    private suspend fun routeFreshCommand(
        cleaned: String,
        context: SkillContext
    ): SkillResult {
        // 3. Check custom routines first
        val normalized = FuzzyMatcher.normalize(cleaned)
        val routines = runCatching { routineDao.getAllSync() }.getOrDefault(emptyList())
        val matchedRoutine = FuzzyMatcher.bestMatch(normalized, routines, threshold = 0.85) { it.triggerPhrase }
        if (matchedRoutine != null) {
            val steps = matchedRoutine.actionsJson
                .split("||")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (steps.isNotEmpty()) {
                val results = steps.map { step -> executeSingleSkillOrSearch(step, context) }
                val combinedSpeech = results.joinToString(" ") { it.spokenText }
                val firstCard = results.firstNotNullOfOrNull { it.richCard }
                return SkillResult(
                    success = results.any { it.success },
                    spokenText = combinedSpeech,
                    displayText = "Routine: ${matchedRoutine.triggerPhrase}\n$combinedSpeech",
                    richCard = firstCard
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
