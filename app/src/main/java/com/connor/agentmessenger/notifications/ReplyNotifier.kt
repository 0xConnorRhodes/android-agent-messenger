package com.connor.agentmessenger.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.connor.agentmessenger.MainActivity
import com.connor.agentmessenger.R
import com.connor.agentmessenger.data.Favorites
import com.connor.agentmessenger.telemetry.Telemetry
import kotlin.math.abs

/**
 * Posts a **conversation** notification when an agent reply lands and the user
 * is not already looking at that thread.
 *
 * Uses [NotificationCompat.MessagingStyle] plus a long-lived sharing shortcut
 * so Android treats it like SMS/WhatsApp: the shade shows a message thread
 * with an inline RemoteInput, and the user can reply without opening the app.
 */
object ReplyNotifier {
    const val CHANNEL_ID = "agent_conversations"
    private const val LEGACY_CHANNEL_ID = "agent_replies"
    private const val MAX_BODY = 512
    private const val MAX_MESSAGES = 6
    private const val TAG = "AgentMessenger"

    /** Intent action fired by the notification's Reply button. */
    const val ACTION_REPLY = "com.connor.agentmessenger.action.REPLY"
    /** Extra carrying the agent name on the reply intent. */
    const val EXTRA_AGENT = "agent"
    /** RemoteInput result key for the typed reply text. */
    const val KEY_REPLY_TEXT = "reply_text"

