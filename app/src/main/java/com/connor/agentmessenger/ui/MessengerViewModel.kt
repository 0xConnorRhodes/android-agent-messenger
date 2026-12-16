package com.connor.agentmessenger.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connor.agentmessenger.data.AgentStatus
import com.connor.agentmessenger.data.ApiClient
import com.connor.agentmessenger.data.AudioRecorder
import com.connor.agentmessenger.data.ChannelDetail
import com.connor.agentmessenger.data.ChannelSummary
import com.connor.agentmessenger.data.ChatMessage
import com.connor.agentmessenger.data.Skill
import com.connor.agentmessenger.data.Favorites
import com.connor.agentmessenger.data.LocalTranscriber
import com.connor.agentmessenger.data.RecordingState
import com.connor.agentmessenger.data.RecordingService
import com.connor.agentmessenger.data.StagedAttachment
import com.connor.agentmessenger.data.SttEngine
import com.connor.agentmessenger.data.ThreadSummary
import com.connor.agentmessenger.data.UploadPart
import com.connor.agentmessenger.data.VoiceState
import com.connor.agentmessenger.notifications.ReplyNotifier
import com.connor.agentmessenger.notifications.AppVisibility
import com.connor.agentmessenger.telemetry.Telemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val MAX_ATTACHMENT_BYTES = 20L * 1024 * 1024

data class ThreadState(
    val threadId: String? = null,
    val title: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val threads: List<ThreadSummary> = emptyList(),
    val running: Boolean = false,
    /** True while a server-owned generation is in flight (polled, not streamed). */
    val generating: Boolean = false,
    /** Server-side generation id while a reply is in flight. */
    val runId: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** Attachments staged for the next send. */
    val attachments: List<StagedAttachment> = emptyList(),
    /** This agent's skills (slash-command picker in 1:1 chats). */
    val skills: List<Skill> = emptyList(),
    /** Read-only view of a muse-origin thread (composer hidden). */
    val muse: Boolean = false,
)

data class ChannelState(
    val name: String = "",
    val members: List<String> = emptyList(),
    val messages: List<ChatMessage> = emptyList(),
    val generating: Boolean = false,
    val queue: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** Member skill union (slash-command picker data). */
    val skills: List<Skill> = emptyList(),
)

data class UiState(
    val agents: List<AgentStatus> = emptyList(),
    val threads: Map<String, ThreadState> = emptyMap(),
    val channels: List<ChannelSummary> = emptyList(),
    val channelStates: Map<String, ChannelState> = emptyMap(),
    val refreshing: Boolean = false,
)

class MessengerViewModel(app: Application) : AndroidViewModel(app) {
    private val api = ApiClient()
    private val recorder = AudioRecorder(app)

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val _voice = MutableStateFlow(VoiceState())
    val voice: StateFlow<VoiceState> = _voice.asStateFlow()

    /** The one favorited agent (drives the quick-voice launcher shortcut). */
    private val _favorite = MutableStateFlow<String?>(Favorites.get(app))
    val favorite: StateFlow<String?> = _favorite.asStateFlow()

    private var recordingJob: Job? = null

    /** Foreground poll loops, one per agent, watching an in-flight generation. */
    private val pollJobs = mutableMapOf<String, Job>()

    private fun thread(agent: String): ThreadState = _ui.value.threads[agent] ?: ThreadState()

    private fun mutThread(agent: String, block: (ThreadState) -> ThreadState) {
        _ui.update { ui ->
            val cur = ui.threads[agent] ?: ThreadState()
            ui.copy(threads = ui.threads + (agent to block(cur)))
        }
    }

    // -- channels ----------------------------------------------------------

    private fun channelState(id: String): ChannelState =
        _ui.value.channelStates[id] ?: ChannelState()

    private fun mutChannel(id: String, block: (ChannelState) -> ChannelState) {
        _ui.update { ui ->
            val cur = ui.channelStates[id] ?: ChannelState()
            ui.copy(channelStates = ui.channelStates + (id to block(cur)))
        }
    }

