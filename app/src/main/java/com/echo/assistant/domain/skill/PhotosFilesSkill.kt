package com.echo.assistant.domain.skill

import android.Manifest
import android.os.Build
import com.echo.assistant.data.device.DeviceMediaGeoHelper
import com.echo.assistant.data.device.DeviceSystemHelper
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import java.util.Calendar
import javax.inject.Inject

class PhotosFilesSkill @Inject constructor(
    private val mediaGeoHelper: DeviceMediaGeoHelper,
    private val systemHelper: DeviceSystemHelper
) : EchoSkill {

    override val id = "photos_files"
    override val name = "Photos & Files"
    override val category = SkillCategory.PHOTOS_FILES
    override val priority = 76
    override val examples = listOf(
        "Show my photos from last weekend",
        "Show my photos of dogs",
        "Take a selfie",
        "Take a photo",
        "Record a video",
        "Open my downloads",
        "Find the file named invoice"
    )

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.contains("my photos") ||
            lower.contains("show photos") ||
            lower.contains("take a selfie") ||
            lower.contains("take a photo") ||
            lower.contains("record a video") ||
            lower.contains("open my downloads") ||
            lower.contains("find the file") ||
            lower.startsWith("find file ")
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        if (lower.contains("take a selfie")) {
            val ok = mediaGeoHelper.openCamera(video = false, frontFacing = true)
            return SkillResult(ok, if (ok) "Opening front camera for a selfie." else "Could not open camera.")
        }
        if (lower.contains("take a photo")) {
            val ok = mediaGeoHelper.openCamera(video = false, frontFacing = false)
            return SkillResult(ok, if (ok) "Opening camera." else "Could not open camera.")
        }
        if (lower.contains("record a video")) {
            val ok = mediaGeoHelper.openCamera(video = true, frontFacing = false)
            return SkillResult(ok, if (ok) "Opening video recorder." else "Could not open camera.")
        }
        if (lower.contains("open my downloads")) {
            val ok = mediaGeoHelper.openDownloads()
            return SkillResult(ok, if (ok) "Opening your Downloads." else "Could not open Downloads app.")
        }

        if (lower.contains("file named") || lower.startsWith("find file ")) {
            val query = rawText
                .replaceFirst(Regex("""^.*?(?:file named|find file)\s+""", RegexOption.IGNORE_CASE), "")
                .trim()
            val matches = mediaGeoHelper.findFilesByName(query)
            if (matches.isEmpty()) {
                return SkillResult(false, "I didn't find any files matching \"$query\" in MediaStore.")
            }
            return SkillResult(
                success = true,
                spokenText = "Found ${matches.size} file${if (matches.size > 1) "s" else ""} matching $query.",
                richCard = RichCard.DeviceStatusCard(
                    title = "Files matching \"$query\"",
                    metrics = matches.map { it.first to "Tap Downloads/Files to open" }
                )
            )
        }

        // Photo query
        val requiredPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (!mediaGeoHelper.hasPermission(requiredPerm)) {
            return SkillResult(
                success = false,
                spokenText = "Echo needs Photos & Media permission to search your gallery.",
                missingPermissions = listOf(requiredPerm)
            )
        }

        var startSec: Long? = null
        var endSec: Long? = null
        var keyword: String? = null
        if (lower.contains("last weekend")) {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -7)
            startSec = cal.timeInMillis / 1000
            endSec = System.currentTimeMillis() / 1000
        } else {
            val kwMatch = Regex("""(?:from|of)\s+([a-zA-Z0-9\s]+)$""", RegexOption.IGNORE_CASE).find(rawText)
            keyword = kwMatch?.groupValues?.get(1)?.trim()
        }

        val photos = mediaGeoHelper.queryPhotos(startSec, endSec, keyword)
        if (photos.isEmpty()) {
            return SkillResult(true, "I didn't find matching photos in your gallery.")
        }
        return SkillResult(
            success = true,
            spokenText = "Found ${photos.size} photos.",
            richCard = RichCard.PhotoGridCard(
                queryTitle = keyword?.let { "Photos: $it" } ?: "Recent Photos",
                photoUris = photos
            )
        )
    }
}
