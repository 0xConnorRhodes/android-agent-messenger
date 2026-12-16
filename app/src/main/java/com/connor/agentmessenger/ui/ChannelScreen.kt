@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.connor.agentmessenger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.connor.agentmessenger.data.ChatMessage
import com.connor.agentmessenger.data.Skill
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * One channel: a group transcript where each member's reply carries an author
 * label, plus a composer with @-mention chips over the member list. Turns are
 * server-owned and sequential per channel; the poll loop in
 * [MessengerViewModel] tracks the queue until it drains.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(
    channelId: String,
    vm: MessengerViewModel,
    onBack: () -> Unit,
) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val channel = state.channelStates[channelId] ?: ChannelState()

    LaunchedEffect(channelId) { vm.openChannel(channelId) }

    // Presence heartbeat while this screen is visible: suppresses the settle
    // push for chain completions the user is already watching.
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner, channelId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    resumed = true
                    vm.openChannel(channelId)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    resumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(channelId, resumed) {
        if (!resumed) return@LaunchedEffect
        while (isActive) {
            vm.touchChannelPresence(channelId)
            delay(20_000)
        }
    }

    var draft by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var showMembers by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // Auto-scroll only when already near the bottom (or first paint) — same
    // discipline as ThreadScreen; polls must never yank a reader.
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(channel.messages.size, channel.generating) {
        if (channel.messages.isEmpty()) return@LaunchedEffect
        val last = channel.messages.size - 1
        if (!initialized) {
            initialized = true
            listState.scrollToItem(last)
            return@LaunchedEffect
        }
        val info = listState.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
        val nearBottom = lastVisible >= info.totalItemsCount - 2 || lastVisible >= last
        if (nearBottom) listState.animateScrollToItem(last)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(channel.name.ifBlank { "Channel" }, fontWeight = FontWeight.SemiBold)
                        Text(
                            channel.members.joinToString(", ") {
                                it.replace('-', ' ').replace('_', ' ')
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            maxLines = 1,
                        )
                    }
                },
                actions = {
                    if (channel.generating || channel.queue.isNotEmpty()) {
                        IconButton(onClick = { vm.abortChannel(channelId) }) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop")
                        }
                    }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Filled.Group, contentDescription = null) },
                            text = { Text("Members") },
                            onClick = {
                                menuOpen = false
                                showMembers = true
                            },
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Filled.Archive, contentDescription = null) },
                            text = { Text("Archive channel") },
                            onClick = {
                                menuOpen = false
                                vm.archiveChannel(channelId)
                                onBack()
                            },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            ChannelComposer(
                text = draft,
                members = channel.members,
                skills = channel.skills,
                agents = state.agents.map { it.name },
                onText = { draft = it },
                onSend = {
                    if (draft.isNotBlank()) {
                        val msg = draft
                        draft = ""
                        vm.sendChannelMessage(channelId, msg)
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                channel.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                channel.messages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Message @member to start",
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        )
                        channel.error?.let {
                            Spacer(Modifier.padding(4.dp))
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 12.dp,
                            vertical = 12.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(channel.messages, key = { it.id }) { msg ->
                            ChannelMessageBubble(msg)
                        }
                        if (channel.generating) {
                            item { ChannelTypingIndicator(channel.queue) }
                        }
                    }
                }
            }
        }
    }

    if (showMembers) {
        MembersDialog(
            members = channel.members,
            agents = state.agents.map { it.name },
            onAdd = { vm.patchChannelMembers(channelId, listOf(it), emptyList()) },
            onRemove = { vm.patchChannelMembers(channelId, emptyList(), listOf(it)) },
            onDismiss = { showMembers = false },
        )
    }
}

/** Add/remove channel members. Removing drops that member's per-channel
 *  session handle; adding starts no turn (mention them to bring them in). */
