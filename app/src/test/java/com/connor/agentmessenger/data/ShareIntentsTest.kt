package com.connor.agentmessenger.data

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ShareIntentsTest {

    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver

    @Test
    fun sendWithTextExtractsDraftText() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://example.com/some/link")
        }
        val content = ShareIntents.extract(intent, resolver)
        assertNotNull(content)
        assertEquals("https://example.com/some/link", content!!.text)
        assertTrue(content.files.isEmpty())
    }

    @Test
    fun sendWithStreamExtractsFileRef() {
        val uri = Uri.parse("content://com.example.files/last_crash.json")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
        }
        val content = ShareIntents.extract(intent, resolver)
        assertNotNull(content)
        assertEquals(1, content!!.files.size)
        assertEquals(uri, content.files[0].uri)
        // No provider behind the fake URI: the name falls back to the
        // URI's last path segment and the MIME type to the intent's.
        assertEquals("last_crash.json", content.files[0].name)
        assertEquals("application/json", content.files[0].mimeType)
    }

    @Test
    fun sendMultipleExtractsEveryFile() {
        val a = Uri.parse("content://com.example.files/a.txt")
        val b = Uri.parse("content://com.example.files/b.json")
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(a, b))
        }
        val content = ShareIntents.extract(intent, resolver)
        assertNotNull(content)
        assertEquals(listOf(a, b), content!!.files.map { it.uri })
    }

    @Test
    fun nonShareIntentExtractsNothing() {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("content://com.example.files/last_crash.json")
        }
        assertNull(ShareIntents.extract(intent, resolver))
    }

    @Test
    fun emptyShareExtractsNothing() {
        assertNull(ShareIntents.extract(Intent(Intent.ACTION_SEND), resolver))
    }

    @Test
    fun sanitizeKeepsPlainNamesAndFlattensPaths() {
        assertEquals("last_crash.json", ShareIntents.sanitizeFileName("last_crash.json"))
        assertEquals("a_b_c.txt", ShareIntents.sanitizeFileName("a/b c.txt"))
        assertEquals("attachment", ShareIntents.sanitizeFileName("..."))
    }

    @Test
    fun formatSizeScales() {
        assertEquals("512 B", ShareIntents.formatSize(512))
        assertEquals("1.5 KB", ShareIntents.formatSize(1536))
        assertEquals("2.0 MB", ShareIntents.formatSize(2 * 1024 * 1024))
    }
}
