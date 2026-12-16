package com.connor.agentmessenger.data

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock

/** Outcome of running a matched local command. */
sealed class LocalActionResult {
    /** Ran; [summary] is a short confirmation for the voice UI. */
    data class Handled(val summary: String) : LocalActionResult()

    /** Couldn't run (unparseable duration/time, no clock app, no app match). */
    data class Failed(val error: String) : LocalActionResult()
}

/**
 * Executes a matched [LocalCommand] on-device. These run locally — no network,
 * no agent — so "set a timer for 5 minutes" never leaves the phone.
 *
 * Timer/alarm go through [AlarmClock] intents, i.e. the user's default clock
 * app actually owns the countdown. Opening an app resolves either the saved
 * package ([LocalCommand.param]) or the spoken words ("open spotify") against
 * installed launchable apps.
 */
object LocalActionRunner {

    fun run(context: Context, command: LocalCommand, arg: String): LocalActionResult =
        when (command.action) {
            LocalAction.SET_TIMER -> setTimer(context, arg)
            LocalAction.SET_ALARM -> setAlarm(context, arg)
            LocalAction.OPEN_APP -> openApp(context, command.param, arg)
        }

    // -- timer ---------------------------------------------------------------

    private fun setTimer(context: Context, arg: String): LocalActionResult {
        val seconds = parseDurationSeconds(arg)
            ?: return LocalActionResult.Failed("Timer how long? (e.g. \"5 minutes\")")
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, "Assistant")
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return start(context, intent) { "Timer · ${describeSeconds(seconds)}" }
    }

    // -- alarm ---------------------------------------------------------------

    private fun setAlarm(context: Context, arg: String): LocalActionResult {
        val (hour, minute) = parseTimeOfDay(arg)
            ?: return LocalActionResult.Failed("Alarm for when? (e.g. \"7 30 am\")")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return start(context, intent) { "Alarm · %d:%02d".format(hour, minute) }
    }

    // -- open app ------------------------------------------------------------

    private fun openApp(context: Context, pkg: String, arg: String): LocalActionResult {
        val pm = context.packageManager
        var label: String? = null
        val launch: Intent? = if (pkg.isNotBlank()) {
            label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrNull()
            pm.getLaunchIntentForPackage(pkg)
        } else {
            resolveAppBySpokenName(context, arg)?.also { label = it.second }?.first
        }
        if (launch == null) {
            val what = arg.ifBlank { pkg }
            return LocalActionResult.Failed(
                if (what.isBlank()) "Which app?" else "No app matches \"$what\"",
            )
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val shown = label ?: launch.component?.packageName ?: "app"
        return start(context, launch) { "Opened $shown" }
    }

    /** Fuzzy-match spoken words ("spotify") against installed launchable apps.
     *  Exact label > label starts with > label contains; ties prefer the
     *  shorter label. Returns the launch intent plus the app's display label. */
    private fun resolveAppBySpokenName(context: Context, arg: String): Pair<Intent, String>? {
        if (arg.isBlank()) return null
        val target = LocalCommands.normalize(arg)
        val pm = context.packageManager
        val candidates = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            0,
        )
        var best: Triple<Int, Int, Pair<Intent, String>>? = null
        for (info in candidates) {
            val label = info.loadLabel(pm).toString()
            val norm = LocalCommands.normalize(label)
            val rank = when {
                norm == target -> 0
                norm.startsWith(target) -> 1
                norm.contains(target) -> 2
                else -> continue
            }
            val bestSoFar = best
            if (bestSoFar == null || rank < bestSoFar.first ||
                (rank == bestSoFar.first && norm.length < bestSoFar.second)
            ) {
                pm.getLaunchIntentForPackage(info.activityInfo.packageName)?.let {
                    best = Triple(rank, norm.length, it to label)
                }
            }
        }
        return best?.third
    }

    // -- shared --------------------------------------------------------------

    private fun start(
        context: Context,
        intent: Intent,
        summary: () -> String,
    ): LocalActionResult = try {
        context.startActivity(intent)
        LocalActionResult.Handled(summary())
    } catch (e: Exception) {
        LocalActionResult.Failed(
            if (e is android.content.ActivityNotFoundException) {
                "No app can handle that"
            } else {
                e.message ?: "Couldn't start that"
            },
        )
    }

    // -- parsing ---------------------------------------------------------------

    /**
     * Parse a spoken duration into seconds. Sums every "N unit" pair it finds
     * ("1 hour 30 minutes"); a bare number means minutes ("set a timer 5").
     * Spelled-out numbers ("ten minutes", "twenty five seconds") are
     * converted to digits first — ASR frequently emits small numbers as words,
     * which used to fail here with a bogus "how long?" error. Returns null
     * when nothing numeric is present or the total is unusable.
     */
    fun parseDurationSeconds(arg: String): Int? {
        val digits = wordsToDigits(arg)
        val unit = Regex("(\\d+(?:\\.\\d+)?)\\s*(hours?|hrs?|h|minutes?|mins?|min|m|seconds?|secs?|s)\\b")
        var seconds = 0.0
        var found = false
        for (m in unit.findAll(digits)) {
            val v = m.groupValues[1].toDouble()
            seconds += when (m.groupValues[2].first()) {
                'h' -> v * 3600
                's' -> v
                else -> v * 60
            }
            found = true
        }
        if (!found) {
            val n = Regex("\\b(\\d+)\\b").find(digits) ?: return null
            seconds = n.groupValues[1].toDouble() * 60
        }
        val s = Math.round(seconds).toInt()
        return if (s in 1..100 * 3600) s else null
    }

    /**
     * Parse a spoken clock time out of the words after the prefix. Accepts
     * "7 30 am", "7:30 pm", "19 00", "6" (defaults to am / minute 0), and
     * spelled-out hours/minutes ("seven thirty am" — converted to digits
     * first, same rationale as [parseDurationSeconds]). Returns null when no
     * plausible hour is present.
     */
    fun parseTimeOfDay(arg: String): Pair<Int, Int>? {
        val m = Regex("\\b(\\d{1,2})(?:\\s|:)?(\\d{2})?\\s*(a\\.?m\\.?|p\\.?m\\.?)?")
            .find(wordsToDigits(arg, combine = false)) ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        if (hour > 24 || minute > 59) return null
        val meridiem = m.groups[3]?.value?.trim()?.lowercase()
        when {
            meridiem == null && hour > 12 -> Unit // 24h-style, leave as-is
            meridiem?.startsWith("p") == true && hour != 12 -> hour += 12
            meridiem?.startsWith("a") == true && hour == 12 -> hour = 0
        }
        if (hour > 23) return null
        return hour to minute
    }

    /** 300 -> "5 min", 5400 -> "1 h 30 min". */
    fun describeSeconds(s: Int): String = when {
        s < 60 -> "${s}s"
        s % 3600 == 0 -> "${s / 3600} h"
        s < 3600 -> "${s / 60} min"
        else -> "${s / 3600} h ${(s % 3600) / 60} min"
    }

    // -- spoken number words --------------------------------------------

    private val SMALL = mapOf(
        "one" to 1L, "two" to 2L, "three" to 3L, "four" to 4L, "five" to 5L,
        "six" to 6L, "seven" to 7L, "eight" to 8L, "nine" to 9L, "ten" to 10L,
        "eleven" to 11L, "twelve" to 12L, "thirteen" to 13L, "fourteen" to 14L,
        "fifteen" to 15L, "sixteen" to 16L, "seventeen" to 17L, "eighteen" to 18L,
        "nineteen" to 19L,
    )
    private val TENS = mapOf(
        "twenty" to 20L, "thirty" to 30L, "forty" to 40L, "fifty" to 50L,
        "sixty" to 60L, "seventy" to 70L, "eighty" to 80L, "ninety" to 90L,
    )

    /**
     * Rewrite spelled-out numbers as digits so the digit-based parsers above
     * see them: "ten minutes" → "10 minutes", "twenty five seconds" →
     * "25 seconds", "two thousand five hundred" → "2500", "half an hour" →
     * "30 minutes". Non-number tokens pass through untouched. Idempotent.
     *
     * [combine] sums compounds ("twenty five" → 25) — right for durations.
     * For clock times pass combine = false so "seven thirty" → "7 30"
     * (hour and minute stay separate tokens instead of summing to 37).
     */
    fun wordsToDigits(s: String, combine: Boolean = true): String {
        var t = Regex("\\b(?:half(?: an?)?|an? half) hour\\b").replace(s, "30 minutes")
        val out = StringBuilder()
        // thousand accumulates completed groups; sub holds the current group
        // ("two thousand five hundred" -> 2000 + 500).
        var total = 0L
        var sub = 0L
        var active = false
        for (raw in t.split(Regex("\\s+"))) {
            if (raw.isEmpty()) continue
            val w = raw.trim('.', ',').lowercase()
            val small = SMALL[w]
            val tens = TENS[w]
            when {
                small != null -> {
                    if (!combine && active) {
                        out.append((total + sub).toString()).append(' ')
                        total = 0; sub = 0
                    }
                    sub = if (combine) sub + small else small; active = true; continue
                }
                tens != null -> {
                    if (!combine && active) {
                        out.append((total + sub).toString()).append(' ')
                        total = 0; sub = 0
                    }
                    sub = if (combine) sub + tens else tens; active = true; continue
                }
                w == "hundred" -> { sub = maxOf(sub, 1L) * 100; active = true; continue }
                w == "thousand" -> { total += maxOf(sub, 1L) * 1000; sub = 0; active = true; continue }
            }
            if (active) {
                out.append((total + sub).toString()).append(' ')
                total = 0; sub = 0; active = false
            }
            out.append(raw).append(' ')
        }
        if (active) out.append((total + sub).toString())
        return out.toString().trim()
    }
}
