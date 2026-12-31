package app.nestle.home.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Device(
    val id: String,
    val name: String,
    val online: Boolean,
    val on: Boolean,
    /** Current draw in watts, or null when the plug does not report it. */
    val powerWatts: Double? = null,
)

@Serializable
data class DeviceSnapshot(
    val devices: List<Device>,
    /** Epoch milliseconds at which these states were read. */
    val updatedAt: Long,
    /** Set when the states could not be refreshed and may be out of date. */
    val warning: String? = null,
)

@Serializable
data class PowerResult(val id: String, val ok: Boolean, val error: String? = null)

@Serializable
data class ApiUsage(val month: String, val calls: Int, val quota: Int) {
    val percent: Int get() = if (quota > 0) (calls * 100L / quota).toInt() else 0
    val nearQuota: Boolean get() = quota > 0 && calls * 100L >= quota * 80L
}

@Serializable
data class Diagnostics(val ok: Boolean, val message: String, val lastSuccessAt: Long = 0)

/** The robot vacuum as the backend reports it. */
@Serializable
data class Vacuum(
    /** False when no vacuum is set up, so the app shows none. */
    val configured: Boolean,
    val reachable: Boolean = false,
    /** cleaning, paused, returning, docked, idle, busy or error. */
    val state: String = "",
    val battery: Int? = null,
    /** Why it can't be reached. */
    val error: String? = null,
    /** Rooms on the vacuum's saved map. */
    val rooms: List<VacuumRoom> = emptyList(),
)

@Serializable
data class VacuumRoom(val id: Int, val name: String)

@Serializable
enum class VacuumAction {
    @SerialName("start") Start,
    @SerialName("pause") Pause,
    @SerialName("dock") Dock,
}
