package app.nestle.home.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nestle.home.data.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

data class PlugUi(
    val id: String,
    val name: String,
    val originalName: String,
    val room: String,
    val icon: PlugIcon,
    val online: Boolean,
    val on: Boolean,
    val powerWatts: Double?,
    val busy: Boolean,
    /** Not yet named or placed by the user. */
    val isNew: Boolean,
)

data class UiState(
    val plugs: List<PlugUi> = emptyList(),
    val loading: Boolean = false,
    val updatedAt: Long = 0,
    val message: String? = null,
    val usage: ApiUsage? = null,
    val diagnostics: Diagnostics? = null,
    /** The latest attempt to read the plugs failed. */
    val readFailed: Boolean = false,
    val settings: AppSettings = AppSettings(),
)

private const val READ_EVERY_MS = 15 * 60_000L
private const val FIRST_RETRY_MS = 30_000L

/** How long to wait before the next automatic read: soon after a failure, then backing off. */
fun nextReadDelay(failed: Boolean, previous: Long): Long = when {
    !failed -> READ_EVERY_MS
    previous >= READ_EVERY_MS -> FIRST_RETRY_MS
    else -> minOf(previous * 2, READ_EVERY_MS)
}

/** Whether the connection fields hold something that "Save connection" has not saved yet. */
fun connectionChanged(url: String, token: String, saved: String): Boolean =
    token.isNotBlank() || BackendUrl.normalize(url) != BackendUrl.normalize(saved)

