package com.connor.agentmessenger.notifications

import android.os.Build
import android.text.Html
import android.text.Spanned
import android.text.SpannableStringBuilder
import android.text.TextUtils

/**
 * Turns agent Markdown into a notification-safe [CharSequence].
 *
 * The shade cannot host the Compose Markdown renderer. MessagingStyle does
 * accept a Spanned, so we map the common constructs (bold/italic/code,
 * headings, lists, links, fences) to HTML and let [Html.fromHtml] produce
 * spans. System UI that stringifies the message still shows readable text
 * without leftover `*`/`#` markers.
 */
object NotificationMarkdown {
    fun render(raw: String, maxChars: Int = 512): CharSequence {
        val src = raw.trim().ifBlank { return "(reply)" }
        val html = toHtml(src)
        val spanned: Spanned = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
        } else {
            @Suppress("DEPRECATION")
            Html.fromHtml(html)
        }
        val trimmed = spanned.trimEndCompat()
        if (trimmed.isEmpty()) return "(reply)"
        return truncate(trimmed, maxChars)
    }

    internal fun toHtml(raw: String): String {
        val fences = mutableListOf<String>()
        var text = FENCE_RE.replace(raw) { match ->
            val body = match.groupValues[1].trimEnd()
            fences.add("<tt>${esc(body).replace("\n", "<br>")}</tt>")
            "\u0000F${fences.lastIndex}\u0000"
        }
        val lines = text.split('\n')
        val out = StringBuilder()
        for (i in lines.indices) {
            if (i > 0) out.append("<br>")
            out.append(renderLine(lines[i], fences))
        }
        return out.toString()
    }

    private fun renderLine(line: String, fences: List<String>): String {
        val heading = HEADING_RE.matchEntire(line)
        if (heading != null) {
            return "<b>${inline(heading.groupValues[1], fences)}</b>"
        }
        val bullet = BULLET_RE.matchEntire(line)
        if (bullet != null) {
            return "• ${inline(bullet.groupValues[1], fences)}"
        }
        val numbered = NUMBERED_RE.matchEntire(line)
        if (numbered != null) {
            return "${numbered.groupValues[1]}. ${inline(numbered.groupValues[2], fences)}"
        }
        if (HR_RE.matches(line)) return "────"
        return inline(line, fences)
    }

    private fun inline(line: String, fences: List<String>): String {
        var s = LINK_RE.replace(line) { it.groupValues[1] }
        s = applyInlineMarkup(s)
        // Restore fenced blocks after escaping so the <tt> wrapper isn't
        // turned into &lt;tt&gt;.
        s = FENCE_TOKEN_RE.replace(s) { token ->
            val idx = token.groupValues[1].toIntOrNull() ?: return@replace token.value
            fences.getOrNull(idx) ?: token.value
        }
        return s
    }

    private fun applyInlineMarkup(raw: String): String {
        // Split on markup so we can escape literal pieces and wrap spans.
        // Order: code, bold, italic, strike. Process via a single pass on the
        // original string by converting markers before escaping would eat `*`;
        // instead extract segments.
        val parts = mutableListOf<Pair<String, String?>>() // text to escape, optional tag
        var i = 0
        val s = raw
        while (i < s.length) {
            val code = matchAt(s, i, "`", "`")
            val bold = matchAt(s, i, "**", "**") ?: matchAt(s, i, "__", "__")
            val strike = matchAt(s, i, "~~", "~~")
            val italic = matchAt(s, i, "*", "*") ?: matchAt(s, i, "_", "_")
            val next = listOfNotNull(code, bold, strike, italic)
                .minWithOrNull(compareBy<Mark> { it.start }.thenByDescending { it.marker.length })
            if (next == null) {
                parts.add(s.substring(i) to null)
                break
            }
            if (next.start > i) {
                parts.add(s.substring(i, next.start) to null)
            }
            val tag = when (next.marker) {
                "`" -> "tt"
                "**", "__" -> "b"
                "~~" -> "s"
                else -> "i"
            }
            parts.add(next.inner to tag)
            i = next.end
        }
        val html = StringBuilder()
        for ((text, tag) in parts) {
            val body = esc(text)
            if (tag == null) html.append(body)
            else html.append("<$tag>$body</$tag>")
        }
        return html.toString()
    }

    private data class Mark(val start: Int, val end: Int, val inner: String, val marker: String)

    private fun matchAt(s: String, from: Int, open: String, close: String): Mark? {
        val start = s.indexOf(open, from)
        if (start < 0) return null
        // Don't treat list-style "* " at column 0 as italic open.
        if (open == "*" && (start == 0 || s[start - 1] == '\n') &&
            start + 1 < s.length && s[start + 1] == ' '
        ) {
            return null
        }
        val innerStart = start + open.length
        val end = s.indexOf(close, innerStart)
        if (end <= innerStart) return null
        val inner = s.substring(innerStart, end)
        if (inner.isEmpty() || '\n' in inner) return null
        return Mark(start, end + close.length, inner, open)
    }

    private fun esc(s: String): String = TextUtils.htmlEncode(s)

    private fun truncate(cs: CharSequence, max: Int): CharSequence {
        if (cs.length <= max) return cs
        return SpannableStringBuilder(cs.subSequence(0, max)).append("…")
    }

    private fun CharSequence.trimEndCompat(): CharSequence {
        var end = length
        while (end > 0 && this[end - 1].isWhitespace()) end--
        return if (end == length) this else subSequence(0, end)
    }

    private val FENCE_RE = Regex("```[^\\n]*\\n([\\s\\S]*?)```")
    private val FENCE_TOKEN_RE = Regex("\u0000F(\\d+)\u0000")
    private val HEADING_RE = Regex("^#{1,6}\\s+(.+)$")
    private val BULLET_RE = Regex("^\\s*[-*+]\\s+(.+)$")
    private val NUMBERED_RE = Regex("^\\s*(\\d+)\\.\\s+(.+)$")
    private val HR_RE = Regex("^\\s*-{3,}\\s*$")
    private val LINK_RE = Regex("\\[([^\\]]+)\\]\\([^)]+\\)")
}
