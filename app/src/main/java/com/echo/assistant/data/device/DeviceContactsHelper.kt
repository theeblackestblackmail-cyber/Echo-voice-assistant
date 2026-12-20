package com.echo.assistant.data.device

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.echo.assistant.domain.model.DeviceContact
import com.echo.assistant.domain.model.FuzzyMatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class SmsEntry(
    val sender: String,
    val address: String,
    val body: String,
    val timestamp: Long
)

data class CallLogEntry(
    val name: String?,
    val number: String,
    val type: Int,
    val timestamp: Long
)

@Singleton
class DeviceContactsHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun findContact(query: String): DeviceContact? {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) return null
        val contacts = loadAllContacts()
        return FuzzyMatcher.bestMatch(query, contacts, threshold = 0.55) { it.name }
    }

    fun loadAllContacts(): List<DeviceContact> {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) return emptyList()
        val resolver: ContentResolver = context.contentResolver
        val list = mutableListOf<DeviceContact>()
        val cursor = resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null,
            null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
        )
        cursor?.use {
            val idIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (it.moveToNext()) {
                val id = if (idIdx >= 0) it.getLong(idIdx) else 0L
                val name = if (nameIdx >= 0) it.getString(nameIdx) ?: "" else ""
                val num = if (numIdx >= 0) it.getString(numIdx) else null
                if (name.isNotBlank()) {
                    list.add(DeviceContact(id = id, name = name, phoneNumber = num))
                }
            }
        }
        return list.distinctBy { it.name.lowercase() }
    }

    fun placeCall(phoneNumber: String): Boolean {
        val clean = phoneNumber.trim()
        if (clean.isEmpty()) return false
        val intent = if (hasPermission(Manifest.permission.CALL_PHONE)) {
            Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(clean)}"))
        } else {
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(clean)}"))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun sendSms(phoneNumber: String, message: String): Boolean {
        if (!hasPermission(Manifest.permission.SEND_SMS)) return false
        return runCatching {
            val smsManager = context.getSystemService(SmsManager::class.java)
            val parts = smsManager.divideMessage(message)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(phoneNumber, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(phoneNumber, null, message, null, null)
            }
            true
        }.getOrDefault(false)
    }

    fun openSmsComposer(phoneNumber: String, message: String): Boolean {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phoneNumber)}")).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun readRecentInboxSms(limit: Int = 5): List<SmsEntry> {
        if (!hasPermission(Manifest.permission.READ_SMS)) return emptyList()
        val results = mutableListOf<SmsEntry>()
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            null,
            null,
            "${Telephony.Sms.DATE} DESC"
        )
        cursor?.use {
            val addrIdx = it.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = it.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = it.getColumnIndex(Telephony.Sms.DATE)
            while (it.moveToNext() && results.size < limit) {
                val addr = if (addrIdx >= 0) it.getString(addrIdx).orEmpty() else ""
                val body = if (bodyIdx >= 0) it.getString(bodyIdx).orEmpty() else ""
                val date = if (dateIdx >= 0) it.getLong(dateIdx) else 0L
                val senderName = lookupNameByNumber(addr) ?: addr
                results.add(SmsEntry(sender = senderName, address = addr, body = body, timestamp = date))
            }
        }
        return results
    }

    fun readCallLog(onlyMissed: Boolean = false, limit: Int = 5): List<CallLogEntry> {
        if (!hasPermission(Manifest.permission.READ_CALL_LOG)) return emptyList()
        val selection = if (onlyMissed) "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE}" else null
        val results = mutableListOf<CallLogEntry>()
        val cursor = context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE),
            selection,
            null,
            "${CallLog.Calls.DATE} DESC"
        )
        cursor?.use {
            val nameIdx = it.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val numIdx = it.getColumnIndex(CallLog.Calls.NUMBER)
            val typeIdx = it.getColumnIndex(CallLog.Calls.TYPE)
            val dateIdx = it.getColumnIndex(CallLog.Calls.DATE)
            while (it.moveToNext() && results.size < limit) {
                val name = if (nameIdx >= 0) it.getString(nameIdx) else null
                val number = if (numIdx >= 0) it.getString(numIdx).orEmpty() else ""
                val type = if (typeIdx >= 0) it.getInt(typeIdx) else 0
                val date = if (dateIdx >= 0) it.getLong(dateIdx) else 0L
                results.add(CallLogEntry(name, number, type, date))
            }
        }
        return results
    }

    fun openAddContact(name: String, phone: String? = null): Boolean {
        val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.NAME, name)
            if (!phone.isNullOrBlank()) {
                putExtra(ContactsContract.Intents.Insert.PHONE, phone)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun shareContactCard(textToShare: String): Boolean {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, textToShare)
        }
        val chooser = Intent.createChooser(intent, "Share contact info").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun openWhatsAppMessage(phoneNumber: String, message: String): Boolean {
        val digits = phoneNumber.filter { it.isDigit() }
        val url = "https://api.whatsapp.com/send?phone=$digits&text=${Uri.encode(message)}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            // Fallback without explicit package
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(webIntent); true }.getOrDefault(false)
        }
    }

    fun openEmailCompose(toEmail: String?, subject: String, body: String): Boolean {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            if (!toEmail.isNullOrBlank()) {
                putExtra(Intent.EXTRA_EMAIL, arrayOf(toEmail))
            }
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun lookupNameByNumber(phoneNumber: String): String? {
        if (!hasPermission(Manifest.permission.READ_CONTACTS) || phoneNumber.isBlank()) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
            null,
            null,
            null
        )
        cursor?.use {
            if (it.moveToFirst()) {
                return it.getString(0)
            }
        }
        return null
    }

    fun formatTimestamp(ts: Long): String {
        return SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(ts))
    }
}
