package com.connor.agentmessenger.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The server connection, entered once in Settings and persisted across
 * updates. Nothing is baked into any build variant: the server URL lives in
 * plain SharedPreferences (not secret), the bearer token Keystore-encrypted
 * (same pattern as the movie player's sync password).
 */
enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    /** Whether the app renders dark under this choice. */
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        /** Parses a settings-bundle theme value; null when unrecognized. */
        fun fromBundleValue(value: String): ThemeMode? = when (value.trim().lowercase()) {
            "system", "follow system" -> SYSTEM
            "light" -> LIGHT
            "dark" -> DARK
            else -> null
        }

    }

    /** The settings-bundle spelling of this choice. */
    fun toBundleValue(): String = when (this) {
        SYSTEM -> "Follow system"
        LIGHT -> "Light"
        DARK -> "Dark"
    }
}

class SettingsStore(context: Context, private val cipher: SecretCipher = KeystoreCipher()) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _serverUrl = MutableStateFlow(loadServerUrl())
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _token = MutableStateFlow(loadToken())
    val token: StateFlow<String> = _token.asStateFlow()

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _agentName = MutableStateFlow(loadAgentName())
    /** The stored agent name, exactly as entered (blank means default). */
    val agentName: StateFlow<String> = _agentName.asStateFlow()

    /** What the header shows: the custom name, or the default when blank. */
    val displayAgentName: String
        get() = _agentName.value.trim().ifBlank { DEFAULT_AGENT_NAME }

    val configured: Boolean
        get() = _serverUrl.value.isNotBlank() && _token.value.isNotBlank()

    /** Base URL without a trailing slash, ready to append /api/... paths. */
    val baseUrl: String
        get() = _serverUrl.value.trim().trimEnd('/')

    fun save(serverUrl: String, token: String) {
        val url = serverUrl.trim().trimEnd('/')
        // A blank token field means "keep the stored one" (URL-only edits).
        val toStore = token.ifBlank { _token.value }
        prefs.edit {
            putString(KEY_SERVER_URL, url)
            putString(KEY_TOKEN, if (toStore.isBlank()) "" else cipher.encrypt(toStore))
        }
        _serverUrl.value = url
        _token.value = toStore
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
        _themeMode.value = mode
    }

    fun setAgentName(name: String) {
        prefs.edit { putString(KEY_AGENT_NAME, name) }
        _agentName.value = name
    }

    private fun loadThemeMode(): ThemeMode =
        runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, null).orEmpty())
        }.getOrDefault(ThemeMode.SYSTEM)

    private fun loadAgentName(): String =
        prefs.getString(KEY_AGENT_NAME, null).orEmpty()

    private fun loadServerUrl(): String =
        prefs.getString(KEY_SERVER_URL, null).orEmpty()

    private fun loadToken(): String =
        prefs.getString(KEY_TOKEN, null)
            ?.takeIf { it.isNotBlank() }
            ?.let {
                runCatching { cipher.decrypt(it) }.getOrNull().orEmpty()
            }
            .orEmpty()

    private companion object {
        const val DEFAULT_AGENT_NAME = "Agent"
        const val PREFS = "agent_messenger_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_AGENT_NAME = "agent_name"
        const val KEY_SERVER_URL = "server_url"
        const val KEY_TOKEN = "bearer_token_enc"
    }
}
