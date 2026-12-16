package com.connor.agentmessenger.data

import android.content.Context
import java.io.File

/**
 * Speech-to-text engine selection, as a stub.
 *
 * The old app could transcribe on-device with a vendored local
 * Parakeet model (17 MiB of native libraries, model download and
 * extraction). That stack left with the split: transcription now
 * belongs to the server half of the new API, so the engine toggle
 * is inert - [isLocal] is always false, [setLocal] keeps the
 * preference but never turns local mode on - until the settings
 * rework removes or rewires the toggle.
 */
object SttEngine {
    fun isLocal(context: Context): Boolean = false
    fun setLocal(context: Context, local: Boolean) {
        // Intentionally inert (see the class doc).
    }
}

object LocalTranscriber {
    /** Local on-device transcription is gone; callers never reach this. */
    suspend fun transcribe(context: Context, recording: File): String =
        throw IllegalStateException("Local on-device transcription is not part of this build")
}
