package com.connor.agentmessenger.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.connor.agentmessenger.data.ChatMessage
import com.connor.agentmessenger.data.RecordingState
import com.connor.agentmessenger.data.Skill
import com.connor.agentmessenger.data.StagedAttachment
import com.connor.agentmessenger.data.ThreadSummary
import com.connor.agentmessenger.notifications.AppVisibility
import com.connor.agentmessenger.notifications.ReplyNotifier
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(
    agent: String,
    vm: MessengerViewModel,
    onBack: () -> Unit,
    /** Optional specific thread to open (from the Chats tab). When set, the
     *  session is activated server-side and loaded; otherwise the agent's
     *  active thread is shown (the existing behaviour). */
    threadId: String? = null,
) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val voice by vm.voice.collectAsStateWithLifecycle()
    val thread = state.threads[agent] ?: ThreadState()
    val context = LocalContext.current

    LaunchedEffect(agent, threadId) {
        if (!threadId.isNullOrBlank()) vm.openSession(agent, threadId)
        else vm.openThread(agent)
    }

    // Presence heartbeat while this screen is visible: suppresses server-side
    // push for replies the user is already watching.
    //
    // Do not cancel the conversation notification on resume. Locking the phone
    // pauses this screen; the wait service may post while the screen is off;
    // unlocking resumes the same composition and used to dismiss the shade
    // entry before it was visible.
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner, agent) {
        AppVisibility.visibleAgent = agent
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    resumed = true
                    AppVisibility.visibleAgent = agent
                    vm.openThread(agent) // pick up in-flight runs after background
                }
                Lifecycle.Event.ON_PAUSE -> {
                    resumed = false
                    AppVisibility.markBackgrounded()
                    if (AppVisibility.visibleAgent == agent) {
                        AppVisibility.visibleAgent = null
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (AppVisibility.visibleAgent == agent) {
                AppVisibility.visibleAgent = null
            }
        }
    }
    LaunchedEffect(agent, thread.threadId, resumed) {
        if (!resumed || thread.threadId.isNullOrBlank()) return@LaunchedEffect
        while (isActive) {
            vm.touchPresence(agent)
            delay(20_000)
        }
    }

    var draft by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var showSessions by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.addAttachments(agent, uris)
    }
    val requestMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) vm.startRecording()
    }
    val startRecording = {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) vm.startRecording()
        else requestMic.launch(
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        )
    }

    // Auto-scroll to the newest message ONLY when the user is already at
    // (or near) the bottom, or on the first paint of a thread. Previously this
    // fired on every message-count / generating change no matter where the
    // user had scrolled, yanking them back to the bottom while they read
    // history mid-conversation.
    var initializedThread by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(thread.threadId, thread.messages.size, thread.generating) {
        if (thread.messages.isEmpty()) return@LaunchedEffect
        val last = thread.messages.size - 1
        if (initializedThread != thread.threadId) {
            initializedThread = thread.threadId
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
                title = { ThreadHeader(agent, thread.title, thread.running, thread.generating) },
                actions = {
                    IconButton(onClick = { showSessions = true }) {
                        Icon(Icons.Filled.History, contentDescription = "Sessions")
                    }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Filled.AddComment, contentDescription = null) },
                            text = { Text("New conversation") },
                            onClick = {
                                menuOpen = false
                                vm.newConversation(agent)
                            },
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Filled.History, contentDescription = null) },
                            text = { Text("Previous sessions") },
                            onClick = {
                                menuOpen = false
                                showSessions = true
                            },
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Filled.Stop, contentDescription = null) },
                            text = { Text("Stop session") },
                            onClick = {
                                menuOpen = false
                                vm.stopSession(agent)
                            },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            when {
                thread.muse -> ReadOnlyBar()
                voice.state == RecordingState.RECORDING -> RecordingBar(
                    elapsedSec = voice.elapsedSec,
                    onSend = { vm.stopRecordingAndSend(agent) },
                    onCancel = { vm.cancelRecording() },
                )
                voice.state == RecordingState.TRANSCRIBING -> TranscribingBar()
                else -> Composer(
                    text = draft,
                    onText = { draft = it },
                    attachments = thread.attachments,
                    skills = thread.skills,
                    onAttach = { pickFiles.launch("*/*") },
                    onRemoveAttachment = { vm.removeAttachment(agent, it) },
                    onSend = {
                        if (draft.isNotBlank()) {
                            val msg = draft
                            draft = ""
                            vm.sendMessage(agent, msg)
                        }
                    },
                    onDictate = startRecording,
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                thread.loading -> LoadingState()
                thread.messages.isEmpty() -> EmptyThread(thread.error)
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
                        items(thread.messages, key = { it.id }) { msg ->
                            MessageBubble(msg)
                        }
                        if (thread.generating) {
                            item { TypingIndicator() }
                        }
                    }
                }
            }
        }
    }

    if (showSessions) {
        SessionsSheet(
            threads = thread.threads,
            onDismiss = { showSessions = false },
            onOpen = { tid ->
                showSessions = false
                vm.openSession(agent, tid)
            },
            onDelete = { tid ->
                vm.deleteSession(agent, tid)
            },
            onNew = {
                showSessions = false
                vm.newConversation(agent)
            },
        )
    }
}

