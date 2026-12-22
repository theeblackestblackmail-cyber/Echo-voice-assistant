package com.echo.assistant.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.echo.assistant.data.repository.ThemePreference
import com.echo.assistant.service.EchoAccessibilityService
import com.echo.assistant.ui.EchoUiState
import com.echo.assistant.ui.EchoViewModel
import com.echo.assistant.ui.components.AccentColorWheel
import com.echo.assistant.ui.theme.parseHexColor
import com.echo.assistant.voice.WakeWordModelState
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    state: EchoUiState,
    viewModel: EchoViewModel,
    onFinished: (firstCommand: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var isRecording by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Tap below and say \"Hey ${state.settings.assistantName}\" 3 times.") }
    val samples = remember { mutableStateListOf<FloatArray>() }

    val startSampleCapture: () -> Unit = {
        if (!isRecording) {
            isRecording = true
            statusMessage = "Listening… say \"Hey ${state.settings.assistantName}\""
            scope.launch {
                val res = viewModel.recordVoiceSample()
                res.onSuccess { sig ->
                    samples.add(sig)
                    if (samples.size >= 3) {
                        viewModel.saveVoiceProfile(samples.toList())
                        statusMessage = "Owner voice locked. Only your voice will wake ${state.settings.assistantName}."
                    } else {
                        statusMessage = "Captured ${samples.size} of 3. Tap again and repeat."
                    }
                }.onFailure { err ->
                    statusMessage = err.message ?: "Could not access microphone. You can try again."
                }
                isRecording = false
            }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startSampleCapture()
        else statusMessage = "Microphone permission is needed to train your voice."
    }

    val onboardingWakeMicLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.setWakeWordEnabled(true)
    }

    val keyPermissions = remember {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        step = 2
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 16.dp)
        ) {
            Text(
                text = "Step ${step + 1} of 3",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary
            )
            Spacer(Modifier.height(12.dp))
            when (step) {
                0 -> {
                    Text(
                        "Train Echo to recognize your voice",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Echo runs locally on any Android phone. Enroll 3 short samples so hands-free commands respond only to you.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(22.dp))
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                repeat(3) { idx ->
                                    val done = idx < samples.size
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (done) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outline
                                            )
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    val hasMic = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasMic) startSampleCapture()
                                    else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                enabled = !isRecording && samples.size < 3
                            ) {
                                if (isRecording) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Recording…")
                                } else if (samples.size >= 3) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Voice Locked")
                                } else {
                                    Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Record Sample ${samples.size + 1}/3")
                                }
                            }
                        }
                    }
                }
                1 -> {
                    Text(
                        "Always ready on your phone",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Enable background wake-word listening so Echo starts automatically when your phone boots. You can toggle it ON or OFF anytime from Android's Quick Settings panel—just like Wi-Fi.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(18.dp))
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            ToggleRow(
                                title = "Start Automatically on Boot",
                                subtitle = "Launch background listening after restarting your phone.",
                                checked = state.settings.startOnBoot,
                                onCheckedChange = { v -> viewModel.updateSettings { it.copy(startOnBoot = v) } }
                            )
                            ToggleRow(
                                title = "Background Wake Word",
                                subtitle = "Listen offline for \"Hey ${state.settings.assistantName}\". Download the ~40 MB model in Settings → Background & Wave.",
                                checked = state.settings.wakeWordEnabled,
                                onCheckedChange = { enabled ->
                                    if (enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                        onboardingWakeMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        viewModel.setWakeWordEnabled(enabled)
                                    }
                                }
                            )
                            ToggleRow(
                                title = "Wave Floating Bar",
                                subtitle = "Compact floating bar with Ask, live Transcribe to Notes, and Song ID.",
                                checked = state.settings.nowBarEnabled,
                                onCheckedChange = { enabled ->
                                    if (enabled && !Settings.canDrawOverlays(context)) {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:${context.packageName}")
                                                )
                                            )
                                        }
                                    } else {
                                        viewModel.setNowBarEnabled(enabled)
                                    }
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { permLauncher.launch(keyPermissions) }) {
                        Text("Grant Key Permissions")
                    }
                }
                else -> {
                    Text(
                        "You're all set!",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Try shouting \"Hey ${state.settings.assistantName}, call Mom\" or tap a quick command below to test.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(20.dp))
                    listOf(
                        "Set a timer for 5 minutes",
                        "Open Spotify and play jazz",
                        "What's the weather today?"
                    ).forEach { cmd ->
                        OutlinedButton(
                            onClick = { onFinished(cmd) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Text(cmd)
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = { onFinished(null) }) {
                Text("Skip")
            }
            Button(onClick = {
                if (step < 2) step++ else onFinished(null)
            }) {
                Text(if (step < 2) "Next" else "Start Using Echo")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: EchoUiState,
    viewModel: EchoViewModel,
    bottomClearance: Dp = 96.dp,
    onOpenPrivacy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    var enrolling by remember { mutableStateOf(false) }
    var enrollStatus by remember { mutableStateOf<String?>(null) }

    val permissionItems = remember {
        buildList {
            add("Microphone" to Manifest.permission.RECORD_AUDIO)
            add("Contacts" to Manifest.permission.READ_CONTACTS)
            add("Phone Calls" to Manifest.permission.CALL_PHONE)
            add("Send SMS" to Manifest.permission.SEND_SMS)
            add("Location" to Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add("Notifications" to Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val wakeMicLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setWakeWordEnabled(true)
        }
    }

    val isDarkMode = settings.themePreference == ThemePreference.DARK

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wheelSize = if (maxWidth < 360.dp) 156.dp else 188.dp

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        // Appearance: Dark / Light toggle + Colour Wheel
        item {
            SettingsCard("Appearance & Accent Colour") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isDarkMode) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                if (isDarkMode) "Dark Mode" else "Light Mode",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "Switch the interface theme anytime.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = isDarkMode,
                        onCheckedChange = { dark ->
                            viewModel.updateSettings {
                                it.copy(themePreference = if (dark) ThemePreference.DARK else ThemePreference.LIGHT)
                            }
                        }
                    )
                }

                Spacer(Modifier.height(14.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AccentColorWheel(
                        selectedHex = settings.accentColorHex,
                        onColorSelected = { hex ->
                            viewModel.updateSettings { it.copy(accentColorHex = hex) }
                        },
                        size = wheelSize
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(settings.accentColorHex))
                        )
                        Text(
                            text = settings.accentColorHex.uppercase(),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        // Voice Lock (Owner Only)
        item {
            SettingsCard("Owner Voice Lock") {
                ToggleRow(
                    title = "Respond Only to My Voice",
                    subtitle = if (settings.ownerVoiceEnrolled)
                        "Your voiceprint is saved on this device."
                    else
                        "Enroll your voice so others can't trigger commands.",
                    checked = settings.ownerVoiceOnly,
                    onCheckedChange = { v -> viewModel.updateSettings { it.copy(ownerVoiceOnly = v) } }
                )
                Spacer(Modifier.height(8.dp))
                enrollStatus?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.height(6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !enrolling,
                        onClick = {
                            enrolling = true
                            enrollStatus = "Recording sample… say \"Hey ${settings.assistantName}\""
                            scope.launch {
                                val res = viewModel.recordVoiceSample()
                                res.onSuccess { sig ->
                                    viewModel.saveVoiceProfile(listOf(sig))
                                    enrollStatus = "Owner voiceprint updated."
                                }.onFailure { err ->
                                    enrollStatus = err.message ?: "Could not record sample."
                                }
                                enrolling = false
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (enrolling) "Recording…" else if (settings.ownerVoiceEnrolled) "Re-enroll Voice" else "Enroll Voice")
                    }
                    if (settings.ownerVoiceEnrolled) {
                        OutlinedButton(onClick = {
                            viewModel.clearVoiceProfile()
                            enrollStatus = "Voiceprint cleared."
                        }) {
                            Text("Clear")
                        }
                    }
                }
            }
        }

        // Background Listening, Boot & Wave
        item {
            SettingsCard("Background & Wave") {
                ToggleRow(
                    title = "Start Automatically on Boot",
                    subtitle = "Starts background wake-word listening after phone restarts.",
                    checked = settings.startOnBoot,
                    onCheckedChange = { v -> viewModel.updateSettings { it.copy(startOnBoot = v) } }
                )
                ToggleRow(
                    title = "Offline \"Hey ${settings.assistantName}\" Wake Word",
                    subtitle = "Toggle ON/OFF anytime from the Quick Settings panel.",
                    checked = settings.wakeWordEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            wakeMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            viewModel.setWakeWordEnabled(enabled)
                        }
                    }
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                )

                Text(
                    "Offline Wake-Word Model",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))

                when (val modelState = state.wakeWordModelState) {
                    is WakeWordModelState.NotDownloaded -> {
                        Text(
                            "Download the ~40 MB English model (Apache 2.0) once so \"Hey ${settings.assistantName}\" works completely offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { viewModel.downloadWakeWordModel() }) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Download Model (~40 MB)")
                        }
                    }
                    is WakeWordModelState.Downloading -> {
                        Text(
                            "Downloading… ${modelState.progressPercent}% (${"%.1f".format(modelState.downloadedMb)} / ${"%.1f".format(modelState.totalMb)} MB)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { modelState.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { viewModel.cancelWakeWordModelDownload() }) {
                            Text("Cancel")
                        }
                    }
                    is WakeWordModelState.Extracting -> {
                        Text(
                            "Extracting and verifying model…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    is WakeWordModelState.Ready -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Ready offline (${"%.1f".format(modelState.sizeMb)} MB)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(onClick = { viewModel.deleteWakeWordModel() }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Delete")
                            }
                        }
                    }
                    is WakeWordModelState.Error -> {
                        Text(
                            modelState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { viewModel.downloadWakeWordModel() }) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Retry Download")
                        }
                    }
                }

                if (settings.wakeWordEnabled) {
                    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                    val ignoringBattery = pm.isIgnoringBatteryOptimizations(context.packageName)
                    val canOverlay = Settings.canDrawOverlays(context)
                    if (!hasMic || !ignoringBattery || !canOverlay) {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Wake-Word Checklist",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        if (!hasMic) {
                            WakeChecklistRow(
                                label = "Microphone permission needed",
                                actionLabel = "Grant",
                                onClick = { wakeMicLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                            )
                        }
                        if (!ignoringBattery) {
                            WakeChecklistRow(
                                label = "Allow unrestricted battery usage",
                                actionLabel = "Configure",
                                onClick = {
                                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    runCatching { context.startActivity(intent) }
                                }
                            )
                        }
                        if (!canOverlay) {
                            WakeChecklistRow(
                                label = "Display over other apps (for instant screen wake)",
                                actionLabel = "Allow",
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    runCatching { context.startActivity(intent) }
                                }
                            )
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                )

                ToggleRow(
                    title = "Battery-Friendly Duty Cycle",
                    subtitle = "Optimizes CPU wakeups on mid-range & budget Android phones.",
                    checked = settings.batteryFriendlyWakeWord,
                    onCheckedChange = { v -> viewModel.updateSettings { it.copy(batteryFriendlyWakeWord = v) } }
                )
                ToggleRow(
                    title = "Wave Floating Bar",
                    subtitle = "Compact floating bar with Ask, live Transcribe to Notes, and Song ID.",
                    checked = settings.nowBarEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !Settings.canDrawOverlays(context)) {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }
                        } else {
                            viewModel.setNowBarEnabled(enabled)
                        }
                    }
                )
            }
        }

        // Identity
        item {
            SettingsCard("Assistant & Voice") {
                OutlinedTextField(
                    value = settings.assistantName,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(assistantName = v) } },
                    label = { Text("Assistant Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = settings.userName,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(userName = v) } },
                    label = { Text("Your Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text("Speech Rate: ${"%.2f".format(settings.ttsSpeed)}x", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.ttsSpeed,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(ttsSpeed = v) } },
                    valueRange = 0.6f..1.6f
                )
                ToggleRow(
                    title = "Auto-translate Commands to English",
                    subtitle = "Speak in Swahili, Spanish, French, Arabic, Hindi, or any supported language and Echo translates on-device before executing.",
                    checked = settings.autoTranslateCommands,
                    onCheckedChange = { v -> viewModel.updateSettings { it.copy(autoTranslateCommands = v) } }
                )
                Spacer(Modifier.height(6.dp))
                Text("Spoken Language", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    viewModel.supportedLanguages.forEach { lang ->
                        FilterChip(
                            selected = settings.languageTag == lang.tag,
                            onClick = { viewModel.updateSettings { it.copy(languageTag = lang.tag) } },
                            label = { Text(lang.label, maxLines = 1) }
                        )
                    }
                }
            }
        }

        // Optional Smart Mode
        item {
            SettingsCard("Optional Smart Mode (BYO Key)") {
                ToggleRow(
                    title = "Enable Smart Mode",
                    subtitle = "Send unmatched requests to your own Gemini or OpenAI-compatible key.",
                    checked = settings.smartModeEnabled,
                    onCheckedChange = { v -> viewModel.updateSettings { it.copy(smartModeEnabled = v) } }
                )
                if (settings.smartModeEnabled) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = settings.smartApiKey,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(smartApiKey = v) } },
                        label = { Text("API Key (stored locally)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = settings.smartApiEndpoint,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(smartApiEndpoint = v) } },
                        label = { Text("Endpoint URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = settings.smartModel,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(smartModel = v) } },
                        label = { Text("Model Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Permissions Checklist
        item {
            SettingsCard("Permissions") {
                permissionItems.forEach { (label, perm) ->
                    val granted = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (granted) {
                            Text("Granted", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium)
                        } else {
                            TextButton(onClick = { permLauncher.launch(perm) }) {
                                Text("Grant")
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                    val ignoring = pm.isIgnoringBatteryOptimizations(context.packageName)
                    Text(
                        "Battery Exemption",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    TextButton(onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    }) {
                        Text(if (ignoring) "Exempt" else "Configure")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Accessibility (Lock / Screenshot)",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }) {
                        Text(if (EchoAccessibilityService.isRunning) "Active" else "Enable")
                    }
                }
            }
        }

        // Privacy & About
        item {
            SettingsCard("Privacy & Open Source") {
                OutlinedButton(onClick = onOpenPrivacy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Shield, contentDescription = null)
                    Text("  View Privacy & Data Policy")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Echo v1.0.0 · MIT License · Android 9–17 compatible.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    }
}

@Composable
fun PrivacyScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize()
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text("Privacy Architecture", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        }
        item {
            SettingsCard("On-Device Voice Lock") {
                Text(
                    "Your voice fingerprint is computed locally from short microphone samples and saved only inside Echo's private app storage. It never leaves your phone.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        item {
            SettingsCard("Zero Accounts, Zero Tracking") {
                Text(
                    "• No account or login required.\n" +
                        "• No analytics SDKs, ads, or crash trackers.\n" +
                        "• Network calls run only when you ask for weather, Wikipedia facts, currency rates, or opt into Smart Mode with your own key.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        item {
            SettingsCard("Accessibility Honesty") {
                Text(
                    "Echo's optional Accessibility Service sets canRetrieveWindowContent=\"false\" so it can never inspect passwords or screen text.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun WakeChecklistRow(
    label: String,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        TextButton(onClick = onClick) {
            Text(actionLabel)
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
