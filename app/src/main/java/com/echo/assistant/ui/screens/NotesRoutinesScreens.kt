package com.echo.assistant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.echo.assistant.ui.EchoUiState
import com.echo.assistant.ui.EchoViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NotesAndListsScreen(
    state: EchoUiState,
    viewModel: EchoViewModel,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                modifier = Modifier.padding(bottom = 96.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "New note or list")
            }
        }
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            item {
                Text("Notes & Lists", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Say \"Make a shopping list\" or \"Take a note: ...\" to add items hands-free.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.notes.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text("No notes or lists yet", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text("Tap + or ask Echo to start a shopping list.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            items(state.notes, key = { it.id }) { note ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(note.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = { viewModel.deleteNote(note.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete ${note.title}")
                            }
                        }
                        if (note.isChecklist) {
                            val lines = note.content.lines().filter { it.isNotBlank() }
                            if (lines.isEmpty()) {
                                Text("Empty list", style = MaterialTheme.typography.bodySmall)
                            } else {
                                lines.forEach { itemText ->
                                    Text("• $itemText", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                                }
                            }
                        } else {
                            Text(note.content, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        var isChecklist by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Note or List") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text(if (isChecklist) "Items (one per line)" else "Note content") },
                        minLines = 3
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isChecklist, onCheckedChange = { isChecklist = it })
                        Text("Checklist mode")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank()) {
                        viewModel.saveNoteOrList(title.trim(), body.trim(), isChecklist)
                        showCreateDialog = false
                    }
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun RoutinesAndHistoryScreen(
    state: EchoUiState,
    viewModel: EchoViewModel,
    onRunRoutine: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddRoutine by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Routines", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Chain multiple Echo actions with one phrase.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(onClick = { showAddRoutine = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Text("Add")
                }
            }
        }

        if (state.routines.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Example: \"Good morning\"", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Runs: What's the weather today? → What's on my schedule today? → Play some jazz",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(state.routines, key = { it.id }) { routine ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(routine.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Say: \"${routine.triggerPhrase}\"", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Row {
                            IconButton(onClick = { onRunRoutine(routine.triggerPhrase) }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Run ${routine.name}")
                            }
                            IconButton(onClick = { viewModel.deleteRoutine(routine.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete ${routine.name}")
                            }
                        }
                    }
                    routine.actionsJson.split("||").filter { it.isNotBlank() }.forEachIndexed { idx, step ->
                        Text("${idx + 1}. $step", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Command History", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (state.history.isNotEmpty()) {
                    OutlinedButton(onClick = { viewModel.clearHistory() }) {
                        Text("Clear")
                    }
                }
            }
        }

        items(state.history, key = { it.id }) { entry ->
            val ts = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(entry.timestampMillis))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("\"${entry.commandText}\"", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(ts, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(entry.responseText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (showAddRoutine) {
        var name by remember { mutableStateOf("") }
        var phrase by remember { mutableStateOf("") }
        var stepsText by remember { mutableStateOf("What's the weather today?\nWhat's on my schedule?") }

        AlertDialog(
            onDismissRequest = { showAddRoutine = false },
            title = { Text("New Routine") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Routine Name") }, singleLine = true)
                    OutlinedTextField(value = phrase, onValueChange = { phrase = it }, label = { Text("Trigger phrase (e.g. Good morning)") }, singleLine = true)
                    OutlinedTextField(
                        value = stepsText,
                        onValueChange = { stepsText = it },
                        label = { Text("Commands (one per line)") },
                        minLines = 3
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val steps = stepsText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    if (name.isNotBlank() && phrase.isNotBlank() && steps.isNotEmpty()) {
                        viewModel.saveRoutine(name.trim(), phrase.trim(), steps)
                        showAddRoutine = false
                    }
                }) {
                    Text("Save Routine")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddRoutine = false }) { Text("Cancel") }
            }
        )
    }
}
