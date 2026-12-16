package com.connor.agentmessenger.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.connor.agentmessenger.MainActivity
import com.connor.agentmessenger.R

/**
 * A foreground service of type `microphone` that stays alive for the whole of a
 * voice-memo recording.
 *
 * Why this exists: on Android 14+/15 (`targetSdk = 35`) an app capturing audio
 * without a microphone-typed foreground service gets its mic **muted** the
 * moment it loses foreground status — i.e. when the screen turns off or the app
 * is backgrounded. `AudioRecord.read()` keeps returning zero-filled buffers, so
 * the WAV ends up full-length but digitally silent past the first few seconds.
 * Holding this service grants the process ongoing microphone access in the
 * background, so the user can turn the screen off mid-recording and capture
 * continues.
 *
 * The actual `AudioRecord` lives in `AudioRecorder` / `MessengerViewModel`; this
 * service only holds the microphone foreground privilege + a sticky notification
 * for the recording's duration. It is started while the app is in the foreground
 * (user taps record) and stopped when the recording stops.
 */
class RecordingService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // ACTION_START (or any): promote to foreground with the microphone type.
        startForegroundRecording()
        return START_NOT_STICKY
    }

    private fun startForegroundRecording() {
        ensureChannel()
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // API 34+: the microphone type is mandatory for background capture.
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            // Below 34 any foreground service keeps the app "active" enough that
            // the mic isn't muted in the background; the type isn't required.
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Voice recording",
            NotificationManager.IMPORTANCE_LOW, // silent — an ongoing recording shouldn't beep
        ).apply {
            description = "Shown while a voice memo is being recorded"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val tapIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Recording voice memo")
            .setContentText("Agent Messenger is recording — you can turn the screen off.")
            .setOngoing(true)
            .setContentIntent(tapIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "voice_recording"
        private const val NOTIF_ID = 4242
        private const val ACTION_START = "START"

        /** Start holding the microphone foreground privilege. Must be called
         *  while the app is in the foreground (Android 12+ won't let a
         *  backgrounded app start a foreground service). */
        fun start(context: Context) {
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Release the foreground privilege. Safe to call when not running. */
        fun stop(context: Context) {
            context.stopService(Intent(context, RecordingService::class.java))
        }
    }
}
