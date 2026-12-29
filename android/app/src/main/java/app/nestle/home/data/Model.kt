package app.nestle.home.data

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
