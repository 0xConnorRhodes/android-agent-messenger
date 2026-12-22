package com.connor.agentmessenger.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reply segmenting and link handling: URLs in message text are never
 * turned into file cards or inline images and are never fetched by the
 * app. They stay in the text, where linkifyMessageText makes them
 * tappable links for the browser. Code blocks come out verbatim.
 */
class ReplySegmentsTest {

    private val zipUrl =
        "https://files.example.com/import/settings-import-261221.zip?key=abc"

    @Test
    fun `bare file URL stays text and linkifies to a browser link`() {
        val segments = splitReply("Here is the file:\n\n$zipUrl")
        assertEquals(
            listOf(ReplySegment.Text("Here is the file:\n\n$zipUrl")),
            segments,
        )
        assertEquals(
            "Here is the file:\n\n[$zipUrl]($zipUrl)",
            linkifyMessageText("Here is the file:\n\n$zipUrl"),
        )
    }

    @Test
    fun `markdown link keeps its label and URL`() {
        val text = "Get [the settings file]($zipUrl) now"
        assertEquals(text, linkifyMessageText(text))
        assertEquals(listOf(ReplySegment.Text(text)), splitReply(text))
    }

    @Test
    fun `markdown image becomes a link and is not fetched inline`() {
        assertEquals(
            "[shot](https://x.com/pic.png)",
            linkifyMessageText("![shot](https://x.com/pic.png)"),
        )
    }

    @Test
    fun `text around a code block is preserved exactly`() {
        val text = "  spaced  text \n\n```kotlin\nval url = \"https://x.com/a.zip\"\n```\n\ntrailing  "
        val segments = splitReply(text)
        assertEquals(ReplySegment.Text("  spaced  text \n\n"), segments[0])
        assertEquals(ReplySegment.Code("val url = \"https://x.com/a.zip\""), segments[1])
        assertEquals(ReplySegment.Text("\n\ntrailing  "), segments[2])
    }

    @Test
    fun `URL inside inline code is not linkified`() {
        val text = "run `curl https://x.com/a.zip` now"
        assertEquals(text, linkifyMessageText(text))
    }

    @Test
    fun `bare URL trailing punctuation stays outside the link`() {
        assertEquals(
            "see [https://x.com/page](https://x.com/page).",
            linkifyMessageText("see https://x.com/page."),
        )
    }

    @Test
    fun `unclosed fence takes the rest as code`() {
        val segments = splitReply("before\n```\nline 1\nline 2")
        assertEquals(ReplySegment.Text("before\n"), segments[0])
        assertEquals(ReplySegment.Code("line 1\nline 2"), segments[1])
        assertTrue(segments.size == 2)
    }
}
