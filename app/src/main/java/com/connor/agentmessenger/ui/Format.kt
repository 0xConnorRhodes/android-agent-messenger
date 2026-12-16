package com.connor.agentmessenger.ui

/** Compact, human-relative timestamp for thread/session rows. */
fun relativeTime(epochSeconds: Long): String {
    val now = System.currentTimeMillis() / 1000
    val diff = (now - epochSeconds).coerceAtLeast(0)
    return when {
        diff < 60 -> "just now"
        diff < 3600 -> "${diff / 60}m ago"
        diff < 86_400 -> "${diff / 3600}h ago"
        else -> "${diff / 86_400}d ago"
    }
}
