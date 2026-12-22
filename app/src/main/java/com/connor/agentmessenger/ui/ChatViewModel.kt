package com.connor.agentmessenger.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connor.agentmessenger.data.ChatMessage
import com.connor.agentmessenger.data.ChatRepo
import com.connor.agentmessenger.data.ChatState
import com.connor.agentmessenger.data.DownloadState
import com.connor.agentmessenger.data.FileMeta
import com.connor.agentmessenger.data.RecordingState
import com.connor.agentmessenger.data.RecordingService
import com.connor.agentmessenger.data.StagedAttachment
import com.connor.agentmessenger.data.UploadPart
import com.connor.agentmessenger.data.VoiceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * UI driver for the single main-chat surface: forwards sends to [ChatRepo],
 * owns the mic recording → server transcription → composer-review flow, and
 * the staged attachment for the next send.
 */
class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val recorder = com.connor.agentmessenger.data.AudioRecorder(app)

    /** The shared store — ChatRepo owns it so saves are visible to the
     *  send engine (two stores over one prefs file desync their flows). */
    val settings: com.connor.agentmessenger.data.SettingsStore
        get() = ChatRepo.settings

    private val _voice = MutableStateFlow(VoiceState())
    val voice: StateFlow<VoiceState> = _voice.asStateFlow()

    private val _attachment = MutableStateFlow<StagedAttachment?>(null)
    val attachment: StateFlow<StagedAttachment?> = _attachment.asStateFlow()

    val chat: StateFlow<ChatState> = ChatRepo.state
    val downloads: StateFlow<Map<String, DownloadState>> = ChatRepo.downloads
    val fileMeta: StateFlow<Map<String, FileMeta>> = ChatRepo.fileMeta

    /** Bumped on every send queued from this app; the chat screen watches it
     *  to force the scroll to the newest message. */
    val sendEpoch: StateFlow<Long> = ChatRepo.sendEpoch

    // -- composer ------------------------------------------------------------

    fun sendMessage(text: String) {
        if (text.isBlank()) return
        Log.d("AgentMessenger", "vm.sendMessage: len=%d scopeActive=%s".format(text.length, viewModelScope.isActive))
        val staged = _attachment.value
        _attachment.value = null
        // The send runs in ChatRepo's own scope, not viewModelScope: the
        // repo is a process singleton and must not depend on this VM.
        if (staged == null) {
            ChatRepo.sendMessage(text, null)
            return
        }
        viewModelScope.launch {
            val attachmentId = try {
                readUploadPart(Uri.parse(staged.uri))?.let { ChatRepo.uploadAttachment(it) }
            } catch (e: Exception) {
                Log.w(TAG, "attach failed: ${e.message}")
                null
            }
            ChatRepo.sendMessage(text, attachmentId)
        }
    }

    fun clearHistory() = ChatRepo.clearHistory()

    /** Stage one picked file/image for the next send. */
    fun addAttachment(uri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val name = displayName(uri) ?: "attachment"
        _attachment.value = StagedAttachment(uri.toString(), name, mime, mime.startsWith("image/"))
    }

    fun removeAttachment() {
        _attachment.value = null
    }

    /**
     * Stage files that arrived through the share sheet. The share URI
     * grant dies with the sharing app or this activity, so each stream
     * is copied into the app's own storage now and the staged
     * attachment points at the copy. The composer holds one attachment,
     * so the first file stages and any others are logged, not silently
     * kept as dangling URIs.
     */
    fun stageSharedFiles(files: List<com.connor.agentmessenger.data.SharedFileRef>) {
        val first = files.firstOrNull() ?: return
        if (files.size > 1) {
            Log.w(TAG, "share carried ${files.size} files; staging the first only")
        }
        viewModelScope.launch {
            val copied = withContext(Dispatchers.IO) { copySharedToAppStorage(first) }
            if (copied != null) {
                _attachment.value = StagedAttachment(
                    uri = android.net.Uri.fromFile(copied).toString(),
                    name = first.name,
                    mimeType = first.mimeType,
                    isImage = first.mimeType.startsWith("image/"),
                    sizeBytes = copied.length(),
                )
            } else {
                Log.w(TAG, "shared file could not be read: ${first.name}")
            }
        }
    }

    private fun copySharedToAppStorage(ref: com.connor.agentmessenger.data.SharedFileRef): File? {
        return try {
            val resolver = getApplication<Application>().contentResolver
            val dir = File(getApplication<Application>().filesDir, "shared").apply { mkdirs() }
            val target = File(dir, com.connor.agentmessenger.data.ShareIntents.sanitizeFileName(ref.name))
            resolver.openInputStream(ref.uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            target
        } catch (e: Exception) {
            Log.w(TAG, "copySharedToAppStorage failed: ${e.message}")
            null
        }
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
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
            if (bytes.size > MAX_ATTACHMENT_BYTES) return@withContext null
            UploadPart(name, mime, bytes)
        } catch (e: Exception) {
            Log.w(TAG, "readUploadPart failed: ${e.message}")
            null
        }
    }

    // -- voice recording -------------------------------------------------------

    /** The recording elapsed-time ticker. Cancelled when recording stops;
     *  a leaked ticker keeps adding to the next recording's counter, which
     *  is the burst-jump bug this guards against. */
    private var timerJob: Job? = null

    /** Begin recording. Caller must already hold RECORD_AUDIO permission. */
    fun startRecording() {
        if (_voice.value.state != RecordingState.IDLE) return
        viewModelScope.launch(Dispatchers.IO) {
            // Hold the microphone foreground privilege BEFORE opening
            // AudioRecord, so capture isn't muted when the screen turns off
            // mid-recording (Android 14+).
            runCatching { RecordingService.start(getApplication()) }
            val file = recorder.start()
            if (file == null) {
                runCatching { RecordingService.stop(getApplication()) }
                _voice.update { it.copy(state = RecordingState.IDLE, error = "mic unavailable") }
                return@launch
            }
            _voice.update { it.copy(state = RecordingState.RECORDING, elapsedSec = 0, error = null) }
            // Elapsed is derived from a monotonic start time, never counted
            // ticks: a delayed tick self-corrects, and the job handle means
            // exactly one ticker exists per recording.
            val startMs = SystemClock.elapsedRealtime()
            timerJob?.cancel()
            timerJob = viewModelScope.launch {
                while (isActive) {
                    kotlinx.coroutines.delay(250)
                    val sec = ((SystemClock.elapsedRealtime() - startMs) / 1000).toInt()
                    _voice.update {
                        if (it.state == RecordingState.RECORDING) it.copy(elapsedSec = sec) else it
                    }
                }
            }
        }
    }

    /**
     * Stop recording, transcribe through the server, and send the
     * transcript as the message right away. Connor never proofreads the
     * transcript, so the old review-in-the-composer step was pure friction.
     */
    fun stopRecordingAndTranscribe() {
        if (_voice.value.state != RecordingState.RECORDING) return
        timerJob?.cancel()
        timerJob = null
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
                val bytes = withContext(Dispatchers.IO) { f.readBytes() }
                val text = ChatRepo.transcribe(UploadPart(f.name, "audio/wav", bytes))
                // Upload succeeded -> safe to drop the local recording.
                withContext(Dispatchers.IO) { f.delete() }
                if (text.isBlank()) {
                    _voice.update { it.copy(state = RecordingState.IDLE, error = "couldn't transcribe") }
                } else {
                    _voice.update { VoiceState() }
                    sendMessage(text)
                }
            } catch (e: Exception) {
                // Upload itself failed -> keep the local file so the user can
                // retry from the device.
                _voice.update { it.copy(state = RecordingState.IDLE, error = e.message ?: "transcribe failed") }
            }
        }
    }

    fun cancelRecording() {
        timerJob?.cancel()
        timerJob = null
        recorder.cancel()
        runCatching { RecordingService.stop(getApplication()) }
        _voice.update { VoiceState() }
    }

    fun dismissVoiceError() {
        if (_voice.value.error != null) _voice.update { VoiceState() }
    }

    // -- downloads -------------------------------------------------------------

    fun startDownload(url: String, name: String) = ChatRepo.startDownload(url, name)

    fun downloadFor(url: String): DownloadState? = ChatRepo.downloadState(url)

    /** Fire the once-per-URL HEAD probe a file card shows type/size from. */
    fun probeFileMeta(url: String) = ChatRepo.probeFileMeta(url)

    /** Reconnect after Settings saved new values. */
    fun onSettingsSaved() = ChatRepo.onSettingsSaved()

    /** Last [ChatMessage] id already shown, for the bubble keys. */
    fun messageKey(m: ChatMessage): String = m.id

    private companion object {
        const val TAG = "AgentMessenger"
        const val MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024
    }
}

/** Convenience for screens that need the last message (auto-scroll). */
internal fun List<ChatMessage>.lastText(): String? = lastOrNull()?.text