class DashboardViewModel(
    private val store: SettingsStore,
    private val controllerFor: (AppSettings) -> DeviceController,
) : ViewModel() {
    private var controller = controllerFor(store.load())
    private var devices = emptyList<Device>()
    private var busy = emptySet<String>()
    private var refreshJob: Job? = null
    /** The message left by the last failed read, so a later good read can take it down. */
    private var readError: String? = null
    /** Parent of all work on the current controller, so a switch can drop it in one go. */
    private var session = SupervisorJob(viewModelScope.coroutineContext.job)

    private val _state = MutableStateFlow(UiState(settings = store.load()))
    val state: StateFlow<UiState> = _state

    fun refresh(force: Boolean = false): Job {
        refreshJob?.takeIf { it.isActive }?.let { return it }
        return run {
            _state.update { it.copy(loading = true) }
            attempt(onFinally = { _state.update { it.copy(loading = false) } }) {
                val snapshot = try {
                    controller.devices(force)
                } catch (e: ControllerException) {
                    readError = e.message
                    _state.update { it.copy(readFailed = true) }
                    throw e
                }
                // A plug with a command in flight keeps the state the user just chose.
                devices = snapshot.devices.map { fresh ->
                    devices.firstOrNull { it.id == fresh.id && it.id in busy } ?: fresh
                }
                val old = readError
                readError = snapshot.warning
                _state.update {
                    it.copy(
                        updatedAt = snapshot.updatedAt,
                        readFailed = snapshot.warning != null,
                        message = snapshot.warning ?: it.message.takeUnless { message -> message == old },
                    )
                }
                publish()
            }
        }.also { refreshJob = it }
    }

    fun toggle(id: String) {
        val before = devices.firstOrNull { it.id == id } ?: return
        if (id in busy) return
        if (!before.online) {
            say("${nameOf(before)} is offline.")
            refresh(force = true) // It may have come back since the last read.
            return
        }
        busy = busy + id
        replace(before.copy(on = !before.on))
        run {
            var confirmed: Device? = null
            attempt(onFinally = {
                busy = busy - id
                replace(confirmed ?: before)
                if (confirmed == null) refresh(force = true)
            }) {
                val result = controller.setPower(id, !before.on)
                confirmed = result
                if (result.on == before.on) say("${nameOf(before)} hasn't confirmed the change yet.")
            }
        }
    }

    fun setAll(on: Boolean) {
        if (busy.isNotEmpty()) return
        val before = devices
        val targets = devices.filter { it.online }.map { it.id }.toSet()
        if (targets.isEmpty()) {
            say("No plugs are online.")
            return
        }
        busy = targets
        devices = devices.map { if (it.id in targets) it.copy(on = on) else it }
        publish()
        run {
            var results = emptyList<PowerResult>()
            attempt(onFinally = {
                busy = emptySet()
                val switched = results.filter { it.ok }.map { it.id }.toSet()
                devices = devices.map { d -> if (d.id in switched) d else before.firstOrNull { it.id == d.id } ?: d }
                publish()
            }) {
                results = controller.setAll(on)
                val failed = results.filterNot { it.ok }.mapNotNull { r -> before.firstOrNull { it.id == r.id } }
                if (failed.isNotEmpty()) say("Couldn't switch ${failed.joinToString { nameOf(it) }}.")
            }
            // Read back the true states; the backend answers this from its cache.
            refresh()
        }
    }

    fun customize(id: String, customization: Customization) = updateSettings {
        it.copy(customizations = it.customizations + (id to customization))
    }

    /** Returns false if the name is blank or already taken. */
    fun addRoom(name: String): Boolean {
        val room = name.trim()
        if (room.isEmpty() || _state.value.settings.rooms.any { it.equals(room, ignoreCase = true) }) return false
        updateSettings { it.copy(rooms = it.rooms + room) }
        return true
    }

    fun renameRoom(old: String, new: String): Boolean {
        val room = new.trim()
        if (room.isEmpty() || _state.value.settings.rooms.any { it != old && it.equals(room, ignoreCase = true) }) return false
        moveRoom(old, room) { rooms -> rooms.map { if (it == old) room else it } }
        return true
    }

    fun deleteRoom(name: String) = moveRoom(name, "") { it - name }

    private fun moveRoom(from: String, to: String, rooms: (List<String>) -> List<String>) = updateSettings { settings ->
        settings.copy(
            rooms = rooms(settings.rooms),
            customizations = settings.customizations.mapValues { (_, c) -> if (c.room == from) c.copy(room = to) else c },
        )
    }

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        val old = _state.value.settings
        val new = change(old)
        store.save(new)
        _state.update { it.copy(settings = new) }
        if (new.demoMode != old.demoMode || new.backendUrl != old.backendUrl) reconnect() else publish()
    }

    /** Starts over with a new controller, after the connection settings or token change. */
    fun reconnect() {
        session.cancelChildren()
        refreshJob = null
        controller = controllerFor(_state.value.settings)
        devices = emptyList()
        busy = emptySet()
        _state.update { UiState(settings = it.settings) }
        refresh()
    }

    fun runDiagnostics() {
        _state.update { it.copy(diagnostics = null) }
        run {
            val result = try {
                controller.diagnostics()
            } catch (e: ControllerException) {
                Diagnostics(ok = false, message = e.message.orEmpty())
            }
            _state.update { it.copy(diagnostics = result) }
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private fun run(block: suspend () -> Unit): Job = viewModelScope.launch(session) { block() }

    /** Runs a controller call and shows its failure, or refreshes the usage count if it worked. */
    private suspend fun attempt(onFinally: () -> Unit, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: ControllerException) {
            say(e.message.orEmpty())
            // Don't keep the screen waiting on a second call that is likely to fail too.
            return
        } finally {
            onFinally()
        }
        try {
            val usage = controller.usage()
            _state.update { it.copy(usage = usage) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: ControllerException) {
            // The call above has already reported the problem.
        }
    }

    private fun say(message: String) = _state.update { it.copy(message = message) }

    private fun replace(device: Device) {
        devices = devices.map { if (it.id == device.id) device else it }
        publish()
    }

    private fun nameOf(device: Device) =
        _state.value.settings.customizations[device.id]?.name?.ifBlank { null } ?: device.name

    private fun publish() = _state.update { state ->
        state.copy(plugs = devices.map { d ->
            val custom = state.settings.customizations[d.id] ?: Customization()
            PlugUi(d.id, nameOf(d), d.name, custom.room, custom.icon, d.online, d.on, d.powerWatts, d.id in busy, d.id !in state.settings.customizations)
        })
    }
}
