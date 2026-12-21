package com.connor.agentmessenger.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The settings bundle: parse (format, app-id rejection, scalar
 * coercion) and apply through the same store save the settings
 * screen uses (the bearer token encrypted at rest, surviving a
 * rebuild).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SettingsImportTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun clearPrefs() {
        context.getSharedPreferences("agent_messenger_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    // A fixed offset cipher: round-trips without the Android Keystore,
    // and the stored form differs from any plaintext.
    private class ShiftCipher : SecretCipher {
        override fun encrypt(plain: String) =
            plain.map { it + 1 }.joinToString("")
        override fun decrypt(encoded: String) =
            encoded.map { it - 1 }.joinToString("")
    }

    private fun store() = SettingsStore(context, ShiftCipher())

    private fun bundle(fields: String, appId: String = SettingsImport.APP_ID) = """
        {"appId": "$appId", "formatVersion": 1, "fields": {$fields}}
    """.trimIndent()

    @Test
    fun parseValidBundle() {
        val parsed = SettingsImport.parse(
            bundle("\"Server URL\": \"https://api.example.com\", \"Bearer token\": \"tok-1\"")
        )
        assertEquals(SettingsImport.APP_ID, parsed.appId)
        assertEquals(1, parsed.formatVersion)
        assertEquals("https://api.example.com", parsed.fields["Server URL"])
        assertEquals("tok-1", parsed.fields["Bearer token"])
    }

    @Test
    fun wrongAppIsRejectedByName() {
        try {
            SettingsImport.parse(
                bundle("\"Server URL\": \"x\"", appId = "com.connor.notes")
            )
            fail("expected WrongAppException")
        } catch (e: WrongAppException) {
            assertEquals("com.connor.notes", e.bundleAppId)
            assertTrue(e.message!!.contains("com.connor.notes"))
        }
    }

    @Test
    fun malformedAndUnversionedFilesAreRefused() {
        for (text in listOf(
            "not json at all",
            "{\"fields\": {}}",
            "{\"appId\": \"${SettingsImport.APP_ID}\"}",
            "{\"appId\": \"${SettingsImport.APP_ID}\", \"formatVersion\": 2, \"fields\": {}}",
            "{\"appId\": \"${SettingsImport.APP_ID}\", \"formatVersion\": 1}",
            "{\"appId\": \"${SettingsImport.APP_ID}\", \"formatVersion\": 1, " +
                "\"fields\": {\"Bearer token\": {\"nested\": true}}}",
        )) {
            try {
                SettingsImport.parse(text)
                fail("expected InvalidBundleException for: $text")
            } catch (expected: InvalidBundleException) {
                // one of the six malformed shapes above
            } catch (wrong: WrongAppException) {
                fail("wrong-app rejection must not fire for: $text")
            }
        }
    }

    @Test
    fun applyWritesTheSameStoreTheSettingsScreenSaves() {
        val parsed = SettingsImport.parse(
            bundle(
                "\"Server URL\": \"https://api.example.com\"," +
                    "\"Bearer token\": \"tok-1\"," +
                    "\"futureField\": \"ignored\""
            )
        )
        val applied = SettingsImport.apply(parsed, store())
        assertEquals(listOf("Server URL", "Bearer token"), applied)
        val s = store()
        assertEquals("https://api.example.com", s.serverUrl.value)
        assertEquals("tok-1", s.token.value)
        assertTrue(s.configured)
    }

    @Test
    fun importedTokenSurvivesARebuild() {
        val parsed = SettingsImport.parse(bundle("\"Bearer token\": \"tok-1\""))
        SettingsImport.apply(parsed, store())
        assertEquals("tok-1", store().token.value)
    }

    @Test
    fun fieldSectionsCoverEveryKnownField() {
        assertEquals(
            setOf("Server URL", "Bearer token", "Agent name", "Theme"),
            SettingsImport.FIELD_SECTIONS.keys,
        )
        assertEquals(
            setOf("Server", "Appearance"),
            SettingsImport.FIELD_SECTIONS.values.toSet(),
        )
    }

    @Test
    fun importWritesAgentNameEndToEnd() {
        val parsed = SettingsImport.parse(
            bundle("\"Agent name\": \"Sidekick\"")
        )
        val applied = SettingsImport.apply(parsed, store())
        assertEquals(listOf("Agent name"), applied)
        // Read back through a fresh store over the same prefs: the
        // import wrote the field, it did not just parse it.
        val s = store()
        assertEquals("Sidekick", s.agentName.value)
        assertEquals("Sidekick", s.displayAgentName)
    }

    @Test
    fun clearingAgentNameRestoresDefault() {
        val s = store()
        s.setAgentName("Sidekick")
        assertEquals("Sidekick", s.displayAgentName)
        s.setAgentName("")
        assertEquals("Agent", s.displayAgentName)
        assertEquals("Agent", store().displayAgentName)
    }

    @Test
    fun importWritesThemeEndToEnd() {
        val parsed = SettingsImport.parse(
            bundle("\"Theme\": \"Dark\"")
        )
        val applied = SettingsImport.apply(parsed, store())
        assertEquals(listOf("Theme"), applied)
        assertEquals(ThemeMode.DARK, store().themeMode.value)
    }

    @Test
    fun importRejectsUnknownThemeValue() {
        val parsed = SettingsImport.parse(
            bundle("\"Theme\": \"Purple\"")
        )
        val applied = SettingsImport.apply(parsed, store())
        assertEquals(emptyList<String>(), applied)
        assertEquals(ThemeMode.SYSTEM, store().themeMode.value)
    }
}
