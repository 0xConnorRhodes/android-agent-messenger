package com.connor.agentmessenger.data

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The app's own local history of what it sent and received. The server API
 * has no history backfill, so this file IS the conversation as far as the
 * app is concerned: a JSON array in filesDir, trimmed to the newest
 * [MAX_MESSAGES] entries.
 */
class ChatStore(filesDir: File) {

    private val file = File(filesDir, "chat_history.json")

    @Synchronized
    fun load(): List<ChatMessage> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ChatMessage(
                    id = o.getString("id"),
                    role = o.getString("role"),
                    text = o.getString("text"),
                    ts = o.getLong("ts"),
                    error = o.optBoolean("error", false),
                )
            }
        }.getOrElse {
            Log.w(TAG, "chat history unreadable, starting fresh: ${it.message}")
            emptyList()
        }
    }

    @Synchronized
    fun save(messages: List<ChatMessage>) {
        runCatching {
            val arr = JSONArray()
            messages.takeLast(MAX_MESSAGES).forEach { m ->
                arr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("role", m.role)
                        .put("text", m.text)
                        .put("ts", m.ts)
                        .put("error", m.error),
                )
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(arr.toString())
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "chat history save failed: ${it.message}") }
    }

    @Synchronized
    fun clear() {
        file.delete()
    }

    private companion object {
        const val TAG = "AgentMessenger"
        const val MAX_MESSAGES = 500
    }
}
