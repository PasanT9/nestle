package app.nestle.home

import app.nestle.home.data.BackendController
import app.nestle.home.data.ControllerException
import app.nestle.home.data.VacuumAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.net.URI

/** Needs the server started by scripts/integration-test.sh, and is skipped without it. */
class IntegrationTest {
    private val url = System.getenv("NESTLE_IT_URL").orEmpty()
    private val token = "app-token-0123456789"

    @Before fun needsTheServer() = assumeTrue(url.isNotEmpty())

    private fun controller(token: String = this.token) = BackendController(url, token = { token })

    private suspend fun failure(block: suspend () -> Unit): String = try {
        block(); fail("expected a failure"); ""
    } catch (e: ControllerException) {
        e.message!!
    }

    @Test fun listsSwitchesAndReportsErrorsThroughTheRealBackend() = runBlocking {
        val api = controller()
        val plugs = api.devices(false).devices
        assertEquals(listOf("p1", "p2"), plugs.map { it.id }) // The lamp is not a plug.
        assertTrue(plugs[0].online)
        assertFalse(plugs[1].online)

        assertTrue(api.setPower("p1", true).on)
        assertEquals(43.0, api.setPower("p1", true).powerWatts!!, 0.001)
        assertFalse(api.setPower("p1", false).on)

        assertEquals("The plug is offline.", failure { api.setPower("p2", true) })
        assertEquals("That plug is not linked to your account.", failure { api.setPower("nope", true) })

        val results = api.setAll(true)
        assertEquals(listOf(true, false), results.map { it.ok })
        assertTrue(api.devices(true).devices[0].on)

        URI("${url}it/fail-next-command").toURL().readText()
        assertTrue(failure { api.setPower("p1", false) }.isNotBlank())

        assertTrue(api.usage().calls > 0)
        assertTrue(api.diagnostics().message.isNotBlank())
    }

    @Test fun readsAndCommandsTheVacuumThroughTheRealBackend() = runBlocking {
        val api = controller()
        val vacuum = api.vacuum()
        assertTrue(vacuum.configured && vacuum.reachable)
        assertEquals("docked", vacuum.state)
        assertEquals(100, vacuum.battery)
        assertEquals(listOf("Living room", "Kitchen"), vacuum.rooms.map { it.name })

        // The fake never moves, so each command only has to be accepted.
        assertTrue(api.vacuumAction(VacuumAction.Start).reachable)
        assertTrue(api.vacuumAction(VacuumAction.Start, listOf(7, 3)).reachable)
        assertTrue(api.vacuumAction(VacuumAction.Pause).reachable)
        assertTrue(api.vacuumAction(VacuumAction.Dock).reachable)
        assertEquals(
            "The vacuum doesn't have that room. Refresh and choose again.",
            failure { api.vacuumAction(VacuumAction.Start, listOf(99)) },
        )
    }

    @Test fun aWrongTokenIsExplained() = runBlocking {
        assertTrue(failure { controller("wrong-token-0123456789012").devices(false) }.contains("access token"))
    }

    @Test fun anUnreachableBackendIsExplained() = runBlocking {
        val nowhere = BackendController("http://127.0.0.1:1/", token = { token }, pause = {})
        assertTrue(failure { nowhere.devices(false) }.startsWith("Can't reach the backend"))
    }
}
