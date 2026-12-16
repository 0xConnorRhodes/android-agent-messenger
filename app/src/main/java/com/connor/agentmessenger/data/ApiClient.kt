package com.connor.agentmessenger.data


/**
 * The backend client, as a stub.
 *
 * This seed carries the app's UI, UX and resources only. The original
 * REST client (the multi-agent, channel and thread API the old
 * backend served) left with the backend; the surface below is the
 * one the UI still compiles against, and every call throws until the
 * client for the new single-chat API is wired in. See the repo
 * README for the API the real client talks to.
 */
class ApiClient {

    private fun notWired(): Nothing =
        throw IllegalStateException("The backend client is not wired yet (UI-only seed)")

    suspend fun agents(): List<AgentStatus> = notWired()
    suspend fun status(agent: String): AgentStatus = notWired()
    suspend fun start(agent: String): AgentStatus = notWired()
    suspend fun stop(agent: String) { notWired() }
    suspend fun abort(agent: String) { notWired() }
    suspend fun activeThread(agent: String): ActiveThread = notWired()
    suspend fun listThreads(agent: String): List<ThreadSummary> = notWired()
    suspend fun createThread(agent: String, title: String = ""): ActiveThread = notWired()
    suspend fun activateThread(agent: String, threadId: String): ActiveThread = notWired()
    suspend fun fetchThread(agent: String, threadId: String): ActiveThread = notWired()
    suspend fun deleteThread(agent: String, threadId: String) { notWired() }
    suspend fun clear(agent: String) { notWired() }
    suspend fun send(
        agent: String,
        threadId: String?,
        message: String,
        attachments: List<String> = emptyList(),
    ): SendAccepted = notWired()
    suspend fun touchPresence(agent: String, threadId: String) { notWired() }
    suspend fun attach(agent: String, parts: List<UploadPart>): List<AttachmentRef> = notWired()
    suspend fun transcribe(
        agent: String,
        part: UploadPart,
        durationSec: Int,
    ): TranscriptionResult = notWired()
    suspend fun channels(): List<ChannelSummary> = notWired()
    suspend fun channel(id: String): ChannelDetail = notWired()
    suspend fun createChannel(name: String, members: List<String>): ChannelSummary = notWired()
    suspend fun sendChannel(id: String, text: String): ChannelSendResult = notWired()
    suspend fun abortChannel(id: String) { notWired() }
    suspend fun archiveChannel(id: String) { notWired() }
    suspend fun touchChannelPresence(id: String) { notWired() }
    suspend fun agentSkills(agent: String): List<Skill> = notWired()
    suspend fun channelSkills(id: String): List<Skill> = notWired()
    suspend fun patchChannelMembers(
        id: String,
        add: List<String>,
        remove: List<String>,
    ): List<String> = notWired()
}
