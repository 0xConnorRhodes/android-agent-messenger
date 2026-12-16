package com.connor.agentmessenger.notifications

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager

/** Process-level visibility so reply notifications fire when the user is not
 *  already looking at that agent's thread (backgrounded, or a different
 *  screen). [inForeground] tracks any started activity; [visibleAgent] is the
 *  thread currently resumed, or null.
 *
 *  [backgroundedSinceWait] is set when the process stops or the thread is
 *  paused *during* an in-flight generation. Unlocking onto that thread must
 *  still notify: otherwise we skip the native notification (now "watching")
 *  after Pushover already fired because presence expired while Doze-frozen.
 */
object AppVisibility {
    @Volatile
    var inForeground: Boolean = false

    /** Agent whose thread screen is resumed, or null. */
    @Volatile
    var visibleAgent: String? = null

    /** True if we left the foreground (or this thread) while waiting for a reply. */
    @Volatile
    var backgroundedSinceWait: Boolean = false
        private set

    fun markBackgrounded() {
        backgroundedSinceWait = true
    }

    fun clearBackgrounded() {
        backgroundedSinceWait = false
    }

    /** Snapshot for telemetry payloads. */
    fun snapshot(agent: String, extra: Map<String, Any?> = emptyMap()): Map<String, Any?> =
        buildMap {
            put("agent", agent)
            put("inForeground", inForeground)
            put("visibleAgent", visibleAgent)
            put("backgroundedSinceWait", backgroundedSinceWait)
            put("shouldNotify", shouldNotify(agent))
            putAll(extra)
        }

    /** Doze / battery / network flags so we can tell a frozen poll from a skip. */
    fun deviceSnapshot(context: Context, extra: Map<String, Any?> = emptyMap()): Map<String, Any?> {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val net = cm?.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        return buildMap {
            put("sdk", Build.VERSION.SDK_INT)
            put("idle", pm?.isDeviceIdleMode)
            put("ignoringBattery", pm?.isIgnoringBatteryOptimizations(context.packageName))
            put("interactive", pm?.isInteractive)
            put("hasInternet", caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
            put("netValidated", caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
            putAll(extra)
        }
    }

    /** True when a reply for [agent] should raise a notification rather than
     *  being assumed visible in the open thread. */
    fun shouldNotify(agent: String): Boolean {
        if (backgroundedSinceWait) return true
        if (!inForeground) return true
        return visibleAgent != agent
    }
}
