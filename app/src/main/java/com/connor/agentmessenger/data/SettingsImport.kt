package com.connor.agentmessenger.data

import org.json.JSONObject

/**
 * Settings import: a settings bundle is a small JSON file with this
 * app's server values, so first setup is one file open and one
 * approval tap instead of typing each value by hand. The file lives
 * in the synced settings folder and carries only the values the
 * settings screen itself stores.
 *
 * Format (generic across apps, version 1):
 *
 *     {
 *       "appId": "com.connor.agentmessenger",
 *       "formatVersion": 1,
 *       "fields": { "Server URL": "https://…", "Bearer token": "…" }
 *     }
 *
 * A bundle for another app is rejected outright: importing the wrong
 * app's file would silently write nonsense into the server settings.
 */
data class ImportBundle(
    val appId: String,
    val formatVersion: Int,
    val fields: Map<String, String>,
)

/** The file exists but is not a readable settings bundle. */
class InvalidBundleException(message: String) : Exception(message)

/** The bundle parses but belongs to a different app. */
class WrongAppException(val bundleAppId: String) : Exception(
    "This settings file is for $bundleAppId, not for this app."
)

object SettingsImport {

    const val FORMAT_VERSION = 1
    const val APP_ID = "com.connor.agentmessenger"

    /** The settings-screen fields this app consumes. */
    val FIELD_SECTIONS: Map<String, String> = mapOf(
        "Server URL" to "Server",
        "Bearer token" to "Server",
        "Agent name" to "Appearance",
        "Theme" to "Appearance",
    )

    /** Parses and validates bundle text. Throws [WrongAppException]
     *  for another app's bundle, [InvalidBundleException] for
     *  anything that is not a version-1 bundle at all. */
    fun parse(text: String): ImportBundle {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw InvalidBundleException("Not a settings file: $e")
        }
        val appId = root.optString("appId", "")
        if (appId.isEmpty()) {
            throw InvalidBundleException("The settings file has no appId.")
        }
        if (appId != APP_ID) throw WrongAppException(appId)
        val version = root.optInt("formatVersion", -1)
        if (version != FORMAT_VERSION) {
            throw InvalidBundleException(
                "Unsupported settings format version: $version"
            )
        }
        val fieldsJson = root.optJSONObject("fields")
            ?: throw InvalidBundleException("The settings file has no fields object.")
        val fields = LinkedHashMap<String, String>()
        for (key in fieldsJson.keys()) {
            when (val value = fieldsJson.get(key)) {
                is String -> fields[key] = value
                is Boolean -> fields[key] = value.toString()
                is Int -> fields[key] = value.toString()
                is Long -> fields[key] = value.toString()
                is Double -> fields[key] = value.toString()
                else -> throw InvalidBundleException(
                    "Field \"$key\" is not a simple value."
                )
            }
        }
        return ImportBundle(appId, version, fields)
    }

    /** Writes the bundle's known fields through the same store save
     *  the settings screen uses (the token lands Keystore-encrypted
     *  through it), and returns the applied field names. Unknown
     *  fields are skipped. The token never passes through any visible
     *  state: the section UI shows field names only. */
    fun apply(bundle: ImportBundle, store: SettingsStore): List<String> {
        val applied = mutableListOf<String>()
        var serverUrl = store.serverUrl.value
        var token: String? = null
        var serverTouched = false
        var agentName: String? = null
        var themeMode: ThemeMode? = null
        for ((name, value) in bundle.fields) {
            when (name) {
                "Server URL" -> { serverUrl = value.trim(); serverTouched = true; applied.add(name) }
                "Bearer token" -> { token = value; serverTouched = true; applied.add(name) }
                "Agent name" -> { agentName = value; applied.add(name) }
                "Theme" -> {
                    val parsed = ThemeMode.fromBundleValue(value)
                    if (parsed != null) { themeMode = parsed; applied.add(name) }
                }
                else -> continue
            }
        }
        if (serverTouched) {
            // save keeps the stored token when the field arrives blank,
            // so a URL-only import does not lose the secret.
            store.save(serverUrl, token ?: "")
        }
        // Appearance fields write through the same setters the settings
        // screen uses, so the running app picks them up with no relaunch.
        agentName?.let { store.setAgentName(it) }
        themeMode?.let { store.setThemeMode(it) }
        return applied
    }
}

/** One post-import probe outcome, shown verbatim. */
data class ImportSectionResult(
    val section: String,
    val ok: Boolean,
    val detail: String,
)
