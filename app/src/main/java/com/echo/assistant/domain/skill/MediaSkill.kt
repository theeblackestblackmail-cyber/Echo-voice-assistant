package com.echo.assistant.domain.skill

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.view.KeyEvent
import com.echo.assistant.data.device.DeviceSystemHelper
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class MediaSkill @Inject constructor(
    @ApplicationContext private val context: Context,
    private val systemHelper: DeviceSystemHelper
) : EchoSkill {

    override val id = "media"
    override val name = "Music & Media"
    override val category = SkillCategory.MEDIA
    override val priority = 79
    override val examples = listOf(
        "Play some jazz",
        "Play Daft Punk on Spotify",
        "Next song",
        "Pause music",
        "Volume up",
        "What song is this?"
    )

    private val playOnAppRegex = Regex("""^play\s+(.+?)\s+on\s+(spotify|youtube music|yt music)$""", RegexOption.IGNORE_CASE)
    private val playGenericRegex = Regex("""^play\s+(?:some\s+)?(.+)$""", RegexOption.IGNORE_CASE)

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.startsWith("play ") ||
            lower == "pause" ||
            lower == "pause music" ||
            lower == "resume music" ||
            lower == "next song" ||
            lower == "skip song" ||
            lower == "previous song" ||
            lower.contains("volume up") ||
            lower.contains("volume down") ||
            lower.contains("what song is this") ||
            lower.contains("what song is playing") ||
            lower.contains("which song is playing") ||
            lower.contains("identify this song") ||
            lower.contains("identify the song") ||
            lower.contains("recognize this song") ||
            (lower.contains("wave") && (lower.contains("song") || lower.contains("music") || lower.contains("listen")))
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        if (lower.contains("what song is") ||
            lower.contains("which song is") ||
            lower.contains("identify this song") ||
            lower.contains("identify the song") ||
            lower.contains("recognize this song") ||
            (lower.contains("wave") && (lower.contains("song") || lower.contains("music") || lower.contains("listen")))
        ) {
            val shazamPkg = "com.shazam.android"
            if (systemHelper.isPackageInstalled(shazamPkg)) {
                systemHelper.launchAppByName("Shazam")
                return SkillResult(true, "Opening Shazam to identify the song playing nearby.")
            }
            val googleSound = Intent("com.google.android.googlequicksearchbox.MUSIC_SEARCH").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { this.context.startActivity(googleSound); true }.getOrDefault(false)
            return SkillResult(
                success = ok,
                spokenText = if (ok) {
                    "Listening for the song with your phone's built-in Sound Search."
                } else {
                    "Install Google App or Shazam so Wave can identify songs playing nearby."
                }
            )
        }

        if (lower == "pause" || lower == "pause music") {
            systemHelper.dispatchMediaAction(KeyEvent.KEYCODE_MEDIA_PAUSE)
            return SkillResult(true, "Paused playback.")
        }

        if (lower == "resume music" || lower == "play music") {
            systemHelper.dispatchMediaAction(KeyEvent.KEYCODE_MEDIA_PLAY)
            return SkillResult(true, "Resumed playback.")
        }

        if (lower.contains("next song") || lower.contains("skip song")) {
            systemHelper.dispatchMediaAction(KeyEvent.KEYCODE_MEDIA_NEXT)
            return SkillResult(true, "Skipped to the next track.")
        }

        if (lower.contains("previous song")) {
            systemHelper.dispatchMediaAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            return SkillResult(true, "Going back to the previous track.")
        }

        if (lower.contains("volume up")) {
            systemHelper.adjustVolume(AudioManager.ADJUST_RAISE)
            return SkillResult(true, "Turned media volume up.")
        }

        if (lower.contains("volume down")) {
            systemHelper.adjustVolume(AudioManager.ADJUST_LOWER)
            return SkillResult(true, "Turned media volume down.")
        }

        playOnAppRegex.find(rawText.trim())?.let { match ->
            val query = match.groupValues[1].trim()
            val service = match.groupValues[2].lowercase()
            val pkg = if (service.contains("spotify")) "com.spotify.music" else "com.google.android.apps.youtube.music"
            val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra(SearchManager.QUERY, query)
                if (systemHelper.isPackageInstalled(pkg)) {
                    setPackage(pkg)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { this.context.startActivity(intent); true }.getOrElse {
                val url = if (service.contains("spotify")) {
                    "https://open.spotify.com/search/${Uri.encode(query)}"
                } else {
                    "https://music.youtube.com/search?q=${Uri.encode(query)}"
                }
                systemHelper.openUrl(url)
            }
            return SkillResult(
                success = ok,
                spokenText = if (ok) "Playing $query on $service." else "Could not open $service."
            )
        }

        playGenericRegex.find(rawText.trim())?.let { match ->
            val query = match.groupValues[1].trim()
            val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { this.context.startActivity(intent); true }.getOrDefault(false)
            return SkillResult(
                success = ok,
                spokenText = if (ok) "Searching your media player for $query." else "No compatible media app found to play $query."
            )
        }

        return SkillResult(false, "Tell me what music you want to play or control.")
    }
}
