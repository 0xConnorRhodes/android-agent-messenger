package com.connor.agentmessenger.data

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns

/** One file handed to the app through the Android share sheet. The stream
 *  still lives behind the sender's content URI; [uri] carries the temporary
 *  read grant the share intent gave this app. */
data class SharedFileRef(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long?,
)

/** What one share intent carried: drafted text, files, or both. */
data class SharedContent(
    val text: String?,
    val files: List<SharedFileRef>,
)

/**
 * Reading Android share intents (ACTION_SEND / ACTION_SEND_MULTIPLE).
 *
 * A shared file is only reachable through the URI grant while the sender
 * and this activity live, so the caller copies the stream into the app's
 * own storage at staging time (ChatViewModel.stageSharedFiles); nothing
 * here keeps a bare content URI as the staged attachment.
 */
object ShareIntents {

    fun isShare(intent: Intent?): Boolean =
        intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE

    /** Extract the shared text and file references, or null when [intent]
     *  is not a share intent or carries neither text nor a stream. */
    fun extract(intent: Intent?, resolver: ContentResolver): SharedContent? {
        if (intent == null || !isShare(intent)) return null
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND ->
                listOfNotNull(streamExtra(intent))
            Intent.ACTION_SEND_MULTIPLE ->
                multipleStreamExtra(intent).orEmpty()
            else -> emptyList()
        }
        if (text == null && uris.isEmpty()) return null
        val files = uris.map { uri -> describe(uri, intent.type, resolver) }
        return SharedContent(text, files)
    }

    @Suppress("DEPRECATION")
    private fun streamExtra(intent: Intent): Uri? =
        intent.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun multipleStreamExtra(intent: Intent): List<Uri>? =
        intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)

    private fun describe(uri: Uri, intentType: String?, resolver: ContentResolver): SharedFileRef {
        var name: String? = null
        var size: Long? = null
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    if (!c.isNull(0)) name = c.getString(0)
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
            ?: intentType?.takeIf { it != "*/*" }
            ?: "application/octet-stream"
        return SharedFileRef(
            uri = uri,
            name = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "attachment",
            mimeType = mime,
            sizeBytes = size,
        )
    }

    /** Keep a shared file's display name safe as an on-disk file name. */
    fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.', '_')
        return cleaned.ifBlank { "attachment" }
    }

    /** Short human size for the staged-attachment chip. */
    fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
