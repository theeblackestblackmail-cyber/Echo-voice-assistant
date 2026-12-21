package com.echo.assistant.domain.skill

import android.Manifest
import com.echo.assistant.data.device.DeviceContactsHelper
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.PendingConfirmation
import com.echo.assistant.domain.model.PendingFollowUp
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import java.util.UUID
import javax.inject.Inject

class CallsMessagesSkill @Inject constructor(
    private val contactsHelper: DeviceContactsHelper
) : EchoSkill {

    override val id = "calls_messages"
    override val name = "Calls & Messages"
    override val category = SkillCategory.CALLS_MESSAGES
    override val priority = 85
    override val examples = listOf(
        "Call Mom",
        "Call 555 0123",
        "Redial last number",
        "Call my last missed call",
        "Text Sarah I'm running late",
        "Read my new messages",
        "Reply to that",
        "WhatsApp John: see you at 6",
        "Email Alex about the meeting",
        "Who called me?",
        "Show missed calls"
    )

    private val callRegex = Regex("""^(?:please\s+)?(?:call|dial|phone|ring)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val openPhoneAndCallRegex = Regex(
        """^open\s+(?:the\s+|my\s+)?(?:phone|dialer|contacts)(?:\s+app)?\s+(?:and\s+|then\s+)(?:search(?:\s+for)?\s+|find\s+|look\s+up\s+)?(?:(.+?)\s+and\s+(?:call|dial|ring)(?:\s+(?:them|him|her))?|(?:call|dial|ring)\s+(.+))$""",
        RegexOption.IGNORE_CASE
    )
    private val smsRegex = Regex("""^(?:send\s+(?:a\s+)?(?:text|sms|message)\s+to|text|sms|message)\s+([a-zA-Z0-9\s]+?)(?:\s+(?:saying|that|:)\s*|\s+)(.+)$""", RegexOption.IGNORE_CASE)
    private val whatsappRegex = Regex("""^whatsapp\s+([a-zA-Z\s]+?)(?::|\s+saying|\s+that|\s+)(.+)$""", RegexOption.IGNORE_CASE)
    private val emailRegex = Regex("""^(?:send\s+(?:an?\s+)?email\s+to|email)\s+([a-zA-Z\s]+?)(?:\s+about\s+(.+))?$""", RegexOption.IGNORE_CASE)

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.startsWith("call ") ||
            lower == "call" ||
            lower.startsWith("dial ") ||
            openPhoneAndCallRegex.matches(text.trim()) ||
            lower.contains("redial") ||
            lower.contains("missed call") ||
            lower.contains("who called me") ||
            lower.startsWith("text ") ||
            lower.startsWith("sms ") ||
            lower.startsWith("send a text") ||
            lower.startsWith("send text") ||
            lower.contains("read my new message") ||
            lower.contains("read my message") ||
            lower.startsWith("reply to") ||
            lower.startsWith("whatsapp ") ||
            lower.startsWith("email ") ||
            lower.startsWith("send email") ||
            lower.startsWith("send an email")
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        // Follow-up slot completion
        if (context.followUpSlotValue != null && context.followUpOriginalText != null) {
            val orig = context.followUpOriginalText.lowercase().trim()
            if (orig == "call") {
                return handleCallTarget(context.followUpSlotValue)
            }
        }

        if (lower == "call" || lower == "make a call") {
            return SkillResult(
                success = true,
                spokenText = "Who should I call?",
                pendingFollowUp = PendingFollowUp(
                    skillId = id,
                    slotName = "callee",
                    prompt = "Who should I call?",
                    originalText = "call"
                )
            )
        }

        // Redial or missed calls
        if (lower.contains("redial") || lower.contains("last missed call") || lower.contains("call back")) {
            if (!contactsHelper.hasPermission(Manifest.permission.READ_CALL_LOG)) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs Call Log permission to check your last call.",
                    missingPermissions = listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE)
                )
            }
            val onlyMissed = lower.contains("missed")
            val entries = contactsHelper.readCallLog(onlyMissed = onlyMissed, limit = 1)
            val entry = entries.firstOrNull()
                ?: return SkillResult(false, if (onlyMissed) "You have no recent missed calls." else "Your call log is empty.")
            val label = entry.name ?: entry.number
            return SkillResult(
                success = true,
                spokenText = "Calling $label.",
                richCard = RichCard.ContactCard(label, entry.number),
                pendingConfirmation = PendingConfirmation(
                    id = UUID.randomUUID().toString(),
                    title = "Confirm Call",
                    message = "Call $label (${entry.number})?",
                    confirmLabel = "Call"
                ) {
                    val ok = contactsHelper.placeCall(entry.number)
                    SkillResult(ok, if (ok) "Calling $label." else "Couldn't launch the phone dialer.")
                }
            )
        }

        if (lower.contains("who called") || lower.contains("missed call")) {
            if (!contactsHelper.hasPermission(Manifest.permission.READ_CALL_LOG)) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs Call Log permission to show recent calls.",
                    missingPermissions = listOf(Manifest.permission.READ_CALL_LOG)
                )
            }
            val onlyMissed = lower.contains("missed")
            val entries = contactsHelper.readCallLog(onlyMissed = onlyMissed, limit = 5)
            if (entries.isEmpty()) {
                return SkillResult(true, if (onlyMissed) "No missed calls found." else "No recent calls found.")
            }
            val summary = entries.joinToString("\n") {
                val who = it.name ?: it.number
                "$who · ${contactsHelper.formatTimestamp(it.timestamp)}"
            }
            val first = entries.first()
            val spoken = "Your most recent ${if (onlyMissed) "missed " else ""}call was from ${first.name ?: first.number}."
            return SkillResult(
                success = true,
                spokenText = spoken,
                displayText = summary,
                richCard = RichCard.DeviceStatusCard(
                    title = if (onlyMissed) "Missed Calls" else "Recent Calls",
                    metrics = entries.map { (it.name ?: it.number) to contactsHelper.formatTimestamp(it.timestamp) }
                )
            )
        }

        // Read SMS messages
        if (lower.contains("read my new message") || lower.contains("read my message")) {
            if (!contactsHelper.hasPermission(Manifest.permission.READ_SMS)) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs SMS permission to read your incoming messages.",
                    missingPermissions = listOf(Manifest.permission.READ_SMS)
                )
            }
            val messages = contactsHelper.readRecentInboxSms(limit = 3)
            if (messages.isEmpty()) {
                return SkillResult(true, "You have no recent text messages.")
            }
            val latest = messages.first()
            val spoken = "Message from ${latest.sender}: ${latest.body}"
            return SkillResult(
                success = true,
                spokenText = spoken,
                displayText = messages.joinToString("\n\n") { "${it.sender}: ${it.body}" }
            )
        }

        // Reply to last SMS
        if (lower.startsWith("reply to")) {
            if (!contactsHelper.hasPermission(Manifest.permission.READ_SMS)) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs SMS permission to find who texted you last.",
                    missingPermissions = listOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS)
                )
            }
            val latest = contactsHelper.readRecentInboxSms(limit = 1).firstOrNull()
                ?: return SkillResult(false, "I couldn't find a recent message to reply to.")
            val body = rawText.replaceFirst(Regex("""^reply to (?:that|them|him|her)?\s*""", RegexOption.IGNORE_CASE), "").trim()
            if (body.isBlank()) {
                return SkillResult(
                    true,
                    "What would you like to reply to ${latest.sender}?",
                    pendingFollowUp = PendingFollowUp(id, "reply_body", "Reply message?", "text ${latest.sender}")
                )
            }
            return confirmAndSendSms(latest.sender, latest.address, body)
        }

        // WhatsApp
        whatsappRegex.matchEntire(rawText.trim())?.let { match ->
            val targetName = match.groupValues[1].trim()
            val msg = match.groupValues[2].trim()
            if (!contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS)) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs Contacts permission to find $targetName for WhatsApp.",
                    missingPermissions = listOf(Manifest.permission.READ_CONTACTS)
                )
            }
            val contact = contactsHelper.findContact(targetName)
                ?: return SkillResult(false, "I couldn't find $targetName in your contacts.")
            val number = contact.phoneNumber
                ?: return SkillResult(false, "${contact.name} doesn't have a phone number saved.")
            val opened = contactsHelper.openWhatsAppMessage(number, msg)
            return SkillResult(
                success = opened,
                spokenText = if (opened) "Opening WhatsApp chat with ${contact.name}." else "Could not open WhatsApp.",
                richCard = RichCard.ContactCard(contact.name, number)
            )
        }

        // Email compose
        emailRegex.matchEntire(rawText.trim())?.let { match ->
            val targetName = match.groupValues[1].trim()
            val subject = match.groupValues[2].trim().ifEmpty { "Quick note" }
            val contact = if (contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS)) {
                contactsHelper.findContact(targetName)
            } else null
            val opened = contactsHelper.openEmailCompose(contact?.email, subject, "")
            return SkillResult(
                success = opened,
                spokenText = if (opened) "Opening an email draft to ${contact?.name ?: targetName} about $subject." else "No email app was found."
            )
        }

        // SMS send
        smsRegex.matchEntire(rawText.trim())?.let { match ->
            val target = match.groupValues[1].trim()
            val body = match.groupValues[2].trim()
            if (!contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS)) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs Contacts and SMS permissions to text $target.",
                    missingPermissions = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.SEND_SMS)
                )
            }
            val contact = contactsHelper.findContact(target)
                ?: return SkillResult(false, "I couldn't find $target in your contacts.")
            val phone = contact.phoneNumber
                ?: return SkillResult(false, "${contact.name} doesn't have a phone number.")
            return confirmAndSendSms(contact.name, phone, body)
        }

        // Compound: "open the phone app and search Enoch and call him" / "open phone and call Enoch"
        openPhoneAndCallRegex.matchEntire(rawText.trim())?.let { match ->
            val target = match.groupValues[1].ifBlank { match.groupValues[2] }.trim()
            return handleCallTarget(target)
        }

        // Direct call
        callRegex.matchEntire(rawText.trim())?.let { match ->
            val target = match.groupValues[1].trim()
            return handleCallTarget(target)
        }

        return SkillResult(false, "Tell me who you'd like to call or message.")
    }

    private fun handleCallTarget(target: String): SkillResult {
        val digitsOnly = target.filter { it.isDigit() || it == '+' }
        if (digitsOnly.length >= 3 && target.none { it.isLetter() }) {
            val ok = contactsHelper.placeCall(digitsOnly)
            return SkillResult(
                success = ok,
                spokenText = if (ok) "Calling $digitsOnly." else "Could not start the phone call.",
                missingPermissions = if (!contactsHelper.hasPermission(Manifest.permission.CALL_PHONE)) {
                    listOf(Manifest.permission.CALL_PHONE)
                } else emptyList()
            )
        }

        if (!contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS)) {
            return SkillResult(
                success = false,
                spokenText = "Echo needs Contacts permission to look up $target.",
                missingPermissions = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
            )
        }
        val contact = contactsHelper.findContact(target)
            ?: return SkillResult(false, "I couldn't find a contact matching $target.")
        val number = contact.phoneNumber
            ?: return SkillResult(false, "${contact.name} has no phone number saved.")
        val ok = contactsHelper.placeCall(number)
        return SkillResult(
            success = ok,
            spokenText = if (ok) "Calling ${contact.name}." else "Dialer opened for ${contact.name}.",
            richCard = RichCard.ContactCard(contact.name, number)
        )
    }

    private fun confirmAndSendSms(name: String, phone: String, body: String): SkillResult {
        if (!contactsHelper.hasPermission(Manifest.permission.SEND_SMS)) {
            contactsHelper.openSmsComposer(phone, body)
            return SkillResult(
                success = true,
                spokenText = "I don't have permission to send SMS directly, so I opened your messaging app with the draft to $name.",
                missingPermissions = listOf(Manifest.permission.SEND_SMS),
                richCard = RichCard.ContactCard(name, phone)
            )
        }
        return SkillResult(
            success = true,
            spokenText = "Send \"$body\" to $name?",
            richCard = RichCard.ContactCard(name, phone),
            pendingConfirmation = PendingConfirmation(
                id = UUID.randomUUID().toString(),
                title = "Send text to $name?",
                message = "\"$body\"",
                confirmLabel = "Send SMS"
            ) {
                val sent = contactsHelper.sendSms(phone, body)
                SkillResult(
                    success = sent,
                    spokenText = if (sent) "Message sent to $name." else "Failed to send SMS. Check SIM/network status."
                )
            }
        )
    }
}
