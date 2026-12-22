package com.connor.agentmessenger.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.connor.agentmessenger.data.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Regression tests for the 2026-12-21 defect report "URLs in messages are
 * dropped": a bare URL and a markdown link in an assistant message must
 * render as visible text carrying a URL annotation (the click target the
 * markdown renderer turns into a tap that opens the link).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LinkRenderingTest {
    @get:Rule val rule = createComposeRule()

    private fun render(text: String) {
        val msgs = mutableStateOf(listOf(ChatMessage(id = "m1", role = "assistant", text = text, ts = 0L)))
        rule.setContent {
            MaterialTheme {
                ChatThread(
                    messages = msgs.value,
                    sending = false,
                    error = null,
                    downloads = emptyMap(),
                    fileMeta = emptyMap(),
                    sendEpoch = 0L,
                    onDownload = { _, _ -> },
                    onProbe = {},
                    onOpenSaved = {},
                )
            }
        }
        rule.waitForIdle()
    }

    /** The rendered layout result for the node containing [needle]. */
    private fun layoutFor(needle: String): TextLayoutResult {
        val nodes = rule.onAllNodesWithText(needle, substring = true).fetchSemanticsNodes()
        assertEquals("expected one rendered node containing '$needle'", 1, nodes.size)
        val results = mutableListOf<TextLayoutResult>()
        val ok = nodes[0].config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        assertTrue("layout result available", ok == true && results.isNotEmpty())
        return results[0]
    }

    private fun urlAnnotations(layout: TextLayoutResult) =
        layout.layoutInput.text.getStringAnnotations(0, layout.layoutInput.text.length)
            .filter { it.tag == "MARKDOWN_URL" }

    @Test
    fun bareUrlRendersInFullWithLinkTarget() {
        val url = "https://files.example.com/261221-upload.eacd002c01e0abc32832de18cc48d6a9.html"
        render("S2 page: $url")
        val layout = layoutFor("S2 page")
        val text = layout.layoutInput.text.text
        assertTrue("bare URL text is rendered in full", text.contains(url))
        val ann = urlAnnotations(layout)
        assertTrue("bare URL carries a link target", ann.any { it.item == url })
        val covering = ann.first { it.item == url }
        assertEquals(url, text.substring(covering.start, covering.end))
    }

    @Test
    fun markdownLinkRendersLabelWithLinkTarget() {
        render("See [the page](https://example.com/page.html) now")
        val layout = layoutFor("the page")
        val text = layout.layoutInput.text.text
        assertTrue("label is rendered", text.contains("the page"))
        assertTrue("raw markdown syntax is not rendered", !text.contains("[the page]("))
        val ann = urlAnnotations(layout)
        assertTrue(
            "label carries the link target",
            ann.any { it.item == "https://example.com/page.html" && text.substring(it.start, it.end) == "the page" },
        )
    }

    @Test
    fun mixedMessageRendersUrlsBoldAndList() {
        val url = "https://example.com/report.html"
        render("Here is the file:\n\n- First item\n- Second with **bold** text\n\nS2 page: $url")
        val layout = layoutFor("S2 page")
        assertTrue(layout.layoutInput.text.text.contains(url))
        assertTrue("bare URL carries a link target", urlAnnotations(layout).any { it.item == url })
        assertTrue(layoutFor("First item").layoutInput.text.text.contains("First item"))
        assertTrue(layoutFor("bold").layoutInput.text.text.contains("bold"))
    }
}
