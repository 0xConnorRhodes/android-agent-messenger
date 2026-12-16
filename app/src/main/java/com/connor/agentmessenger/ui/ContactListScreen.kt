package com.connor.agentmessenger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.connor.agentmessenger.data.AgentStatus
import com.connor.agentmessenger.ui.theme.AgentMessengerTheme

@Composable
fun ContactListScreen(
    vm: MessengerViewModel,
    onOpenAgent: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val state by vm.ui.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.refreshAgents() }

    val favorite by vm.favorite.collectAsStateWithLifecycle()

    // Filter on agent name only (not message contents), then pin the
    // favorite agent to the top of the list.
    val filtered = remember(state.agents, query, searching, favorite) {
        val base = if (searching && query.isNotBlank()) {
            state.agents.filter { it.displayName.contains(query, ignoreCase = true) }
        } else {
            state.agents
        }
        base.sortedByDescending { it.name == favorite }
    }

    // Once the query narrows the list to exactly one agent, open it directly.
    val singleMatch = searching && query.isNotBlank() && filtered.size == 1
    LaunchedEffect(singleMatch) {
        if (singleMatch) {
            val name = filtered.first().name
            searching = false
            query = ""
            onOpenAgent(name)
        }
    }

    // System back closes an open search instead of leaving the screen.
    BackHandler(enabled = searching) {
        searching = false
        query = ""
    }

    ContactListContent(
        agents = state.agents,
        filtered = filtered,
        refreshing = state.refreshing,
        searching = searching,
        query = query,
        favorite = favorite,
        onQueryChange = { query = it },
        onOpenSearch = { query = ""; searching = true },
        onCloseSearch = { searching = false; query = "" },
        onRefresh = { vm.refreshAgents() },
        onOpenAgent = onOpenAgent,
        onToggleFavorite = { vm.toggleFavorite(it) },
        onOpenSettings = onOpenSettings,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactListContent(
    agents: List<AgentStatus>,
    filtered: List<AgentStatus>,
    refreshing: Boolean,
    searching: Boolean,
    query: String,
    favorite: String?,
    onQueryChange: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAgent: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    fun closeSearch() {
        onCloseSearch()
        keyboard?.hide()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Agents", fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                refreshing -> "syncing…"
                                searching && query.isNotBlank() -> "${filtered.size} / ${agents.size} agents"
                                else -> "${agents.size} agents"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Local voice commands")
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            if (!searching) {
                FloatingActionButton(
                    onClick = onOpenSearch,
                    modifier = Modifier
                        .padding(end = 20.dp, bottom = 30.dp)
                        .size(72.dp),
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = "Search agents",
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            if (searching) {
                // Focus + show the keyboard as soon as the search field appears.
                LaunchedEffect(Unit) {
                    searchFocus.requestFocus()
                    keyboard?.show()
                }
                SearchRow(
                    query = query,
                    onQueryChange = onQueryChange,
                    onClose = ::closeSearch,
                    focusRequester = searchFocus,
                )
            }
            when {
                agents.isEmpty() && !refreshing ->
                    EmptyContacts(Modifier.weight(1f))
                searching && query.isNotBlank() && filtered.isEmpty() ->
                    NoMatches(Modifier.weight(1f))
                else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(filtered, key = { it.name }) { agent ->
                        ContactRow(
                            agent = agent,
                            isFavorite = favorite == agent.name,
                            onToggleFavorite = { onToggleFavorite(agent.name) },
                        ) { onOpenAgent(agent.name) }
                        HorizontalDivider(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchRow(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    focusRequester: FocusRequester,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search")
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
            placeholder = { Text("Search agents") },
            singleLine = true,
            shape = RoundedCornerShape(22.dp),
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear")
                    }
                }
            },
        )
        Spacer(Modifier.width(4.dp))
    }
}

@Composable
private fun ContactRow(
    agent: AgentStatus,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(agent.displayName)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                agent.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                buildPreviewLine(agent),
                style = MaterialTheme.typography.labelMedium,
                color = if (agent.running) MaterialTheme.colorScheme.tertiary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                maxLines = 1,
            )
        }
        // Star toggles the single favorite agent (drives the launcher shortcut).
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(40.dp)) {
            Icon(
                if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = if (isFavorite) "Remove favorite" else "Set as favorite",
                tint = if (isFavorite) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            )
        }
        StatusDot(running = agent.running)
    }
}

@Composable
private fun Avatar(name: String) {
    val initials = name.take(2).uppercase()
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initials,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun StatusDot(running: Boolean) {
    Box(
        Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(if (running) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary),
    )
}

/** Show the latest thread's preview, falling back to an online/offline label. */
private fun buildPreviewLine(agent: AgentStatus): String {
    agent.latestPreview?.let { return it }
    return if (agent.running) {
        val idle = agent.idleSeconds
        if (idle != null && idle > 60) "idle ${idle / 60}m" else "online"
    } else {
        "offline"
    }
}

@Composable
private fun EmptyContacts(modifier: Modifier) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.size(12.dp))
        Text(
            "No agents found",
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
    }
}

@Composable
private fun NoMatches(modifier: Modifier) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "No agents match",
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
    }
}

private val previewAgents = listOf(
    AgentStatus("abook-rdp", running = false, idleSeconds = null),
    AgentStatus("browser-use", running = true, idleSeconds = 12),
    AgentStatus("mongodb", running = false, idleSeconds = null),
    AgentStatus("notes", running = false, idleSeconds = null),
    AgentStatus("podcast-stack", running = true, idleSeconds = 90),
)

@Preview(showSystemUi = true, name = "Contact list")
@Composable
private fun ContactListPreview() {
    AgentMessengerTheme {
        ContactListContent(
            agents = previewAgents,
            filtered = previewAgents,
            refreshing = false,
            searching = false,
            query = "",
            favorite = "notes",
            onQueryChange = {},
            onOpenSearch = {},
            onCloseSearch = {},
            onRefresh = {},
            onOpenAgent = {},
            onToggleFavorite = {},
            onOpenSettings = {},
        )
    }
}
