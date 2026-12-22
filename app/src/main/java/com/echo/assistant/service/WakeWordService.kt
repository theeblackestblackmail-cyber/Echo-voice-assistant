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
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.echo.assistant.MainActivity
import com.echo.assistant.R
import com.echo.assistant.data.device.DeviceSystemHelper
import com.echo.assistant.data.repository.SettingsRepository
import com.echo.assistant.voice.OwnerVoiceProfileManager
import com.echo.assistant.voice.WakeWordModelManager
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
 * Runs on any Android 9–17 device and includes owner voice-lock verification,
 * mic contention coordination with MainActivity, heads-up wake alert fallback,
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
    @Volatile private var pausedForForegroundMic = false
    @Volatile private var explicitForegroundHold = false
    @Volatile private var lastTriggerAtMillis = 0L
    private var autoResumeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                scope.launch { runCatching { settingsRepository.update { it.copy(wakeWordEnabled = false) } } }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_MIC -> {
                if (!isRunning) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                autoResumeJob?.cancel()
                explicitForegroundHold = true
                pausedForForegroundMic = true
                runCatching { speechService?.setPause(true) }
                return START_STICKY
            }
            ACTION_RESUME_MIC -> {
                if (!isRunning) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                autoResumeJob?.cancel()
                explicitForegroundHold = false
                pausedForForegroundMic = false
                runCatching { speechService?.setPause(false) }
                return START_STICKY
            }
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
        createNotificationChannels()
        val notification = buildNotification("Starting offline wake-word engine…")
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

    private fun releaseEngine() {
        runCatching {
            speechService?.stop()
            speechService?.shutdown()
            model?.close()
        }
        speechService = null
        model = null
    }

    private fun startWakeEngine() {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            releaseEngine()

            val settings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull() ?: return@launch
            val assistantName = settings.assistantName.trim().ifBlank { "Echo" }
            wakePhrase = "hey ${assistantName.lowercase()}"
            ownerVoiceOnly = settings.ownerVoiceOnly && runCatching { voiceProfileManager.isEnrolled() }.getOrDefault(false)

            val modelDir = File(filesDir, WakeWordModelManager.MODEL_DIR_NAME)
            if (!WakeWordModelManager.isInstalledIn(filesDir)) {
                updateNotification("Wake model not downloaded · Open Settings → Background & Wave")
                return@launch
            }

            runCatching {
                val loadedModel = Model(modelDir.absolutePath)
                model = loadedModel
                val grammarEntries = linkedSetOf(wakePhrase, "hey echo", "[unk]")
                val grammar = grammarEntries.joinToString(prefix = "[", postfix = "]") { entry ->
                    val safe = entry.replace("\"", "")
                    "\"$safe\""
                }
                val recognizer = Recognizer(loadedModel, 16000.0f, grammar)
                val service = SpeechService(recognizer, 16000.0f)
                speechService = service
                service.startListening(this@WakeWordService)
                if (pausedForForegroundMic) {
                    service.setPause(true)
                }

                val modeTag = if (ownerVoiceOnly) "Owner voice only" else "Any voice"
                updateNotification("Listening for \"Hey $assistantName\" · $modeTag")

                // Gentle duty cycle keeps CPU and battery light on mid-range & budget Android phones
                if (settings.batteryFriendlyWakeWord) {
                    while (isActive) {
                        delay(45_000L)
                        if (!pausedForForegroundMic) {
                            runCatching { speechService?.setPause(true) }
                            delay(350L)
                            if (!pausedForForegroundMic) {
                                runCatching { speechService?.setPause(false) }
                            }
                        }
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
        if (pausedForForegroundMic || hypothesis.isNullOrBlank()) return
        val lower = hypothesis.lowercase()
        if (!lower.contains(wakePhrase) && !lower.contains("hey echo")) return

        val now = System.currentTimeMillis()
        if (now - lastTriggerAtMillis < TRIGGER_COOLDOWN_MS) return
        lastTriggerAtMillis = now

        // Temporarily yield microphone so MainActivity's SpeechRecognizer can record cleanly
        pausedForForegroundMic = true
        runCatching { speechService?.setPause(true) }
        autoResumeJob?.cancel()
        autoResumeJob = scope.launch {
            delay(15_000L)
            if (!explicitForegroundHold && pausedForForegroundMic) {
                pausedForForegroundMic = false
                runCatching { speechService?.setPause(false) }
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_START_LISTENING
            putExtra(MainActivity.EXTRA_VERIFY_OWNER_VOICE, ownerVoiceOnly)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        val canOverlay = Settings.canDrawOverlays(this)
        val launchedDirectly = if (canOverlay) {
            runCatching {
                startActivity(launchIntent)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        if (!launchedDirectly) {
            postWakeAlertNotification(launchIntent)
        }
    }

    private fun postWakeAlertNotification(launchIntent: Intent) {
        runCatching {
            val askPi = PendingIntent.getActivity(
                this,
                10,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alert = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_echo_mic)
                .setContentTitle("Echo heard you")
                .setContentText("Tap to speak your command.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setAutoCancel(true)
                .setTimeoutAfter(12_000L)
                .setContentIntent(askPi)
                .setFullScreenIntent(askPi, true)
                .build()
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(ALERT_NOTIFICATION_ID, alert)
        }
    }

    override fun onError(exception: Exception?) {
        updateNotification("Paused: ${exception?.message ?: "microphone busy"}")
    }

    override fun onTimeout() {}

    private fun createNotificationChannels() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ongoingChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_wake_word_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_wake_word_desc)
                setShowBadge(false)
            }
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Wake Word Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when \"Hey Echo\" wakes the assistant while Echo is in the background."
                setShowBadge(false)
            }
            nm.createNotificationChannel(ongoingChannel)
            nm.createNotificationChannel(alertChannel)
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
        autoResumeJob?.cancel()
        monitorJob?.cancel()
        releaseEngine()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        const val CHANNEL_ID = "echo_wake_word_channel"
        const val ALERT_CHANNEL_ID = "echo_wake_alerts_channel"
        const val NOTIFICATION_ID = 1001
        const val ALERT_NOTIFICATION_ID = 1002
        const val ACTION_STOP = "com.echo.assistant.STOP_WAKE_WORD"
        const val ACTION_PAUSE_MIC = "com.echo.assistant.PAUSE_WAKE_MIC"
        const val ACTION_RESUME_MIC = "com.echo.assistant.RESUME_WAKE_MIC"
        const val ACTION_RELOAD_MODEL = "com.echo.assistant.RELOAD_WAKE_MODEL"
        private const val TRIGGER_COOLDOWN_MS = 3_000L

        fun setPausedForForegroundMic(context: Context, paused: Boolean) {
            if (!isRunning) return
            runCatching {
                val intent = Intent(context, WakeWordService::class.java).apply {
                    action = if (paused) ACTION_PAUSE_MIC else ACTION_RESUME_MIC
                }
                context.startService(intent)
            }
        }

        fun reloadModel(context: Context) {
            if (!isRunning) return
            runCatching {
                val intent = Intent(context, WakeWordService::class.java).apply {
                    action = ACTION_RELOAD_MODEL
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