@Composable
private fun MembersDialog(
    members: List<String>,
    agents: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Members") },
        text = {
            Column {
                Text(
                    "In channel — tap to remove",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    members.forEach { member ->
                        FilterChip(
                            selected = true,
                            onClick = { onRemove(member) },
                            label = { Text(member.display()) },
                        )
                    }
                }
                Spacer(Modifier.size(12.dp))
                Text(
                    "Add",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
                val addable = agents.filter { it !in members }
                if (addable.isEmpty()) {
                    Text(
                        "Every agent is already in this channel.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        addable.forEach { agent ->
                            FilterChip(
                                selected = false,
                                onClick = { onAdd(agent) },
                                label = { Text(agent.display()) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

private fun String.display(): String =
    replace('-', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }

@Composable
private fun ChannelMessageBubble(msg: ChatMessage) {
    val maxBubbleWidth = LocalConfiguration.current.screenWidthDp.dp * 0.8f
    when {
        msg.role == "system" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Box(
                Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    msg.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
        msg.role == "user" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(msg.text, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
        // Assistant: an author label above the bubble says WHICH member spoke.
        else -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text(
                (msg.authorLabel ?: "Assistant"),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
            )
            Box(
                Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (msg.error) {
                    Text(msg.text, color = MaterialTheme.colorScheme.error)
                } else {
                    Markdown(
                        content = msg.text,
                        modifier = Modifier,
                        components = markdownComponents(
                            blockQuote = { FullMarkdownBlockQuote(it.content, it.node) },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelTypingIndicator(queue: List<String>) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.padding(horizontal = 10.dp).width(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            if (queue.isEmpty()) "thinking…" else "thinking… queued: " + queue.joinToString(", ") {
                it.replace('-', ' ').replace('_', ' ')
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
    }
}

/**
 * Composer with two suggestion modes:
 *  - slash commands: draft is only @mentions followed by /frag — shows the
 *    member skill union with owner initials; picking a single-owner skill
 *    auto-inserts its @mention so the turn routes to someone who has it.
 *  - @mentions: suggests all known agents (members first, non-members
 *    prefixed "+"); mentioning a non-member auto-adds them on send.
 */
@Composable
private fun ChannelComposer(
    text: String,
    members: List<String>,
    skills: List<Skill>,
    agents: List<String>,
    onText: (String) -> Unit,
    onSend: () -> Unit,
) {
    // TextFieldValue wrapper so programmatic changes (skill-chip insert,
    // send clear) place the cursor at the end, right of the inserted text.
    // Typed edits update both, so the sync below never fights the IME.
    var field by remember { mutableStateOf(TextFieldValue(text)) }
    if (field.text != text) {
        field = TextFieldValue(text, TextRange(text.length))
    }
    val cmdMatch = Regex("^(?:@[\\w-]+\\s+)*/([\\w-]*)$").find(text)
    val mentionQuery = if (cmdMatch == null) {
        Regex("(^|\\s)@([\\w-]*)$").find(text)?.groupValues?.get(2)
    } else null
    val alreadyMentioned = remember(text) {
        Regex("@([\\w-]+)").findAll(text).map { it.groupValues[1] }.toSet()
    }
    val skillSuggestions = if (cmdMatch != null && skills.isNotEmpty()) {
        skills.filter { it.name.startsWith(cmdMatch.groupValues[1], ignoreCase = true) }
    } else emptyList()
    val suggestions = if (cmdMatch == null && mentionQuery != null) {
        // All known agents, members first; a non-member mention auto-adds
        // them on send (server-side).
        (members + agents.filter { it !in members })
            .distinct()
            .filter { it.startsWith(mentionQuery, ignoreCase = true) && it !in alreadyMentioned }
            .sortedWith(compareBy({ it !in members }, { it }))
    } else emptyList()

    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .navigationBarsPadding(),
    ) {
        if (skillSuggestions.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                skillSuggestions.forEach { skill ->
                    val owners = skill.members
                    val initials = owners
                        .map { o -> o.split("-", "_", " ").mapNotNull { w -> w.firstOrNull() }.joinToString("").take(2).uppercase() }
                        .joinToString("/")
                    Text(
                        "/${skill.name}" + if (initials.isNotBlank()) " ·$initials" else "",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                val head = text.dropLast(cmdMatch!!.groupValues[1].length + 1)
                                val mentioned = Regex("@([\\w-]+)").findAll(head)
                                    .map { it.groupValues[1] }.toSet()
                                    val auto = if (owners.none { it in mentioned } && owners.size == 1) {
                                        "@${owners[0]} "
                                    } else ""
                                    onText(auto + head + "/${skill.name} ")
                                }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
        if (suggestions.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                suggestions.forEach { member ->
                    val isMember = member in members
                    Text(
                        (if (isMember) "@" else "+ @") + member,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                onText(text.replaceRange(
                                    text.length - mentionQuery!!.length,
                                    text.length,
                                    "$member ",
                                ))
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it; onText(it.text) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message — @name to include a member") },
                maxLines = 5,
                shape = RoundedCornerShape(22.dp),
            )
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onSend, enabled = text.isNotBlank()) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = if (text.isNotBlank()) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                )
            }
        }
    }
}
