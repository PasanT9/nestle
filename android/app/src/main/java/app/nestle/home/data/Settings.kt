package app.nestle.home.data

import kotlinx.serialization.Serializable

enum class ThemeChoice { System, Light, Dark }

enum class PlugIcon { Plug, Lamp, Fan, Tv, Kettle, Heater, WaterHeater, Coffee, Computer }

/** Local names, rooms and icons. They never leave the tablet. */
@Serializable
data class Customization(val name: String = "", val room: String = "", val icon: PlugIcon = PlugIcon.Plug)

@Serializable
data class AppSettings(
    val demoMode: Boolean = true,
    val backendUrl: String = "",
    val theme: ThemeChoice = ThemeChoice.System,
    /** Minutes without a touch before the screen may sleep. 0 keeps it on. */
    val keepScreenOnMinutes: Int = 0,
    val customizations: Map<String, Customization> = emptyMap(),
    val rooms: List<String> = emptyList(),
)

interface SettingsStore {
    fun load(): AppSettings
    fun save(settings: AppSettings)
}
