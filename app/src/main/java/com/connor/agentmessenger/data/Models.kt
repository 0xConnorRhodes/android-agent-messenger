package com.connor.agentmessenger.data

/** One agent (contact) plus its current run status from the server. */
data class AgentStatus(
    val name: String,
    val running: Boolean,
    val idleSeconds: Long?,
    val threads: List<ThreadSummary> = emptyList(),
    val activeThreadId: String? = null,
) {
    /** Human label, e.g. "Verkada Copy". */
    val displayName: String
        get() = name.replace('-', ' ').replace('_', ' ')
                .replaceFirstChar { it.uppercase() }

    /** Most recent thread's preview, for the contact-list subtitle. */
    val latestPreview: String?
        get() = threads.firstOrNull()?.preview
}

/**
 * A saved conversation thread paired with the agent it belongs to, for the
 * unified "Chats" list that aggregates every agent's history.
 */
data class ChatEntry(
    val agent: String,
    val summary: ThreadSummary,
) {
    /** Human label for the owning agent, e.g. "Verkada Copy". */
    val agentDisplayName: String
        get() = agent.replace('-', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** A saved conversation thread under an agent (one pi session). */
data class ThreadSummary(
    val id: String,
    val title: String,
    val preview: String,
    val active: Boolean,
    /** Epoch seconds. */
    val lastActivity: Long,
    val messageCount: Int,
    /** "user" or "muse" (read-only conversation relayed by Muse). */
    val origin: String = "user",
)

/** The active thread of an agent, as returned by GET /messages and thread ops. */
data class ActiveThread(
    val running: Boolean,
    val threadId: String?,
    val title: String,
    val messages: List<ChatMessage>,
    /** True while a server-owned generation is in flight for this thread. */
    val generating: Boolean = false,
    /** Id of the in-flight run; used to reattach (resume polling) after reopen. */
    val runId: String? = null,
    /** "user" or "muse" (read-only conversation relayed by Muse). */
    val origin: String = "user",
)

/** Result of POST /send: message accepted, generation started server-side. */
data class SendAccepted(
    val runId: String,
    val threadId: String,
    val title: String,
    val messages: List<ChatMessage>,
    val status: String,
)

/** A single rendered message in a thread. */
data class ChatMessage(
    val id: String,
    val role: String,        // "user" | "assistant" | "system"
    val text: String,
    val tools: List<ToolUse> = emptyList(),
    val error: Boolean = false,
    /** Channel messages only: who spoke ("user" or an agent folder name). */
    val author: String? = null,
    /** "muse" on user messages relayed by Muse (Muse-origin threads). */
    val from: String? = null,
) {
    /** Author label for channel transcripts (null for plain thread messages). */
    val authorLabel: String?
        get() = author?.takeIf { it.isNotBlank() && role != "user" }
            ?.replace('-', ' ')?.replace('_', ' ')
            ?.replaceFirstChar { it.uppercase() }
}

data class ToolUse(val name: String, val argsJson: String?)

// -- channels --------------------------------------------------------------

/** One multi-agent group chat, from GET /channels. */
data class ChannelSummary(
    val id: String,
    val name: String,
    val slug: String,
    val members: List<String>,
    val preview: String,
    val archived: Boolean,
    val lastActivity: Long,
    val messageCount: Int,
)

/** Poll payload of GET /channels/{id} (mirrors GET /agents/{a}/messages). */
data class ChannelDetail(
    val id: String,
    val name: String,
    val members: List<String>,
    val messages: List<ChatMessage>,
    /** True while a channel turn is in flight server-side. */
    val generating: Boolean,
    /** Members queued for their next turn (FIFO order). */
    val queue: List<String>,
)

/** Result of POST /channels/{id}/send. */
data class ChannelSendResult(
    val runId: String,
    val mentions: List<String>,
    val messages: List<ChatMessage>,
)

/** One skill (slash command). 1:1 chats return one agent's list; channels
 *  return the union across members with each entry annotated by owners —
 *  one command per skill name even when two members have the same skill. */
data class Skill(
    val name: String,
    val description: String,
    val members: List<String> = emptyList(),
)

// -- attachments -----------------------------------------------------------

/** An attachment the user picked but hasn't sent yet. */
data class StagedAttachment(
    val uri: String,
    val name: String,
    val mimeType: String,
    val isImage: Boolean,
)

/** Raw bytes + metadata ready to upload via POST /agents/{a}/attach. */
data class UploadPart(val name: String, val mimeType: String, val bytes: ByteArray)

/** A server-side attachment returned by /attach. */
data class AttachmentRef(val id: String, val kind: String, val filename: String)

// -- voice recording -------------------------------------------------------

enum class RecordingState { IDLE, RECORDING, TRANSCRIBING }

data class VoiceState(
    val state: RecordingState = RecordingState.IDLE,
    val elapsedSec: Int = 0,
    val error: String? = null,
)

/**
 * Structured transcription result from /transcribe.
 *
 * `quality` mirrors the server verdict: "ok" | "suspicious" | "short" |
 * "failed". `audioId` is the retained recording id on the server, so a bad/
 * failed transcription can be retried later (POST .../audio/{id}/retranscribe)
 * without re-recording. `error` is set when transcription failed entirely.
 */
data class TranscriptionResult(
    val text: String,
    val quality: String,
    val audioId: String?,
    val error: String? = null,
)
