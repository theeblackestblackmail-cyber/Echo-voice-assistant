package com.echo.assistant.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.echo.assistant.data.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Quick Settings Tile acting as a real ON/OFF switch for Echo's background service
 * (works like Wi-Fi or Bluetooth in the phone's quick panel on any Android device).
 */
@AndroidEntryPoint
class EchoQuickSettingsTileService : TileService() {

    @Inject lateinit var settingsRepository: SettingsRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            val enabled = runCatching { settingsRepository.settingsFlow.first().wakeWordEnabled }
                .getOrDefault(WakeWordService.isRunning)
            val active = enabled || WakeWordService.isRunning
            qsTile?.apply {
                state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                label = if (active) "Echo On" else "Echo Off"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    subtitle = if (active) "Listening" else "Paused"
                }
                updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val currentlyActive = WakeWordService.isRunning ||
                runCatching { settingsRepository.settingsFlow.first().wakeWordEnabled }.getOrDefault(false)
            val nextEnabled = !currentlyActive
            val hasMic = ContextCompat.checkSelfPermission(
                this@EchoQuickSettingsTileService,
                android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

            val effectiveActive = if (nextEnabled && hasMic) {
                runCatching {
                    val svcIntent = Intent(this@EchoQuickSettingsTileService, WakeWordService::class.java)
                    ContextCompat.startForegroundService(this@EchoQuickSettingsTileService, svcIntent)
                    true
                }.getOrDefault(false)
            } else {
                runCatching {
                    stopService(Intent(this@EchoQuickSettingsTileService, WakeWordService::class.java))
                }
                false
            }

            runCatching { settingsRepository.update { it.copy(wakeWordEnabled = effectiveActive) } }

            runCatching {
                qsTile?.apply {
                    state = if (effectiveActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    label = if (effectiveActive) "Echo On" else "Echo Off"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        subtitle = when {
                            effectiveActive -> "Listening"
                            nextEnabled && !hasMic -> "Grant mic"
                            else -> "Paused"
                        }
                    }
                    updateTile()
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

class EchoMediaNotificationListenerService : NotificationListenerService()

class EchoAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Echo never reads screen content; used solely for optional screenshot/lock actions.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: EchoAccessibilityService? = null

        val isRunning: Boolean get() = instance != null

        fun requestScreenshot(): Boolean {
            val svc = instance ?: return false
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                svc.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            } else {
                false
            }
        }

        fun requestLockScreen(): Boolean {
            val svc = instance ?: return false
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                svc.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            } else {
                false
            }
        }
    }
}
