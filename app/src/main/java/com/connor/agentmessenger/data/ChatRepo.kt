package com.connor.agentmessenger.data

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.connor.agentmessenger.notifications.AppVisibility
import com.connor.agentmessenger.notifications.ReplyNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID

/** Whether the app holds a usable server connection. */
enum class ConnectionState { NOT_CONFIGURED, CONNECTING, CONNECTED, UNREACHABLE }

data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    /** True while a send awaits its reply (typing indicator). */
    val sending: Boolean = false,
    val connection: ConnectionState = ConnectionState.NOT_CONFIGURED,
    /** Sticky error for the last failed send, shown in the thread. */
    val error: String? = null,
)

/**
 * The one conversation with the agent's main chat, shared by the UI and the
 * notification receiver. Owns the API client, the local history, the send /
 * poll engine and the optional SSE stream.
 *
 * Send flow (endpoint contract): POST /api/send returns the reply at 200;
 * on 202 / 524 / a lost held request (Cloudflare kills at ~100s) the reply
 * is recovered by polling GET /api/pending; on 409 the previous send was
 * still holding the chat, so its reply is consumed first and our send
 * retried. Replies ALSO arrive on the stream (dedupe by text within a
 * window handles either arrival order).
 */
object ChatRepo {

    private const val TAG = "AgentMessenger"

    /** Who the main chat is with (display name). */
    const val CONTACT_NAME = "Agent"

    /** Stable conversation key for notifications/deep links. The value
     *  predates the generic agent naming; changing it would orphan the
     *  existing notification, shortcut, and deep-link identity. */
    const val CONTACT_ID = "winter"

    private lateinit var appContext: Context

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The one settings store; the ViewModel reads it from here too, so a
     *  save is visible to the send/poll engine immediately. */
    lateinit var settings: SettingsStore
        private set

    private lateinit var history: ChatStore

    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()

    /** HEAD-probe results for reply file links, keyed by URL. Lazily filled
     *  by [probeFileMeta] when a file card first renders. */
    private val _fileMeta = MutableStateFlow<Map<String, FileMeta>>(emptyMap())
    val fileMeta: StateFlow<Map<String, FileMeta>> = _fileMeta.asStateFlow()
    private val probing = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Bumped every time THIS app queues a send (composer, voice transcript,
    *  notification reply). The chat screen watches it to force the scroll to
    *  the newest message — sending always returns to the bottom, even when
    *  the user was reading history. */
    private val _sendEpoch = MutableStateFlow(0L)
    val sendEpoch: StateFlow<Long> = _sendEpoch.asStateFlow()

    private var api: ApiClient? = null
    private var streamJob: Job? = null
    private var sendJob: Job? = null

