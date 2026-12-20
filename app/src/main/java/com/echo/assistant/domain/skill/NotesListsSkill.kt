package com.echo.assistant.domain.skill

import com.echo.assistant.data.local.dao.NoteDao
import com.echo.assistant.data.local.entity.NoteEntity
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.FuzzyMatcher
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import com.echo.assistant.domain.model.UndoAction
import javax.inject.Inject

class NotesListsSkill @Inject constructor(
    private val noteDao: NoteDao
) : EchoSkill {

    override val id = "notes_lists"
    override val name = "Notes & Lists"
    override val category = SkillCategory.NOTES_LISTS
    override val priority = 80
    override val examples = listOf(
        "Make a shopping list",
        "Add eggs to my shopping list",
        "Read my shopping list",
        "Take a note: renew passport before May"
    )

    private val makeListRegex = Regex("""(?:make|create)\s+(?:a\s+)?(.+?)\s+list$""", RegexOption.IGNORE_CASE)
    private val addItemRegex = Regex("""add\s+(.+?)\s+to\s+(?:my\s+)?(.+?)(?:\s+list)?$""", RegexOption.IGNORE_CASE)
    private val readListRegex = Regex("""read\s+(?:my\s+)?(.+?)(?:\s+list)?$""", RegexOption.IGNORE_CASE)
    private val takeNoteRegex = Regex("""(?:take|make|save)\s+(?:a\s+)?note(?::|\s+that|\s+)(.+)$""", RegexOption.IGNORE_CASE)

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return makeListRegex.containsMatchIn(lower) ||
            addItemRegex.containsMatchIn(lower) ||
            (lower.startsWith("read ") && lower.contains("list")) ||
            takeNoteRegex.containsMatchIn(lower)
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val trimmed = rawText.trim()

        // Take a note
        takeNoteRegex.find(trimmed)?.let { match ->
            val body = match.groupValues[1].trim()
            val title = body.split(" ").take(5).joinToString(" ")
            val id = noteDao.insert(
                NoteEntity(
                    title = title,
                    content = body,
                    isChecklist = false
                )
            )
            return SkillResult(
                success = true,
                spokenText = "Note saved: $body",
                richCard = RichCard.NoteListCard(title, listOf(body), isChecklist = false),
                undoAction = UndoAction.DeleteNote(id)
            )
        }

        // Create list
        makeListRegex.find(trimmed)?.let { match ->
            val listName = match.groupValues[1].trim().replaceFirstChar { it.uppercase() } + " List"
            val id = noteDao.insert(
                NoteEntity(
                    title = listName,
                    content = "",
                    isChecklist = true
                )
            )
            return SkillResult(
                success = true,
                spokenText = "Created your $listName.",
                richCard = RichCard.NoteListCard(listName, emptyList(), isChecklist = true),
                undoAction = UndoAction.DeleteNote(id)
            )
        }

        // Add item to list
        addItemRegex.find(trimmed)?.let { match ->
            val item = match.groupValues[1].trim()
            val listQuery = match.groupValues[2].trim()
            val allLists = noteDao.getAllSync().filter { it.isChecklist }
            val existing = FuzzyMatcher.bestMatch(listQuery, allLists, threshold = 0.5) { it.title }
            val targetNote = if (existing != null) {
                val items = existing.content.lines().filter { it.isNotBlank() } + item
                val updated = existing.copy(
                    content = items.joinToString("\n"),
                    updatedAtMillis = System.currentTimeMillis()
                )
                noteDao.update(updated)
                updated
            } else {
                val title = listQuery.replaceFirstChar { it.uppercase() } + " List"
                val newNote = NoteEntity(title = title, content = item, isChecklist = true)
                val id = noteDao.insert(newNote)
                newNote.copy(id = id)
            }
            val items = targetNote.content.lines().filter { it.isNotBlank() }
            return SkillResult(
                success = true,
                spokenText = "Added $item to ${targetNote.title}.",
                richCard = RichCard.NoteListCard(targetNote.title, items, isChecklist = true),
                undoAction = UndoAction.RemoveChecklistItem(targetNote.id, item)
            )
        }

        // Read list
        readListRegex.find(trimmed)?.let { match ->
            val listQuery = match.groupValues[1].trim()
            val allLists = noteDao.getAllSync()
            val found = FuzzyMatcher.bestMatch(listQuery, allLists, threshold = 0.45) { it.title }
                ?: return SkillResult(false, "You don't have a $listQuery list yet.")
            val items = found.content.lines().filter { it.isNotBlank() }
            val spoken = if (items.isEmpty()) {
                "${found.title} is currently empty."
            } else {
                "On your ${found.title}: ${items.joinToString(", ")}."
            }
            return SkillResult(
                success = true,
                spokenText = spoken,
                richCard = RichCard.NoteListCard(found.title, items, isChecklist = found.isChecklist)
            )
        }

        return SkillResult(false, "Tell me what note or list item you want to save.")
    }
}
