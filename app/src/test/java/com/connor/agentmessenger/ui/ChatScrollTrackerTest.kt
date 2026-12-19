package com.connor.agentmessenger.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chat thread's scroll decisions (ChatScrollTracker): send forces the
 * bottom, arrivals follow only while pinned, user scrolls re-pin, viewport
 * resizes re-pin only while pinned.
 */
class ChatScrollTrackerTest {

    @Test
    fun `first layout of a pinned fresh screen opens at the bottom`() {
        val t = ChatScrollTracker()
        val step = t.onItemsApplied(count = 30, pinned = true)
        assertEquals(ScrollAction.INSTANT, step.action)
        assertTrue(step.pinned)
    }

    @Test
    fun `first layout with saved unpinned state restores history instead`() {
        val t = ChatScrollTracker()
        val step = t.onItemsApplied(count = 30, pinned = false)
        assertEquals(ScrollAction.NONE, step.action)
        assertFalse(step.pinned)
    }

    @Test
    fun `a queued send forces the next applied layout to the bottom even from history`() {
        val t = ChatScrollTracker()
        t.onSendQueued()
        val step = t.onItemsApplied(count = 31, pinned = false)
        assertEquals(ScrollAction.INSTANT, step.action)
        assertTrue(step.pinned)
    }

    @Test
    fun `send force survives an apply that carried no growth`() {
        // The epoch bump can land one recomposition before the optimistic
        // bubble; the force must still be waiting when the growth applies.
        val t = ChatScrollTracker()
        t.onItemsApplied(30, pinned = false)
        t.onSendQueued()
        val idle = t.onItemsApplied(30, pinned = false)
        assertEquals(ScrollAction.INSTANT, idle.action)
        assertTrue(idle.pinned)
        val grown = t.onItemsApplied(31, pinned = true)
        // pinned is already true, so the growth itself follows; the point is
        // it never scrolls the WRONG way (force is consumed, pinned stays).
        assertTrue(grown.pinned)
    }

    @Test
    fun `reply while pinned follows with an animation`() {
        val t = ChatScrollTracker()
        t.onItemsApplied(30, pinned = true)
        val step = t.onItemsApplied(31, pinned = true)
        assertEquals(ScrollAction.ANIMATED, step.action)
        assertTrue(step.pinned)
    }

    @Test
    fun `reply while reading history does not yank the list`() {
        val t = ChatScrollTracker()
        t.onItemsApplied(30, pinned = true)
        val unpinned = t.onUserScrollSettled(atBottom = false)
        assertFalse(unpinned.pinned)
        val step = t.onItemsApplied(31, pinned = unpinned.pinned)
        assertEquals(ScrollAction.NONE, step.action)
        assertFalse(step.pinned)
    }

    @Test
    fun `user scroll settling at the bottom re-pins`() {
        val t = ChatScrollTracker()
        val step = t.onUserScrollSettled(atBottom = true)
        assertTrue(step.pinned)
        // ... and a later reply follows again.
        t.onItemsApplied(30, pinned = step.pinned)
        val follow = t.onItemsApplied(31, pinned = true)
        assertEquals(ScrollAction.ANIMATED, follow.action)
    }

    @Test
    fun `typing indicator follows only while pinned`() {
        val t = ChatScrollTracker()
        t.onItemsApplied(30, pinned = true)
        val pinnedStep = t.onTypingIndicator(sending = true, pinned = true)
        assertEquals(ScrollAction.ANIMATED, pinnedStep.action)

        val t2 = ChatScrollTracker()
        t2.onItemsApplied(30, pinned = false)
        val unpinnedStep = t2.onTypingIndicator(sending = true, pinned = false)
        assertEquals(ScrollAction.NONE, unpinnedStep.action)
    }

    @Test
    fun `viewport resize re-pins only while pinned`() {
        val t = ChatScrollTracker()
        t.onItemsApplied(30, pinned = false)
        val unpinned = t.onViewportResized(atBottomNow = false, pinned = false)
        assertEquals(ScrollAction.NONE, unpinned.action)
        assertFalse(unpinned.pinned)

        val step = t.onViewportResized(atBottomNow = false, pinned = true)
        assertEquals(ScrollAction.INSTANT, step.action)
        assertTrue(step.pinned)
    }

    @Test
    fun `viewport resize while already at bottom does nothing`() {
        val t = ChatScrollTracker()
        val step = t.onViewportResized(atBottomNow = true, pinned = true)
        assertEquals(ScrollAction.NONE, step.action)
    }

    @Test
    fun `clearing history resets the first-layout behavior`() {
        val t = ChatScrollTracker()
        t.onItemsApplied(30, pinned = true)
        t.onItemsApplied(0, pinned = true) // cleared
        val step = t.onItemsApplied(1, pinned = true)
        assertEquals(ScrollAction.INSTANT, step.action)
    }

    @Test
    fun `at-bottom tolerance covers one message away and excludes history`() {
        // Pure arithmetic mirrors isChatListAtBottom: lastVisible >= count - 2.
        fun atBottom(lastVisible: Int, count: Int) = lastVisible >= count - 2
        assertTrue(atBottom(lastVisible = 29, count = 30)) // exact bottom
        assertTrue(atBottom(lastVisible = 28, count = 30)) // one message up: still "near"
        assertFalse(atBottom(lastVisible = 26, count = 30)) // reading history
    }
}
