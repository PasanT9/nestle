package app.nestle.home

import app.nestle.home.data.*
import app.nestle.home.ui.DashboardViewModel
import app.nestle.home.ui.connectionChanged
import app.nestle.home.ui.nextReadDelay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

private class FakeStore(var value: AppSettings = AppSettings()) : SettingsStore {
    override fun load() = value
    override fun save(settings: AppSettings) { value = settings }
}

private class FakeController : DeviceController {
    var list = listOf(Device("a", "Plug A", online = true, on = false), Device("b", "Plug B", online = false, on = false))
    var failure: String? = null
    var gate: CompletableDeferred<Unit>? = null
    var gateAll: CompletableDeferred<Unit>? = null
    var commands = 0
    var results = listOf(PowerResult("a", true), PowerResult("b", false, "offline"))
    var usage = ApiUsage("2026-12", 1, 26_000)
    var usageReads = 0
    var forcedReads = 0
    var ignoresCommands = false

    private fun check() { failure?.let { throw ControllerException(it) } }
    override suspend fun devices(forceRefresh: Boolean): DeviceSnapshot { if (forceRefresh) forcedReads++; check(); return DeviceSnapshot(list, 5) }
    override suspend fun setPower(id: String, on: Boolean): Device {
        commands++
        gate?.await()
        check()
        if (ignoresCommands) return list.first { it.id == id }
        list = list.map { if (it.id == id) it.copy(on = on) else it }
        return list.first { it.id == id }
    }
    override suspend fun setAll(on: Boolean): List<PowerResult> { gateAll?.await(); check(); return results }
    override suspend fun usage(): ApiUsage { usageReads++; return usage }
    override suspend fun diagnostics() = Diagnostics(true, "ok")

