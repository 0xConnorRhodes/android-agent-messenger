package com.connor.agentmessenger

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.connor.agentmessenger.data.ApiClient
import com.connor.agentmessenger.data.AudioRecorder
import com.connor.agentmessenger.data.Favorites
import com.connor.agentmessenger.data.LocalActionRunner
import com.connor.agentmessenger.data.LocalActionResult
import com.connor.agentmessenger.data.LocalCommands
import com.connor.agentmessenger.data.LocalTranscriber
import com.connor.agentmessenger.data.RecordingService
import com.connor.agentmessenger.data.SttEngine
import com.connor.agentmessenger.data.UploadPart
import com.connor.agentmessenger.notifications.ReplyNotifier
import com.connor.agentmessenger.telemetry.Telemetry
import com.connor.agentmessenger.ui.theme.AgentMessengerTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Target of BOTH the long-press launcher shortcut for the favorite agent AND
 * the system digital-assistant entry (power-button hold / assistant gesture
 * once this app is selected under Settings › Apps › Default apps › Digital
 * assistant). Opens already-recording (after the RECORD_AUDIO permission is
 * confirmed), shows a minimal recording UI, then — on stop — transcribes the
 * clip via Groq Whisper (server-side, same path as the in-app long-press-send)
 * and ROUTES the transcript: a matching local-command prefix ("set a timer…",
 * "open …") runs on-device via [LocalActionRunner]; anything else is sent as a
 * message to the favorite agent's active thread.
 *
 * Mirrors [com.connor.agentmessenger.ui.MessengerViewModel]'s recording flow
 * but standalone (no ViewModel): the favorite agent is read from [Favorites],
 * and the reply poll worker is scheduled so the agent's reply raises a
 * notification even though the app may stay backgrounded.
 */
class QuickVoiceActivity : ComponentActivity() {

    enum class Phase { RECORDING, TRANSCRIBING, DONE, ERROR }

    private val api = ApiClient()
    private lateinit var recorder: AudioRecorder

    private var recordingFile: File? = null
    private var startMs = 0L
    private var timerJob: Job? = null

    private var agent by mutableStateOf<String?>(null)
    private var phase by mutableStateOf(Phase.RECORDING)
    private var elapsedSec by mutableStateOf(0)
    private var errorMsg by mutableStateOf<String?>(null)

    /** Confirmation shown in the DONE phase ("Sent", "Timer · 5 min"…). */
    private var doneText by mutableStateOf("Sent")

