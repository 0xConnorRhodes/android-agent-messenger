package com.connor.agentmessenger.ui

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A tapped message link fires an ACTION_VIEW intent with that URL. */
@RunWith(RobolectricTestRunner::class)
class LinkIntentTest {

    @Test
    fun `bare URL intent is ACTION_VIEW with the URL`() {
        val url = "https://files.example.com/import/settings-import-261221.zip?key=abc"
        val intent = viewIntentFor(url)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(Uri.parse(url), intent.data)
    }

    @Test
    fun `markdown link target intent is ACTION_VIEW with the URL`() {
        val url = "https://example.com/some/page.html"
        val intent = viewIntentFor(url)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(url, intent.dataString)
    }
}
