package com.connor.agentmessenger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
        // A settings bundle opened from the synced settings folder (a
        // VIEW intent for a JSON file): park it for the app state, and
        // the chat root opens the settings form with the file
        // preloaded for the one approval tap.
        if (intent?.action == android.content.Intent.ACTION_VIEW &&
            intent.type == "application/json"
        ) {
            intent.data?.let {
                AgentMessengerApplication.pendingImportUri.value = it.toString()
            }
        }
        setContent {
            val themeMode by com.connor.agentmessenger.data.ChatRepo.settings.themeMode
                .collectAsState()
            AgentMessengerTheme(themeMode = themeMode) {
                AgentMessengerApp()
            }
        }
    }
}
