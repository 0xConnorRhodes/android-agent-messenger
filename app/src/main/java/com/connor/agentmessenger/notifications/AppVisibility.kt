package com.connor.agentmessenger.notifications

/** Process-level visibility so reply notifications fire only when the user is
 *  not already looking at the chat: [inForeground] tracks any started
 *  activity; [visibleAgent] is the chat screen's resumed state. */
object AppVisibility {
    @Volatile
    var inForeground: Boolean = false

    /** Conversation id whose screen is resumed, or null. */
    @Volatile
    var visibleAgent: String? = null

    /** True if we left the foreground (or this screen) while waiting for a reply. */
    @Volatile
    var backgroundedSinceWait: Boolean = false
        private set

    fun markBackgrounded() {
        backgroundedSinceWait = true
    }

    fun clearBackgrounded() {
        backgroundedSinceWait = false
    }

    /** True when a reply should raise a notification rather than being
     *  assumed visible in the open chat. */
    fun shouldNotify(): Boolean {
        if (backgroundedSinceWait) return true
        if (!inForeground) return true
        return visibleAgent == null
    }
}
