package com.connor.agentmessenger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.connor.agentmessenger.ui.AgentMessengerApp
import com.connor.agentmessenger.ui.theme.AgentMessengerTheme

/**
 * The app is one conversation, so the activity has no routing: a tap on a
 * notification, a launcher icon or a deep link all land on the same chat.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AgentMessengerTheme {
                AgentMessengerApp()
            }
        }
    }
}
