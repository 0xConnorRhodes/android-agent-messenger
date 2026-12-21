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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import com.connor.agentmessenger.data.ChatMessage
import com.connor.agentmessenger.data.ChatRepo
import com.connor.agentmessenger.data.ConnectionState
import com.connor.agentmessenger.data.DownloadState
import com.connor.agentmessenger.data.FileMeta
import com.connor.agentmessenger.data.RecordingState
import com.connor.agentmessenger.data.StagedAttachment
import com.connor.agentmessenger.data.humanBytes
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
import java.net.URLDecoder
import java.util.Locale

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
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val fileMeta by vm.fileMeta.collectAsStateWithLifecycle()
    val sendEpoch by vm.sendEpoch.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val agentName by vm.settings.agentName.collectAsStateWithLifecycle()
    val displayAgentName = agentName.trim().ifBlank { ChatRepo.CONTACT_NAME }

    var draft by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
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
                    downloads = downloads,
                    fileMeta = fileMeta,
                    sendEpoch = sendEpoch,
                    onDownload = { url, name -> vm.startDownload(url, name) },
                    onProbe = { url -> vm.probeFileMeta(url) },
                    onOpenSaved = { state -> openSavedFile(context, state) },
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
    downloads: Map<String, DownloadState>,
    fileMeta: Map<String, FileMeta>,
    sendEpoch: Long,
    onDownload: (url: String, name: String) -> Unit,
    onProbe: (url: String) -> Unit,
    onOpenSaved: (DownloadState) -> Unit,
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
                MessageBubble(msg, downloads, fileMeta, onDownload, onProbe, onOpenSaved)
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

/**
 * Open a downloaded file with whatever app handles its type: a VIEW chooser
 * over the saved content URI. Failures surface raw (the chooser class or
 * message in a toast) instead of a crash.
 */
