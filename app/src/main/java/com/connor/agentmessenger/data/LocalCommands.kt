package com.connor.agentmessenger.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** What a matched local command does instead of sending to the agent. */
enum class LocalAction(val shortLabel: String) {
    /** "… for 5 minutes" -> default clock app timer. */
    SET_TIMER("Timer"),

    /** "… at 7 30 am" -> default clock app alarm. */
    SET_ALARM("Alarm"),

    /** "… spotify" -> launch an app (fixed package or spoken-name match). */
    OPEN_APP("Open app"),
}

/**
 * One voice routing rule: if a transcript starts with [prefix] (word boundary,
 * case/punctuation-insensitive), run [action] with the rest of the utterance
 * instead of sending the transcript to the favorite agent.
 */
data class LocalCommand(
    val id: String,
    val prefix: String,
    val action: LocalAction,
    /** Action argument. Only OPEN_APP uses it: the package name to launch.
     *  Blank means resolve the spoken words after the prefix to an installed
     *  app's label. */
    val param: String = "",
)

object LocalCommands {
    private const val PREFS = "agent_messenger_prefs"
    private const val KEY = "local_commands"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Load the saved list, seeding the built-ins on first run. */
    fun load(context: Context): MutableList<LocalCommand> {
        val raw = prefs(context).getString(KEY, null) ?: run {
            val d = defaults().toMutableList()
            save(context, d)
            return d
        }
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                LocalCommand(
                    id = o.getString("id"),
                    prefix = o.getString("prefix"),
                    action = LocalAction.valueOf(o.getString("action")),
                    param = o.optString("param", ""),
                )
            }.toMutableList()
        }.getOrElse { defaults().toMutableList() }
    }

    fun save(context: Context, commands: List<LocalCommand>) {
        val arr = JSONArray()
        commands.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("prefix", c.prefix)
                    .put("action", c.action.name)
                    .put("param", c.param),
            )
        }
        prefs(context).edit { putString(KEY, arr.toString()) }
    }

    /** Built-ins, seeded on first launch and editable/deletable afterwards. */
    fun defaults(): List<LocalCommand> = listOf(
        LocalCommand(newId(), "set a timer", LocalAction.SET_TIMER),
        LocalCommand(newId(), "set an alarm", LocalAction.SET_ALARM),
        LocalCommand(newId(), "open", LocalAction.OPEN_APP),
    )

    fun newId(): String = UUID.randomUUID().toString()

    /**
     * Match a (Whisper) transcript against [commands]. Longest prefix wins so
     * "set an alarm" beats a shorter "set a". Returns the command plus the
     * remainder of the utterance (its argument), or null for no match.
     */
    fun match(commands: List<LocalCommand>, transcript: String): Pair<LocalCommand, String>? {
        val t = normalize(transcript)
        if (t.isBlank()) return null
        return commands
            .filter { normalize(it.prefix).isNotBlank() }
            .sortedByDescending { normalize(it.prefix).length }
            .firstNotNullOfOrNull { c ->
                val p = normalize(c.prefix)
                if (t.startsWith(p) && (t.length == p.length || t[p.length] == ' ')) {
                    c to t.drop(p.length).trim()
                } else {
                    null
                }
            }
    }

    /** Lowercase, strip punctuation, collapse whitespace — for fuzzy matching
     *  of dictated text ("Set a timer—5 minutes!" == "set a timer 5 minutes"). */
    fun normalize(s: String): String =
        s.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
