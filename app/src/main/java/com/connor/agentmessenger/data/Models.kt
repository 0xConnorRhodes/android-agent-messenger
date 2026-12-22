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
    /** Size in bytes when the source reported one (a share sheet file). */
    val sizeBytes: Long? = null,
)

/** Raw bytes + metadata ready to upload via POST /api/attach. */
data class UploadPart(val name: String, val mimeType: String, val bytes: ByteArray)

/** Best-effort metadata for a reply's file link (HEAD probe). Both fields
 *  null when the server answered nothing useful — the file card renders
 *  with the filename alone. */
data class FileMeta(
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
)

/** Where a downloaded file landed: a display string plus a content URI
 *  the Open action can VIEW-intent (FileProvider on API < 29). */
data class PublishedFile(val displayPath: String, val uri: String?)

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
    /** Content URI of the saved file, for the Open action. */
    val savedUri: String? = null,
    val error: String? = null,
) {
    enum class Status { IDLE, DOWNLOADING, DONE, FAILED }
}

/** MIME type guessed from a filename extension (the card's fallback when
 *  the server's HEAD answer named nothing). */
fun mimeForName(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return mapOf(
        "pdf" to "application/pdf", "zip" to "application/zip",
        "txt" to "text/plain", "csv" to "text/csv",
        "json" to "application/json", "xml" to "application/xml",
        "yaml" to "text/yaml", "yml" to "text/yaml",
        "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
        "gif" to "image/gif", "webp" to "image/webp",
        "mp3" to "audio/mpeg", "wav" to "audio/wav", "mp4" to "video/mp4",
        "webm" to "video/webm", "md" to "text/markdown", "org" to "text/org",
        "html" to "text/html", "jsonl" to "application/jsonl",
    )[ext] ?: "application/octet-stream"
}

/** Human-readable byte size for a file card. */
fun humanBytes(n: Long): String = when {
    n >= 1L shl 30 -> "%.1f GB".format(java.util.Locale.US, n / (1L shl 30).toDouble())
    n >= 1L shl 20 -> "%.1f MB".format(java.util.Locale.US, n / (1L shl 20).toDouble())
    n >= 1L shl 10 -> "%.1f KB".format(java.util.Locale.US, n / (1L shl 10).toDouble())
    else -> "$n B"
}
