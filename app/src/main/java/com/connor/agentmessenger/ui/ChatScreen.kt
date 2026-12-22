package com.connor.agentmessenger.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalClipboardManager
import android.widget.Toast
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.connor.agentmessenger.data.ChatMessage
import com.connor.agentmessenger.data.ChatRepo
import com.connor.agentmessenger.data.ConnectionState
import com.connor.agentmessenger.data.RecordingState
import com.connor.agentmessenger.data.StagedAttachment
import com.connor.agentmessenger.notifications.AppVisibility
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * The one conversation: the main chat with the agent. Local history only —
 * the server keeps the real thread; this app records what it sent and
 * received (plus other-surface messages while the stream is connected).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    onOpenSettings: () -> Unit,
) {
    val chat by vm.chat.collectAsStateWithLifecycle()
    val voice by vm.voice.collectAsStateWithLifecycle()
    val attachment by vm.attachment.collectAsStateWithLifecycle()
    val sendEpoch by vm.sendEpoch.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val agentName by vm.settings.agentName.collectAsStateWithLifecycle()
    val displayAgentName = agentName.trim().ifBlank { ChatRepo.CONTACT_NAME }

    var draft by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }

    // A share-sheet delivery parked by MainActivity (cold or warm start):
    // shared text becomes an editable draft in the composer (never
    // auto-sent) and shared files stage as the next attachment.
    val pendingShare = com.connor.agentmessenger.AgentMessengerApplication.pendingShare.value
    androidx.compose.runtime.LaunchedEffect(pendingShare) {
        if (pendingShare != null) {
            pendingShare.text?.takeIf { it.isNotBlank() }?.let { shared ->
                draft = if (draft.isBlank()) shared else draft + "\n" + shared
            }
            if (pendingShare.files.isNotEmpty()) vm.stageSharedFiles(pendingShare.files)
            com.connor.agentmessenger.AgentMessengerApplication.pendingShare.value = null
        }
    }
    var confirmClear by remember { mutableStateOf(false) }

    // Presence bookkeeping so reply notifications stay quiet while the
    // thread is open and visible.
    androidx.compose.runtime.DisposableEffect(Unit) {
        AppVisibility.visibleAgent = ChatRepo.CONTACT_ID
        onDispose {
            if (AppVisibility.visibleAgent == ChatRepo.CONTACT_ID) {
                AppVisibility.visibleAgent = null
            }
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { vm.addAttachment(it) }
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(connected = chat.connection == ConnectionState.CONNECTED)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(displayAgentName, fontWeight = FontWeight.SemiBold)
                            Text(
                                when (chat.connection) {
                                    ConnectionState.NOT_CONFIGURED -> "not configured"
                                    ConnectionState.CONNECTING -> "connecting…"
                                    ConnectionState.CONNECTED -> "connected"
                                    ConnectionState.UNREACHABLE -> "unreachable"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                maxLines = 1,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                            text = { Text("Clear local history") },
                            onClick = {
                                menuOpen = false
                                confirmClear = true
                            },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            when {
                voice.state == RecordingState.RECORDING -> RecordingBar(
                    elapsedSec = voice.elapsedSec,
                    onSend = { vm.stopRecordingAndTranscribe() },
                    onCancel = { vm.cancelRecording() },
                )
                voice.state == RecordingState.TRANSCRIBING -> TranscribingBar()
                else -> Composer(
                    text = draft,
                    onText = { draft = it },
                    attachment = attachment,
                    onAttach = { pickFile.launch("*/*") },
                    onRemoveAttachment = { vm.removeAttachment() },
                    onSend = {
                        android.util.Log.d("AgentMessenger", "composer onSend: draftLen=%d".format(draft.length))
                        if (draft.isNotBlank()) {
                            val msg = draft
                            draft = ""
                            vm.sendMessage(msg)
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
                chat.messages.isEmpty() && chat.connection == ConnectionState.NOT_CONFIGURED ->
                    NotConfiguredState(onOpenSettings)
                chat.messages.isEmpty() -> EmptyThread(chat.error)
                else -> ChatThread(
                    messages = chat.messages,
                    sending = chat.sending,
                    error = chat.error,
                    sendEpoch = sendEpoch,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear local history") },
            text = { Text("Messages this app sent and received are removed from the app. ${ChatRepo.CONTACT_NAME}'s own history is not touched.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearHistory()
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }
}

// -- the thread: rendering + scroll -----------------------------------------

/**
 * The message list and its scroll controller. Owns the pinned/follow logic
 * (decisions in [ChatScrollTracker]):
 *
 *  - a send queued from this app (the send epoch bumps) always lands the
 *    view on the newest message, even out of reading history;
 *  - while pinned, arrivals (replies, other surfaces' messages) and the
 *    typing indicator keep the view on the newest message;
 *  - a user drag/fling upward unpins, and nothing scrolls until they come
 *    back (or the "Latest" chip, or a new send);
 *  - keyboard/rotation/fold relayouts re-pin only while pinned.
 */
@Composable
internal fun ChatThread(
    messages: List<ChatMessage>,
    sending: Boolean,
    error: String?,
    sendEpoch: Long,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val tracker = remember { ChatScrollTracker() }
    // Mirror of tracker decisions (plus saved across process death, so a
    // restored mid-history position is not yanked to the bottom).
    var pinned by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    // The long-lived collectors below must see the CURRENT message list, not
    // the one captured when their LaunchedEffect first ran.
    val currentMessages by androidx.compose.runtime.rememberUpdatedState(messages)
    // One follow-scroll at a time; restarted (never stacked) on new events.
    // Lives in a scope outside the LaunchedEffects so a key-change restart
    // does not cancel an in-flight follow.
    val scrollJob = remember { mutableStateOf<Job?>(null) }

    fun follow(messageCount: Int, animated: Boolean) {
        scrollJob.value?.cancel()
        scrollJob.value = scope.launch {
            listState.snapToChatBottom(messageCount, animated)
        }
    }

    // User drags set a flag; it stays set until the scroll fully settles,
    // so the settle pass below recomputes pinned only for genuine user
    // scrolls — our own animated follow never unpins. (Drag Stop/Cancel
    // fire at finger-up, but the fling settles later; clearing there would
    // miss the settle for every drag.)
    val userDragging = remember { mutableStateOf(false) }
    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> userDragging.value = true
                else -> {}
            }
        }
    }

    // Settle pass: when scrolling stops after a user gesture, pin/unpin from
    // where the finger (or fling) ended.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .filter { !it }
            .drop(1) // the initial "idle" emission
            .collect {
                if (userDragging.value) {
                    userDragging.value = false
                    val step = tracker.onUserScrollSettled(
                        isChatListAtBottom(listState, currentMessages.size),
                    )
                    pinned = step.pinned
                }
            }
    }

    // The send epoch: a send queued anywhere in the app forces the next
    // applied layout to the bottom (Sending always returns to the bottom).
    LaunchedEffect(sendEpoch) {
        if (sendEpoch > 0) tracker.onSendQueued()
    }

    // Arrivals, typing indicator, first paint.
    LaunchedEffect(messages.size, sending, error) {
        // Wait for the layout that includes the new items so the decision
        // never reads a stale viewport (the old code's scroll-eating race).
        if (messages.isNotEmpty()) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }
                .first { it >= messages.size }
        }
        val step = tracker.onItemsApplied(messages.size, pinned)
        pinned = step.pinned
        when (step.action) {
            ScrollAction.INSTANT -> follow(messages.size, animated = false)
            ScrollAction.ANIMATED -> follow(messages.size, animated = true)
            ScrollAction.NONE -> {
                val typing = tracker.onTypingIndicator(sending, pinned)
                pinned = typing.pinned
                if (typing.action == ScrollAction.ANIMATED) {
                    follow(messages.size, animated = true)
                }
            }
        }
    }

    // Viewport resizes (keyboard open/close, rotation, fold): keep the
    // pinned view on the newest message through the relayout.
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.viewportSize.height }
            .distinctUntilChanged()
            .drop(1) // the initial size
            .collect {
                val step = tracker.onViewportResized(
                    isChatListAtBottom(listState, currentMessages.size),
                    pinned,
                )
                pinned = step.pinned
                if (step.action == ScrollAction.INSTANT) {
                    follow(currentMessages.size, animated = false)
                }
            }
    }

    Box(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("chatList"),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 12.dp,
                vertical = 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(msg)
            }
            if (sending) {
                item { TypingIndicator() }
            }
            error?.let { err ->
                item {
                    Text(
                        err,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
        if (!pinned && messages.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .clickable {
                        pinned = true
                        follow(messages.size, animated = false)
                    },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "Latest",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

// -- message rendering -------------------------------------------------------

@Composable
private fun StatusDot(connected: Boolean) {
    Box(
        Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (connected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary),
    )
}

@Composable
private fun SelectableBubbleText(
    text: String,
    color: Color,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) {
    SelectionContainer {
        Text(text, color = color, style = style)
    }
}

/**
 * Renders one message: user/assistant/system bubbles. Assistant replies get
 * [AssistantBubbleContent]; user messages are plain selectable text.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    msg: ChatMessage,
) {
    val maxBubbleWidth = LocalConfiguration.current.screenWidthDp.dp * 0.8f
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    // Long-press on any message copies its raw text, so a URL can always
    // be lifted out of the chat by hand even if nothing renders it as a
    // link.
    val copyRawMessage = {
        clipboard.setText(AnnotatedString(msg.text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
    when (msg.role) {
        "user" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
        "assistant" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
            Box(
                Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .combinedClickable(onClick = {}, onLongClick = copyRawMessage)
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
 * Renders an agent reply as Markdown text and code blocks. Every URL in
 * the text (bare or markdown) renders as a visible tappable link that
 * opens in the device default browser through an ACTION_VIEW intent.
 * The app never fetches a URL from message text itself: no file card, no
 * inline image load, no HEAD probe. Errors stay plain red text.
 */
@Composable
private fun AssistantBubbleContent(
    msg: ChatMessage,
) {
    val color = if (msg.error) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurface
    if (msg.error) {
        SelectableBubbleText(msg.text, color = color)
        return
    }
    val context = LocalContext.current
    val platformUriHandler = LocalUriHandler.current
    // Link taps go through an explicit ACTION_VIEW intent so they land in
    // the device default browser. If that fails (for example no browser is
    // installed), the raw system error is shown, per Connor's rule that his
    // apps show raw errors. No fallback fetch or copy happens instead.
    val browserUriHandler = remember(platformUriHandler, context) {
        object : UriHandler {
            override fun openUri(uri: String) {
                openUrlInBrowser(context, uri)
            }
        }
    }
    CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides color,
        LocalUriHandler provides browserUriHandler,
    ) {
        Column {
            val segments = remember(msg.id, msg.text) { splitReply(msg.text) }
            segments.forEach { segment ->
                when (segment) {
                    is ReplySegment.Text -> if (segment.markdown.isNotBlank()) {
                        // No SelectionContainer here: it intercepts the
                        // link taps inside the Markdown text.
                        Box {
                            Markdown(
                                content = linkifyMessageText(segment.markdown),
                                modifier = Modifier,
                                components = markdownComponents(
                                    blockQuote = { FullMarkdownBlockQuote(it.content, it.node) },
                                ),
                            )
                        }
                    }
                    is ReplySegment.Code -> CodeBlock(segment.raw)
                }
            }
        }
    }
}

/** The ACTION_VIEW intent a tapped message link fires. */
fun viewIntentFor(url: String): Intent =
    Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))

/** Open [url] in the device default browser; show the raw error on failure. */
fun openUrlInBrowser(context: android.content.Context, url: String) {
    try {
        context.startActivity(viewIntentFor(url))
    } catch (e: Exception) {
        Toast.makeText(context, "$e", Toast.LENGTH_LONG).show()
    }
}

/**
 * One fenced code block, shown verbatim in monospace. The Copy button and
 * a long press on the block both copy the raw code exactly as written.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CodeBlock(raw: String) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val copyRaw = {
        clipboard.setText(AnnotatedString(raw))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = {}, onLongClick = copyRaw)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = copyRaw) { Text("Copy") }
        }
        Text(
            raw,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// -- reply segmenting -------------------------------------------------------

/** One piece of a rendered reply. */
sealed class ReplySegment {
    /** Markdown text, preserved exactly as received (URLs included). */
    data class Text(val markdown: String) : ReplySegment()

    /** A fenced code block's raw content, without the fence lines. */
    data class Code(val raw: String) : ReplySegment()
}

private val MD_IMAGE = Regex("!\\[([^\\]]*)\\]\\((https?://[^)\\s]+)\\)")
private val BARE_URL = Regex("https?://[^\\s<>\"')\\]]+")
private val CODE_FENCE = Regex("```[^\\n]*\\n([\\s\\S]*?)(?:\\n)?```")
private val INLINE_CODE = Regex("```[\\s\\S]*?```|`[^`\\n]*`")

/**
 * Split a reply into markdown text plus fenced code blocks, keeping the
 * text byte for byte as it arrived. Because nothing gets trimmed or
 * extracted here, URLs sitting inside fences remain plain code rather
 * than turning into links, and prose near links keeps its original
 * form. A fence with no closing line swallows everything after it.
 */
fun splitReply(text: String): List<ReplySegment> {
    val segments = mutableListOf<ReplySegment>()
    var cursor = 0
    for (m in CODE_FENCE.findAll(text)) {
        if (m.range.first > cursor) {
            segments.add(ReplySegment.Text(text.substring(cursor, m.range.first)))
        }
        segments.add(ReplySegment.Code(m.groupValues[1]))
        cursor = m.range.last + 1
    }
    if (cursor < text.length) {
        val rest = text.substring(cursor)
        val open = rest.indexOf("```")
        if (open >= 0) {
            if (open > 0) segments.add(ReplySegment.Text(rest.substring(0, open)))
            val afterFence = rest.substring(open + 3)
            val firstNewline = afterFence.indexOf('\n')
            val raw = if (firstNewline >= 0) afterFence.substring(firstNewline + 1) else ""
            segments.add(ReplySegment.Code(raw.removeSuffix("\n")))
        } else {
            segments.add(ReplySegment.Text(rest))
        }
    }
    return segments.ifEmpty { listOf(ReplySegment.Text(text)) }
}

/**
 * Prepare message text for the Markdown renderer so every URL is a
 * tappable browser link: markdown images become links carrying their
 * alt text (or the URL), and bare URLs are wrapped in link syntax.
 * Inline code spans stay untouched, so URLs in code are never linkified.
 * The visible wording is otherwise preserved exactly.
 */
fun linkifyMessageText(markdown: String): String {
    val out = StringBuilder()
    var cursor = 0
    for (m in INLINE_CODE.findAll(markdown)) {
        out.append(linkifyPlainText(markdown.substring(cursor, m.range.first)))
        out.append(m.value)
        cursor = m.range.last + 1
    }
    out.append(linkifyPlainText(markdown.substring(cursor)))
    return out.toString()
}

private fun linkifyPlainText(text: String): String {
    val withImagesAsLinks = MD_IMAGE.replace(text) { m ->
        val alt = m.groupValues[1]
        val url = m.groupValues[2]
        "[${alt.ifBlank { url }}]($url)"
    }
    return wrapBareUrls(withImagesAsLinks)
}

private fun wrapBareUrls(text: String): String {
    val out = StringBuilder()
    var cursor = 0
    for (m in BARE_URL.findAll(text)) {
        val prefix = text.substring(0, m.range.first)
        if (prefix.endsWith("](") || prefix.endsWith("<")) continue
        val url = m.value.trimEnd('.', ',', ';', ':', '!', '?')
        out.append(text, cursor, m.range.first)
        out.append('[').append(url).append("](").append(url).append(')')
        cursor = m.range.first + url.length
    }
    out.append(text, cursor, text.length)
    return out.toString()
}

// -- empty states --------------------------------------------------------------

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
private fun NotConfiguredState(onOpenSettings: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Server not configured",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open Settings")
            }
        }
    }
}

@Composable
private fun EmptyThread(error: String?) {    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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


// -- composer / recording ---------------------------------------------------

@Composable
private fun Composer(
    text: String,
    onText: (String) -> Unit,
    attachment: StagedAttachment?,
    onAttach: () -> Unit,
    onRemoveAttachment: () -> Unit,
    onSend: () -> Unit,
    onDictate: () -> Unit,
) {
    // TextFieldValue wrapper so programmatic changes (transcript insert,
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
        attachment?.let { att ->
            AttachmentChip(att, onRemoveAttachment)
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
            IconButton(onClick = onDictate) {
                Icon(Icons.Filled.Mic, contentDescription = "Record voice message")
            }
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
 * Always a Send button — even while a reply is pending (follow-ups queue
 * server-side on the chat). A quick press sends the message; press-and-hold
 * fills a circular progress ring around the icon, and once the ring completes
 * it starts dictation. A release before completion cancels the ring and sends
 * instead.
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
private fun AttachmentChip(att: StagedAttachment, onRemove: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (att.isImage) "🖼 " else "📎 ") + att.name +
                (att.sizeBytes?.let { " · " + com.connor.agentmessenger.data.ShareIntents.formatSize(it) } ?: ""),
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
