package com.connor.agentmessenger

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.connor.agentmessenger.data.ChatRepo
import com.connor.agentmessenger.data.Tls
import com.connor.agentmessenger.notifications.AppVisibility
import com.connor.agentmessenger.notifications.ReplyNotifier

class AgentMessengerApplication : Application() {

    companion object {
        /** A settings bundle opened from outside (the synced settings
         *  folder): MainActivity captures the VIEW intent here, the
         *  chat root opens the settings form, and the import section
         *  takes the file with one approval tap, then this clears. */
        val pendingImportUri = androidx.compose.runtime.mutableStateOf<String?>(null)

        /** A share-sheet delivery (text and/or files) captured by
         *  MainActivity on a cold or warm start: the chat screen stages
         *  it in the composer, then this clears. */
        val pendingShare = androidx.compose.runtime.mutableStateOf<com.connor.agentmessenger.data.SharedContent?>(null)
    }
    override fun onCreate() {
        super.onCreate()
        // Conscrypt + bundled CA roots before anything in the process can
        // open a connection: Android 7 cannot TLS to the server without
        // them (see data/Tls.kt).
        Tls.install(this)
        // Keep startup light: one store read, one notification channel, one
        // lifecycle observer. No heavy init on this 4 GB tablet.
        ChatRepo.init(this)
        ReplyNotifier.ensureChannel(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                AppVisibility.inForeground = true
            }

            override fun onStop(owner: LifecycleOwner) {
                AppVisibility.inForeground = false
                AppVisibility.markBackgrounded()
            }
        })
    }
}
