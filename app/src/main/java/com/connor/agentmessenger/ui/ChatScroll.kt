package com.connor.agentmessenger.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

import com.connor.agentmessenger.data.FileMeta

/**
 * Pure scroll-decision logic for the chat thread list, extracted from the
 * composables so it can carry regression tests without a device.
 *
 * The screen keeps one boolean of state, `pinned`: is the user watching the
 * newest message (so arrivals should pull the list along), or reading
 * history (so arrivals must not yank the list)? The tracker turns events
 * into scroll actions and new pinned values:
 *
 *  - a send queued from this app (composer, voice transcript, notification
 *    reply) sets a pending force: the next applied layout scrolls to the
 *    bottom no matter where the user was. Sending always returns to the
 *    bottom.
 *  - new items applied: follow with an animation while pinned, do nothing
 *    while the user reads history; the first layout of a fresh screen opens
 *    at the bottom unless saved state says the user was mid-history.
 *  - a user scroll settling recomputes `pinned` from where the finger (or
 *    fling) ended: at/near the bottom re-pins, higher up unpins.
 *  - a viewport resize (keyboard, rotation, fold) re-pins to the bottom
 *    only while already pinned; an unpinned reader keeps their place.
 */
class ChatScrollTracker {

    private var forceScroll = false
    private var lastAppliedCount = 0

    /** The user queued a send from this app. */
    fun onSendQueued() {
        forceScroll = true
    }

    /** A user drag/fling settled. Returns the new pinned value. */
    fun onUserScrollSettled(atBottom: Boolean): ScrollStep =
        ScrollStep(ScrollAction.NONE, atBottom)

    /**
     * The message list (or its extras) changed and the layout now includes
     * at least [count] items. [pinned] is the value from BEFORE the change.
     */
    fun onItemsApplied(count: Int, pinned: Boolean): ScrollStep {
        val first = lastAppliedCount == 0 && count > 0
        val grew = count > lastAppliedCount
        lastAppliedCount = count
        return when {
            count <= 0 -> ScrollStep(ScrollAction.NONE, pinned) // cleared; next apply is a first
            forceScroll -> {
                // Sending overrides reading history (and a saved restore
                // position). Consumed even if this apply carried no growth
                // (a race between the epoch bump and the optimistic
                // bubble): the growth's own apply re-scrolls, pinned true.
                forceScroll = false
                ScrollStep(ScrollAction.INSTANT, true)
            }
            first && pinned -> ScrollStep(ScrollAction.INSTANT, true)
            first -> ScrollStep(ScrollAction.NONE, false) // restore a saved mid-history position
            grew && pinned -> ScrollStep(ScrollAction.ANIMATED, true)
            else -> ScrollStep(ScrollAction.NONE, pinned)
        }
    }

    /**
     * The typing indicator appeared. Call only when [onItemsApplied] for the
     * same change returned [ScrollAction.NONE], so a send never double-scrolls.
     */
    fun onTypingIndicator(sending: Boolean, pinned: Boolean): ScrollStep =
        if (sending && pinned) ScrollStep(ScrollAction.ANIMATED, true)
        else ScrollStep(ScrollAction.NONE, pinned)

    /** The viewport resized (keyboard, rotation, fold). */
    fun onViewportResized(atBottomNow: Boolean, pinned: Boolean): ScrollStep =
        if (pinned && !atBottomNow) ScrollStep(ScrollAction.INSTANT, true)
        else ScrollStep(ScrollAction.NONE, pinned)

    /** Test/restore hook: forget applied counts (a fresh screen). */
    fun resetForTest() {
        lastAppliedCount = 0
    }
}

/** What the scroll controller should do right now. */
enum class ScrollAction { NONE, INSTANT, ANIMATED }

/** A scroll action plus the pinned value the event produced. */
data class ScrollStep(val action: ScrollAction, val pinned: Boolean)

/**
 * Is the viewport at (or within one message of) the thread's bottom?
 *
 * The tolerance of one message is deliberate: messaging apps keep following
 * for a reader one item away, and the typing indicator sits below the last
 * message, so "exact bottom" is not a stable fact while it shows. A list
 * with nothing measured yet counts as at-bottom (a fresh screen is pinned).
 */
fun isChatListAtBottom(listState: LazyListState, messageCount: Int): Boolean {
    if (messageCount <= 0) return true
    val info = listState.layoutInfo
    if (info.totalItemsCount == 0) return true
    val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return true
    return lastVisible >= messageCount - 2
}

/**
 * Land the list at the true bottom of the thread: aligned to the END of the
 * last message even when that message is taller than the viewport (an
 * item-aligned scroll parks at its top and hides the newest content).
 * Overshoot clamps at the content end, so the nudge is safe.
 */
suspend fun LazyListState.snapToChatBottom(messageCount: Int, animated: Boolean) {
    if (messageCount <= 0) return
    val last = messageCount - 1
    if (animated) animateScrollToItem(last) else scrollToItem(last)
    // Wait for the layout that includes the target alignment, then measure
    // what still hangs below the fold.
    snapshotFlow { layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.first { it >= last }
    val info = layoutInfo
    val lastInfo = info.visibleItemsInfo.lastOrNull() ?: return
    if (lastInfo.index < last) return
    val belowFold = (lastInfo.offset + lastInfo.size).toFloat() - info.viewportEndOffset
    if (belowFold > 0f) {
        if (animated) animateScrollBy(belowFold) else scrollBy(belowFold)
    }
}

/** The file card's type line: probed MIME type first, filename guess fallback. */
internal fun fileCardType(name: String, meta: FileMeta?): String =
    meta?.mimeType?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() }
        ?: com.connor.agentmessenger.data.mimeForName(name)
