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
import kotlin.math.abs

/**
 * Posts a **conversation** notification when a reply lands and the user is
 * not already looking at the chat.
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
     * the chat. Safe to call from any thread; duplicates no-op.
     */
    fun notifyIfUnwatched(context: Context, text: String) {
        if (AppVisibility.shouldNotify()) {
            notifyReply(context, text)
        }
    }

    fun notifyReply(context: Context, text: String) {
        val body = preview(text)
        postMessage(context, text = body, fromUser = false, alert = true)
    }

    /**
     * Echo a just-sent inline reply into the existing conversation notification
     * so the RemoteInput spinner settles and the shade shows the outgoing
     * message, like any other messaging app. Always updates (never dismisses):
     * Android requires a notification update after handling RemoteInput.
     */
    fun appendOutgoing(context: Context, text: String) {
        postMessage(context, text = preview(text), fromUser = true, alert = false)
    }

    /** Dismiss the active reply notification (e.g. reply handled). */
    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationId())
        }
    }

    /** Stable notification id (one conversation). */
    fun notificationId(): Int = abs(CONTACT_ID.hashCode())

    // Matches ChatRepo.CONTACT_ID; the value is a stable identity, kept as is.
    private const val CONTACT_ID = "winter"

    private fun postMessage(
        context: Context,
        text: CharSequence,
        fromUser: Boolean,
        alert: Boolean,
    ) {
        ensureChannel(context)
        if (!hasPermission(context)) {
            Log.w(TAG, "skip notify: POST_NOTIFICATIONS not granted")
            return
        }
        val person = if (fromUser) userPerson() else agentPerson()
        val existing = existingStyle(context)
        val last = existing?.messages?.lastOrNull()
        if (last != null && last.text?.toString() == text.toString() && personKey(last.person) == person.key) {
            return
        }
        val style = appendAndTrim(existing, text, person)
        val shortcut = conversationShortcut(context)
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }

        val tapIntent = Intent(Intent.ACTION_VIEW, deepLink(), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context,
            notificationId(),
            tapIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(agentPerson().name)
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
            .addAction(buildReplyAction(context))
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId(), builder.build())
            if (alert) {
                AppVisibility.clearBackgrounded()
            }
        }.onFailure { e ->
            Log.w(TAG, "notify failed: %s".format(e.message))
        }
    }

    /** "Reply" action with an inline RemoteInput (phones since API 24). The
     *  PendingIntent must be MUTABLE so the system can attach the typed text. */
    private fun buildReplyAction(context: Context): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_REPLY_TEXT).setLabel("Reply").build()
        val intent = Intent(context, ReplyActionReceiver::class.java).apply {
            action = ACTION_REPLY
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId(),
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

    private fun deepLink(): Uri = Uri.parse("agent-messenger://agent/$CONTACT_ID")

    private fun conversationShortcut(context: Context): ShortcutInfoCompat {
        val intent = Intent(Intent.ACTION_VIEW, deepLink(), context, MainActivity::class.java)
        return ShortcutInfoCompat.Builder(context, shortcutId())
            .setShortLabel(com.connor.agentmessenger.data.ChatRepo.CONTACT_NAME)
            .setLongLabel(com.connor.agentmessenger.data.ChatRepo.CONTACT_NAME)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_launcher_foreground))
            .setIntent(intent)
            .setPerson(agentPerson())
            .setLongLived(true)
            .setCategories(setOf("android.shortcut.conversation"))
            .build()
    }

    private fun shortcutId() = "conversation:$CONTACT_ID"

    private fun userPerson(): Person =
        Person.Builder().setName("You").setKey("user").build()

    private fun agentPerson(): Person =
        Person.Builder()
            .setName(com.connor.agentmessenger.data.ChatRepo.CONTACT_NAME)
            .setKey(CONTACT_ID)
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
        return style
    }

    private fun existingStyle(context: Context): NotificationCompat.MessagingStyle? {
        val notif = activeNotification(context) ?: return null
        return NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notif)
    }

    private fun activeNotification(context: Context): android.app.Notification? {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return null
        val id = notificationId()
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
