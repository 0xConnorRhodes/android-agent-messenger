package com.connor.agentmessenger.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import kotlinx.coroutines.launch

/**
 * One-time server setup: the endpoint base URL and the bearer token. Both are
 * entered here and stored on the device (the token Keystore-encrypted);
 * nothing is baked into any build variant.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    pendingImportUri: String? = null,
    settingsStore: com.connor.agentmessenger.data.SettingsStore? = null,
    onImportConsumed: () -> Unit = {},
) {
    var savedUrl by remember { mutableStateOf(vm.settings.serverUrl.value) }
    val themeMode by vm.settings.themeMode.collectAsStateWithLifecycle()
    val storedAgentName by vm.settings.agentName.collectAsStateWithLifecycle()
    var agentName by remember { mutableStateOf(storedAgentName) }
    LaunchedEffect(storedAgentName) {
        if (agentName != storedAgentName) agentName = storedAgentName
    }
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf(savedUrl) }
    var token by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var savedNote by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // Settings import: a bundle from the synced folder, one
            // approval tap, then the probe reports the raw outcome.
            ImportSection(
                settingsStore = settingsStore ?: vm.settings,
                pendingUri = pendingImportUri,
                onApplied = { savedUrl = vm.settings.serverUrl.value },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Appearance",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.connor.agentmessenger.data.ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { vm.settings.setThemeMode(mode) },
                        label = {
                            Text(
                                when (mode) {
                                    com.connor.agentmessenger.data.ThemeMode.SYSTEM -> "Follow system"
                                    com.connor.agentmessenger.data.ThemeMode.LIGHT -> "Light"
                                    com.connor.agentmessenger.data.ThemeMode.DARK -> "Dark"
                                }
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = agentName,
                onValueChange = {
                    agentName = it
                    vm.settings.setAgentName(it)
                    savedNote = false
                },
                label = { Text("Agent name") },
                placeholder = { Text("Agent") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Shown at the top of the app. Leave it empty to use " +
                    "the default name. Changes apply right away.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(24.dp))
            Text(
                "Server connection",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Entered once; stored on this device. The token is " +
                    "Keystore-encrypted and never shipped in the app.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = url,
                onValueChange = {
                    url = it
                    error = null
                    savedNote = false
                },
                label = { Text("Server URL") },
                placeholder = { Text("https://api.example.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = token,
                onValueChange = {
                    token = it
                    error = null
                    savedNote = false
                },
                label = { Text(if (savedUrl.isNotBlank()) "Bearer token (enter to replace)" else "Bearer token") },
                placeholder = { Text("paste the token the server owner issued") },
                singleLine = true,
                visualTransformation =
                    if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showToken = !showToken }) {
                        Icon(
                            if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showToken) "Hide" else "Show",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            }
            if (savedNote) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Saved — see the connection status on the chat screen.",
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    val u = url.trim()
                    if (!u.startsWith("http://") && !u.startsWith("https://")) {
                        error = "Server URL must start with http:// or https://"
                        return@Button
                    }
                    if (token.isBlank() && savedUrl != u) {
                        error = "Enter the bearer token"
                        return@Button
                    }
                    scope.launch {
                        vm.settings.save(u, token.trim())
                        vm.onSettingsSaved()
                        savedNote = true
                        token = ""
                    }
                },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("Save")
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "Clear local history",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Removes the messages stored on this device only. The " +
                    "conversation on the server is not touched.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { vm.clearHistory(); onBack() }) {
                Text("Clear history")
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
