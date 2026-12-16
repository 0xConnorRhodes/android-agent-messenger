package com.connor.agentmessenger.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.connor.agentmessenger.data.AssistantRole
import com.connor.agentmessenger.data.LocalAction
import com.connor.agentmessenger.data.LocalCommand
import com.connor.agentmessenger.data.LocalCommands
import kotlinx.coroutines.launch

/**
 * Voice settings: the transcription engine (server-side Groq Whisper vs
 * on-device Parakeet 0.6B via sherpa-onnx, with model download/delete) and
 * the local-command prefixes that route a transcript away from the favorite
 * agent (timer / alarm / open app). Anything a transcript doesn't prefix-match
 * still goes to the agent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalCommandsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var commands by remember { mutableStateOf(LocalCommands.load(context)) }
    var showAdd by remember { mutableStateOf(false) }
    /** Non-null while an existing command is being edited. */
    var editing by remember { mutableStateOf<LocalCommand?>(null) }

    fun persist(next: List<LocalCommand>) {
        commands = next.toMutableList()
        LocalCommands.save(context, next)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Voice settings", fontWeight = FontWeight.SemiBold)
                        Text(
                            "transcription engine · ${commands.size} local prefixes",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showAdd = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add command")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            AssistantSection()
            HorizontalDivider(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
            Text(
                "Local voice commands",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
            )
            Text(
                "A voice transcript that starts with one of these prefixes runs " +
                    "on-device (default clock app / app launch) instead of being " +
                    "sent to your favorite agent.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(commands, key = { it.id }) { cmd ->
                    CommandRow(
                        command = cmd,
                        onEdit = { editing = cmd },
                        onDelete = { persist(commands.filter { it.id != cmd.id }) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                }
                item(key = "new-command") {
                    // Labeled affordance — the top-bar + icon alone was easy to miss.
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { showAdd = true }
                            .padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "New command",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }

    if (showAdd) {
        CommandDialog(
            onDismiss = { showAdd = false },
            onSave = { c ->
                persist(commands + c)
                showAdd = false
            },
        )
    }
    editing?.let { cmd ->
        CommandDialog(
            initial = cmd,
            onDismiss = { editing = null },
            onSave = { updated ->
                persist(commands.map { if (it.id == updated.id) updated else it })
                editing = null
            },
        )
    }
}

/** System digital-assistant status: is THIS app what a power-button hold
 *  launches? Re-checked on every resume so returning from the system dialog
 *  flips it live. The role itself is only grantable via the system picker. */
@Composable
private fun AssistantSection() {
    val context = LocalContext.current
    var held by remember { mutableStateOf(AssistantRole.isHeld(context)) }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) held = AssistantRole.isHeld(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Column(Modifier.fillMaxWidth()) {
        Text(
            "Assistant",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (held) "This app is your assistant" else "Not set as assistant",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (held) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    if (held) {
                        "Long-press power (or the assistant gesture) records a " +
                            "command and routes it"
                    } else {
                        "Set it so long-pressing power talks to your agents"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
            }
            OutlinedButton(onClick = { AssistantRole.request(context) }) {
                Text(if (held) "Change" else "Set")
            }
        }
    }
}

@Composable
private fun CommandRow(
    command: LocalCommand,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val detail = remember(command) {
        when (command.action) {
            LocalAction.SET_TIMER -> "Set a timer in the default clock app"
            LocalAction.SET_ALARM -> "Set an alarm in the default clock app"
            LocalAction.OPEN_APP ->
                if (command.param.isNotBlank()) {
                    val label = runCatching {
                        val pm = context.packageManager
                        pm.getApplicationLabel(pm.getApplicationInfo(command.param, 0)).toString()
                    }.getOrDefault(command.param)
                    "Always open $label"
                } else {
                    "Open the app named after the prefix"
                }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "“${command.prefix.trim()}…”",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                detail,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            )
        }
        IconButton(onClick = onEdit) {
            Icon(
                Icons.Filled.Edit,
                contentDescription = "Edit command",
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = "Delete command",
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            )
        }
    }
}

/** Create/edit dialog for one local command. [initial] non-null = edit mode
 *  (keeps the id so the row updates in place). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommandDialog(
    onDismiss: () -> Unit,
    onSave: (LocalCommand) -> Unit,
    initial: LocalCommand? = null,
) {
    var prefix by remember(initial) { mutableStateOf(initial?.prefix ?: "") }
    var action by remember(initial) { mutableStateOf(initial?.action ?: LocalAction.SET_TIMER) }
    var appPkg by remember(initial) { mutableStateOf(initial?.param?.takeIf { it.isNotBlank() }) }
    var appLabel by remember(initial) { mutableStateOf<String?>(null) }
    var showPicker by remember(initial) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New local command" else "Edit command") },
        text = {
            Column {
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text("Spoken prefix") },
                    placeholder = { Text("set a timer") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.size(12.dp))
                Text(
                    "Action",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
                Row {
                    LocalAction.entries.forEach { a ->
                        FilterChip(
                            selected = action == a,
                            onClick = { action = a },
                            label = { Text(a.shortLabel) },
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                }
                if (action == LocalAction.OPEN_APP) {
                    Spacer(Modifier.size(12.dp))
                    OutlinedButton(onClick = { showPicker = true }) {
                        Text(appLabel?.let { "App: $it" } ?: "Choose app (optional)")
                    }
                    Text(
                        "Unset = the words after the prefix are matched " +
                            "against installed app names.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        LocalCommand(
                            id = initial?.id ?: LocalCommands.newId(),
                            prefix = prefix.trim(),
                            action = action,
                            param = appPkg ?: "",
                        ),
                    )
                },
                enabled = prefix.isNotBlank(),
            ) { Text(if (initial == null) "Add" else "Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )

    if (showPicker) {
        AppPickerDialog(
            onDismiss = { showPicker = false },
            onPick = { entry ->
                appPkg = entry.packageName
                appLabel = entry.label
                showPicker = false
                if (prefix.isBlank()) prefix = "open ${entry.label.lowercase()}"
            },
        )
    }
}

private data class AppEntry(val label: String, val packageName: String)

/** Picker over launchable apps, for the OPEN_APP action's fixed package. */
@Composable
private fun AppPickerDialog(
    onDismiss: () -> Unit,
    onPick: (AppEntry) -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val apps = remember {
        runCatching {
            val pm = context.packageManager
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                0,
            ).map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .filter { it.packageName != context.packageName }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }.getOrDefault(emptyList())
    }
    val filtered = if (query.isBlank()) apps else apps.filter { it.label.contains(query, true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose app") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.size(8.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(app) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(app.label, style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
