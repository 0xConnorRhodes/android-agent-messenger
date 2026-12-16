package com.connor.agentmessenger

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.connor.agentmessenger.ui.AgentMessengerApp
import com.connor.agentmessenger.ui.theme.AgentMessengerTheme

class MainActivity : ComponentActivity() {
    // The conversation a notification deep-linked to (agent-messenger://agent/
    // <name> or agent-messenger://channel/<id>), or null. Held in a Compose-
    // observable state so both a cold start (onCreate) and a warm relaunch
    // (onNewIntent, via singleTask) drive AgentMessengerApp to navigate there.
    private val deepLinkAgent = mutableStateOf<String?>(null)
    private val deepLinkChannel = mutableStateOf<String?>(null)

    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        maybeRequestNotificationPermission()
        deepLinkAgent.value = agentFromIntent(intent)
        deepLinkChannel.value = channelFromIntent(intent)
        enableEdgeToEdge()
        setContent {
            AgentMessengerTheme {
                AgentMessengerApp(
                    initialAgent = deepLinkAgent.value,
                    initialChannel = deepLinkChannel.value,
                    onConsumeDeepLink = {
                        deepLinkAgent.value = null
                        deepLinkChannel.value = null
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkAgent.value = agentFromIntent(intent)
        deepLinkChannel.value = channelFromIntent(intent)
    }

    /** Extract the agent name from an agent-messenger://agent/<name> URI. */
    private fun agentFromIntent(intent: Intent?): String? {
        val data: Uri = intent?.data ?: return null
        if (data.scheme != "agent-messenger" || data.host != "agent") return null
        return data.lastPathSegment?.let(java.net.URLDecoder::decode)
    }

    /** Extract the channel id from an agent-messenger://channel/<id> URI. */
    private fun channelFromIntent(intent: Intent?): String? {
        val data: Uri = intent?.data ?: return null
        if (data.scheme != "agent-messenger" || data.host != "channel") return null
        return data.lastPathSegment
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
