package com.connor.agentmessenger.data

/** One message in the local conversation history. */
data class ChatMessage(
    val id: String,
    val role: String,        // "user" | "assistant" | "system"
    val text: String,
    /** Epoch millis. */
    val ts: Long,
    val error: Boolean = false,
)

/** An attachment the user picked but hasn't sent yet. */
data class StagedAttachment(
    val uri: String,
    val name: String,
    val mimeType: String,
    val isImage: Boolean,
)

/** Raw bytes + metadata ready to upload via POST /api/attach. */
data class UploadPart(val name: String, val mimeType: String, val bytes: ByteArray)

// -- voice recording -------------------------------------------------------

enum class RecordingState { IDLE, RECORDING, TRANSCRIBING }

data class VoiceState(
    val state: RecordingState = RecordingState.IDLE,
    val elapsedSec: Int = 0,
    val error: String? = null,
)

// -- downloads -------------------------------------------------------------

/** Lifecycle of one file-card download, keyed by URL. */
data class DownloadState(
    val url: String,
    val name: String,
    val status: Status = Status.IDLE,
    /** 0..100 while downloading. */
    val progress: Int = 0,
    /** Where the finished file landed (display string). */
    val savedTo: String? = null,
    val error: String? = null,
) {
    enum class Status { IDLE, DOWNLOADING, DONE, FAILED }
}
