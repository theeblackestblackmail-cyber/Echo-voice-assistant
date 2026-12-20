package com.echo.assistant.domain.skill

import android.Manifest
import com.echo.assistant.data.device.DeviceContactsHelper
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import javax.inject.Inject

class ContactsSkill @Inject constructor(
    private val contactsHelper: DeviceContactsHelper
) : EchoSkill {

    override val id = "contacts"
    override val name = "Contacts"
    override val category = SkillCategory.CONTACTS
    override val priority = 78
    override val examples = listOf(
        "What's Mom's number?",
        "Add a contact named Jordan Lee",
        "Share my contact info"
    )

    private val lookupRegex = Regex("""what(?:'s| is)\s+([a-zA-Z\s]+?)(?:'s)?\s+(?:phone\s+)?number""", RegexOption.IGNORE_CASE)
    private val addContactRegex = Regex("""add\s+(?:a\s+)?contact\s+(?:named\s+)?([a-zA-Z\s]+?)(?:\s+with\s+number\s+([0-9+\-\s]+))?$""", RegexOption.IGNORE_CASE)

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lookupRegex.containsMatchIn(lower) ||
            addContactRegex.containsMatchIn(lower) ||
            lower.contains("share my contact")
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        if (lower.contains("share my contact")) {
            val shared = contactsHelper.shareContactCard("Contact info from ${context.userName} via Echo")
            return SkillResult(
                success = shared,
                spokenText = if (shared) "Opening share sheet with your contact card." else "Couldn't open the share sheet."
            )
        }

        addContactRegex.find(rawText.trim())?.let { match ->
            val name = match.groupValues[1].trim()
            val phone = match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
            val opened = contactsHelper.openAddContact(name, phone)
            return SkillResult(
                success = opened,
                spokenText = if (opened) "Opening the new contact form for $name." else "Couldn't open your Contacts app."
            )
        }

        lookupRegex.find(rawText.trim())?.let { match ->
            val target = match.groupValues[1].trim()
            if (!contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS)) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs Contacts permission to look up $target's number.",
                    missingPermissions = listOf(Manifest.permission.READ_CONTACTS)
                )
            }
            val contact = contactsHelper.findContact(target)
                ?: return SkillResult(false, "I couldn't find $target in your contacts.")
            val number = contact.phoneNumber
                ?: return SkillResult(false, "${contact.name} doesn't have a phone number saved.")
            return SkillResult(
                success = true,
                spokenText = "${contact.name}'s number is $number.",
                richCard = RichCard.ContactCard(contact.name, number)
            )
        }

        return SkillResult(false, "Try asking for a contact's number or adding a new contact.")
    }
}
