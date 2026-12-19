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
 * last message lands at its END, and a JSON attachment renders as a
 * visible file card.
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
    private var lastDownloadRequest: Pair<String, String>? = null

    private fun setContent(messagesState: MutableState<List<ChatMessage>> = messages) {
        rule.setContent {
            MaterialTheme {
                ChatThread(
                    messages = messagesState.value,
                    sending = sending.value,
                    error = null,
                    downloads = emptyMap(),
                    fileMeta = emptyMap(),
                    sendEpoch = sendEpoch.value,
                    onDownload = { url, name -> lastDownloadRequest = url to name },
                    onProbe = {},
                    onOpenSaved = {},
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
    fun jsonAttachmentRendersAsAVisibleFileCard() {
        val url =
            "https://files.example.com/fixtures/attach-0001.deadbeef00112233445566778899aabb.json"
        setContent()
        messages.value = messages.value + msg("r41", "assistant", "Attaching the file you asked for:\n\n$url")
        rule.waitForIdle()
        rule.onNodeWithText("Tap to download").assertIsDisplayed()
        rule.onNodeWithText("application/json", substring = true).assertIsDisplayed()
        rule.onNodeWithText("attach-0001", substring = true).assertIsDisplayed()
        // Tapping the card requests the download with the card's filename.
        rule.onAllNodesWithText("Tap to download")[0].performClick()
        rule.waitForIdle()
        val request = lastDownloadRequest
        checkNotNull(request) { "tap on the file card did not request a download" }
        check(request.first == url) { "wrong url requested: ${request.first}" }
        check(request.second.endsWith(".json")) { "wrong name requested: ${request.second}" }
    }

    @Test
    fun typingIndicatorShowsWhilePinned() {
        setContent()
        rule.runOnIdle { sending.value = true }
        rule.waitForIdle()
        rule.onNodeWithText("thinking…").assertIsDisplayed()
    }
}
