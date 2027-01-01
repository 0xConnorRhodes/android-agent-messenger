package com.connor.agentmessenger.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Settings "Test connection" probe: GET the pending list with the
 * bearer token — the same read the send queue makes — and a
 * plain-text result for the UI: the raw HTTP status and body, or the
 * raw exception.
 */
object ConnectionTest {

    private val httpClient = OkHttpClient.Builder()
        .also(Tls::configure)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun server(serverUrl: String, token: String): String {
        if (serverUrl.isBlank() || token.isBlank()) {
            return "Failed: server URL and bearer token are both needed."
        }
        return withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("${serverUrl.trim().trimEnd('/')}/api/pending")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty().take(300)
                    val verdict = if (resp.isSuccessful) "OK" else "Failed"
                    "$verdict: HTTP ${resp.code} ${resp.message}\n$body".trimEnd()
                }
            } catch (e: Exception) {
                "Failed: ${e.javaClass.name}: ${e.message}"
            }
        }
    }
}
