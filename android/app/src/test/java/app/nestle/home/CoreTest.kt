package app.nestle.home

import app.nestle.home.data.ApiUsage
import app.nestle.home.data.BackendUrl
import app.nestle.home.data.DemoController
import app.nestle.home.data.VacuumAction
import app.nestle.home.data.Vacuum
import app.nestle.home.ui.vacuumAllows
import app.nestle.home.ui.vacuumDoing
import app.nestle.home.ui.vacuumSummary
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    @Test fun demoHasThreeOnlinePlugs() = runTest {
        val devices = DemoController().devices(false).devices
        assertEquals(3, devices.size)
        assertTrue(devices.all { it.online })
    }

    @Test fun demoPowerChangePersistsAndDrawFollowsState() = runTest {
        val demo = DemoController()
        val id = demo.devices(false).devices.first { !it.on }.id
        assertTrue(demo.setPower(id, true).on)
        val after = demo.devices(false).devices.first { it.id == id }
        assertTrue(after.on)
        assertTrue(after.powerWatts!! > 0)
        assertEquals(0.0, demo.setPower(id, false).powerWatts!!, 0.0)
    }

    @Test fun demoSetAllSwitchesEveryPlug() = runTest {
        val demo = DemoController()
        assertEquals(3, demo.setAll(true).count { it.ok })
        assertTrue(demo.devices(false).devices.all { it.on })
    }

    @Test fun quotaWarningStartsAtEightyPercent() {
        assertFalse(ApiUsage("2026-12", 20_799, 26_000).nearQuota)
        assertTrue(ApiUsage("2026-12", 20_800, 26_000).nearQuota)
        assertFalse(ApiUsage("2026-12", 5, 0).nearQuota)
    }

    @Test fun backendUrlAllowsHttpsAnywhereAndHttpOnlyOnPrivateHosts() {
        assertEquals("https://home.example.com/", BackendUrl.normalize(" https://home.example.com "))
        assertEquals("http://192.168.1.20:8080/", BackendUrl.normalize("192.168.1.20:8080"))
        assertEquals("http://10.0.0.2/", BackendUrl.normalize("http://10.0.0.2/"))
        assertEquals("http://172.31.0.1/", BackendUrl.normalize("http://172.31.0.1"))
        assertEquals("http://nas.local:8080/", BackendUrl.normalize("http://nas.local:8080"))
        assertNull(BackendUrl.normalize("http://example.com"))
        assertNull(BackendUrl.normalize("http://172.32.0.1"))
        assertNull(BackendUrl.normalize("http://8.8.8.8"))
        assertNull(BackendUrl.normalize("http://10.0.0.1.evil.com"))
        assertNull(BackendUrl.normalize("ftp://192.168.1.2"))
        assertNull(BackendUrl.normalize("http://user:pass@192.168.1.2"))
        assertNull(BackendUrl.normalize(""))
    }

    @Test fun demoVacuumFollowsItsActions() = runTest {
        val demo = DemoController()
        assertEquals("docked", demo.vacuum().state)
        assertEquals(100, demo.vacuum().battery)
        assertEquals("cleaning", demo.vacuumAction(VacuumAction.Start).state)
        assertEquals("paused", demo.vacuumAction(VacuumAction.Pause).state)
        assertEquals("docked", demo.vacuumAction(VacuumAction.Dock).state)
        assertEquals("docked", demo.vacuum().state)
    }

    @Test fun vacuumCardAndButtonsFollowItsState() {
        fun robot(state: String, reachable: Boolean = true) = Vacuum(true, reachable, state, battery = 80)
        fun enabled(v: Vacuum, busy: Boolean = false) = VacuumAction.entries.filter { vacuumAllows(v, it, busy) }
        assertEquals("80%, docked", vacuumSummary(robot("docked")))
        assertEquals("Not reachable", vacuumSummary(robot("", reachable = false)))
        assertEquals(listOf(VacuumAction.Start), enabled(robot("docked")))
        assertEquals(listOf(VacuumAction.Pause, VacuumAction.Dock), enabled(robot("cleaning")))
        assertEquals(listOf(VacuumAction.Start, VacuumAction.Pause), enabled(robot("returning")))
        assertEquals(listOf(VacuumAction.Start, VacuumAction.Dock), enabled(robot("paused")))
        // Such as a spot clean reporting a code we don't know: it must still be possible to pause.
        assertEquals(VacuumAction.entries, enabled(robot("busy")))
        assertEquals(emptyList<VacuumAction>(), enabled(robot("idle", reachable = false)))
        assertEquals(emptyList<VacuumAction>(), enabled(robot("idle"), busy = true))
    }

    @Test fun onlyWhatTheVacuumIsDoingGlows() {
        fun lit(state: String, reachable: Boolean = true) =
            VacuumAction.entries.filter { vacuumDoing(Vacuum(true, reachable, state), it) }
        assertEquals(listOf(VacuumAction.Start), lit("cleaning"))
        assertEquals(listOf(VacuumAction.Pause), lit("paused"))
        assertEquals(listOf(VacuumAction.Dock), lit("returning"))
        assertEquals(emptyList<VacuumAction>(), lit("docked"))
        assertEquals(emptyList<VacuumAction>(), lit("cleaning", reachable = false))
    }
}
