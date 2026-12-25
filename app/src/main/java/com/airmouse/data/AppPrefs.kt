package com.airmouse.data

import android.content.Context
import android.os.Build
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class SavedHost(
    val serverId: String,
    val serverName: String,
    val host: String,
    val tcpPort: Int,
    val udpPort: Int,
    val authSecretBase64: String
)

@Serializable
data class CustomWidget(
    val id: String = UUID.randomUUID().toString(),
    val kind: String, // "button", "command", "key_combo", "trackpad_mini"
    val label: String,
    val actionValue: String, // command name, key name, or combo like "ctrl+shift+s"
    val xFraction: Float = 0.1f,
    val yFraction: Float = 0.1f,
    val widthFraction: Float = 0.28f,
    val heightFraction: Float = 0.12f
)

@Serializable
data class PinnedDeskApp(
    val id: String,
    val name: String,
    val colorIndex: Int = 0
)

@Serializable
data class AppSettings(
    val trackpadSensitivity: Float = 1.6f,
    val airMouseSensitivity: Float = 1.5f,
    val airMouseSmoothing: Float = 0.35f,
    val scrollSensitivity: Float = 1.0f,
    val invertScroll: Boolean = false,
    val hapticFeedback: Boolean = true,
    val themeMode: String = "system", // system, light, dark
    val colorPreset: String = "dynamic", // dynamic, blue, green, coral, purple, slate
    val amoledDark: Boolean = false,
    val appIcon: String = "classic" // classic, obsidian, forest, coral, iris, frost
)

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("airmouse_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val deviceId: String
        get() {
            val existing = prefs.getString("device_id", null)
            if (existing != null) return existing
            val id = UUID.randomUUID().toString()
            prefs.edit().putString("device_id", id).apply()
            return id
        }

    val deviceName: String
        get() = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    fun loadHosts(): List<SavedHost> {
        val raw = prefs.getString("saved_hosts", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SavedHost>>(raw) }.getOrDefault(emptyList())
    }

    fun saveHost(host: SavedHost) {
        val current = loadHosts().filterNot { it.serverId == host.serverId }.toMutableList()
        current.add(0, host)
        prefs.edit().putString("saved_hosts", json.encodeToString(current)).apply()
    }

    fun removeHost(serverId: String) {
        val current = loadHosts().filterNot { it.serverId == serverId }
        prefs.edit().putString("saved_hosts", json.encodeToString(current)).apply()
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString("settings", null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().putString("settings", json.encodeToString(settings)).apply()
    }

    fun loadCustomWidgets(): List<CustomWidget> {
        val raw = prefs.getString("custom_widgets", null) ?: return defaultWidgets()
        return runCatching { json.decodeFromString<List<CustomWidget>>(raw) }.getOrDefault(defaultWidgets())
    }

    fun saveCustomWidgets(widgets: List<CustomWidget>) {
        prefs.edit().putString("custom_widgets", json.encodeToString(widgets)).apply()
    }

    fun loadPinnedDeskApps(): List<PinnedDeskApp> {
        val raw = prefs.getString("pinned_desk_apps", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PinnedDeskApp>>(raw) }.getOrDefault(emptyList())
    }

    fun savePinnedDeskApps(apps: List<PinnedDeskApp>) {
        prefs.edit().putString("pinned_desk_apps", json.encodeToString(apps)).apply()
    }

    private fun defaultWidgets(): List<CustomWidget> = listOf(
        CustomWidget(kind = "command", label = "Play / Pause", actionValue = "play_pause", xFraction = 0.05f, yFraction = 0.06f, widthFraction = 0.42f, heightFraction = 0.14f),
        CustomWidget(kind = "command", label = "Mute", actionValue = "mute", xFraction = 0.53f, yFraction = 0.06f, widthFraction = 0.42f, heightFraction = 0.14f),
        CustomWidget(kind = "key_combo", label = "Copy", actionValue = "ctrl+c", xFraction = 0.05f, yFraction = 0.25f, widthFraction = 0.42f, heightFraction = 0.14f),
        CustomWidget(kind = "key_combo", label = "Paste", actionValue = "ctrl+v", xFraction = 0.53f, yFraction = 0.25f, widthFraction = 0.42f, heightFraction = 0.14f),
        CustomWidget(kind = "key_combo", label = "Undo", actionValue = "ctrl+z", xFraction = 0.05f, yFraction = 0.44f, widthFraction = 0.42f, heightFraction = 0.14f),
        CustomWidget(kind = "key_combo", label = "Alt+Tab", actionValue = "alt+tab", xFraction = 0.53f, yFraction = 0.44f, widthFraction = 0.42f, heightFraction = 0.14f)
    )
}
