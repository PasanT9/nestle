package app.nestle.home.data

/**
 * Everything the app can ask of the plugs. UI and ViewModel code depend only on this,
 * so another transport (such as local LAN control) can be added as a new implementation.
 * Failures are thrown as [ControllerException] with a message fit to show on screen.
 */
interface DeviceController {
    suspend fun devices(forceRefresh: Boolean): DeviceSnapshot
    /** Returns the state of the plug after the command. */
    suspend fun setPower(id: String, on: Boolean): Device
    suspend fun setAll(on: Boolean): List<PowerResult>
    suspend fun usage(): ApiUsage
    suspend fun diagnostics(): Diagnostics
    suspend fun vacuum(): Vacuum
    /** Returns the state of the vacuum after the action. */
    /** [rooms] limits a new clean to those rooms, in that order; empty means the whole home. */
    suspend fun vacuumAction(action: VacuumAction, rooms: List<Int> = emptyList()): Vacuum
}

class ControllerException(message: String, cause: Throwable? = null) : Exception(message, cause)
