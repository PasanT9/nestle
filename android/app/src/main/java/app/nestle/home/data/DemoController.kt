package app.nestle.home.data

import java.time.Instant
import java.time.ZoneOffset

/** Three simulated plugs and a vacuum, so the app can be tried without a Tuya account or backend. */
class DemoController(private val now: () -> Long = System::currentTimeMillis) : DeviceController {
    private val draw = mapOf("demo-1" to 8.6, "demo-2" to 42.0, "demo-3" to 1180.0)
    private var plugs = listOf(
        plug("demo-1", "Smart Plug 1", on = true),
        plug("demo-2", "Smart Plug 2", on = false),
        plug("demo-3", "Smart Plug 3", on = false),
    )
    private var calls = 0
    private var vacuum = Vacuum(
        configured = true, reachable = true, state = "docked", battery = 100,
        rooms = listOf(VacuumRoom(1, "Living room"), VacuumRoom(2, "Kitchen"), VacuumRoom(3, "Bedroom")),
    )

    private fun plug(id: String, name: String, on: Boolean) =
        Device(id, name, online = true, on = on, powerWatts = if (on) draw[id] else 0.0)

    override suspend fun devices(forceRefresh: Boolean): DeviceSnapshot {
        calls++
        return DeviceSnapshot(plugs, now())
    }

    override suspend fun setPower(id: String, on: Boolean): Device {
        calls++
        val updated = plugs.firstOrNull { it.id == id }?.copy(on = on, powerWatts = if (on) draw[id] else 0.0)
            ?: throw ControllerException("That plug no longer exists.")
        plugs = plugs.map { if (it.id == id) updated else it }
        return updated
    }

    override suspend fun setAll(on: Boolean): List<PowerResult> =
        plugs.map { setPower(it.id, on); PowerResult(it.id, ok = true) }

    override suspend fun usage(): ApiUsage {
        val month = Instant.ofEpochMilli(now()).atOffset(ZoneOffset.UTC).toString().take(7)
        return ApiUsage(month, calls, quota = 26_000)
    }

    override suspend fun vacuum() = vacuum

    override suspend fun vacuumAction(action: VacuumAction, rooms: List<Int>): Vacuum {
        vacuum = vacuum.copy(
            state = when (action) {
                VacuumAction.Start -> "cleaning"
                VacuumAction.Pause -> "paused"
                VacuumAction.Dock -> "docked"
            },
        )
        return vacuum
    }

    override suspend fun diagnostics() =
        Diagnostics(ok = true, message = "Demo mode: the plugs are simulated.", lastSuccessAt = now())
}
