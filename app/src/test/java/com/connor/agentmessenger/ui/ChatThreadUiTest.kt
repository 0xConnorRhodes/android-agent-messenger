package com.connor.agentmessenger.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.connor.agentmessenger.data.ChatMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The chat thread's scroll behavior, rendered and driven under Robolectric:
 * open at the bottom, follow arrivals while pinned, never yank a reader of
 * history (chip instead), sending always returns to the bottom, a very long
 * last message lands at its END, a URL in a reply renders as a tappable
 * browser link (never a file card), and a code block copies raw.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ChatThreadUiTest {

    @get:Rule val rule = createComposeRule()

    private fun msg(id: String, role: String, text: String) =
        ChatMessage(id = id, role = role, text = text, ts = 0L)

    private fun history(n: Int) = (1..n).map { msg("m$it", "user", "message $it") }

    private val messages = mutableStateOf(history(40))
    private val sending = mutableStateOf(false)
    private val sendEpoch = mutableStateOf(0L)

    private fun setContent(messagesState: MutableState<List<ChatMessage>> = messages) {
        rule.setContent {
            MaterialTheme {
                ChatThread(
                    messages = messagesState.value,
                    sending = sending.value,
                    error = null,
                    sendEpoch = sendEpoch.value,
                )
            }
        }
        rule.waitForIdle()
    }

    private fun scrollListToTop() {
        // Real touch drags (programmatic scrolls deliberately never unpin):
        // the finger moves downward, walking the list toward older messages.
        repeat(10) {
            rule.onNodeWithTag("chatList").performTouchInput {
                down(center)
                moveBy(Offset(0f, height * 0.8f), delayMillis = 40)
                up()
            }
            rule.waitForIdle()
        }
    }

    @Test
    fun opensAtTheNewestMessage() {
        setContent()
        rule.onNodeWithText("message 40").assertIsDisplayed()
    }

    @Test
    fun replyWhilePinnedFollowsToTheBottom() {
        setContent()
        messages.value = messages.value + msg("r41", "assistant", "reply 41 here")
        rule.waitForIdle()
        rule.onNodeWithText("reply 41 here").assertIsDisplayed()
    }

    @Test
    fun replyWhileReadingHistoryDoesNotYankAndShowsTheChip() {
        setContent()
        scrollListToTop()
        rule.onNodeWithText("message 1").assertIsDisplayed()
        messages.value = messages.value + msg("r41", "assistant", "reply 41 here")
        rule.waitForIdle()
        // The reader keeps their place; the new reply is NOT pulled in.
        rule.onNodeWithText("message 1").assertIsDisplayed()
        rule.onAllNodesWithText("reply 41 here").assertCountEquals(0)
        // ... and the Latest chip offers the way back.
        rule.onNodeWithText("Latest").assertIsDisplayed()
    }

    @Test
    fun chipTapReturnsToTheNewestMessage() {
        setContent()
        scrollListToTop()
        messages.value = messages.value + msg("r41", "assistant", "reply 41 here")
        rule.waitForIdle()
        rule.onNodeWithText("Latest").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("reply 41 here").assertIsDisplayed()
    }

    @Test
    fun sendingAlwaysReturnsToTheBottomEvenFromHistory() {
        setContent()
        scrollListToTop()
        rule.onNodeWithText("message 1").assertIsDisplayed()
        // A queued send (voice dictation, composer, notification reply —
        // anything that bumps the epoch) overrides the reading position.
        rule.runOnIdle {
            sendEpoch.value += 1
            messages.value = messages.value + msg("m41", "user", "message 41 sent")
        }
        rule.waitForIdle()
        rule.onNodeWithText("message 41 sent").assertIsDisplayed()
    }

    @Test
    fun veryLongLastMessageLandsAtItsEnd() {
        val tail = (1..300).joinToString("\n") { "line $it" } + "\nTHE-END-MARKER"
        setContent()
        messages.value = messages.value + msg("r41", "assistant", tail)
        rule.waitForIdle()
        // An item-aligned scroll would park at the TOP of this message and
        // hide everything below the fold; the thread must land at its end.
        rule.onNodeWithText("THE-END-MARKER", substring = true).assertIsDisplayed()
    }

    @Test
    fun zipUrlRendersAsVisibleLinkNotFileCard() {
        val url =
            "https://files.example.com/import/settings-import-261221.zip?key=abc"
        setContent()
        messages.value = messages.value + msg("r41", "assistant", url)
        rule.waitForIdle()
        // No file card and no in-app download offer: the URL itself is the link.
        rule.onAllNodesWithText("Tap to download").assertCountEquals(0)
        val node = rule.onNodeWithText(url, substring = true)
        node.assertIsDisplayed()
        // The rendered text carries the URL as a link annotation (the tap
        // target the Markdown renderer opens through the UriHandler). The
        // library's tap gesture itself does not fire under Robolectric
        // (verified with a bare Markdown probe: no intent, no toast), so
        // the tap-to-browser behavior is verified on the AVD instead; the
        // intent it fires is covered by LinkIntentTest.
        val texts = node.fetchSemanticsNode().config[
            androidx.compose.ui.semantics.SemanticsProperties.Text]
        val anns = texts.flatMap { t ->
            t.getStringAnnotations(0, t.text.length).map { it.item }
        }
        check(url in anns) { "no link annotation for $url in $anns" }
    }

    @Test
    fun longPressOnMessageCopiesTheRawText() {
        val raw = "S2 page: https://files.example.com/import/x.zip?key=abc and more"
        setContent()
        messages.value = messages.value + msg("r41", "assistant", raw)
        rule.waitForIdle()
        rule.onNodeWithText("S2 page", substring = true).performTouchInput { longClick() }
        rule.waitForIdle()
        val clipboard = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.content.Context>()
            .getSystemService(android.content.ClipboardManager::class.java)
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        check(copied == raw) { "clipboard holds $copied, expected the raw message" }
    }

    @Test
    fun codeBlockCopyCopiesTheRawCode() {
        val raw = "val url = \"https://x.com/a.zip\"\nprintln(url)"
        setContent()
        messages.value = messages.value + msg("r41", "assistant", "Example:\n\n```kotlin\n$raw\n```")
        rule.waitForIdle()
        rule.onNodeWithText("val url", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Copy").performClick()
        rule.waitForIdle()
        val clipboard = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.content.Context>()
            .getSystemService(android.content.ClipboardManager::class.java)
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        check(copied == raw) { "clipboard holds $copied, expected the raw code" }
    }

    @Test
    fun typingIndicatorShowsWhilePinned() {
        setContent()
        rule.runOnIdle { sending.value = true }
        rule.waitForIdle()
        rule.onNodeWithText("thinking…").assertIsDisplayed()
    }
}
