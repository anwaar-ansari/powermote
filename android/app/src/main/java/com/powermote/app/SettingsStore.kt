package com.powermote.app

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** Saves the PC connection, preferences and last known custom buttons/scenes on the phone. */
class SettingsStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("powermote_settings", Context.MODE_PRIVATE)

    val isConfigured: Boolean
        get() = load().isValid

    fun load(): PcTarget = PcTarget(
        host = prefs.getString(KEY_HOST, "").orEmpty().trim(),
        port = prefs.getInt(KEY_PORT, DEFAULT_PORT),
        token = prefs.getString(KEY_TOKEN, "").orEmpty().trim(),
        mac = prefs.getString(KEY_MAC, null)?.takeIf { it.isNotBlank() },
        https = prefs.getBoolean(KEY_HTTPS, false),
        basePath = prefs.getString(KEY_PATH, "").orEmpty().trim(),
    )

    fun save(target: PcTarget) {
        prefs.edit {
            putString(KEY_HOST, target.host)
            putInt(KEY_PORT, target.port)
            putString(KEY_TOKEN, target.token)
            putBoolean(KEY_HTTPS, target.https)
            putString(KEY_PATH, target.basePath)
            if (target.mac.isNullOrBlank()) remove(KEY_MAC) else putString(KEY_MAC, target.mac)
        }
    }

    /** When false, tapping Sleep sends it without the confirmation dialog. */
    var confirmSleep: Boolean
        get() = prefs.getBoolean(KEY_CONFIRM_SLEEP, true)
        set(value) = prefs.edit { putBoolean(KEY_CONFIRM_SLEEP, value) }

    /** Theme setting: System / Light / Dark / Pure black. */
    var themeMode: ThemeMode
        get() = ThemeMode.entries.firstOrNull { it.storage == prefs.getString(KEY_THEME, null) } ?: ThemeMode.Dark
        set(value) = prefs.edit { putString(KEY_THEME, value.storage) }

    /** True once the 3-step first-run onboarding was finished or skipped. */
    var onboardingSeen: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_SEEN, false)
        set(value) = prefs.edit { putBoolean(KEY_ONBOARDING_SEEN, value) }

    /** Last status line pushed to the home-screen widgets. */
    var widgetStatus: String
        get() = prefs.getString(KEY_WIDGET_STATUS, null)?.takeIf { it.isNotBlank() } ?: "PowerMote"
        set(value) = prefs.edit { putString(KEY_WIDGET_STATUS, value.take(80)) }

    fun loadCustomActions(): List<String> {
        val raw = prefs.getString(KEY_CUSTOM_ACTIONS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCustomActions(names: List<String>) {
        prefs.edit { putString(KEY_CUSTOM_ACTIONS, JSONArray(names.take(24)).toString()) }
    }

    fun loadScenes(): List<PcScene> {
        val raw = prefs.getString(KEY_SCENES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    val label = item.optString("label")
                    val stepsArray = item.optJSONArray("steps") ?: continue
                    val steps = (0 until stepsArray.length()).mapNotNull { i ->
                        stepsArray.optString(i).takeIf { it.isNotBlank() }
                    }
                    if (id.isNotBlank() && label.isNotBlank() && steps.isNotEmpty()) add(PcScene(id, label, steps))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveScenes(scenes: List<PcScene>) {
        val array = JSONArray()
        for (scene in scenes.take(12)) {
            array.put(
                JSONObject()
                    .put("id", scene.id)
                    .put("label", scene.label)
                    .put("steps", JSONArray(scene.steps.take(10))),
            )
        }
        prefs.edit { putString(KEY_SCENES, array.toString()) }
    }

    companion object {
        const val DEFAULT_PORT = 8765
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_TOKEN = "token"
        private const val KEY_MAC = "mac"
        private const val KEY_HTTPS = "https"
        private const val KEY_PATH = "base_path"
        private const val KEY_CONFIRM_SLEEP = "confirm_sleep"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_ONBOARDING_SEEN = "onboarding_seen"
        private const val KEY_WIDGET_STATUS = "widget_status"
        private const val KEY_CUSTOM_ACTIONS = "custom_actions"
        private const val KEY_SCENES = "scenes"
    }
}
