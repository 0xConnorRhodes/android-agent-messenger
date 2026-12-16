package com.connor.agentmessenger.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.connor.agentmessenger.data.ChatRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives an inline notification reply and ships it to the main chat through
 * [ChatRepo] (the same send/poll engine the composer uses). The conversation
 * notification is updated (not dismissed) so the outgoing message appears in
 * the MessagingStyle thread.
 */
class ReplyActionReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReplyNotifier.ACTION_REPLY) return
        val reply = ReplyActionReceiver.getReplyText(intent)
        val pending = goAsync()
        if (reply.isNullOrBlank()) {
            ReplyNotifier.cancel(context)
            pending.finish()
            return
        }
        scope.launch {
            try {
                ReplyNotifier.appendOutgoing(context, reply)
                ChatRepo.sendMessage(reply)
            } catch (e: Exception) {
                Log.w(TAG, "inline reply failed: %s".format(e.message))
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