internal fun openSavedFile(context: android.content.Context, state: DownloadState) {
    val uri = state.savedUri?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
    if (uri == null) {
        android.widget.Toast.makeText(
            context,
            "File not available: no saved location recorded",
            android.widget.Toast.LENGTH_SHORT,
        ).show()
        return
    }
    val type = fileCardType(state.name, null)
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
        .setDataAndType(uri, type)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(
            android.content.Intent.createChooser(intent, "Open ${state.name}"),
        )
    } catch (e: Exception) {
        android.widget.Toast.makeText(
            context,
            "Open failed: $e",
            android.widget.Toast.LENGTH_LONG,
        ).show()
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
@Composable
private fun MessageBubble(
    msg: ChatMessage,
    downloads: Map<String, DownloadState>,
    fileMeta: Map<String, FileMeta>,
    onDownload: (url: String, name: String) -> Unit,
    onProbe: (url: String) -> Unit,
    onOpenSaved: (DownloadState) -> Unit,
) {
    val maxBubbleWidth = LocalConfiguration.current.screenWidthDp.dp * 0.8f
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
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                AssistantBubbleContent(msg, downloads, fileMeta, onDownload, onProbe, onOpenSaved)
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
 * Renders an agent reply: image URLs inline as images, URLs pointing at
 * an actual file as a visible file card (filename, type, size when the
 * server names them; tap to download into shared Downloads; Open for the
 * saved file; raw failure text on errors), and the remaining text as
 * Markdown (headings, lists, code blocks, links, inline formatting),
 * where plain web URLs render as ordinary tappable links. Errors stay
 * plain red text.
 */
@Composable
private fun AssistantBubbleContent(
    msg: ChatMessage,
    downloads: Map<String, DownloadState>,
    fileMeta: Map<String, FileMeta>,
    onDownload: (url: String, name: String) -> Unit,
    onProbe: (url: String) -> Unit,
    onOpenSaved: (DownloadState) -> Unit,
) {
    val color = if (msg.error) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurface
    if (msg.error) {
        SelectableBubbleText(msg.text, color = color)
        return
    }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val platformUriHandler = LocalUriHandler.current
    // A link tap with no browser installed (this tablet, until EinkBro
    // lands) would throw inside the default handler; fall back to copying
    // the URL, which is usually what the tap wanted anyway.
    val safeUriHandler = remember(platformUriHandler, clipboard, context) {
        object : UriHandler {
            override fun openUri(uri: String) {
                try {
                    platformUriHandler.openUri(uri)
                } catch (e: Exception) {
                    clipboard.setText(AnnotatedString(uri))
                    Toast.makeText(context, "No browser available \u2014 link copied", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides color,
        LocalUriHandler provides safeUriHandler,
    ) {
        Column {
            val segments = remember(msg.id, msg.text) { splitReply(msg.text) }
            segments.forEach { segment ->
                when (segment) {
                    is ReplySegment.Text -> if (segment.markdown.isNotBlank()) {
                        SelectionContainer {
                            Markdown(
                                content = linkifyBareUrls(segment.markdown),
                                modifier = Modifier,
                                // Stock blockQuote component drops all but the first
                                // paragraph of a multi-paragraph quote; see
                                // FullMarkdownBlockQuote.
                                components = markdownComponents(
                                    blockQuote = { FullMarkdownBlockQuote(it.content, it.node) },
                                ),
                            )
                        }
                    }
                    is ReplySegment.Image -> InlineImage(
                        segment.url,
                        downloads[segment.url],
                        fileMeta[segment.url],
                        onDownload,
                        onProbe,
                        onOpenSaved,
                    )
                    is ReplySegment.File -> FileCard(
                        url = segment.url,
                        name = segment.name,
                        download = downloads[segment.url],
                        meta = fileMeta[segment.url],
                        onProbe = onProbe,
                        onDownload = { onDownload(segment.url, segment.name) },
                        onOpen = downloads[segment.url]?.takeIf { it.savedUri != null }
                            ?.let { saved -> { onOpenSaved(saved) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineImage(
    url: String,
    download: DownloadState?,
    meta: FileMeta?,
    onDownload: (url: String, name: String) -> Unit,
    onProbe: (url: String) -> Unit,
    onOpenSaved: (DownloadState) -> Unit,
) {
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) {
        // The URL claimed to be an image but refused to render: fall back to
        // a working file card (the old fallback downloaded nothing).
        FileCard(
            url = url,
            name = urlName(url),
            download = download,
            meta = meta,
            onProbe = onProbe,
            onDownload = { onDownload(url, urlName(url)) },
            onOpen = download?.takeIf { it.savedUri != null }?.let { saved -> { onOpenSaved(saved) } },
        )
        return
    }
    SubcomposeAsyncImage(
        model = url,
        contentDescription = "attached image",
        contentScale = ContentScale.FillWidth,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp)),
        loading = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        },
        error = { failed = true },
    )
}

@Composable
private fun FileCard(
    url: String,
    name: String,
    download: DownloadState?,
    meta: FileMeta?,
    onProbe: (url: String) -> Unit,
    onDownload: () -> Unit,
    onOpen: (() -> Unit)? = null,
) {
    // One HEAD probe per URL, on first render: fills the type/size line.
    LaunchedEffect(url) { onProbe(url) }
    val state = download
    val typeLabel = fileCardType(name, meta)
    val sizeLabel = meta?.sizeBytes?.takeIf { it >= 0 }?.let { humanBytes(it) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(enabled = state?.status != DownloadState.Status.DOWNLOADING, onClick = onDownload)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (state?.status) {
            DownloadState.Status.DOWNLOADING -> CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
            )
            DownloadState.Status.DONE -> Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp),
            )
            DownloadState.Status.FAILED -> Icon(
                Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            else -> Icon(
                Icons.Filled.InsertDriveFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(typeLabel, sizeLabel).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            when (state?.status) {
                DownloadState.Status.DOWNLOADING -> {
                    Text(
                        "Downloading ${state.progress}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                    LinearProgressIndicator(
                        progress = { (state.progress ?: 0) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    )
                }
                DownloadState.Status.DONE -> Text(
                    state.savedTo?.let { "Saved to $it" } ?: "Downloaded",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
                DownloadState.Status.FAILED -> {
                    // Raw failure text: exactly what the server/network said.
                    state.error?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        "Tap to retry",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                }
                else -> Text(
                    "Tap to download",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
            }
        }
        if (state?.status == DownloadState.Status.DONE && onOpen != null) {
            TextButton(onClick = onOpen) {
                Icon(
                    Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("Open")
            }
        }
    }
}

// -- reply segmenting --------------------------------------------------------

/** One piece of a rendered reply. */
sealed class ReplySegment {
    /** Markdown text with URLs removed. */
    data class Text(val markdown: String) : ReplySegment()

    /** An image URL: rendered inline. */
    data class Image(val url: String) : ReplySegment()

    /** A URL pointing at an actual file: rendered as a file card that downloads on tap. */
    data class File(val url: String, val name: String) : ReplySegment()
}

private val MD_IMAGE = Regex("!\\[[^\\]]*\\]\\((https?://[^)\\s]+)\\)")
private val MD_LINK = Regex("\\[([^\\]]+)\\]\\((https?://[^)\\s]+)\\)")
private val BARE_URL = Regex("https?://[^\\s<>\"')\\]]+")
private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp")
/** Extensions that make a URL an actual downloadable file, not a web page:
 *  archives, media, documents, and data/code/text files (json included —
 *  the notes-settings blob case). Web pages (html/php/asp…) stay links. */
private val FILE_EXTS = setOf(
    "apk", "zip", "tar", "gz", "bz2", "xz", "7z", "rar", "pdf",
    "mp3", "m4a", "wav", "ogg", "oga", "flac",
    "mp4", "m4v", "mkv", "mov", "webm",
    "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub", "dmg", "iso", "img",
    "json", "jsonl", "ndjson", "txt", "text", "log", "csv", "tsv",
    "md", "markdown", "org", "rst", "yaml", "yml", "xml", "toml", "ini",
    "conf", "cfg", "properties", "plist", "env", "sql",
    "py", "kt", "kts", "java", "js", "mjs", "cjs", "ts", "tsx", "jsx",
    "c", "h", "cpp", "hpp", "rs", "go", "rb", "sh", "bash", "zsh", "fish",
    "ps1", "bat", "nix", "ipynb", "lua", "r",
    "jar", "deb", "rpm", "ttf", "otf", "woff", "woff2",
    "eml", "ics", "vcf", "srt", "vtt",
)

/**
 * Split a reply into markdown text and URL segments. Markdown images and
 * image URLs become [ReplySegment.Image]; URLs pointing at an actual file
 * (by extension) become [ReplySegment.File]; every other URL stays in the
 * text, where it renders as an ordinary link. The matched syntax of image
 * and file URLs is removed from the text around them.
 */
fun splitReply(text: String): List<ReplySegment> {
    data class Hit(val range: IntRange, val segment: ReplySegment)

    val hits = mutableListOf<Hit>()
    MD_IMAGE.findAll(text).forEach { m ->
        hits.add(Hit(m.range, ReplySegment.Image(m.groupValues[1])))
    }
    MD_LINK.findAll(text).forEach { m ->
        val label = m.groupValues[1]
        val url = m.groupValues[2]
        when {
            url.isImageUrl() -> hits.add(Hit(m.range, ReplySegment.Image(url)))
            url.isFileUrl() -> hits.add(
                Hit(
                    m.range,
                    ReplySegment.File(url, if (label.isBlank() || label == url) urlName(url) else label),
                ),
            )
        }
    }
    BARE_URL.findAll(text).forEach { m ->
        val url = m.value.trimEnd('.', ',', ';', ':', '!', '?')
        // Skip URLs already captured by a markdown construct overlapping this range.
        if (hits.none { it.range.intersects(m.range) }) {
            when {
                url.isImageUrl() -> hits.add(Hit(m.range, ReplySegment.Image(url)))
                url.isFileUrl() -> hits.add(Hit(m.range, ReplySegment.File(url, urlName(url))))
            }
        }
    }
    val sorted = hits.sortedBy { it.range.first }
    val segments = mutableListOf<ReplySegment>()
    var cursor = 0
    for (hit in sorted) {
        if (hit.range.first < cursor) continue // overlapping (markdown link inside already-taken span)
        if (hit.range.first > cursor) {
            segments.add(ReplySegment.Text(text.substring(cursor, hit.range.first).trim()))
        }
        segments.add(hit.segment)
        cursor = hit.range.last + 1
    }
    if (cursor < text.length) segments.add(ReplySegment.Text(text.substring(cursor).trim()))
    return segments.ifEmpty { listOf(ReplySegment.Text(text)) }
}

private fun IntRange.intersects(other: IntRange): Boolean =
    first <= other.last && other.first <= last

private fun String.isImageUrl(): Boolean {
    val path = substringBefore('?').substringBefore('#')
    val ext = path.substringAfterLast('.', "").lowercase(Locale.US)
    return ext in IMAGE_EXTS
}

private fun String.isFileUrl(): Boolean {
    val path = substringBefore('?').substringBefore('#')
    val ext = path.substringAfterLast('.', "").lowercase(Locale.US)
    return ext in FILE_EXTS
}

private fun urlName(url: String): String {
    val path = url.substringBefore('?').substringBefore('#')
    val raw = path.substringAfterLast('/')
    val name = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull() ?: raw
    return name.ifBlank { path.ifBlank { url } }
}

/**
 * Wrap bare web URLs in markdown link syntax so the renderer makes them
 * tappable links. Code spans stay untouched, and so do URLs already inside
 * markdown link syntax or an autolink.
 */
private fun linkifyBareUrls(markdown: String): String {
    val code = Regex("```[\\s\\S]*?```|`[^`\\n]*`")
    val out = StringBuilder()
    var cursor = 0
    for (m in code.findAll(markdown)) {
        out.append(wrapBareUrls(markdown.substring(cursor, m.range.first)))
        out.append(m.value)
        cursor = m.range.last + 1
    }
    out.append(wrapBareUrls(markdown.substring(cursor)))
    return out.toString()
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
