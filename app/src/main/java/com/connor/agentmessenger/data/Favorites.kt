package com.connor.agentmessenger.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.IconCompat
import com.connor.agentmessenger.QuickVoiceActivity
import com.connor.agentmessenger.R

/**
 * The single "favorite" agent. Stored in SharedPreferences and surfaced as a
 * long-press launcher shortcut that jumps straight into a voice memo to that
 * agent (Whisper transcribes it, exactly like the in-app long-press-send).
 */
object Favorites {
    private const val PREFS = "agent_messenger_prefs"
    private const val KEY_FAV = "favorite_agent"

    /** Dynamic-shortcut id for the quick-voice shortcut. */
    private const val SHORTCUT_ID = "quick_voice_fav"

    /** Extra on the QuickVoiceActivity launch intent (the agent name). */
    const val EXTRA_AGENT = "agent"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The currently-favorited agent, or null. */
    fun get(context: Context): String? =
        prefs(context).getString(KEY_FAV, null)?.takeIf { it.isNotBlank() }

    /** Human label for an agent name, e.g. "Verkada Copy". */
    fun displayName(agent: String): String =
        agent.replace('-', ' ').replace('_', ' ')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

    /** Set [agent] as the favorite (replacing any previous one) and refresh the
     *  launcher shortcut. */
    fun set(context: Context, agent: String) {
        prefs(context).edit { putString(KEY_FAV, agent) }
        publishShortcut(context, agent)
    }

    /** Clear the favorite and remove the launcher shortcut. */
    fun clear(context: Context) {
        prefs(context).edit { remove(KEY_FAV) }
        runCatching {
            ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(SHORTCUT_ID))
        }
    }

    /** Republish the shortcut for an existing favorite (call on app launch —
     *  dynamic shortcuts can be dropped by the system over time). No-op if
     *  there's no favorite. */
    fun refresh(context: Context) {
        get(context)?.let { publishShortcut(context, it) }
    }

    /** Publish/replace the long-press launcher shortcut "Voice · <Agent>" that
     *  opens [QuickVoiceActivity] recording to [agent]. Wrapped in runCatching
     *  — a few launchers reject dynamic shortcuts and we must not crash. */
    fun publishShortcut(context: Context, agent: String) {
        val intent = Intent(context, QuickVoiceActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(EXTRA_AGENT, agent)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val shortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_ID)
            .setShortLabel("Voice · ${displayName(agent)}")
            .setLongLabel("Voice message to ${displayName(agent)}")
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_mic))
            .setIntent(intent)
            .build()
        // pushDynamicShortcut adds/updates this one shortcut without wiping
        // conversation shortcuts published by ReplyNotifier. setDynamicShortcuts
        // would replace the entire list and drop those.
        runCatching {
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
        }
    }
}