    private val requestMic = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startRecording()
        else {
            Toast.makeText(this, "Microphone permission denied", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Launcher shortcut carries the agent explicitly; the assistant entry
        // point has no extra and falls back to the current favorite.
        val fav = intent.getStringExtra(Favorites.EXTRA_AGENT) ?: Favorites.get(this)
        agent = fav
        if (fav == null) {
            Toast.makeText(this, "Set a favorite agent first", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        recorder = AudioRecorder(this)
        ReplyNotifier.ensureChannel(this)
        enableEdgeToEdge()
        setContent {
            AgentMessengerTheme {
                QuickVoiceContent(
                    agentDisplay = Favorites.displayName(fav),
                    phase = phase,
                    elapsedSec = elapsedSec,
                    doneText = doneText,
                    errorMsg = errorMsg,
                    onStopSend = { stopAndSend(fav) },
                    onCancel = { cancelAndFinish() },
                )
            }
        }
        // Permission may already be held from the in-app dictation flow.
        val hasMic = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) startRecording() else requestMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    override fun onDestroy() {
        super.onDestroy()
        timerJob?.cancel()
        // If we're torn down mid-recording without sending/cancelling, drop it.
        // Guard the late-init recorder: the no-favorite path finishes before it's set.
        if (::recorder.isInitialized) runCatching { recorder.cancel() }
        runCatching { RecordingService.stop(this) }
    }

    private fun startRecording() {
        runCatching { RecordingService.start(this) }
        // No auto-stop: recording runs until the user taps send or cancels.
        val file = recorder.start()
        if (file == null) {
            runCatching { RecordingService.stop(this) }
            phase = Phase.ERROR
            errorMsg = "Microphone unavailable"
            return
        }
        recordingFile = file
        startMs = System.currentTimeMillis()
        phase = Phase.RECORDING
        timerJob = lifecycleScope.launch {
            while (isActive) {
                delay(1000)
                elapsedSec = ((System.currentTimeMillis() - startMs) / 1000).toInt()
            }
        }
    }

    private fun stopAndSend(agent: String) {
        timerJob?.cancel()
        val durationSec = elapsedSec
        val file = recorder.stop()
        runCatching { RecordingService.stop(this) }
        phase = Phase.TRANSCRIBING
        lifecycleScope.launch {
            val f = file
            if (f == null) {
                phase = Phase.ERROR
                errorMsg = "Recording failed"
                return@launch
            }
            try {
                val text = if (SttEngine.isLocal(this@QuickVoiceActivity)) {
                    // On-device Parakeet — no upload; failures throw.
                    LocalTranscriber.transcribe(this@QuickVoiceActivity, f)
                        .also { f.delete() }
                } else {
                    val bytes = f.readBytes()
                    val result = api.transcribe(agent, UploadPart(f.name, "audio/wav", bytes), durationSec)
                    f.delete()
                    if (!result.error.isNullOrBlank()) {
                        phase = Phase.ERROR
                        errorMsg = result.error
                        return@launch
                    }
                    result.text
                }
                if (text.isBlank()) {
                    phase = Phase.ERROR
                    errorMsg = "Couldn't transcribe that"
                    return@launch
                }
                // Local-first routing: a prefix match runs entirely on-device
                // (timer/alarm via the default clock app, app launch) instead
                // of round-tripping the utterance to the agent.
                LocalCommands.match(LocalCommands.load(this@QuickVoiceActivity), text)
                    ?.let { (command, rest) ->
                    val started = android.os.SystemClock.elapsedRealtime()
                    val result = LocalActionRunner.run(this@QuickVoiceActivity, command, rest)
                    // Route + outcome telemetry: the arg is exactly what the
                    // parsers saw, so a "Timer how long?" failure is diagnosable
                    // from CouchDB (word-numbers bug was invisible before this).
                    Telemetry.event(
                        "local_command",
                        mapOf(
                            "entry" to if (intent.hasExtra(Favorites.EXTRA_AGENT)) "shortcut" else "assistant",
                            "prefix" to command.prefix,
                            "action" to command.action.name,
                            "arg" to rest.take(120),
                            "ok" to (result is LocalActionResult.Handled),
                            "summary" to (result as? LocalActionResult.Handled)?.summary,
                            "error" to (result as? LocalActionResult.Failed)?.error,
                            "elapsedMs" to android.os.SystemClock.elapsedRealtime() - started,
                        ),
                    )
                    when (result) {
                        is LocalActionResult.Handled -> {
                            doneText = result.summary
                            phase = Phase.DONE
                            // Linger briefly so the confirmation is readable;
                            // the action itself already fired.
                            delay(1500)
                            finish()
                        }
                        is LocalActionResult.Failed -> {
                            phase = Phase.ERROR
                            errorMsg = result.error
                        }
                    }
                    return@launch
                }
                // No local prefix matched -> favorite agent, ALWAYS in a
                // fresh conversation: the quick action must never dump the
                // dictated message into the most recent thread. Sending to the
                // new tid activates it server-side, so openThread lands on
                // this conversation. Accepted means generation is
                // server-owned; UnifiedPush wakes this APK when the reply
                // settles.
                val tid = api.createThread(agent).threadId
                api.send(agent, threadId = tid, message = text)
                phase = Phase.DONE
                openThread(agent)
                finish()
            } catch (e: Exception) {
                phase = Phase.ERROR
                errorMsg = e.message ?: "Send failed"
            }
        }
    }

    private fun cancelAndFinish() {
        timerJob?.cancel()
        runCatching { recorder.cancel() }
        runCatching { RecordingService.stop(this) }
        finish()
    }

    /** Open the favorite agent's active thread so the user can watch the reply. */
    private fun openThread(agent: String) {
        val uri = Uri.parse("agent-messenger://agent/${Uri.encode(agent)}")
        val intent = Intent(Intent.ACTION_VIEW, uri, this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { startActivity(intent) }
    }
}

@Composable
private fun QuickVoiceContent(
    agentDisplay: String,
    phase: QuickVoiceActivity.Phase,
    elapsedSec: Int,
    doneText: String,
    errorMsg: String?,
    onStopSend: () -> Unit,
    onCancel: () -> Unit,
) {
    // Back cancels while recording; during transcription we swallow it so the
    // network send isn't interrupted (lifecycleScope would otherwise cancel it).
    BackHandler(enabled = phase == QuickVoiceActivity.Phase.RECORDING ||
        phase == QuickVoiceActivity.Phase.TRANSCRIBING) {
        if (phase == QuickVoiceActivity.Phase.RECORDING) onCancel()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(28.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    agentDisplay,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.size(20.dp))

            when (phase) {
                QuickVoiceActivity.Phase.RECORDING -> {
                    Text(
                        "Recording  %d:%02d".format(elapsedSec / 60, elapsedSec % 60),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.size(8.dp))
                    BlinkingDot()
                    Spacer(Modifier.size(24.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onCancel, modifier = Modifier.size(56.dp)) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Cancel",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        SendFab(onStopSend)
                    }
                }
                QuickVoiceActivity.Phase.TRANSCRIBING -> {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp),
                        strokeWidth = 3.dp,
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(
                        "Transcribing…",
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                QuickVoiceActivity.Phase.DONE -> {
                    Icon(
                        if (doneText == "Sent") Icons.AutoMirrored.Filled.Send else Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(doneText, color = MaterialTheme.colorScheme.onSurface)
                }
                QuickVoiceActivity.Phase.ERROR -> {
                    Text(
                        errorMsg ?: "Something went wrong",
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.size(16.dp))
                    IconButton(onClick = onCancel, modifier = Modifier.size(56.dp)) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SendFab(onSend: () -> Unit) {
    Box(
        Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .padding(0.dp),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(onClick = onSend) {
            Icon(
                Icons.AutoMirrored.Filled.Send,
                contentDescription = "Send voice message",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun BlinkingDot() {
    val infinite = androidx.compose.animation.core.rememberInfiniteTransition(label = "qrec")
    val alpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.2f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                700,
                easing = androidx.compose.animation.core.LinearEasing,
            ),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "qrec-alpha",
    )
    Box(
        Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error.copy(alpha = alpha)),
    )
}