    /** Delivered reply texts -> epochMillis, for send-response vs stream dedupe. */
    private val recentReplies = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>) =
            size > 64
    }

    /** Texts we sent (trimmed) -> epochMillis. The endpoint suppresses
     *  echoes of its own sends by exact text match; a trimmed/persisted
     *  display_text variant can slip through, so the app double-guards. */
    private val recentSends = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>) =
            size > 64
    }

    /** Stream message ids already applied (reconnects replay nothing, but the
     *  send response and the stream can both carry the same reply). */
    private val seenStreamIds = object : LinkedHashMap<String, Boolean>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>) =
            size > 256
    }

    private const val DEDUPE_WINDOW_MS = 120_000L

    /** Called once from [com.connor.agentmessenger.AgentMessengerApplication]. */
    fun init(context: Context) {
        appContext = context.applicationContext
        settings = SettingsStore(appContext)
        history = ChatStore(appContext.filesDir)
        _state.update { it.copy(messages = history.load()) }
        if (settings.configured) {
            rebuildApi()
            recoverPendingAfterRestart()
        }
    }

    private fun rebuildApi() {
        api = ApiClient(settings.baseUrl, settings.token.value)
        _state.update { it.copy(connection = ConnectionState.CONNECTING, error = null) }
        startStream()
    }

    /**
     * A send in flight when the process died (Doze kill, swipe-away) leaves
     * an unanswered user message as the last history entry. The server-side
     * worker keeps running past the request, so poll the pending slot briefly
     * on restart to recover a reply that landed meanwhile.
     */
    private fun recoverPendingAfterRestart() {
        if (_state.value.messages.lastOrNull()?.role != "user") return
        _state.update { it.copy(sending = true) }
        scope.launch {
            val recovered = pollUntilSettled(timeoutMs = 3 * 60_000L, intervalMs = 5_000L)
            if (recovered != null) {
                deliverReply(recovered)
            } else {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    /** Persist new settings and (re)connect. */
    fun onSettingsSaved() {
        if (!settings.configured) return
        streamJob?.cancel()
        rebuildApi()
    }

    // -- history -------------------------------------------------------------

    private fun appendMessage(msg: ChatMessage) {
        _state.update { it.copy(messages = it.messages + msg) }
        history.save(_state.value.messages)
    }

    /** Drop the local history (Settings › clear; the server keeps its own). */
    fun clearHistory() {
        history.clear()
        _state.update { it.copy(messages = emptyList(), error = null) }
    }

    // -- sending ---------------------------------------------------------------

    /**
     * Send [text] (with an optional pre-uploaded attachment). Appends the user
     * bubble optimistically, then runs the send/poll engine. Safe to call from
     * the composer or the notification's inline reply.
     */
    fun sendMessage(text: String, attachmentId: String? = null) {
        Log.d(TAG, "sendMessage: len=%d att=%s configured=%s".format(text.length, attachmentId != null, settings.configured))
        if (text.isBlank()) return
        if (!settings.configured) {
            _state.update { it.copy(error = "Server not configured — open Settings") }
            return
        }
        AppVisibility.clearBackgrounded()
        val trimmed = text.trim()
        synchronized(recentSends) { recentSends[trimmed] = System.currentTimeMillis() }
        appendMessage(ChatMessage(uuid(), "user", trimmed, System.currentTimeMillis()))
        _state.update { it.copy(sending = true, error = null) }
        _sendEpoch.update { it + 1 }
        sendJob?.cancel()
        sendJob = scope.launch { runSend(trimmed, attachmentId) }
    }

    private suspend fun runSend(text: String, attachmentId: String?) {
        Log.d(TAG, "runSend entered")
        val client = api ?: return
        var attempts = 0
        while (attempts < 3 && kotlinx.coroutines.currentCoroutineContext().isActive) {
            attempts++
            Log.d(TAG, "runSend attempt=%d".format(attempts))
            when (val outcome = client.send(text, attachmentId)) {
                is ApiClient.SendOutcome.Reply -> {
                    deliverReply(outcome.text)
                    return
                }
                ApiClient.SendOutcome.Poll -> {
                    val reply = pollUntilSettled()
                    if (reply == null) {
                        failSend("No reply within the wait window — the reply may still land in the main chat")
                    } else {
                        deliverReply(reply)
                    }
                    return
                }
                ApiClient.SendOutcome.Busy -> {
                    // Our message never went out; the previous send's reply is
                    // about to land. Deliver it, then retry ours.
                    val previous = pollUntilSettled(timeoutMs = 120_000)
                    if (previous != null) deliverReply(previous)
                    _state.update { it.copy(sending = true) }
                    // loop: retry our send
                }
                is ApiClient.SendOutcome.HttpError -> {
                    failSend(outcome.describe())
                    return
                }
                is ApiClient.SendOutcome.NetworkError -> {
                    failSend("Network error: ${outcome.message}")
                    return
                }
            }
        }
        failSend("Could not send — another message was still waiting")
    }

    /**
     * Poll /api/pending until a reply (or an explicit empty answer) lands.
     * Null on timeout — the reply may still arrive later, but the user has
     * waited long enough for an answer.
     */
    private suspend fun pollUntilSettled(
        timeoutMs: Long = 15 * 60_000L,
        intervalMs: Long = 3_000L,
    ): String? {
        val client = api ?: return null
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline &&
            kotlinx.coroutines.currentCoroutineContext().isActive
        ) {
            when (val p = client.pending()) {
                is ApiClient.PendingOutcome.Reply -> return p.text
                ApiClient.PendingOutcome.Empty -> return ""
                null -> delay(intervalMs)
            }
        }
        return null
    }

    /** Apply a reply that just arrived (from the send response or the stream). */
    private fun deliverReply(text: String) {
        Log.d(TAG, "deliverReply: len=%d".format(text.length))
        _state.update { it.copy(sending = false, connection = ConnectionState.CONNECTED) }
        if (text.isEmpty()) {
            appendMessage(
                ChatMessage(uuid(), "system", "($CONTACT_NAME replied without text)", System.currentTimeMillis()),
            )
            return
        }
        if (isDuplicate(text)) return
        rememberReply(text)
        appendMessage(ChatMessage(uuid(), "assistant", text, System.currentTimeMillis()))
        ReplyNotifier.notifyIfUnwatched(appContext, text)
    }

    private fun ApiClient.SendOutcome.HttpError.describe(): String = when (code) {
        401 -> "Unauthorized — check the token in Settings"
        502 -> "Server error: $message"
        else -> "HTTP $code: $message"
    }

    private fun failSend(message: String) {
        Log.w(TAG, "send failed: %s".format(message))
        _state.update { it.copy(sending = false, error = message) }
    }

    private fun isDuplicate(text: String): Boolean = synchronized(recentReplies) {
        val last = recentReplies[text] ?: return false
        System.currentTimeMillis() - last < DEDUPE_WINDOW_MS
    }

    private fun rememberReply(text: String) {
        synchronized(recentReplies) { recentReplies[text] = System.currentTimeMillis() }
    }

    // -- stream ----------------------------------------------------------------

    private fun startStream() {
        streamJob?.cancel()
        streamJob = scope.launch {
            var backoff = 2_000L
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                val client = api ?: break
                when (val started = client.stream(::onStreamEvent, onOpen = {
                    _state.update { it.copy(connection = ConnectionState.CONNECTED) }
                })) {
                    is ApiClient.StreamStart.Ok -> {
                        backoff = 2_000L
                        // Stream ended (EOF / drop) — reconnect after a pause.
                        delay(backoff)
                    }
                    is ApiClient.StreamStart.Unavailable -> {
                        if (started.code == 401 || started.code == 403) {
                            _state.update {
                                it.copy(connection = ConnectionState.NOT_CONFIGURED)
                            }
                            break // bad token: Settings, not retry
                        }
                        // No stream on this endpoint, or network down: stay
                        // quiet, the send/poll path works without it. Retry
                        // gently so a later deployment is picked up.
                        markUnreachableIfStillConnecting()
                        delay(60_000L)
                    }
                }
            }
        }
    }

    private fun markUnreachableIfStillConnecting() {
        _state.update {
            if (it.connection == ConnectionState.CONNECTING) {
                it.copy(connection = ConnectionState.UNREACHABLE)
            } else {
                it
            }
        }
    }

    private fun onStreamEvent(event: ApiClient.StreamEvent) {
        Log.d(TAG, "stream event role=%s len=%d".format(event.role, event.text.length))
        val id = event.messageId
        if (id != null) {
            synchronized(seenStreamIds) {
                if (seenStreamIds.containsKey(id)) return
                seenStreamIds[id] = true
            }
        }
        when (event.role) {
            "user" -> {
                // A message sent from another surface (phone, watch relay).
                // The endpoint suppresses OUR echoes, but a text-variant
                // echo can slip through its exact match — drop anything
                // that equals one of our own recent sends.
                val ours = synchronized(recentSends) {
                    val last = recentSends[event.text.trim()]
                    last != null &&
                        System.currentTimeMillis() - last < DEDUPE_WINDOW_MS
                }
                if (ours) return
                if (event.text.isNotBlank()) {
                    appendMessage(ChatMessage(uuid(), "user", event.text, System.currentTimeMillis()))
                }
            }
            else -> deliverReply(event.text)
        }
    }

    // -- uploads ----------------------------------------------------------------

    suspend fun uploadAttachment(part: UploadPart): String {
        val client = api ?: throw IOException("Server not configured")
        return client.attach(part)
    }

    suspend fun transcribe(part: UploadPart): String {
        val client = api ?: throw IOException("Server not configured")
        return client.transcribe(part)
    }

    // -- downloads ----------------------------------------------------------------

    fun downloadState(url: String): DownloadState? = _downloads.value[url]

    /** One best-effort HEAD probe per URL, fired when a file card renders.
    *  Failures land as an empty [FileMeta] (no retry): the card shows the
    *  filename and a guessed type without size. */
    fun probeFileMeta(url: String) {
        if (_fileMeta.value.containsKey(url)) return
        if (!probing.add(url)) return
        scope.launch {
            val meta = try {
                api?.probe(url) ?: FileMeta()
            } catch (e: Exception) {
                FileMeta()
            }
            _fileMeta.update { it + (url to meta) }
            probing.remove(url)
        }
    }

    /** Download a reply's file link into shared storage (Downloads). */
    fun startDownload(url: String, name: String) {
        val current = _downloads.value[url]
        if (current?.status == DownloadState.Status.DOWNLOADING) return
        _downloads.update { it + (url to DownloadState(url, name, DownloadState.Status.DOWNLOADING)) }
        scope.launch {
            try {
                val staged = File(appContext.cacheDir, "downloads").apply { mkdirs() }
                    .resolve("${System.currentTimeMillis()}-${name.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "attachment" }}")
                val client = api ?: throw IOException("Server not configured")
                val bytes = client.download(url, staged) { p ->
                    _downloads.update {
                        it + (url to (it[url]?.copy(progress = p) ?: DownloadState(url, name, DownloadState.Status.DOWNLOADING, p)))
                    }
                }
                val saved = publishToDownloads(staged, name, bytes)
                staged.delete()
                _downloads.update {
                    it + (url to DownloadState(
                        url, name, DownloadState.Status.DONE, 100,
                        savedTo = saved?.displayPath, savedUri = saved?.uri,
                    ))
                }
            } catch (e: Exception) {
                Log.w(TAG, "download failed %s: %s".format(url, e.message))
                _downloads.update {
                    it + (url to (it[url]?.copy(status = DownloadState.Status.FAILED, error = e.message) ?: DownloadState(url, name, DownloadState.Status.FAILED, error = e.message)))
                }
            }
        }
    }

    /** Move the staged file into the shared Downloads collection. */
    private fun publishToDownloads(staged: File, name: String, @Suppress("UNUSED_PARAMETER") bytes: Long): PublishedFile? {
        return runCatching {
            val resolver = appContext.contentResolver
            val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "attachment" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeForName(safeName))
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Downloads insert failed")
                resolver.openOutputStream(uri)?.use { out ->
                    staged.inputStream().use { it.copyTo(out) }
                } ?: throw IOException("Downloads stream failed")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                PublishedFile("Downloads/$safeName", uri.toString())
            } else {
                val dir = File(
                    android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS,
                    ).absolutePath,
                )
                dir.mkdirs()
                var target = File(dir, safeName)
                var i = 1
                while (target.exists()) {
                    val dot = safeName.lastIndexOf('.')
                    target = if (dot > 0) {
                        File(dir, "${safeName.substring(0, dot)}-$i${safeName.substring(dot)}")
                    } else {
                        File(dir, "$safeName-$i")
                    }
                    i++
                }
                staged.copyTo(target, overwrite = true)
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    appContext, "${appContext.packageName}.fileprovider", target,
                )
                PublishedFile(target.absolutePath, uri.toString())
            }
        }.getOrElse {
            Log.w(TAG, "publish to Downloads failed: ${it.message}")
            null
        }
    }

    private fun uuid(): String = UUID.randomUUID().toString()
}
