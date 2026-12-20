package com.echo.assistant.domain.skill

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.echo.assistant.data.device.DeviceContactsHelper
import com.echo.assistant.data.device.DeviceMediaGeoHelper
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.PendingConfirmation
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject

class NavigationPlacesSkill @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaGeoHelper: DeviceMediaGeoHelper,
    private val contactsHelper: DeviceContactsHelper
) : EchoSkill {

    override val id = "navigation_places"
    override val name = "Navigation & Places"
    override val category = SkillCategory.NAVIGATION
    override val priority = 77
    override val examples = listOf(
        "Navigate home",
        "Directions to the nearest gas station",
        "Find coffee shops near me",
        "How far is the airport?",
        "Add a stop at Trader Joe's",
        "Where am I?",
        "Share my location with Mom"
    )

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.startsWith("navigate ") ||
            lower.startsWith("directions to") ||
            lower.startsWith("find ") && (lower.contains("near me") || lower.contains("nearby")) ||
            lower.startsWith("how far is") ||
            lower.startsWith("add a stop") ||
            lower.contains("where am i") ||
            lower.startsWith("share my location")
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        if (lower.contains("where am i")) {
            if (!mediaGeoHelper.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
                !mediaGeoHelper.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            ) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs Location permission to check where you are.",
                    missingPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION)
                )
            }
            val loc = mediaGeoHelper.getCurrentLocation()
                ?: return SkillResult(false, "I couldn't get a GPS fix right now. Make sure Location is turned on.")
            val mapUrl = "https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
            return SkillResult(
                success = true,
                spokenText = "You are near ${loc.readableAddress}.",
                richCard = RichCard.MapLinkCard(
                    title = "Current Location",
                    subtitle = loc.readableAddress,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    mapsUri = mapUrl
                )
            )
        }

        if (lower.startsWith("share my location")) {
            val recipient = rawText.replaceFirst(Regex("""^share my location\s*(?:with\s+)?""", RegexOption.IGNORE_CASE), "").trim()
            if (!mediaGeoHelper.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
                !mediaGeoHelper.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            ) {
                return SkillResult(
                    success = false,
                    spokenText = "Echo needs Location permission to share your map link.",
                    missingPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION)
                )
            }
            val loc = mediaGeoHelper.getCurrentLocation()
                ?: return SkillResult(false, "Unable to read your current location right now.")
            val link = "https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
            val msg = "I'm near ${loc.readableAddress}: $link"

            if (recipient.isNotBlank() && contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS)) {
                val contact = contactsHelper.findContact(recipient)
                val phone = contact?.phoneNumber
                if (contact != null && phone != null) {
                    return SkillResult(
                        success = true,
                        spokenText = "Send your location link to ${contact.name}?",
                        richCard = RichCard.MapLinkCard("Share with ${contact.name}", loc.readableAddress, loc.latitude, loc.longitude, link),
                        pendingConfirmation = PendingConfirmation(
                            id = UUID.randomUUID().toString(),
                            title = "Share location with ${contact.name}?",
                            message = msg,
                            confirmLabel = "Send Location"
                        ) {
                            val sent = contactsHelper.sendSms(phone, msg)
                            if (!sent) contactsHelper.openSmsComposer(phone, msg)
                            SkillResult(true, if (sent) "Location sent to ${contact.name}." else "Opened SMS draft with your location.")
                        }
                    )
                }
            }
            contactsHelper.shareContactCard(msg)
            return SkillResult(
                success = true,
                spokenText = "Opening share sheet with your location link.",
                richCard = RichCard.MapLinkCard("Share Location", loc.readableAddress, loc.latitude, loc.longitude, link)
            )
        }

        if (lower == "navigate home" || lower == "take me home") {
            val home = context.homeAddress.trim()
            if (home.isEmpty()) {
                return SkillResult(
                    success = false,
                    spokenText = "Set your Home Address in Echo Settings first, or tell me a street address."
                )
            }
            return launchMapsNavigation(home, "Navigating home")
        }

        if (lower.startsWith("add a stop")) {
            val stop = rawText.replaceFirst(Regex("""^add a stop(?:\s+at|\s+for|\s+to)?\s*""", RegexOption.IGNORE_CASE), "").trim()
            val query = stop.ifEmpty { "gas station" }
            val uri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
            openMapsUri(uri)
            return SkillResult(
                success = true,
                spokenText = "Searching Maps for a stop at $query.",
                richCard = RichCard.MapLinkCard("Stop: $query", "Open in Google Maps", null, null, "https://maps.google.com/?q=${Uri.encode(query)}")
            )
        }

        if (lower.startsWith("find ") || lower.startsWith("how far is")) {
            val place = rawText
                .replaceFirst(Regex("""^(?:find|how far is)\s+""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+(?:near me|nearby)\??$""", RegexOption.IGNORE_CASE), "")
                .replace("?", "")
                .trim()
            val uri = Uri.parse("geo:0,0?q=${Uri.encode(place)}")
            openMapsUri(uri)
            return SkillResult(
                success = true,
                spokenText = "Opening Maps for $place.",
                richCard = RichCard.MapLinkCard(place, "Distance & nearby results in Maps", null, null, "https://maps.google.com/?q=${Uri.encode(place)}")
            )
        }

        val destination = rawText
            .replaceFirst(Regex("""^(?:navigate to|navigate|directions to)\s+(?:the\s+)?""", RegexOption.IGNORE_CASE), "")
            .trim()
        return launchMapsNavigation(destination, "Starting directions to $destination")
    }

    private fun launchMapsNavigation(destination: String, spoken: String): SkillResult {
        val navUri = Uri.parse("google.navigation:q=${Uri.encode(destination)}")
        val opened = openMapsUri(navUri) || openMapsUri(Uri.parse("https://maps.google.com/?daddr=${Uri.encode(destination)}"))
        return SkillResult(
            success = opened,
            spokenText = if (opened) spoken else "No maps application is installed to start navigation.",
            richCard = RichCard.MapLinkCard(
                title = destination,
                subtitle = "Turn-by-turn navigation",
                latitude = null,
                longitude = null,
                mapsUri = "https://maps.google.com/?daddr=${Uri.encode(destination)}"
            )
        )
    }

    private fun openMapsUri(uri: Uri): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            this.context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
