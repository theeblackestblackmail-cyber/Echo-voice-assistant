package com.echo.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echo.assistant.ui.EchoViewModel
import com.echo.assistant.ui.screens.HomeAndConversationScreen
import com.echo.assistant.ui.screens.NotesAndListsScreen
import com.echo.assistant.ui.screens.OnboardingScreen
import com.echo.assistant.ui.screens.PrivacyScreen
import com.echo.assistant.ui.screens.RoutinesAndHistoryScreen
import com.echo.assistant.ui.screens.SettingsScreen
import com.echo.assistant.ui.theme.EchoTheme
import dagger.hilt.android.AndroidEntryPoint

private enum class EchoTab(val label: String, val icon: ImageVector) {
    HOME("Echo", Icons.Rounded.Mic),
    NOTES("Notes", Icons.Rounded.Checklist),
    ROUTINES("Routines", Icons.Rounded.AutoAwesome),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: EchoViewModel by viewModels()
    private val launchTrigger = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.action == ACTION_START_LISTENING) {
            launchTrigger.value = true
        }

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            var activeTab by remember { mutableStateOf(EchoTab.HOME) }
            var showingPrivacy by remember { mutableStateOf(false) }

            LaunchedEffect(launchTrigger.value) {
                if (launchTrigger.value && state.settings.onboardingCompleted) {
                    launchTrigger.value = false
                    activeTab = EchoTab.HOME
                    viewModel.startListening()
                }
            }

            EchoTheme(
                themePreference = state.settings.themePreference,
                accentColorHex = state.settings.accentColorHex,
                highContrast = state.settings.highContrastMode
            ) {
                if (!state.settings.onboardingCompleted) {
                    OnboardingScreen(
                        state = state,
                        viewModel = viewModel,
                        onFinished = { firstCmd ->
                            viewModel.updateSettings { it.copy(onboardingCompleted = true) }
                            if (!firstCmd.isNullOrBlank()) {
                                viewModel.submitCommand(firstCmd)
                            }
                        }
                    )
                } else if (showingPrivacy) {
                    PrivacyScreen(onBack = { showingPrivacy = false })
                } else {
                    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            val contentModifier = Modifier
                                .fillMaxSize()
                                .padding(top = innerPadding.calculateTopPadding())

                            when (activeTab) {
                                EchoTab.HOME -> HomeAndConversationScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    skillCatalog = viewModel.skillCatalog,
                                    modifier = contentModifier
                                )
                                EchoTab.NOTES -> NotesAndListsScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    modifier = contentModifier
                                )
                                EchoTab.ROUTINES -> RoutinesAndHistoryScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    onRunRoutine = { phrase ->
                                        activeTab = EchoTab.HOME
                                        viewModel.submitCommand(phrase)
                                    },
                                    modifier = contentModifier
                                )
                                EchoTab.SETTINGS -> SettingsScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenPrivacy = { showingPrivacy = true },
                                    modifier = contentModifier
                                )
                            }

                            FloatingLiquidGlassDock(
                                activeTab = activeTab,
                                onSelectTab = { activeTab = it },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(horizontal = 20.dp, vertical = 14.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_START_LISTENING) {
            launchTrigger.value = true
        }
    }

    companion object {
        const val ACTION_START_LISTENING = "com.echo.assistant.ACTION_START_LISTENING"
        const val EXTRA_VERIFY_OWNER_VOICE = "com.echo.assistant.EXTRA_VERIFY_OWNER_VOICE"
    }
}

@Composable
private fun FloatingLiquidGlassDock(
    activeTab: EchoTab,
    onSelectTab: (EchoTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val glassShape = RoundedCornerShape(32.dp)
    val glassBg = if (isDark) {
        Brush.verticalGradient(
            listOf(Color(0xCC18233C), Color(0xB80E1629))
        )
    } else {
        Brush.verticalGradient(
            listOf(Color(0xE6FFFFFF), Color(0xCCF1F5F9))
        )
    }
    val borderBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (isDark) 0.28f else 0.9f),
            Color.White.copy(alpha = if (isDark) 0.08f else 0.35f)
        )
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 20.dp, shape = glassShape, ambientColor = Color.Black.copy(alpha = 0.35f))
            .clip(glassShape)
            .background(glassBg)
            .border(width = 1.dp, brush = borderBrush, shape = glassShape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        EchoTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val pillColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.24f else 0.16f)
                } else {
                    Color.Transparent
                },
                label = "glassPillBg"
            )
            val contentColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "glassPillFg"
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(pillColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelectTab(tab) }
                    )
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = contentColor,
                        modifier = Modifier.size(21.dp)
                    )
                    Text(
                        text = tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
