package app.nestle.home.data

import android.content.Context
import kotlinx.serialization.json.Json

class PrefsSettingsStore(context: Context) : SettingsStore {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): AppSettings = prefs.getString("settings", null)
        ?.let { runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull() }
        ?: AppSettings()

    override fun save(settings: AppSettings) {
        prefs.edit().putString("settings", json.encodeToString(settings)).apply()
    }
}
