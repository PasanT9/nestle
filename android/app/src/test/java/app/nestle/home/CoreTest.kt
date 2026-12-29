package app.nestle.home

import app.nestle.home.data.ApiUsage
import app.nestle.home.data.BackendUrl
import app.nestle.home.data.DemoController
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
}