    /** Channel list for the Channels tab (newest first, archived excluded). */
    fun refreshChannels() {
        viewModelScope.launch {
            val channels = runCatching { api.channels() }.getOrDefault(emptyList())
            _ui.update { it.copy(channels = channels) }
        }
    }

    /** Open a channel: load its transcript, reattach polling if turns are live. */
    fun openChannel(id: String) {
        mutChannel(id) { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val detail = api.channel(id)
                mutChannel(id) {
                    it.copy(
                        loading = false,
                        name = detail.name,
                        members = detail.members,
                        messages = detail.messages,
                        generating = detail.generating,
                        queue = detail.queue,
                    )
                }
                if (detail.generating || detail.queue.isNotEmpty()) attachChannelPoll(id)
                refreshChannelSkills(id)
            } catch (e: Exception) {
                mutChannel(id) { it.copy(loading = false, error = e.message ?: "load failed") }
            }
        }
    }

    /** Channel member management: add/remove, then refresh the skill union. */
    fun patchChannelMembers(id: String, add: List<String>, remove: List<String>) {
        viewModelScope.launch {
            try {
                val members = api.patchChannelMembers(id, add, remove)
                mutChannel(id) { it.copy(members = members) }
                refreshChannelSkills(id)
            } catch (e: Exception) {
                mutChannel(id) { it.copy(error = e.message ?: "members update failed") }
            }
        }
    }

    /** Membership signature the current [ChannelState.skills] was fetched for. */
    private val skillsForMembers = mutableMapOf<String, String>()

    private suspend fun refreshChannelSkills(id: String) {
        val skills = runCatching { api.channelSkills(id) }.getOrDefault(emptyList())
        mutChannel(id) { it.copy(skills = skills) }
        skillsForMembers[id] = _ui.value.channelStates[id]?.members?.joinToString(",").orEmpty()
    }

    fun sendChannelMessage(id: String, text: String) {
        if (text.isBlank()) return
        AppVisibility.clearBackgrounded()
        val userMsg = ChatMessage(id = uuid(), role = "user", author = "user", text = text)
        mutChannel(id) { it.copy(messages = it.messages + userMsg, generating = true, error = null) }
        viewModelScope.launch {
            try {
                val result = api.sendChannel(id, text)
                mutChannel(id) { it.copy(messages = result.messages, generating = true) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                mutChannel(id) { it.copy(generating = false, error = e.message ?: "send failed") }
            }
            attachChannelPoll(id)
        }
    }

    fun abortChannel(id: String) {
        channelPollJobs.remove(id)?.cancel()
        viewModelScope.launch { api.abortChannel(id) }
        mutChannel(id) { it.copy(generating = false, queue = emptyList()) }
    }

    fun archiveChannel(id: String) {
        viewModelScope.launch {
            api.archiveChannel(id)
            refreshChannels()
        }
    }

    /** Presence heartbeat while the channel screen is visible. */
    fun touchChannelPresence(id: String) {
        viewModelScope.launch { api.touchChannelPresence(id) }
    }

    /** Create a channel; [onCreated] receives the new channel id (main thread). */
    fun createChannel(name: String, members: List<String>, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val created = api.createChannel(name, members)
                refreshChannels()
                onCreated(created.id)
            } catch (e: Exception) {
                mutChannel("new") { it.copy(error = e.message ?: "create failed") }
            }
        }
    }

    /** One poll job per channel (keyed by id, like the agent poll jobs). */
    private val channelPollJobs = mutableMapOf<String, Job>()

    private fun attachChannelPoll(id: String) {
        channelPollJobs.remove(id)?.cancel()
        channelPollJobs[id] = viewModelScope.launch(Dispatchers.IO) { pollChannel(id) }
    }

    /** Poll GET /channels/{id} until the queue drains and nothing generates. */
    private suspend fun pollChannel(id: String) {
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            delay(FOREGROUND_POLL_MS)
            val detail: ChannelDetail = runCatching { api.channel(id) }.getOrNull() ?: continue
            mutChannel(id) {
                it.copy(
                    name = detail.name,
                    members = detail.members,
                    messages = detail.messages,
                    generating = detail.generating,
                    queue = detail.queue,
                )
            }
            // Membership changed → the skill union changed too.
            val sig = detail.members.joinToString(",")
            if (skillsForMembers[id] != sig) refreshChannelSkills(id)
            if (!detail.generating && detail.queue.isEmpty()) {
                refreshChannels()
                return
            }
        }
    }

    // -- agents / contacts -------------------------------------------------

    fun refreshAgents() {
        viewModelScope.launch {
            _ui.update { it.copy(refreshing = true) }
            try {
                _ui.update { it.copy(agents = api.agents()) }
            } catch (e: Exception) {
                // Contacts list failure is non-fatal; keep whatever we had.
            } finally {
                _ui.update { it.copy(refreshing = false) }
            }
        }
    }

    // -- thread ------------------------------------------------------------

    fun openThread(agent: String) {
        mutThread(agent) { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val active = api.activeThread(agent)
                val threads = runCatching { api.listThreads(agent) }.getOrDefault(emptyList())
                mutThread(agent) { t ->
                    t.copy(
                        loading = false,
                        threadId = active.threadId,
                        title = active.title,
                        messages = active.messages,
                        threads = threads,
                        running = active.running || active.generating,
                        generating = active.generating,
                        runId = active.runId,
                    )
                }
                // Slash-command picker data (fire and forget).
                launch {
                    val skills = runCatching { api.agentSkills(agent) }.getOrDefault(emptyList())
                    mutThread(agent) { it.copy(skills = skills) }
                }
                // Reattach to an in-flight generation after process death / reopen.
                val runId = active.runId
                if (active.generating && !runId.isNullOrBlank()) {
                    attachRun(agent, runId)
                }
            } catch (e: Exception) {
                mutThread(agent) { it.copy(loading = false, error = e.message ?: "load failed") }
            }
        }
    }

    /** Presence heartbeat while the thread screen is visible (Phase D). */
    fun touchPresence(agent: String) {
        val tid = thread(agent).threadId ?: return
        viewModelScope.launch { api.touchPresence(agent, tid) }
    }

    private fun refreshThreads(agent: String) {
        viewModelScope.launch {
            val threads = runCatching { api.listThreads(agent) }.getOrDefault(emptyList())
            mutThread(agent) { it.copy(threads = threads) }
        }
    }

    /** Start a fresh conversation: files the current one, opens a new empty thread. */
    fun newConversation(agent: String) {
        // Drop the previous session's history immediately so the user sees a
        // fresh, empty thread right away instead of stale messages lingering
        // while the new thread is created server-side.
        mutThread(agent) {
            it.copy(
                threadId = null,
                title = "",
                messages = emptyList(),
                loading = false,
                error = null,
            )
        }
        viewModelScope.launch {
            try {
                val fresh = api.createThread(agent)
                mutThread(agent) {
                    it.copy(
                        threadId = fresh.threadId,
                        title = "",
                        messages = emptyList(),
                        error = null,
                    )
                }
                refreshThreads(agent)
            } catch (e: Exception) {
                // createThread can 404 on some backends while the empty thread
                // stays perfectly usable (the first send spins up the active
                // thread). Don't surface that as an error before the user has
                // even sent a first message — it just looks broken.
            }
        }
    }

    /** Resume a previous session by id: activates it server-side and loads its history. */
    fun openSession(agent: String, threadId: String) {
        // Hide the currently-visible chat immediately; show a spinner while we
        // load the selected session so no stale (wrong-session) history shows.
        mutThread(agent) {
            it.copy(
                threadId = null,
                title = "",
                messages = emptyList(),
                loading = true,
                error = null,
            )
        }
        viewModelScope.launch {
            try {
                val t = try {
                    api.activateThread(agent, threadId)
                } catch (e: Exception) {
                    // Muse-origin threads refuse activation (403); open them
                    // read-only via the direct fetch instead.
                    val fetched = runCatching { api.fetchThread(agent, threadId) }.getOrNull()
                    if (fetched?.origin == "muse") fetched else throw e
                }
                mutThread(agent) {
                    it.copy(
                        threadId = t.threadId,
                        title = t.title,
                        messages = t.messages,
                        loading = false,
                        error = null,
                        muse = t.origin == "muse",
                    )
                }
                refreshThreads(agent)
            } catch (e: Exception) {
                mutThread(agent) { it.copy(loading = false, error = e.message ?: "open session failed") }
            }
        }
    }

    fun deleteSession(agent: String, threadId: String) {
        viewModelScope.launch {
            try {
                api.deleteThread(agent, threadId)
                val cur = thread(agent)
                if (cur.threadId == threadId) {
                    // Deleted the active thread: clear local view; next send spins up a new one.
                    mutThread(agent) {
                        it.copy(threadId = null, title = "", messages = emptyList())
                    }
                }
                refreshThreads(agent)
            } catch (e: Exception) {
                mutThread(agent) { it.copy(error = e.message ?: "delete failed") }
            }
        }
    }

    fun stopSession(agent: String) {
        viewModelScope.launch {
            try {
                api.stop(agent)
                mutThread(agent) { it.copy(running = false) }
            } catch (e: Exception) {
                // best-effort
            }
        }
    }

    fun abortStream(agent: String) {
        pollJobs.remove(agent)?.cancel()
        viewModelScope.launch { runCatching { api.abort(agent) } }
        mutThread(agent) { it.copy(generating = false, runId = null) }
    }

    // -- favorite agent ----------------------------------------------------

    /** Mark [agent] as the favorite, or clear it if already the favorite. */
    fun toggleFavorite(agent: String) {
        if (_favorite.value == agent) {
            Favorites.clear(getApplication())
            _favorite.value = null
        } else {
            Favorites.set(getApplication(), agent)
            _favorite.value = agent
        }
    }

    // -- attachments -------------------------------------------------------

    /** Stage picked file/image URIs for the next send to [agent]. */
    fun addAttachments(agent: String, uris: Collection<Uri>) {
        val resolver = getApplication<Application>().contentResolver
        val staged = uris.mapNotNull { uri ->
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val name = displayName(uri) ?: "attachment"
            val isImage = mime.startsWith("image/")
            Log.i(TAG, "stage agent=%s uri=%s mime=%s isImage=%s".format(agent, uri, mime, isImage))
            StagedAttachment(uri.toString(), name, mime, isImage)
        }
        if (staged.isEmpty()) return
        mutThread(agent) { it.copy(attachments = it.attachments + staged) }
    }

    fun removeAttachment(agent: String, uri: String) {
        mutThread(agent) { it.copy(attachments = it.attachments.filterNot { a -> a.uri == uri }) }
    }

    private fun displayName(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    private suspend fun readUploadPart(uri: Uri): UploadPart? = withContext(Dispatchers.IO) {
        try {
            val resolver = getApplication<Application>().contentResolver
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val name = displayName(uri) ?: "file"
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: run {
                Log.w(TAG, "readUploadPart: null stream for uri=%s".format(uri))
                return@withContext null
            }
            if (bytes.size.toLong() > MAX_ATTACHMENT_BYTES) {
                Log.w(TAG, "readUploadPart: skip uri=%s mime=%s bytes=%d > max=%d".format(uri, mime, bytes.size, MAX_ATTACHMENT_BYTES))
                return@withContext null
            }
            Log.i(TAG, "readUploadPart uri=%s mime=%s name=%s bytes=%d".format(uri, mime, name, bytes.size))
            UploadPart(name, mime, bytes)
        } catch (e: Exception) {
            Log.w(TAG, "readUploadPart failed uri=%s: %s".format(uri, e.message), e)
            null
        }
    }

    // -- voice recording ---------------------------------------------------

    /** Begin recording. Caller must already hold RECORD_AUDIO permission.
     *  Recording always runs until the user stops it manually (no
     *  auto-stop-on-silence). */
    fun startRecording() {
        if (_voice.value.state != RecordingState.IDLE) return
        viewModelScope.launch(Dispatchers.IO) {
            // Hold the microphone foreground privilege BEFORE opening
            // AudioRecord, so capture isn't muted when the screen turns off or
            // the app is backgrounded mid-recording (Android 14+).
            runCatching { RecordingService.start(getApplication()) }
            val file = recorder.start()
            if (file == null) {
                runCatching { RecordingService.stop(getApplication()) }
                _voice.update { it.copy(state = RecordingState.IDLE, error = "mic unavailable") }
                return@launch
            }
            _voice.update { it.copy(state = RecordingState.RECORDING, elapsedSec = 0, error = null) }
            while (isActive) {
                delay(1000)
                _voice.update { it.copy(elapsedSec = it.elapsedSec + 1) }
            }
        }
    }

    /** Stop, transcribe via Groq, and send the transcript as a message.
     *
     * The server persists the audio before transcribing, so even a failed/
     * truncated transcription is retriable server-side (audioId). We keep the
     * local file too until the upload returns, so a network drop mid-upload
     * doesn't lose the recording. The recording's elapsed-sec timer feeds the
     * server's truncation detector. */
    fun stopRecordingAndSend(agent: String) {
        if (_voice.value.state != RecordingState.RECORDING) return
        val durationSec = _voice.value.elapsedSec
        recordingJob?.cancel()
        val file = recorder.stop()
        runCatching { RecordingService.stop(getApplication()) }
        _voice.update { it.copy(state = RecordingState.TRANSCRIBING) }
        viewModelScope.launch {
            val f = file
            if (f == null) {
                _voice.update { it.copy(state = RecordingState.IDLE, error = "recording failed") }
                return@launch
            }
            try {
                val text = if (SttEngine.isLocal(getApplication())) {
                    // On-device Parakeet — no upload; failures throw and keep
                    // the local file for a retry.
                    LocalTranscriber.transcribe(getApplication(), f)
                        .also { f.delete() }
                } else {
                    val bytes = f.readBytes()
                    val result = api.transcribe(agent, UploadPart(f.name, "audio/wav", bytes), durationSec)
                    // Upload succeeded + server has the bytes -> safe to drop local copy.
                    f.delete()
                    if (!result.error.isNullOrBlank()) {
                        // Audio is retained server-side (audioId); surface a
                        // retryable error rather than silently sending garbage.
                        _voice.update {
                            it.copy(state = RecordingState.IDLE, error = result.error)
                        }
                        return@launch
                    }
                    result.text
                }
                when {
                    text.isNotBlank() -> {
                        _voice.update { VoiceState() }
                        AppVisibility.clearBackgrounded()
                        launchSend(agent, text, emptyList())
                    }
                    else -> _voice.update { it.copy(state = RecordingState.IDLE, error = "couldn't transcribe") }
                }
            } catch (e: Exception) {
                // Upload itself failed -> keep the local file (in filesDir) so
                // the user can retry from the device; surface the error.
                _voice.update { it.copy(state = RecordingState.IDLE, error = e.message ?: "transcribe failed") }
            }
        }
    }

    fun cancelRecording() {
        recordingJob?.cancel()
        recorder.cancel()
        runCatching { RecordingService.stop(getApplication()) }
        _voice.update { VoiceState() }
    }

    // -- sending -----------------------------------------------------------

    /**
     * Send a typed message. Uploads any staged attachments for [agent] first
     * (images inlined into the prompt, other files referenced by path), then
     * polls for the reply.
     */
    fun sendMessage(agent: String, text: String) {
        if (text.isBlank()) return
        if (thread(agent).muse) {
            mutThread(agent) { it.copy(error = "Muse conversation is read-only") }
            return
        }
        AppVisibility.clearBackgrounded()
        val pending = thread(agent).attachments
        if (pending.isEmpty()) {
            launchSend(agent, text, emptyList())
            return
        }
        viewModelScope.launch {
            val uris = pending.map { Uri.parse(it.uri) }
            val parts = uris.mapNotNull { readUploadPart(it) }
            mutThread(agent) { it.copy(attachments = emptyList()) }
            val ids = if (parts.isNotEmpty()) {
                runCatching { api.attach(agent, parts) }
                    .onFailure { Log.e(TAG, "attach failed agent=%s parts=%d: %s".format(agent, parts.size, it.message), it) }
                    .getOrDefault(emptyList())
                    .also { Log.i(TAG, "attach agent=%s uploaded=%d ids=%s".format(agent, it.size, it.map { r -> r.id })) }
                    .map { it.id }
            } else emptyList()
            Log.i(TAG, "send agent=%s textLen=%d attachmentIds=%s".format(agent, text.length, ids))
            launchSend(agent, text, ids)
        }
    }

    /**
     * Optimistic add of the user bubble, accept the send (server job starts),
     * then poll for the reply. The generation is server-owned, so closing the
     * app does not cancel it.
     */
    private fun launchSend(agent: String, text: String, attachmentIds: List<String>) {
        val userMsg = ChatMessage(id = uuid(), role = "user", text = text)
        mutThread(agent) { t ->
            t.copy(
                messages = t.messages + userMsg,
                generating = true,
                error = null,
            )
        }
        val tid = thread(agent).threadId
        viewModelScope.launch {
            try {
                val accepted = api.send(agent, tid, text, attachmentIds)
                mutThread(agent) { t ->
                    t.copy(
                        threadId = accepted.threadId,
                        title = accepted.title.ifBlank { t.title },
                        messages = accepted.messages,
                        runId = accepted.runId,
                        generating = true,
                    )
                }
                attachRun(agent, accepted.runId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (msg.startsWith("busy:")) {
                    val runId = msg.removePrefix("busy:")
                    if (runId != "unknown") {
                        mutThread(agent) { it.copy(runId = runId, generating = true, error = null) }
                        attachRun(agent, runId)
                        return@launch
                    }
                }
                mutThread(agent) { it.copy(generating = false, error = e.message ?: "send failed") }
            }
        }
    }

    /**
     * Watch [runId] to completion while this process is alive so the open
     * thread can refresh. Lock-screen notify is UnifiedPush
     * ([MessengerPushService]), not this poll.
     */
    private fun attachRun(agent: String, runId: String) {
        mutThread(agent) { it.copy(generating = true, runId = runId, error = null) }
        val tid = thread(agent).threadId
        Telemetry.event(
            "send_attach",
            AppVisibility.snapshot(
                agent,
                mapOf(
                    "runId" to runId,
                    "threadId" to tid,
                    "canPost" to ReplyNotifier.canPost(getApplication()),
                ),
            ),
        )
        pollJobs.remove(agent)?.cancel()
        pollJobs[agent] = viewModelScope.launch(Dispatchers.IO) { pollRun(agent, runId) }
    }

    /**
     * Poll [ApiClient.activeThread] until the generation for [runId] settles,
     * then load the final persisted messages. The server only persists the
     * assistant reply once the turn completes, so nothing changes visibly until
     * `generating` flips false — we just hold the typing indicator until then.
     */
    private suspend fun pollRun(agent: String, runId: String) {
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            delay(FOREGROUND_POLL_MS)
            val active = runCatching { api.activeThread(agent) }.getOrNull() ?: continue
            // A newer run for this agent means our run is done as far as we care.
            val stillGenerating = active.generating &&
                (active.runId == null || active.runId == runId)
            if (stillGenerating) continue
            mutThread(agent) { t ->
                t.copy(
                    messages = active.messages,
                    title = active.title.ifBlank { t.title },
                    threadId = active.threadId ?: t.threadId,
                    running = active.running,
                    generating = false,
                    runId = null,
                )
            }
            val text = active.messages.lastOrNull { it.role == "assistant" }?.text.orEmpty()
            Telemetry.event(
                "poll_settle",
                AppVisibility.snapshot(
                    agent,
                    mapOf(
                        "runId" to runId,
                        "hasText" to text.isNotBlank(),
                        "source" to "viewmodel",
                    ),
                ),
            )
            refreshThreads(agent)
            return
        }
    }

    private fun uuid(): String = UUID.randomUUID().toString()

    private companion object {
        /** Foreground refresh cadence while a reply is generating. */
        private const val FOREGROUND_POLL_MS = 2_000L
        /** logcat tag for attachment/send diagnostics (`adb logcat -s AgentMessenger`). */
        private const val TAG = "AgentMessenger"
    }
}