    private const val EXTRA_THREAD_TITLE = "thread_title"
    private val vibration = longArrayOf(0, 250, 150, 250)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        // Existing channels cannot change importance; drop the old DEFAULT
        // channel so replies land in a HIGH conversation channel.
        if (mgr.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
            mgr.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        }
        val sound = Settings.System.DEFAULT_NOTIFICATION_URI
        val audio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val existing = mgr.getNotificationChannel(CHANNEL_ID)
        if (existing != null) {
            // Importance is immutable; lock-screen / sound / vibrate are not.
            existing.enableVibration(true)
            existing.vibrationPattern = vibration
            existing.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            existing.setSound(sound, audio)
            existing.enableLights(true)
            mgr.createNotificationChannel(existing)
            return
        }
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Agent messages",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Message-style notifications when an agent replies"
                setShowBadge(true)
                enableVibration(true)
                vibrationPattern = vibration
                enableLights(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(sound, audio)
            },
        )
    }

    /** True when this process is allowed to post notifications. */
    fun canPost(context: Context): Boolean = hasPermission(context)

    /**
     * Post a conversation notification if the user is not already watching
     * [agent]'s thread. Safe to call from UnifiedPush (same notification id;
     * duplicate last-lines no-op).
     */
    fun notifyIfUnwatched(context: Context, agent: String, threadTitle: String, text: String) {
        if (!AppVisibility.shouldNotify(agent)) {
            Telemetry.event("notify_skip", AppVisibility.snapshot(agent, mapOf("reason" to "watching")))
            return
        }
        notifyReply(context, agent, threadTitle, text)
    }

    fun notifyReply(context: Context, agent: String, threadTitle: String, text: String) {
        val body = preview(text)
        postMessage(
            context,
            agent = agent,
            threadTitle = threadTitle,
            text = body,
            fromUser = false,
            alert = true,
        )
    }

    /**
     * Echo a just-sent inline reply into the existing conversation notification
     * so the RemoteInput spinner settles and the shade shows the outgoing
     * message, like any other messaging app. Always updates (never dismisses):
     * Android requires a notification update after handling RemoteInput.
     */
    fun appendOutgoing(context: Context, agent: String, text: String) {
        val title = existingThreadTitle(context, agent).orEmpty()
        postMessage(
            context,
            agent = agent,
            threadTitle = title,
            text = preview(text),
            fromUser = true,
            alert = false,
        )
    }

    /** Dismiss the active reply notification for [agent] (e.g. thread opened). */
    fun cancel(context: Context, agent: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationId(agent))
        }
    }

    /** Stable per-agent notification id so a new reply replaces the previous one. */
    fun notificationId(agent: String): Int = abs(agent.hashCode())

    /**
     * Post a simple channel notification (one push per settled chain arrives
     * already aggregated; no MessagingStyle/inline reply — channel sends go
     * through the channel screen). Deep links back to that channel.
     */
    fun notifyChannel(context: Context, channelId: String, title: String, text: String) {
        ensureChannel(context)
        if (!hasPermission(context)) return
        val id = notificationId("chan:$channelId")
        val deepLink = Uri.parse("agent-messenger://channel/${Uri.encode(channelId)}")
        val tapIntent = Intent(Intent.ACTION_VIEW, deepLink, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context,
            id,
            tapIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val body = preview(text)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title.ifBlank { "Channel" })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(id, notification)
        }
    }

    private fun postMessage(
        context: Context,
        agent: String,
        threadTitle: String,
        text: CharSequence,
        fromUser: Boolean,
        alert: Boolean,
    ) {
        ensureChannel(context)
        if (!hasPermission(context)) {
            Log.w(TAG, "skip notify for %s: POST_NOTIFICATIONS not granted".format(agent))
            if (alert) {
                Telemetry.event("notify_skip", AppVisibility.snapshot(agent, mapOf("reason" to "permission")))
            }
            return
        }
        val person = if (fromUser) userPerson() else agentPerson(agent)
        val existing = existingStyle(context, agent)
        val last = existing?.messages?.lastOrNull()
        if (last != null && last.text?.toString() == text.toString() && personKey(last.person) == person.key) {
            return
        }
        val style = appendAndTrim(existing, text, person)
        val title = threadTitle.trim().ifBlank {
            existingThreadTitle(context, agent).orEmpty()
        }
        val shortcut = conversationShortcut(context, agent)
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }

        val deepLink = Uri.parse("agent-messenger://agent/${Uri.encode(agent)}")
        val tapIntent = Intent(Intent.ACTION_VIEW, deepLink, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context,
            notificationId(agent),
            tapIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val extras = Bundle().apply {
            putString(EXTRA_AGENT, agent)
            if (title.isNotBlank()) putString(EXTRA_THREAD_TITLE, title)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(Favorites.displayName(agent))
            .setContentText(text)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setVibrate(vibration)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setOnlyAlertOnce(!alert)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setShortcutInfo(shortcut)
            .addExtras(extras)
            .addAction(buildReplyAction(context, agent))
        if (title.isNotBlank()) {
            builder.setSubText(title)
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId(agent), builder.build())
            if (alert) {
                AppVisibility.clearBackgrounded()
                Telemetry.event("notify_post", AppVisibility.snapshot(agent, mapOf("ok" to true)))
            }
        }.onFailure { e ->
            Log.w(TAG, "notify failed for %s: %s".format(agent, e.message))
            if (alert) {
                Telemetry.event(
                    "notify_post",
                    AppVisibility.snapshot(agent, mapOf("ok" to false, "error" to e.message)),
                )
            }
        }
    }

    /** "Reply" action with an inline RemoteInput (phones since API 24). The
     *  PendingIntent must be MUTABLE so the system can attach the typed text. */
    private fun buildReplyAction(context: Context, agent: String): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_REPLY_TEXT).setLabel("Reply").build()
        val intent = Intent(context, ReplyActionReceiver::class.java).apply {
            action = ACTION_REPLY
            putExtra(EXTRA_AGENT, agent)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId(agent),
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Reply",
            replyPendingIntent,
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
    }

    private fun conversationShortcut(context: Context, agent: String): ShortcutInfoCompat {
        val deepLink = Uri.parse("agent-messenger://agent/${Uri.encode(agent)}")
        val intent = Intent(Intent.ACTION_VIEW, deepLink, context, MainActivity::class.java)
        return ShortcutInfoCompat.Builder(context, shortcutId(agent))
            .setShortLabel(Favorites.displayName(agent))
            .setLongLabel(Favorites.displayName(agent))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_launcher_foreground))
            .setIntent(intent)
            .setPerson(agentPerson(agent))
            .setLongLived(true)
            .setCategories(setOf("android.shortcut.conversation"))
            .build()
    }

    private fun shortcutId(agent: String) = "conversation:$agent"

    private fun userPerson(): Person =
        Person.Builder().setName("You").setKey("user").build()

    private fun agentPerson(agent: String): Person =
        Person.Builder()
            .setName(Favorites.displayName(agent))
            .setKey(agent)
            .setBot(true)
            .setImportant(true)
            .build()

    private fun appendAndTrim(
        existing: NotificationCompat.MessagingStyle?,
        text: CharSequence,
        person: Person,
    ): NotificationCompat.MessagingStyle {
        val prior = existing?.messages.orEmpty()
        val kept = if (prior.size >= MAX_MESSAGES) prior.takeLast(MAX_MESSAGES - 1) else prior
        val style = NotificationCompat.MessagingStyle(userPerson())
            .setGroupConversation(false)
        for (m in kept) {
            style.addMessage(m.text, m.timestamp, m.person)
        }
        style.addMessage(text, System.currentTimeMillis(), person)
        // 1:1: leave conversationTitle unset so the agent name is the header.
        // If a leftover group title was on [existing], do not copy it.
        return style
    }

    private fun existingStyle(context: Context, agent: String): NotificationCompat.MessagingStyle? {
        val notif = activeNotification(context, agent) ?: return null
        return NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notif)
    }

    private fun existingThreadTitle(context: Context, agent: String): String? {
        val notif = activeNotification(context, agent) ?: return null
        return notif.extras.getString(EXTRA_THREAD_TITLE)?.takeIf { it.isNotBlank() }
    }

    private fun activeNotification(context: Context, agent: String): android.app.Notification? {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return null
        val id = notificationId(agent)
        return mgr.activeNotifications.firstOrNull { it.id == id }?.notification
    }

    private fun personKey(person: Person?): String? = person?.key

    private fun preview(text: String): CharSequence =
        NotificationMarkdown.render(text, MAX_BODY)

    private fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }
}
