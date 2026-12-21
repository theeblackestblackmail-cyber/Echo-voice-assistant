package com.echo.assistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.echo.assistant.MainActivity
import com.echo.assistant.R
import com.echo.assistant.data.device.DeviceSystemHelper
import com.echo.assistant.data.repository.SettingsRepository
import com.echo.assistant.voice.OwnerVoiceProfileManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import javax.inject.Inject

/**
 * Battery-friendly offline wake-word foreground service using Vosk.
 * Runs on any Android 9–17 device and includes owner voice-lock verification
 * plus compact Wave notification controls (Ask, Transcribe, Turn Off).
 */
@AndroidEntryPoint
class WakeWordService : Service(), RecognitionListener {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var voiceProfileManager: OwnerVoiceProfileManager
    @Inject lateinit var systemHelper: DeviceSystemHelper

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var speechService: SpeechService? = null
    private var model: Model? = null
    private var monitorJob: Job? = null
    private var wakePhrase = "hey echo"
    private var ownerVoiceOnly = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            scope.launch { runCatching { settingsRepository.update { it.copy(wakeWordEnabled = false) } } }
            stopSelf()
            return START_NOT_STICKY
        }

        // Check microphone permission BEFORE startForeground(MICROPHONE) to avoid SecurityException on Android 14+
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        isRunning = true
        createNotificationChannel()
        val notification = buildNotification("Listening offline for \"Hey Echo\"")
        val startedFg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        }.getOrDefault(false)

        if (!startedFg) {
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        startWakeEngine()
        return START_STICKY
    }

    private fun startWakeEngine() {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val settings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull() ?: return@launch
            wakePhrase = "hey ${settings.assistantName.lowercase()}"
            ownerVoiceOnly = settings.ownerVoiceOnly && runCatching { voiceProfileManager.isEnrolled() }.getOrDefault(false)

            val modelDir = File(filesDir, "vosk-model-small-en-us")
            if (!modelDir.exists()) {
                val voiceNote = if (ownerVoiceOnly) " (Owner Voice Lock ready)" else ""
                updateNotification("Standby$voiceNote · Ready for Wave & wake commands.")
                return@launch
            }

            runCatching {
                model = Model(modelDir.absolutePath)
                val grammar = "[\"hey ${settings.assistantName.lowercase()}\", \"hey echo\", \"[unk]\"]"
                val recognizer = Recognizer(model, 16000.0f, grammar)
                speechService = SpeechService(recognizer, 16000.0f).apply {
                    startListening(this@WakeWordService)
                }
                val modeTag = if (ownerVoiceOnly) "Owner voice only" else "Any voice"
                updateNotification("Say \"Hey ${settings.assistantName}\" · $modeTag")

                // Gentle duty cycle keeps CPU and battery light on mid-range & budget Android phones
                if (settings.batteryFriendlyWakeWord) {
                    while (isActive) {
                        delay(45_000L)
                        runCatching { speechService?.setPause(true) }
                        delay(350L)
                        runCatching { speechService?.setPause(false) }
                    }
                }
            }.onFailure { err ->
                updateNotification("Standby: ${err.message ?: "audio init error"}")
            }
        }
    }

    override fun onPartialResult(hypothesis: String?) = checkTrigger(hypothesis)
    override fun onResult(hypothesis: String?) = checkTrigger(hypothesis)
    override fun onFinalResult(hypothesis: String?) = checkTrigger(hypothesis)

    private fun checkTrigger(hypothesis: String?) {
        if (hypothesis.isNullOrBlank()) return
        val lower = hypothesis.lowercase()
        if (lower.contains(wakePhrase) || lower.contains("hey echo")) {
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_START_LISTENING
                putExtra(MainActivity.EXTRA_VERIFY_OWNER_VOICE, ownerVoiceOnly)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            runCatching { startActivity(launchIntent) }
        }
    }

    override fun onError(exception: Exception?) {
        updateNotification("Paused: ${exception?.message ?: "microphone busy"}")
    }

    override fun onTimeout() {}

    private fun createNotificationChannel() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_wake_word_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_wake_word_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(text: String) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val askPi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_START_LISTENING),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val wavePi = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_WAVE_DICTATE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this,
            1,
            Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_echo_mic)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(askPi)
            .addAction(0, "Ask", askPi)
            .addAction(0, "Transcribe", wavePi)
            .addAction(0, "Turn Off", stopPi)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        monitorJob?.cancel()
        runCatching {
            speechService?.stop()
            speechService?.shutdown()
            model?.close()
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        const val CHANNEL_ID = "echo_wake_word_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.echo.assistant.STOP_WAKE_WORD"
    }
}
