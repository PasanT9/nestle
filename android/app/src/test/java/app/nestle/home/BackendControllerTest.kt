package app.nestle.home

import app.nestle.home.data.BackendController
import app.nestle.home.data.ControllerException
import app.nestle.home.data.Vacuum
import app.nestle.home.data.VacuumAction
import app.nestle.home.data.VacuumRoom
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class BackendControllerTest {
    private val server = MockWebServer()
    private val waits = mutableListOf<Long>()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun controller(url: String = server.url("/").toString()) =
        BackendController(url, token = { "secret-token" }, pause = { waits += it })

    private fun respond(body: String, code: Int = 200) = server.enqueue(MockResponse(code = code, body = body))

    private suspend fun failure(block: suspend () -> Unit): String = try {
        block(); fail("expected a failure"); ""
    } catch (e: ControllerException) {
        e.message!!
    }

    @Test fun readsDevicesWithTheTokenAndAsksForAForcedRefreshOnlyWhenTold() = runTest {
        repeat(2) { respond("""{"devices":[{"id":"p1","name":"Desk","online":true,"on":true,"powerWatts":12.5,"extra":1}],"updatedAt":7}""") }
        val snapshot = controller().devices(false)
        assertEquals(12.5, snapshot.devices.single().powerWatts!!, 0.0)
        val first = server.takeRequest()
        assertEquals("/v1/devices", first.target)
        assertEquals("Bearer secret-token", first.headers["Authorization"])
        controller().devices(true)
        assertEquals("/v1/devices?refresh=true", server.takeRequest().target)
    }

    @Test fun sendsPowerCommands() = runTest {
        respond("""{"id":"p1","name":"Desk","online":true,"on":true}""")
        assertTrue(controller().setPower("p1", true).on)
        val request = server.takeRequest()
        assertEquals("/v1/devices/p1/power", request.target)
        assertEquals("""{"on":true}""", request.body!!.utf8())
        respond("""{"results":[{"id":"p1","ok":false,"error":"The plug is offline."}]}""")
        assertFalse(controller().setAll(false).single().ok)
        assertEquals("/v1/power", server.takeRequest().target)
    }

    @Test fun showsTheBackendsOwnErrorAndDoesNotRetryIt() = runTest {
        respond("""{"error":"Your Tuya API quota for this month is used up."}""", 502)
        assertEquals("Your Tuya API quota for this month is used up.", failure { controller().devices(false) })
        assertEquals(1, server.requestCount)
        respond("""{"error":"x"}""", 401)
        assertTrue(failure { controller().usage() }.contains("access token"))
    }

    @Test fun unreachableBackendIsRetriedForReadsWithGrowingPausesButNotForCommands() = runTest {
        val url = server.url("/").toString()
        server.close()
        assertTrue(failure { controller(url).devices(false) }.startsWith("Can't reach the backend"))
        assertEquals(listOf(500L, 1000L), waits)
        waits.clear()
        failure { controller(url).setPower("p1", true) }
        assertTrue(waits.isEmpty())
    }

    @Test fun anUnreadableReplyIsReportedNotThrownRaw() = runTest {
        respond("<html>router login</html>")
        assertTrue(failure { controller().devices(false) }.contains("unexpected reply"))
    }

    @Test fun aTokenThatCannotBeSentIsReportedInsteadOfCrashing() = runTest {
        val bad = BackendController(server.url("/").toString(), token = { "abc\u2019def" }, pause = {})
        assertTrue(failure { bad.devices(false) }.contains("access token"))
        assertEquals(0, server.requestCount)
    }

    @Test fun readsTheVacuumAndSendsActionsOnce() = runTest {
        respond("""{"configured":true,"reachable":true,"state":"docked","battery":80}""")
        assertEquals(Vacuum(configured = true, reachable = true, state = "docked", battery = 80), controller().vacuum())
        assertEquals("/v1/vacuum", server.takeRequest().target)
        respond("""{"configured":true,"reachable":true,"state":"cleaning","battery":80}""")
        assertEquals("cleaning", controller().vacuumAction(VacuumAction.Start).state)
        val request = server.takeRequest()
        assertEquals("/v1/vacuum", request.target)
        assertEquals("""{"action":"start"}""", request.body!!.utf8())
        respond("""{"error":"The vacuum refused the request."}""", 502)
        assertEquals("The vacuum refused the request.", failure { controller().vacuumAction(VacuumAction.Dock) })
        assertEquals(3, server.requestCount)
    }

    @Test fun anOlderBackendWithoutTheVacuumRouteMeansNoVacuum() = runTest {
        respond("404 page not found", 404)
        assertFalse(controller().vacuum().configured)
    }

    @Test fun readsRoomsAndSendsTheChosenOnes() = runTest {
        val body = """{"configured":true,"reachable":true,"state":"docked","rooms":[{"id":7,"name":"Kitchen"}]}"""
        repeat(2) { respond(body) }
        assertEquals(listOf(VacuumRoom(7, "Kitchen")), controller().vacuum().rooms)
        server.takeRequest()
        controller().vacuumAction(VacuumAction.Start, listOf(7, 3))
        assertEquals("""{"action":"start","rooms":[7,3]}""", server.takeRequest().body!!.utf8())
    }
}