    var robot = Vacuum(configured = true, reachable = true, state = "docked", battery = 90)
    var vacuumFailure: String? = null
    var vacuumReadGate: CompletableDeferred<Unit>? = null
    var vacuumGate: CompletableDeferred<Unit>? = null
    var vacuumActions = 0
    var vacuumReads = 0
    override suspend fun vacuum(): Vacuum {
        vacuumReads++
        val seen = robot // What the vacuum said when the read started.
        vacuumReadGate?.await()
        vacuumFailure?.let { throw ControllerException(it) }
        return seen
    }
    var sentRooms = emptyList<Int>()
    override suspend fun vacuumAction(action: VacuumAction, rooms: List<Int>): Vacuum {
        sentRooms = rooms
        vacuumActions++
        vacuumGate?.await()
        vacuumFailure?.let { throw ControllerException(it) }
        robot = robot.copy(state = "cleaning")
        return robot
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {
    private val controller = FakeController()
    private val store = FakeStore()
    private fun loaded() = DashboardViewModel(store) { controller }.apply { refresh() }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun localNameRoomAndIconOverrideTheDeviceName() {
        val vm = loaded()
        vm.customize("a", Customization("Reading lamp", "Study", PlugIcon.Lamp))
        val plug = vm.state.value.plugs.first()
        assertEquals("Reading lamp", plug.name)
        assertEquals("Study", plug.room)
        assertEquals(PlugIcon.Lamp, plug.icon)
        assertEquals("Reading lamp", store.value.customizations["a"]!!.name)
        vm.customize("a", Customization(name = "  "))
        assertEquals("Plug A", vm.state.value.plugs.first().name)
    }

    @Test fun toggleShowsTheNewStateAtOnceAndIgnoresASecondTapWhileBusy() {
        val vm = loaded()
        controller.gate = CompletableDeferred()
        vm.toggle("a")
        assertTrue(vm.state.value.plugs.first().on)
        assertTrue(vm.state.value.plugs.first().busy)
        vm.toggle("a")
        assertEquals(1, controller.commands)
        controller.gate!!.complete(Unit)
        assertTrue(vm.state.value.plugs.first().on)
        assertFalse(vm.state.value.plugs.first().busy)
    }

    @Test fun failedToggleRollsBackAndExplains() {
        val vm = loaded()
        controller.failure = "Can't reach the backend."
        vm.toggle("a")
        assertFalse(vm.state.value.plugs.first().on)
        assertFalse(vm.state.value.plugs.first().busy)
        assertEquals("Can't reach the backend.", vm.state.value.message)
    }

    @Test fun offlinePlugIsNotCommanded() {
        val vm = loaded()
        vm.toggle("b")
        assertEquals(0, controller.commands)
        assertEquals("Plug B is offline.", vm.state.value.message)
    }

    @Test fun setAllNamesThePlugsThatDidNotSwitch() {
        val vm = loaded()
        vm.setAll(true)
        assertEquals("Couldn't switch Plug B.", vm.state.value.message)
    }

    @Test fun failedRefreshKeepsThePlugsAlreadyShown() {
        val vm = loaded()
        controller.failure = "Timed out."
        vm.refresh(force = true)
        assertEquals(2, vm.state.value.plugs.size)
        assertEquals("Timed out.", vm.state.value.message)
        assertFalse(vm.state.value.loading)
    }

    @Test fun switchingControllerDropsTheOldPlugs() {
        val other = FakeController().apply { list = listOf(Device("z", "Real", true, false)) }
        val vm = DashboardViewModel(store) { if (it.demoMode) controller else other }.apply { refresh() }
        vm.updateSettings { it.copy(demoMode = false) }
        assertEquals(listOf("z"), vm.state.value.plugs.map { it.id })
        assertFalse(store.value.demoMode)
    }

    @Test fun tappingAnOfflinePlugChecksWhetherItIsBack() {
        val vm = loaded()
        controller.list = controller.list.map { it.copy(online = true) }
        vm.toggle("b")
        assertEquals(1, controller.forcedReads)
        assertTrue(vm.state.value.plugs.last().online)
    }

    @Test fun aFailedCallIsNotFollowedByAUsageRead() {
        val vm = loaded()
        val reads = controller.usageReads
        controller.failure = "Timed out."
        vm.refresh()
        assertEquals(reads, controller.usageReads)
    }

    @Test fun anUnconfirmedSwitchIsExplained() {
        val vm = loaded()
        controller.ignoresCommands = true
        vm.toggle("a")
        assertFalse(vm.state.value.plugs.first().on)
        assertEquals("Plug A hasn't confirmed the change yet.", vm.state.value.message)
    }

    @Test fun aPlugThatAppearsDuringSetAllDoesNotCrashIt() {
        val vm = loaded()
        controller.gateAll = CompletableDeferred()
        vm.setAll(true)
        controller.list = controller.list + Device("c", "Plug C", online = true, on = false)
        vm.refresh()
        controller.gateAll!!.complete(Unit)
        assertEquals(3, vm.state.value.plugs.size)
        assertFalse(vm.state.value.plugs.any { it.busy })
    }

    @Test fun aPlugIsNewUntilItHasBeenSetUp() {
        val vm = loaded()
        assertTrue(vm.state.value.plugs.all { it.isNew })
        vm.customize("a", Customization(icon = PlugIcon.Lamp))
        assertEquals(listOf("b"), vm.state.value.plugs.filter { it.isNew }.map { it.id })
    }

    @Test fun roomNamesAreTrimmedAndNotRepeated() {
        val vm = loaded()
        assertTrue(vm.addRoom("  Kitchen "))
        assertFalse(vm.addRoom("kitchen"))
        assertFalse(vm.addRoom("   "))
        assertEquals(listOf("Kitchen"), store.value.rooms)
    }

    @Test fun renamingARoomKeepsItsPlugs() {
        val vm = loaded()
        vm.addRoom("Kitchen")
        vm.addRoom("Study")
        vm.customize("a", Customization(room = "Kitchen"))
        assertFalse(vm.renameRoom("Kitchen", "study"))
        assertTrue(vm.renameRoom("Kitchen", "Pantry"))
        assertEquals(listOf("Pantry", "Study"), vm.state.value.settings.rooms)
        assertEquals("Pantry", vm.state.value.plugs.first().room)
        assertTrue(vm.renameRoom("Pantry", "pantry"))
    }

    @Test fun deletingARoomLeavesItsPlugsUnassigned() {
        val vm = loaded()
        vm.addRoom("Kitchen")
        vm.customize("a", Customization("Kettle", "Kitchen", PlugIcon.Kettle))
        vm.deleteRoom("Kitchen")
        assertTrue(vm.state.value.settings.rooms.isEmpty())
        val plug = vm.state.value.plugs.first()
        assertEquals("", plug.room)
        assertEquals("Kettle", plug.name)
    }

    @Test fun aFailedSwitchReadsTheRealStateAgain() {
        val vm = loaded()
        controller.gate = CompletableDeferred()
        vm.toggle("a")
        // The command reaches the plug but the reply is lost.
        controller.list = controller.list.map { if (it.id == "a") it.copy(on = true) else it }
        controller.gate!!.completeExceptionally(ControllerException("Lost the reply."))
        assertTrue(vm.state.value.plugs.first().on)
        assertEquals(1, controller.forcedReads)
        assertEquals("Lost the reply.", vm.state.value.message)
    }

    @Test fun aSuccessfulReadClearsTheEarlierReadError() {
        controller.failure = "Can't reach the backend."
        val vm = loaded()
        assertTrue(vm.state.value.readFailed)
        controller.failure = null
        vm.refresh()
        assertNull(vm.state.value.message)
        assertFalse(vm.state.value.readFailed)
    }

    @Test fun aSuccessfulReadKeepsOtherMessages() {
        val vm = loaded()
        controller.ignoresCommands = true
        vm.toggle("a")
        val message = vm.state.value.message
        assertNotNull(message)
        vm.refresh()
        assertEquals(message, vm.state.value.message)
    }

    @Test fun readsAreRetriedSoonAfterAFailureAndBackOff() {
        assertEquals(15 * 60_000L, nextReadDelay(failed = false, previous = 30_000))
        assertEquals(30_000L, nextReadDelay(failed = true, previous = 15 * 60_000L))
        assertEquals(60_000L, nextReadDelay(failed = true, previous = 30_000))
        assertEquals(15 * 60_000L, nextReadDelay(failed = true, previous = 10 * 60_000L))
    }

    @Test fun typedButUnsavedConnectionDetailsAreNoticed() {
        assertFalse(connectionChanged("127.0.0.1:8090", "", saved = "http://127.0.0.1:8090/"))
        assertFalse(connectionChanged("http://127.0.0.1:8090/", "", saved = "127.0.0.1:8090"))
        assertTrue(connectionChanged("127.0.0.1:8091", "", saved = "127.0.0.1:8090"))
        assertTrue(connectionChanged("127.0.0.1:8090", "abc", saved = "127.0.0.1:8090"))
    }

    @Test fun noVacuumIsShownWhenNoneIsSetUp() {
        controller.robot = Vacuum(configured = false)
        assertNull(loaded().state.value.vacuum)
    }

    @Test fun aFailedPlugReadStillShowsTheVacuum() {
        controller.failure = "Tuya is down."
        assertEquals("docked", loaded().state.value.vacuum!!.state)
    }

    @Test fun aFailedVacuumReadMarksItUnreachableAndLeavesThePlugsAlone() {
        val vm = loaded()
        controller.vacuumFailure = "Timed out."
        vm.refreshVacuum()
        val state = vm.state.value
        assertFalse(state.vacuum!!.reachable)
        assertEquals("Timed out.", state.vacuum!!.error)
        assertFalse(state.readFailed)
        assertNull(state.message)
        assertEquals(2, state.plugs.size)
    }

    @Test fun aVacuumCommandIsBusyAndIgnoresASecondTap() {
        val vm = loaded()
        controller.vacuumGate = CompletableDeferred()
        vm.vacuumCommand(VacuumAction.Start)
        assertTrue(vm.state.value.vacuumBusy)
        vm.vacuumCommand(VacuumAction.Start)
        assertEquals(1, controller.vacuumActions)
        controller.vacuumGate!!.complete(Unit)
        assertFalse(vm.state.value.vacuumBusy)
        assertEquals("cleaning", vm.state.value.vacuum!!.state)
    }

    @Test fun aFailedVacuumCommandExplainsAndReadsAgain() {
        val vm = loaded()
        val reads = controller.vacuumReads
        controller.vacuumFailure = "The vacuum refused the request."
        vm.vacuumCommand(VacuumAction.Dock)
        assertEquals("The vacuum refused the request.", vm.state.value.message)
        assertFalse(vm.state.value.vacuumBusy)
        assertEquals(reads + 1, controller.vacuumReads)
    }

    @Test fun aReadStartedBeforeACommandDoesNotOverwriteIt() {
        val vm = loaded()
        val gate = CompletableDeferred<Unit>()
        controller.vacuumReadGate = gate
        vm.refreshVacuum()
        vm.vacuumCommand(VacuumAction.Start)
        gate.complete(Unit)
        assertEquals("cleaning", vm.state.value.vacuum!!.state)
    }

    @Test fun chosenRoomsGoWithStartInTheOrderTappedThenClear() {
        val vm = loaded()
        listOf(7, 3, 5, 5).forEach(vm::toggleVacuumRoom)
        assertEquals(listOf(7, 3), vm.state.value.vacuumRooms)
        vm.vacuumCommand(VacuumAction.Start)
        assertEquals(listOf(7, 3), controller.sentRooms)
        assertEquals(emptyList<Int>(), vm.state.value.vacuumRooms)
    }

    @Test fun aFailedStartKeepsTheChosenRooms() {
        val vm = loaded()
        vm.toggleVacuumRoom(7)
        controller.vacuumFailure = "The vacuum refused the request."
        vm.vacuumCommand(VacuumAction.Start)
        assertEquals(listOf(7), vm.state.value.vacuumRooms)
    }

    @Test fun dockSendsNoRooms() {
        val vm = loaded()
        vm.toggleVacuumRoom(7)
        vm.vacuumCommand(VacuumAction.Dock)
        assertEquals(emptyList<Int>(), controller.sentRooms)
        assertEquals(listOf(7), vm.state.value.vacuumRooms)
    }

    @Test fun aRoomThatLeavesTheMapIsNoLongerChosen() {
        controller.robot = controller.robot.copy(rooms = listOf(VacuumRoom(7, "Kitchen"), VacuumRoom(3, "Hall")))
        val vm = loaded()
        listOf(7, 3).forEach(vm::toggleVacuumRoom)
        controller.robot = controller.robot.copy(rooms = listOf(VacuumRoom(3, "Hall")))
        vm.refreshVacuum()
        assertEquals(listOf(3), vm.state.value.vacuumRooms)
        // A reading without any rooms says nothing about the map.
        controller.robot = controller.robot.copy(rooms = emptyList())
        vm.refreshVacuum()
        assertEquals(listOf(3), vm.state.value.vacuumRooms)
    }

    @Test fun aMissingVacuumIsOnlyReportedOnceItWasRead() {
        controller.vacuumFailure = "no answer"
        val vm = loaded()
        assertFalse(vm.state.value.vacuumChecked)
        controller.vacuumFailure = null
        controller.robot = Vacuum(configured = false)
        vm.refreshVacuum()
        assertTrue(vm.state.value.vacuumChecked)
        assertNull(vm.state.value.vacuum)
    }
}