@Composable
private fun ThreadHeader(name: String, title: String, running: Boolean, generating: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(running = running || generating)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(name.replace('-', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.SemiBold)
            Text(
                title.ifBlank { "New conversation" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun StatusDot(running: Boolean) {
    Box(
        Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (running) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary),
    )
}

@Composable
private fun SelectableBubbleText(
    text: String,
    color: Color,
    style: TextStyle = LocalTextStyle.current,
) {
    SelectionContainer {
        Text(text, color = color, style = style)
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val maxBubbleWidth = LocalConfiguration.current.screenWidthDp.dp * 0.8f
    when (msg.role) {
        "user" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(horizontalAlignment = Alignment.End) {
                if (msg.from == "muse") {
                    Text(
                        "Muse",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        modifier = Modifier.padding(end = 4.dp, bottom = 2.dp),
                    )
                }
                Box(
                    Modifier
                        .widthIn(max = maxBubbleWidth)
                        .clip(RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    SelectableBubbleText(msg.text, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        "assistant" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
            Box(
                Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                AssistantBubbleContent(msg)
            }
        }
        else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Box(
                Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                SelectableBubbleText(
                    msg.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }
}

/**
 * Renders an agent reply. Non-error replies are parsed as Markdown (headings,
 * lists, code blocks, links, inline formatting) so agent output reads like the
 * source it came from; errors stay plain red text. The Markdown composable
 * inherits its body colour from [LocalContentColor], and a SelectionContainer
 * keeps the whole reply copyable.
 */
@Composable
private fun AssistantBubbleContent(msg: ChatMessage) {
    val color = if (msg.error) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurface
    if (msg.error) {
        SelectableBubbleText(msg.text, color = color)
        return
    }
    CompositionLocalProvider(LocalContentColor provides color) {
        SelectionContainer {
            Markdown(
                content = msg.text,
                modifier = Modifier,
                // Stock blockQuote component drops all but the first paragraph
                // of a multi-paragraph quote; see FullMarkdownBlockQuote.
                components = markdownComponents(
                    blockQuote = { FullMarkdownBlockQuote(it.content, it.node) },
                ),
            )
        }
    }
}

@Composable
private fun TypingIndicator() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypingDots()
                Spacer(Modifier.width(8.dp))
                Text(
                    "thinking…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }
}

@Composable
private fun TypingDots() {
    val infinite = rememberInfiniteTransition(label = "dots")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(900, easing = LinearEasing)),
        label = "phase",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) { i ->
            val on = ((phase + i / 3f) % 1f) < 0.33f
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        if (on) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                    ),
            )
        }
    }
}

@Composable
private fun LoadingState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun EmptyThread(error: String?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Send a message to start",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionsSheet(
    threads: List<ThreadSummary>,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onNew: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Sessions",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onNew) {
                    Icon(Icons.Filled.AddComment, contentDescription = "New conversation")
                }
            }
            if (threads.isEmpty()) {
                Text(
                    "No previous sessions",
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
            } else {
                LazyColumn(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
                ) {
                    items(threads, key = { it.id }) { t ->
                        SessionRow(
                            thread = t,
                            onOpen = { onOpen(t.id) },
                            onDelete = { onDelete(t.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRow(thread: ThreadSummary, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                thread.title.ifBlank { thread.preview },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (thread.active) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
            Text(
                "${relativeTime(thread.lastActivity)} · ${thread.messageCount} msgs",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }
        if (thread.origin == "muse") {
            Text(
                "via muse",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(end = 8.dp),
            )
        } else if (thread.active) {
            Text(
                "active",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        }
    }
}

@Composable
private fun ReadOnlyBar() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "Read-only: Muse conversation",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
        )
    }
}

// -- composer / recording ---------------------------------------------------

@Composable
private fun Composer(
    text: String,
    onText: (String) -> Unit,
    attachments: List<StagedAttachment>,
    onAttach: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onSend: () -> Unit,
    onDictate: () -> Unit,
    skills: List<Skill> = emptyList(),
) {
    // TextFieldValue wrapper so programmatic changes (skill-chip insert,
    // send clear) place the cursor at the end, right of the inserted text.
    // Typed edits update both, so the sync below never fights the IME.
    var field by remember { mutableStateOf(TextFieldValue(text)) }
    if (field.text != text) {
        field = TextFieldValue(text, TextRange(text.length))
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .navigationBarsPadding(),
    ) {
        // Slash-command picker for this agent's skills (1:1 chats have a
        // single agent, so no owner routing — just insert the command).
        val cmdMatch = Regex("^/([\\w-]*)$").find(text)
        if (cmdMatch != null && skills.isNotEmpty()) {
            val hits = skills.filter { it.name.startsWith(cmdMatch.groupValues[1], ignoreCase = true) }
            if (hits.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    hits.forEach { skill ->
                        Text(
                            "/${skill.name}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onText("/${skill.name} ") }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
        if (attachments.isNotEmpty()) {
            AttachmentChips(attachments, onRemoveAttachment)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onAttach) {
                Icon(Icons.Filled.AttachFile, contentDescription = "Attach")
            }
            OutlinedTextField(
                value = field,
                onValueChange = { field = it; onText(it.text) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message") },
                maxLines = 5,
                shape = RoundedCornerShape(22.dp),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
            )
            Spacer(Modifier.width(4.dp))
            SendButton(
                onSend = onSend,
                onDictate = onDictate,
            )
        }
    }
}

/** How long the send button must be held before dictation fires. */
private const val LONG_PRESS_MS = 500

/** Grace period before the progress ring appears. A quick tap releases
 *  within this window, so the ring never renders — no flicker. The ring then
 *  fills in the remaining time so the total hold stays [LONG_PRESS_MS]. */
private const val RING_DELAY_MS = 150

/**
 * Always a Send button — even while the agent is generating (a follow-up send
 * is queued server-side and answered after the current turn). A quick press
 * sends the message; press-and-hold fills
 * a circular progress ring around the icon, and once the ring completes it
 * starts Whisper dictation (the existing startRecording flow). A release
 * before completion cancels the ring and sends instead.
 */
@Composable
private fun SendButton(
    onSend: () -> Unit,
    onDictate: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current

    Box(
        modifier = Modifier
            .size(48.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    var completed = false
                    val job = scope.launch {
                        progress.snapTo(0f)
                        delay(RING_DELAY_MS.toLong())
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(LONG_PRESS_MS - RING_DELAY_MS, easing = LinearEasing),
                        )
                        completed = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDictate()
                        progress.snapTo(0f)
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.any { it.changedToUp() }) break
                        }
                    } finally {
                        if (!completed) {
                            job.cancel()
                            scope.launch { progress.snapTo(0f) }
                        }
                    }
                    if (!completed) onSend()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (progress.value > 0f) {
            CircularProgressIndicator(
                progress = { progress.value },
                modifier = Modifier.requiredSize(70.dp),
                strokeWidth = 8.dp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.Send,
            contentDescription = "Send",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AttachmentChips(
    attachments: List<StagedAttachment>,
    onRemove: (String) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attachments.forEach { att ->
            AttachmentChip(att) { onRemove(att.uri) }
        }
    }
}

@Composable
private fun AttachmentChip(att: StagedAttachment, onRemove: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (att.isImage) "🖼 " else "📎 ") + att.name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun RecordingBar(elapsedSec: Int, onSend: () -> Unit, onCancel: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BlinkingDot()
        Spacer(Modifier.width(10.dp))
        Text(
            "Recording  %d:%02d".format(elapsedSec / 60, elapsedSec % 60),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onCancel) {
            Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = MaterialTheme.colorScheme.error)
        }
        IconButton(onClick = onSend) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice message")
        }
    }
}

@Composable
private fun TranscribingBar() {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text("Transcribing…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun BlinkingDot() {
    val infinite = rememberInfiniteTransition(label = "rec")
    val alpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(animation = tween(700, easing = LinearEasing), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse),
        label = "rec-alpha",
    )
    Box(
        Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error.copy(alpha = alpha)),
    )
}
