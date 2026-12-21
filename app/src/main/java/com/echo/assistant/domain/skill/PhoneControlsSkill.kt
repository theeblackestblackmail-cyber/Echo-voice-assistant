package com.echo.assistant.domain.skill

import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import com.echo.assistant.data.device.DeviceSystemHelper
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.model.SkillResult
import com.echo.assistant.domain.model.UndoAction
import javax.inject.Inject

class PhoneControlsSkill @Inject constructor(
    private val systemHelper: DeviceSystemHelper
) : EchoSkill {

    override val id = "phone_controls"
    override val name = "Phone Controls & Device Info"
    override val category = SkillCategory.PHONE_CONTROLS
    override val priority = 83
    override val examples = listOf(
        "Turn on flashlight",
        "Turn off flashlight",
        "Open Wi-Fi panel",
        "Open Bluetooth settings",
        "Turn on Do Not Disturb",
        "Set brightness to 50%",
        "Put phone on vibrate",
        "Open Spotify",
        "Take a screenshot",
        "Lock the phone",
        "How much battery do I have?",
        "How much storage is left?",
        "What's my phone model?"
    )

    override fun canHandle(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.contains("flashlight") ||
            lower.contains("torch") ||
            lower.contains("wi-fi") || lower.contains("wifi") ||
            lower.contains("bluetooth") ||
            lower.contains("airplane mode") ||
            lower.contains("do not disturb") ||
            lower.contains("brightness") ||
            lower.contains("silent") || lower.contains("vibrate") || lower.contains("ring mode") ||
            lower.contains("rotation") || lower.contains("auto rotate") ||
            lower.contains("dark mode") ||
            lower.startsWith("open ") ||
            lower.contains("screenshot") ||
            lower.contains("lock the phone") || lower.contains("lock screen") ||
            lower.contains("battery") ||
            lower.contains("storage") ||
            lower.contains("phone model") || lower.contains("android version") ||
            lower.contains("power saving") ||
            lower.contains("restart phone") || lower.contains("reboot")
    }

    override suspend fun execute(context: SkillContext, rawText: String): SkillResult {
        val lower = rawText.lowercase().trim()

        // Flashlight
        if (lower.contains("flashlight") || lower.contains("torch")) {
            val prev = systemHelper.isFlashlightOn()
            val target = when {
                lower.contains("off") -> false
                lower.contains("on") -> true
                else -> !prev
            }
            val res = systemHelper.setFlashlight(target)
            return res.fold(
                onSuccess = {
                    SkillResult(
                        success = true,
                        spokenText = if (target) "Flashlight turned on." else "Flashlight turned off.",
                        undoAction = UndoAction.RevertFlashlight(prev)
                    )
                },
                onFailure = { err ->
                    SkillResult(false, "Couldn't toggle flashlight: ${err.message}")
                }
            )
        }

        // Settings panels (Android restricts direct Wi-Fi/BT/Airplane/Power-saving switches for apps targeting SDK 29+)
        if (lower.contains("wi-fi") || lower.contains("wifi")) {
            val action = if (lower.contains("setting") || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                Settings.ACTION_WIFI_SETTINGS
            } else {
                Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            }
            systemHelper.openSettingsPanel(action)
            return SkillResult(true, "Android reserves direct Wi-Fi toggles for the system, so I opened the Wi-Fi panel.")
        }
        if (lower.contains("bluetooth")) {
            systemHelper.openSettingsPanel(Settings.ACTION_BLUETOOTH_SETTINGS)
            return SkillResult(true, "Opened Bluetooth settings.")
        }
        if (lower.contains("airplane mode")) {
            systemHelper.openSettingsPanel(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            return SkillResult(true, "Android blocks apps from toggling Airplane Mode automatically, so I opened Airplane Mode settings.")
        }
        if (lower.contains("power saving")) {
            systemHelper.openSettingsPanel(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            return SkillResult(true, "Android only lets system apps enable Battery Saver directly, so I opened Battery Saver settings.")
        }
        if (lower.contains("restart phone") || lower.contains("reboot")) {
            return SkillResult(
                success = false,
                spokenText = "Standard Android apps cannot reboot or power off the device without root permissions. Use your side power button menu."
            )
        }
        if (lower.contains("dark mode")) {
            systemHelper.openSettingsPanel(Settings.ACTION_DISPLAY_SETTINGS)
            return SkillResult(true, "Opened Display settings so you can switch system dark mode, or change Echo's theme inside Echo Settings.")
        }

        // Do Not Disturb
        if (lower.contains("do not disturb")) {
            val enable = !lower.contains("off") && !lower.contains("disable")
            val res = systemHelper.setDoNotDisturb(enable)
            return res.fold(
                onSuccess = {
                    SkillResult(true, if (enable) "Do Not Disturb is now on." else "Do Not Disturb turned off.")
                },
                onFailure = {
                    systemHelper.openSettingsPanel(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    SkillResult(false, "Grant Echo Do Not Disturb access on the screen I just opened.")
                }
            )
        }

        // Ringer mode
        if (lower.contains("vibrate") || lower.contains("silent") || lower.contains("ring mode")) {
            val targetMode = when {
                lower.contains("vibrate") -> AudioManager.RINGER_MODE_VIBRATE
                lower.contains("silent") -> AudioManager.RINGER_MODE_SILENT
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            val res = systemHelper.setRingerMode(targetMode)
            return res.fold(
                onSuccess = { prev ->
                    val label = when (targetMode) {
                        AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                        AudioManager.RINGER_MODE_SILENT -> "silent"
                        else -> "normal ring"
                    }
                    SkillResult(true, "Phone set to $label mode.", undoAction = UndoAction.RevertRingerMode(prev))
                },
                onFailure = {
                    systemHelper.openSettingsPanel(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    SkillResult(false, "Grant Do Not Disturb access so Echo can switch ringer modes.")
                }
            )
        }

        // Brightness
        if (lower.contains("brightness")) {
            val pct = Regex("""(\d+)""").find(lower)?.groupValues?.get(1)?.toIntOrNull()
                ?: if (lower.contains("up") || lower.contains("max")) 85 else 35
            val res = systemHelper.setBrightness(pct)
            return res.fold(
                onSuccess = { SkillResult(true, "Screen brightness set to $pct%.") },
                onFailure = { err -> SkillResult(false, err.message ?: "Opened Write Settings permission.") }
            )
        }

        // Screen rotation
        if (lower.contains("rotation") || lower.contains("auto rotate")) {
            val enable = !lower.contains("off") && !lower.contains("lock")
            val res = systemHelper.toggleAutoRotate(enable)
            return res.fold(
                onSuccess = { SkillResult(true, if (enable) "Auto-rotate enabled." else "Auto-rotate locked.") },
                onFailure = { err -> SkillResult(false, err.message ?: "Opened Write Settings permission.") }
            )
        }

        // Screenshot & Lock screen (Accessibility Service)
        if (lower.contains("screenshot")) {
            if (!systemHelper.isAccessibilityEnabled()) {
                systemHelper.openSettingsPanel(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                return SkillResult(
                    success = false,
                    spokenText = "Enable Echo Screen & Lock Controls in Accessibility settings so Echo can capture screenshots."
                )
            }
            val ok = systemHelper.takeScreenshot()
            return SkillResult(ok, if (ok) "Screenshot captured." else "Could not capture screenshot.")
        }

        if (lower.contains("lock the phone") || lower.contains("lock screen")) {
            if (!systemHelper.isAccessibilityEnabled()) {
                systemHelper.openSettingsPanel(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                return SkillResult(
                    success = false,
                    spokenText = "Enable Echo Screen & Lock Controls in Accessibility settings to lock the screen by voice."
                )
            }
            val ok = systemHelper.lockScreen()
            return SkillResult(ok, if (ok) "Locking your screen." else "Could not lock screen.")
        }

        // Device telemetry
        if (lower.contains("battery")) {
            val (pct, charging) = systemHelper.getBatteryInfo()
            val status = if (charging) "and charging" else "on battery"
            return SkillResult(
                success = true,
                spokenText = "Battery is at $pct% $status.",
                richCard = RichCard.DeviceStatusCard(
                    title = "Battery",
                    metrics = listOf("Charge level" to "$pct%", "Power state" to if (charging) "Charging" else "Discharging")
                )
            )
        }
        if (lower.contains("storage")) {
            val (avail, total) = systemHelper.getStorageInfoGb()
            return SkillResult(
                success = true,
                spokenText = "You have ${"%.1f".format(avail)} gigabytes available out of ${"%.1f".format(total)} gigabytes.",
                richCard = RichCard.DeviceStatusCard(
                    title = "Internal Storage",
                    metrics = listOf("Free" to "${"%.1f".format(avail)} GB", "Total" to "${"%.1f".format(total)} GB")
                )
            )
        }
        if (lower.contains("phone model") || lower.contains("android version")) {
            val (model, ver, sdk) = systemHelper.getDeviceModelAndOs()
            return SkillResult(
                success = true,
                spokenText = "You're using a $model running Android $ver.",
                richCard = RichCard.DeviceStatusCard(
                    title = "Device Info",
                    metrics = listOf("Model" to model, "Android" to "$ver (API $sdk)")
                )
            )
        }

        // Open Settings or any installed app
        if (lower == "open settings") {
            systemHelper.openSettingsPanel(Settings.ACTION_SETTINGS)
            return SkillResult(true, "Opening Settings.")
        }
        if (lower.startsWith("open ")) {
            val rawAfterOpen = rawText.replaceFirst(Regex("""^open\s+""", RegexOption.IGNORE_CASE), "").trim()
            val compoundSplit = rawAfterOpen.split(Regex("""\s+(?:and|then|,)\s+""", RegexOption.IGNORE_CASE), limit = 2)
            val appQuery = compoundSplit.first().trim()
            val followUpAction = compoundSplit.getOrNull(1)?.trim().orEmpty()
            val launched = systemHelper.launchAppByName(appQuery)
            return if (launched != null) {
                if (followUpAction.isNotBlank()) {
                    SkillResult(
                        success = true,
                        spokenText = "Opening ${launched.label}. For privacy and Android security, I can't read or tap screens inside ${launched.label} automatically, so you can take it from here."
                    )
                } else {
                    SkillResult(true, "Opening ${launched.label}.")
                }
            } else {
                SkillResult(false, "I couldn't find an installed app named $appQuery.")
            }
        }

        return SkillResult(false, "Ask me to toggle flashlight, check battery, or open an app.")
    }
}
