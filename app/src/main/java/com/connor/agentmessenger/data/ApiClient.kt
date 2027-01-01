package com.connor.agentmessenger.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The Agent Messenger endpoint client.
 *
 * Contract (see the repo README, built against exactly this):
 *  - POST /api/send {"text", "attachment_id"?}: 200 {"reply":{"text"}} when
 *    the reply arrives (held up to ~10 min), 202 while pending (poll
 *    GET /api/pending), 409 when another send is still waiting. The
 *    Cloudflare proxy kills a held request at ~100s with a 524 — same
 *    treatment as 202: poll.
 *  - POST /api/attach (multipart "file") -> {"attachment_id"}.
 *  - POST /api/transcribe (multipart "file") -> {"text"}.
 *  - GET /api/stream: SSE, `event: message` lines with JSON
 *    {"role","text","message_id","reply_to"?} payloads, `: keepalive`
 *    comments every 15s. Optional; consume if present.
 *  - GET /api/attachments/<id>/<name>: capability URL, no auth. Never send
 *    the bearer token to any URL that is not the configured API base.
 *
 * Auth: bearer token on every endpoint call except downloads.
 */
class ApiClient(
    private val baseUrl: String,
    private val token: String,
) {
    private val http = OkHttpClient.Builder()
        .also(Tls::configure)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /** The send request is held server-side up to ~10 minutes; Cloudflare
     *  cuts it at ~100s with a 524, which arrives as a normal response. */
    private val sendHttp: OkHttpClient = http.newBuilder()
        .readTimeout(620, TimeUnit.SECONDS)
        .build()

    // -- send / pending ------------------------------------------------------

    sealed class SendOutcome {
        /** The reply landed inside this request. */
        data class Reply(val text: String) : SendOutcome()

        /** 202 / 524 / lost request: recover the reply from /api/pending. */
        object Poll : SendOutcome()

        /** 409: our message was NOT delivered; a previous send is still
         *  waiting. Poll pending for the old reply, then re-send. */
        object Busy : SendOutcome()

        data class HttpError(val code: Int, val message: String) : SendOutcome()

        data class NetworkError(val message: String) : SendOutcome()
    }

    suspend fun send(text: String, attachmentId: String?): SendOutcome =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("text", text).apply {
                if (!attachmentId.isNullOrBlank()) put("attachment_id", attachmentId)
            }.toString().toRequestBody("application/json".toMediaType())
            val req = Request.Builder()
                .url("$baseUrl/api/send")
                .header("Authorization", "Bearer $token")
                .post(body)
                .build()
            try {
                sendHttp.newCall(req).execute().use { resp ->
                    when {
                        resp.code == 200 -> SendOutcome.Reply(resp.textReply())
                        resp.code == 202 || resp.code == 524 -> SendOutcome.Poll
                        resp.code == 409 -> SendOutcome.Busy
                        else -> SendOutcome.HttpError(resp.code, resp.errorMessage())
                    }
                }
            } catch (e: IOException) {
                // A lost held request behaves like a 202: the worker keeps
                // running server-side and lands the reply in /api/pending.
                SendOutcome.Poll
            }
        }

    sealed class PendingOutcome {
        data class Reply(val text: String) : PendingOutcome()

        /** The turn ended with no text answer (server lands an empty reply). */
        object Empty : PendingOutcome()
    }

    /** One GET /api/pending. Null = still waiting (204). */
    suspend fun pending(): PendingOutcome? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$baseUrl/api/pending")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        try {
            http.newCall(req).execute().use { resp ->
                when {
                    resp.code == 200 -> {
                        val text = resp.textReply()
                        if (text.isNullOrEmpty()) PendingOutcome.Empty
                        else PendingOutcome.Reply(text)
                    }
                    resp.code == 204 -> null
                    else -> null // transient (5xx, 401 races): keep waiting
                }
            }
        } catch (e: IOException) {
            null
        }
    }

    private fun okhttp3.Response.textReply(): String = runCatching {
        val root = JSONObject(requireNotNull(body).string())
        root.optJSONObject("reply")?.optString("text").orEmpty()
    }.getOrDefault("")

    private fun okhttp3.Response.errorMessage(): String {
        val text = runCatching { JSONObject(requireNotNull(body).string()) }.getOrNull()
        val detail = text?.optString("detail").orEmpty()
        val error = text?.optString("error").orEmpty()
        return detail.ifBlank { error }.ifBlank { "HTTP $code" }
    }

    // -- attachments ---------------------------------------------------------

    /**
     * Upload a file, return its attachment_id. Images ride the send as real
     * image attachments (server decides by extension/size); other files are
     * stored and their capability URL is appended to the message server-side.
     */
    suspend fun attach(part: UploadPart): String = withContext(Dispatchers.IO) {
        val body = multipart("file", part.name, part.mimeType.ifBlank { "application/octet-stream" }, part.bytes)
        val req = Request.Builder()
            .url("$baseUrl/api/attach")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            if (resp.code != 200) throw IOException("attach failed: ${resp.errorMessage()}")
            JSONObject(requireNotNull(resp.body).string()).getString("attachment_id")
        }
    }

    // -- transcription -------------------------------------------------------

    /** Upload recorded audio, return the transcript text. */
    suspend fun transcribe(part: UploadPart): String = withContext(Dispatchers.IO) {
        val body = multipart("file", part.name, part.mimeType.ifBlank { "audio/wav" }, part.bytes)
        val req = Request.Builder()
            .url("$baseUrl/api/transcribe")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            val root = JSONObject(requireNotNull(resp.body).string())
            if (resp.code != 200) {
                throw IOException(root.optString("detail").ifBlank { "transcribe failed (HTTP ${resp.code})" })
            }
            root.getString("text")
        }
    }

    // -- stream --------------------------------------------------------------

    /** One SSE payload from /api/stream. */
    data class StreamEvent(
        val role: String,
        val text: String,
        val messageId: String?,
        val replyTo: String?,
    )

    sealed class StreamStart {
        /** Connected and reading; the block runs until the stream drops. */
        object Ok : StreamStart()

        /** The endpoint does not offer the stream (or refused us): do not
         *  retry until settings change or the app restarts. */
        data class Unavailable(val code: Int) : StreamStart()
    }

    /**
     * Connect and read until the connection drops. [onEvent] is called per
     * chat message. Returns after the stream ends (caller decides whether to
     * reconnect). Returns [StreamStart.Unavailable] immediately when the
     * server does not answer 200.
     */
    suspend fun stream(
        onEvent: (StreamEvent) -> Unit,
        onOpen: () -> Unit = {},
    ): StreamStart =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$baseUrl/api/stream")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val resp = try {
                http.newCall(req).execute()
            } catch (e: IOException) {
                return@withContext StreamStart.Unavailable(-1)
            }
            if (resp.code != 200) {
                val code = resp.code
                runCatching { resp.close() }
                return@withContext StreamStart.Unavailable(code)
            }
            onOpen()
            try {
                val source = requireNotNull(resp.body).source()
                var eventName = "message"
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.isEmpty() -> eventName = "message"
                        line.startsWith(":") -> Unit // keepalive comment
                        line.startsWith("event:") -> eventName = line.substring(6).trim()
                        line.startsWith("data:") -> {
                            if (eventName == "message") {
                                parseEvent(line.substring(5).trim())?.let(onEvent)
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                // connection dropped; caller reconnects
            } finally {
                runCatching { resp.close() }
            }
            StreamStart.Ok
        }

    private fun parseEvent(data: String): StreamEvent? = runCatching {
        val o = JSONObject(data)
        val text = o.optString("text")
        if (text.isEmpty()) return@runCatching null
        StreamEvent(
            role = o.optString("role", "assistant"),
            text = text,
            messageId = o.optString("message_id").takeIf { it.isNotEmpty() },
            replyTo = o.optString("reply_to").takeIf { it.isNotEmpty() },
        )
    }.getOrNull()

    // -- downloads -----------------------------------------------------------

    /**
     * Best-effort HEAD probe of a file URL: content type and length for the
     * file card. Null when the server refuses HEAD, answers non-2xx, or the
     * network is down — the card renders from the filename alone. NO auth
     * header, same rule as [download].
     */
    suspend fun probe(url: String): FileMeta? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(url).head().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                // HEAD has no body: OkHttp's body.contentLength() reports 0
                // for it, so read the Content-Length header instead (null
                // when the server doesn't size the file).
                val length = resp.header("Content-Length")?.toLongOrNull()
                FileMeta(
                    mimeType = resp.header("Content-Type"),
                    sizeBytes = length?.takeIf { it >= 0 },
                )
            }
        } catch (e: IOException) {
            null
        }
    }

    /**
     * Stream a URL to [dest], reporting 0..100 progress via [onProgress].
     * NO auth header: capability URLs authorize by possession, and the
     * token must never leak to a third-party host.
     */
    suspend fun download(
        url: String,
        dest: java.io.File,
        onProgress: (Int) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                // Raw failure detail for the card's error line: the status
                // plus whatever error body the server sent.
                val detail = runCatching { requireNotNull(resp.body).string() }
                    .getOrNull()?.trim()?.take(300)
                throw IOException("HTTP ${resp.code}" + if (detail.isNullOrBlank()) "" else ": $detail")
            }
            val total = requireNotNull(resp.body).contentLength()
            val input = requireNotNull(resp.body).byteStream()
            var written = 0L
            input.use { ins ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        if (total > 0) onProgress((written * 100 / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            written
        }
    }
}

private fun multipart(field: String, filename: String, mime: String, bytes: ByteArray): okhttp3.RequestBody =
    MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart(field, filename, bytes.toRequestBody(mime.toMediaType()))
        .build()
