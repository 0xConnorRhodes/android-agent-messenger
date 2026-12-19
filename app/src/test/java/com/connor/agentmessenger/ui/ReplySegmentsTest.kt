package com.connor.agentmessenger.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reply segmenting: JSON (and other data/text) URLs must render as file
 * cards — a settings-blob attachment URL used to render as a plain web
 * link with no download path.
 */
class ReplySegmentsTest {

    private val fixtureJson =
        "https://files.example.com/fixtures/attach-0001.deadbeef00112233445566778899aabb.json"

    @Test
    fun `bare json URL becomes a file card named after the file`() {
        val segments = splitReply("Attaching the file you asked for:\n\n$fixtureJson")
        val file = segments.filterIsInstance<ReplySegment.File>().single()
        assertEquals(fixtureJson, file.url)
        assertEquals("attach-0001.deadbeef00112233445566778899aabb.json", file.name)
        assertTrue(segments.any { it is ReplySegment.Text && "Attaching the file" in it.markdown })
    }

    @Test
    fun `labelled json markdown link keeps its label`() {
        val segments = splitReply("[sample.json](https://example.com/x/sample.json?sig=abc)")
        val file = segments.filterIsInstance<ReplySegment.File>().single()
        assertEquals("sample.json", file.name)
        assertEquals("https://example.com/x/sample.json?sig=abc", file.url)
    }

    @Test
    fun `capability attachment URL with json name becomes a card`() {
        val url = "https://api.example.com/api/attachments/abc123/sample.json"
        val segments = splitReply(url)
        assertEquals(1, segments.filterIsInstance<ReplySegment.File>().size)
    }

    @Test
    fun `plain web page URL stays a text link`() {
        val segments = splitReply("see https://github.com/example/repo for the code")
        assertEquals(0, segments.filterIsInstance<ReplySegment.File>().size)
        assertEquals(0, segments.filterIsInstance<ReplySegment.Image>().size)
    }

    @Test
    fun `html and php pages are not file cards`() {
        for (url in listOf("https://x.com/page.html", "https://x.com/page.php")) {
            val segments = splitReply(url)
            assertEquals(url, 0, segments.filterIsInstance<ReplySegment.File>().size)
        }
    }

    @Test
    fun `images still render inline`() {
        val segments = splitReply("![shot](https://x.com/pic.png)")
        assertEquals(ReplySegment.Image("https://x.com/pic.png"), segments.single())
    }

    @Test
    fun `other document types remain file cards`() {
        for (url in listOf(
            "https://files.example.com/f/report.pdf",
            "https://files.example.com/f/archive.zip",
            "https://files.example.com/f/settings.yaml",
            "https://files.example.com/f/entry.md",
            "https://files.example.com/f/dump.log",
        )) {
            val segments = splitReply(url)
            assertEquals(url, 1, segments.filterIsInstance<ReplySegment.File>().size)
        }
    }
}
