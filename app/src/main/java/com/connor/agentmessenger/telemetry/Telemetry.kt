package com.connor.agentmessenger.telemetry

import android.content.Context

/**
 * Telemetry, as a no-op stub.
 *
 * The original telemetry (best-effort events and crash reports into
 * a CouchDB database, with credentials baked into the build) left
 * with the split: nothing personal is baked into this build and
 * nothing is collected. The call sites below keep their shape so the
 * rest of the app compiles unchanged; every method does nothing.
 */
object Telemetry {
    fun init(context: Context) {}
    fun flushPendingCrash() {}
    fun event(name: String, fields: Map<String, Any?> = emptyMap()) {}
    fun reportCrash(thread: Thread, throwable: Throwable) {}
}
