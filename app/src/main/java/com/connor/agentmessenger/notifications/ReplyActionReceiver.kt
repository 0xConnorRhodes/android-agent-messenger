package com.connor.agentmessenger.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.connor.agentmessenger.data.ApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives an inline notification reply and ships it to the agent's active
 * thread. The next settle wakes this APK over UnifiedPush — no local wait
 * poll. The conversation notification is updated (not dismissed) so the
 * outgoing message appears in the MessagingStyle thread.
 */
class ReplyActionReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReplyNotifier.ACTION_REPLY) return
        val agent = intent.getStringExtra(ReplyNotifier.EXTRA_AGENT) ?: return
        val reply = ReplyActionReceiver.getReplyText(intent)
        val pending = goAsync()
        if (reply.isNullOrBlank()) {
            ReplyNotifier.cancel(context, agent)
            pending.finish()
            return
        }
        scope.launch {
            try {
                ApiClient().send(agent, threadId = null, message = reply)
                ReplyNotifier.appendOutgoing(context, agent, reply)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (msg.startsWith("busy:")) {
                    ReplyNotifier.appendOutgoing(context, agent, reply)
                } else {
                    Log.w(TAG, "inline reply to %s failed: %s".format(agent, msg))
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "AgentMessenger"

        fun getReplyText(intent: Intent): String? =
            RemoteInput.getResultsFromIntent(intent)
                ?.getCharSequence(ReplyNotifier.KEY_REPLY_TEXT)
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
    }
}
