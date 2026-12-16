package com.connor.agentmessenger

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.connor.agentmessenger.data.Favorites
import com.connor.agentmessenger.notifications.AppVisibility
import com.connor.agentmessenger.notifications.ReplyNotifier
import com.connor.agentmessenger.telemetry.Telemetry

class AgentMessengerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Telemetry.init(this)
        Telemetry.flushPendingCrash()
        installCrashHandler()
        ReplyNotifier.ensureChannel(this)
        Telemetry.event(
            "app_open",
            AppVisibility.deviceSnapshot(
                this,
                mapOf("canPost" to ReplyNotifier.canPost(this)),
            ),
        )
        // The quick-voice launcher shortcut is keyed to the favorite agent;
        // republish on launch since the system can drop dynamic shortcuts.
        Favorites.refresh(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                AppVisibility.inForeground = true
            }

            override fun onStop(owner: LifecycleOwner) {
                AppVisibility.inForeground = false
                AppVisibility.markBackgrounded()
                Telemetry.event("app_background", AppVisibility.snapshot(""))
            }
        })
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { Telemetry.reportCrash(thread, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
