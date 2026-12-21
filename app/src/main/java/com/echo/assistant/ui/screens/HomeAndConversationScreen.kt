package com.echo.assistant.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.echo.assistant.domain.model.SkillCategory
import com.echo.assistant.domain.model.VoiceState
import com.echo.assistant.ui.EchoUiState
import com.echo.assistant.ui.EchoViewModel
import com.echo.assistant.ui.components.EchoOrb
import com.echo.assistant.ui.components.RichCardView
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeAndConversationScreen(
    state: EchoUiState,
    viewModel: EchoViewModel,
    skillCatalog: List<Pair<SkillCategory, List<String>>>,
    bottomClearance: Dp = 96.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var typedInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startListening()
        }
    }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    val triggerMic = {
        if (state.settings.hapticFeedbackEnabled) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        if (state.voiceState == VoiceState.LISTENING) {
            viewModel.stopListening()
        } else {
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                viewModel.startListening()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isCompactWidth = maxWidth < 360.dp
        val isShortHeight = maxHeight < 680.dp
        val horizPad = if (isCompactWidth) 12.dp else 16.dp
        val idleOrbSize = when {
            isShortHeight -> 124.dp
            isCompactWidth -> 144.dp
            else -> 176.dp
        }
        val activeOrbSize = if (isShortHeight || isCompactWidth) 84.dp else 108.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizPad)
        ) {
            // Greeting header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(
                        text = "${timeGreeting()}, ${state.settings.userName}",
                        style = if (isCompactWidth) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when (state.voiceState) {
                            VoiceState.IDLE -> "Ready on device"
                            VoiceState.LISTENING -> "Listening…"
                            VoiceState.THINKING -> "Processing…"
                            VoiceState.SPEAKING -> "Speaking…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { viewModel.setHelpSheetVisible(true) }) {
                    Icon(Icons.Rounded.HelpOutline, contentDescription = "Command cheat sheet")
                }
            }

            // Centered orb + live partial transcript when idle or listening
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = if (state.messages.isEmpty()) (if (isShortHeight) 8.dp else 16.dp) else 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    EchoOrb(
                        voiceState = state.voiceState,
                        audioLevel = state.audioLevel,
                        onClick = triggerMic,
                        size = if (state.messages.isEmpty()) idleOrbSize else activeOrbSize
                    )
                    if (state.voiceState == VoiceState.LISTENING && state.partialTranscript.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "\"${state.partialTranscript}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Suggestion chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Open notes and start dictating",
                    "Set a timer for 10 minutes",
                    "Navigate home",
                    "What's the weather today?",
                    "Morning briefing"
                ).forEach { chip ->
                    AssistChip(
                        onClick = { viewModel.submitCommand(chip) },
                        label = { Text(chip, maxLines = 1) }
                    )
                }
            }

        Spacer(Modifier.height(8.dp))

        // Conversation feed
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.messages, key = { it.id }) { msg ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
                ) {
                    Surface(
                        shape = RoundedCornerShape(
                            topStart = 18.dp,
                            topEnd = 18.dp,
                            bottomStart = if (msg.isUser) 18.dp else 4.dp,
                            bottomEnd = if (msg.isUser) 4.dp else 18.dp
                        ),
                        color = if (msg.isUser) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier.fillMaxWidth(0.88f)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            msg.detectedTranslation?.let { tr ->
                                Text(
                                    text = "Translated to English: \"$tr\"",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (msg.isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.secondary
                                )
                                Spacer(Modifier.height(4.dp))
                            }
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (msg.isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                            if (msg.missingPermissions.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = {
                                    multiPermissionLauncher.launch(msg.missingPermissions.toTypedArray())
                                }) {
                                    Text("Grant Permission")
                                }
                            }
                            msg.undoAction?.let { undo ->
                                Spacer(Modifier.height(6.dp))
                                TextButton(onClick = { viewModel.executeUndo(undo) }) {
                                    Icon(Icons.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(undo.label)
                                }
                            }
                        }
                    }

                    msg.richCard?.let { card ->
                        Spacer(Modifier.height(6.dp))
                        RichCardView(
                            card = card,
                            onToggleTimer = { id -> viewModel.toggleTimerCard(id) },
                            modifier = Modifier.fillMaxWidth(0.92f)
                        )
                    }
                }
            }
        }

        // Confirmation card for risky actions
        state.pendingConfirmation?.let { pending ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(pending.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(pending.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { viewModel.confirmPendingAction(true) }) {
                            Text(pending.confirmLabel)
                        }
                        OutlinedButton(onClick = { viewModel.confirmPendingAction(false) }) {
                            Text(pending.cancelLabel)
                        }
                    }
                }
            }
        }

            // Bottom text + big Mic control bar (padded dynamically above floating dock or keyboard)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = bottomClearance),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = typedInput,
                    onValueChange = { typedInput = it },
                    placeholder = { Text("Ask ${state.settings.assistantName} anything…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (typedInput.isNotBlank()) {
                            viewModel.submitCommand(typedInput)
                            typedInput = ""
                        }
                    }),
                    trailingIcon = {
                        if (typedInput.isNotBlank()) {
                            IconButton(onClick = {
                                viewModel.submitCommand(typedInput)
                                typedInput = ""
                            }) {
                                Icon(Icons.Rounded.Send, contentDescription = "Send command")
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                Box(
                    modifier = Modifier
                        .size(if (isCompactWidth) 50.dp else 56.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.secondary
                                )
                            )
                        )
                        .clickable(onClick = triggerMic),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (state.voiceState == VoiceState.LISTENING) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (state.voiceState == VoiceState.LISTENING) "Stop listening" else "Start voice command",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }

    if (state.showHelpSheet) {
        ModalBottomSheet(onDismissRequest = { viewModel.setHelpSheetVisible(false) }) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        "Command Cheat Sheet",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Tap any command to try it immediately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(skillCatalog) { (category, examples) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            category.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold
                        )
                        examples.forEach { example ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.setHelpSheetVisible(false)
                                        viewModel.submitCommand(example)
                                    }
                            ) {
                                Text(
                                    text = example,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

private fun timeGreeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Good night"
    }
}
