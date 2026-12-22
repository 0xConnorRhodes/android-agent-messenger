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
        captureShare(intent)
        setContent {
            val themeMode by com.connor.agentmessenger.data.ChatRepo.settings.themeMode
                .collectAsState()
            AgentMessengerTheme(themeMode = themeMode) {
                AgentMessengerApp()
            }
        }
    }

    /** Warm start: the activity is singleTask, so a share that arrives
     *  while the app runs comes here instead of onCreate. It stages the
     *  same way. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureShare(intent)
    }

    /** A share-sheet delivery: parse the intent while its URI grants are
     *  fresh and park the result for the chat screen to stage. The file
     *  bytes are copied into app storage by the view model at staging
     *  time, so the send survives the sharing app going away. */
    private fun captureShare(intent: android.content.Intent?) {
        if (intent == null) return
        com.connor.agentmessenger.data.ShareIntents.extract(intent, contentResolver)?.let {
            AgentMessengerApplication.pendingShare.value = it
        }
    }
}
