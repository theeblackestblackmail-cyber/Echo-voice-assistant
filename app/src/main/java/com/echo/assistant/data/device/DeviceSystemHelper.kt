package com.echo.assistant.data.device

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.view.KeyEvent
import com.echo.assistant.domain.model.AppLaunchTarget
import com.echo.assistant.domain.model.FuzzyMatcher
import com.echo.assistant.service.EchoAccessibilityService
import com.echo.assistant.service.EchoMediaNotificationListenerService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceSystemHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private var flashlightOn = false

    fun isFlashlightOn(): Boolean = flashlightOn

    fun setFlashlight(enable: Boolean): Result<Boolean> = runCatching {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val camId = cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: error("No camera flash found on this device.")
        cameraManager.setTorchMode(camId, enable)
        flashlightOn = enable
        enable
    }

    fun getRingerMode(): Int {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.ringerMode
    }

    fun setRingerMode(mode: Int): Result<Int> = runCatching {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            error("Do Not Disturb access is required to change ringer mode to silent/vibrate.")
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val prev = am.ringerMode
        am.ringerMode = mode
        prev
    }

    fun setDoNotDisturb(enable: Boolean): Result<Boolean> = runCatching {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            error("Grant Notification Policy access so Echo can toggle Do Not Disturb.")
        }
        nm.setInterruptionFilter(
            if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        enable
    }

    fun adjustVolume(direction: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
    }

    fun setBrightness(percent: Int): Result<Boolean> = runCatching {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            error("Modify system settings permission is needed; opened the permission screen.")
        }
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        val value = (percent.coerceIn(5, 100) * 255) / 100
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
        true
    }

    fun toggleAutoRotate(enable: Boolean): Result<Boolean> = runCatching {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            error("Modify system settings permission is needed; opened the permission screen.")
        }
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            if (enable) 1 else 0
        )
        enable
    }

    fun openSettingsPanel(panelAction: String): Boolean {
        val intent = Intent(panelAction).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun dispatchMediaAction(keyCode: Int): Boolean {
        val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val listenerComp = ComponentName(context, EchoMediaNotificationListenerService::class.java)
        val controllers = runCatching { msm.getActiveSessions(listenerComp) }.getOrDefault(emptyList())
        val active = controllers.firstOrNull()
        if (active != null) {
            val controls = active.transportControls
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> controls.skipToNext()
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> controls.skipToPrevious()
                KeyEvent.KEYCODE_MEDIA_PAUSE -> controls.pause()
                KeyEvent.KEYCODE_MEDIA_PLAY -> controls.play()
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    val state = active.playbackState?.state
                    if (state == android.media.session.PlaybackState.STATE_PLAYING) controls.pause()
                    else controls.play()
                }
            }
            return true
        }
        // Fallback via AudioManager
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return true
    }

    fun getInstalledLaunchableApps(): List<AppLaunchTarget> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolveInfos.map { info ->
            AppLaunchTarget(
                label = info.loadLabel(pm).toString(),
                packageName = info.activityInfo.packageName
            )
        }.distinctBy { it.packageName }
    }

    fun launchAppByName(appName: String): AppLaunchTarget? {
        val apps = getInstalledLaunchableApps()
        val match = FuzzyMatcher.bestMatch(appName, apps, threshold = 0.55) { it.label } ?: return null
        val launchIntent = context.packageManager.getLaunchIntentForPackage(match.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return null
        context.startActivity(launchIntent)
        return match
    }

    fun isPackageInstalled(packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun takeScreenshot(): Boolean = EchoAccessibilityService.requestScreenshot()
    fun lockScreen(): Boolean = EchoAccessibilityService.requestLockScreen()
    fun isAccessibilityEnabled(): Boolean = EchoAccessibilityService.isRunning

    fun getBatteryInfo(): Pair<Int, Boolean> {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        return pct to (plugged > 0)
    }

    fun getStorageInfoGb(): Pair<Double, Double> {
        val stat = StatFs(Environment.getDataDirectory().path)
        val avail = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
        val total = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)
        return avail to total
    }

    fun getDeviceModelAndOs(): Triple<String, String, Int> {
        val model = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        val androidVer = Build.VERSION.RELEASE ?: "Unknown"
        val sdk = Build.VERSION.SDK_INT
        return Triple(model, androidVer, sdk)
    }

    fun openUrl(url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
