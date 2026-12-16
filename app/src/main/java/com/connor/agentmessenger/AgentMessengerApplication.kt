package com.connor.agentmessenger

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.connor.agentmessenger.data.ChatRepo
import com.connor.agentmessenger.notifications.AppVisibility
import com.connor.agentmessenger.notifications.ReplyNotifier

class AgentMessengerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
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
