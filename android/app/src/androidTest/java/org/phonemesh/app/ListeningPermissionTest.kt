package org.phonemesh.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.widget.Switch
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Owner decision of 21 Nov: on Android 13+ turning on Keep listening in Settings also asks for the notification permission
 * when it is missing, with its own request code. A refusal keeps listening on and the screen says it runs without a
 * notification; a later allow posts the notification again. Alerts keep their own switch and their own request. Real
 * AppCore and SettingsActivity; the permission request, Android's answer and the service host are faked, so no system
 * dialog opens and no notification is posted.
 */
@RunWith(AndroidJUnit4::class)
class ListeningPermissionTest {
    private val core get() = TestCore.core
    private val opened = ArrayList<Activity>()
    private val asked = CopyOnWriteArrayList<Pair<String, Int>>()

    @After fun tearDown() {
        for (screen in opened) Views.finish(screen)
        TestCore.uninstall()
    }

    /** The service side, as in ListeningTest: [shown] is what Android would say about showing the listening notification. */
    private class HostFake : RoamingHost {
        val starts = CopyOnWriteArrayList<Int>()
        @Volatile var stops = 0
        @Volatile var shown = false
        /** Each time the running service's notification is posted again: connected or not. */
        val updates = CopyOnWriteArrayList<Boolean>()
        override fun start(epoch: Int): Boolean { starts += epoch; return true }
        override fun stop() { stops++ }
        override fun notificationShown() = shown
        override fun update(connected: Boolean, words: android.content.Context) { updates += connected }
    }

    /** Android 13+ without the notification permission, a saved and connected radio, English words. */
    private fun setUp(): HostFake {
        TestCore.install(language = "en")
        TestCore.access.alertPermission = false
        val host = HostFake()
        TestCore.onMain {
            core.settings.radioAddress = RADIO
            core.settings.radioName = "Kofi"
            core.roamingHost = host
        }
        return host
    }

    private fun open(): SettingsActivity {
        val screen: SettingsActivity = Views.start(SettingsActivity::class.java)
        opened += screen
        TestCore.onMain {
            screen.requestNotificationPermission = { permissions, code -> asked += permissions.single() to code }
        }
        return screen
    }

    private fun words(id: Int) = core.localized().getString(id)

    /** As the real service does: it builds its notification from roamingNotice() and then attaches. */
    private fun serviceRuns(host: HostFake) {
        val epoch = host.starts.last()
        TestCore.onMain { core.roamingNotice() }
        assertTrue(TestCore.onMain { core.roamingAttach(epoch) })
    }

    /** Android's answer to the request [code], as the system would deliver it after its dialog. */
    private fun answer(screen: SettingsActivity, code: Int, granted: Boolean) {
        val result = if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        TestCore.onMain {
            screen.onRequestPermissionsResult(code, arrayOf(Manifest.permission.POST_NOTIFICATIONS), intArrayOf(result))
        }
    }

    /** Android now holds the permission and would show the listening notification. */
    private fun allow(host: HostFake) {
        TestCore.access.alertPermission = true
        host.shown = true
    }

    private fun listeningRequest() = Pair(Manifest.permission.POST_NOTIFICATIONS, SettingsActivity.REQUEST_LISTENING)
    private fun alertsRequest() = Pair(Manifest.permission.POST_NOTIFICATIONS, SettingsActivity.REQUEST_ALERTS)

    @Test fun rapidListeningRestartAttachesTheNewEpochOnTheSameService() {
        val host = setUp()
        TestCore.onMain {
            val service = HubRoamingService()
            var promotions = 0
            service.promote = { _, _ -> promotions++ }
            fun start(epoch: Int, id: Int) {
                service.onStartCommand(android.content.Intent().putExtra(HubRoamingService.EXTRA_EPOCH, epoch), 0, id)
            }
            assertTrue(core.setHubRoaming(true))
            val first = host.starts.single()
            start(first, 1)
            assertTrue(core.roamingActive)
            assertTrue(core.setHubRoaming(false))
            assertTrue(core.setHubRoaming(true))
            val second = host.starts.last()
            assertTrue(second != first)
            start(second, 2)
            start(first, 3)
            assertTrue("the current start attached", core.roamingActive)
            assertNull(core.roamingBlock)
            assertEquals("each requested epoch entered the foreground once", 2, promotions)
        }
    }

    @Test fun permissionAllow() {
        val host = setUp()
        val screen = open()
        val state = Views.tagged(screen, "listening_state") as TextView
        Views.tap(screen, "keep_listening")
        assertEquals("asked once, with the listening request", listOf(listeningRequest()), asked.toList())
        assertTrue(core.settings.hubRoaming)
        assertEquals(1, host.starts.size)
        // The service is in the foreground before the person answers; Android cannot show its notification yet.
        serviceRuns(host)
        assertTrue(TestCore.onMain { core.listeningHidden() })
        assertTrue("nothing posted again yet", host.updates.isEmpty())
        allow(host)
        answer(screen, SettingsActivity.REQUEST_LISTENING, granted = true)
        assertEquals("the notification is posted again, so Android shows it", listOf(true), host.updates.toList())
        assertFalse(TestCore.onMain { core.listeningHidden() })
        assertTrue(core.roamingActive)
        Views.waitUntil { state.text.toString() == words(R.string.roaming_on) }
        assertEquals("not asked again", 1, asked.size)
        assertEquals(0, host.stops)
        assertFalse("allowing for listening does not turn on alerts", core.settings.newMessageAlerts)
    }

    @Test fun permissionDenyListeningStillRuns() {
        val host = setUp()
        val screen = open()
        val switch = Views.tagged(screen, "keep_listening") as Switch
        Views.tap(screen, "keep_listening")
        assertEquals(listOf(listeningRequest()), asked.toList())
        serviceRuns(host)
        answer(screen, SettingsActivity.REQUEST_LISTENING, granted = false)
        assertTrue("listening stays on", core.settings.hubRoaming)
        assertTrue("and runs", core.roamingActive)
        assertNull(core.roamingBlock)
        assertEquals("the service is not stopped", 0, host.stops)
        assertTrue(TestCore.onMain { switch.isChecked })
        assertTrue(TestCore.onMain { core.listeningHidden() })
        assertEquals("Running, without a notification.", words(R.string.roaming_on_hidden))
        assertNotNull("the screen says so", Views.withText(screen, "Running, without a notification."))
        assertEquals("Running, without a notification.", Views.textOf(Views.tagged(screen, "listening_state")!!))
        assertTrue("nothing posted that Android would hide", host.updates.isEmpty())
        assertFalse(core.settings.newMessageAlerts)
    }

    @Test fun permissionLaterAllow() {
        val host = setUp()
        val screen = open()
        Views.tap(screen, "keep_listening")
        serviceRuns(host)
        answer(screen, SettingsActivity.REQUEST_LISTENING, granted = false)
        assertNotNull(Views.withText(screen, "Running, without a notification."))
        assertTrue(host.updates.isEmpty())
        // Later the person allows notifications in Android's settings and comes back to the app.
        Views.finish(screen)
        Views.waitUntil { screen.isDestroyed }
        opened.remove(screen)
        allow(host)
        val again = open()
        assertEquals("the notification is posted again once", listOf(true), host.updates.toList())
        assertNull("the note goes", Views.withText(again, "Running, without a notification."))
        assertEquals(words(R.string.roaming_on), Views.textOf(Views.tagged(again, "listening_state")!!))
        assertFalse(TestCore.onMain { core.listeningHidden() })
        // A later allow through the request itself changes nothing more: the notification is already up to date.
        answer(again, SettingsActivity.REQUEST_LISTENING, granted = true)
        assertEquals(listOf(true), host.updates.toList())
        assertTrue(core.roamingActive)
        assertEquals("one service throughout", 1, host.starts.size)
        assertEquals(0, host.stops)
        assertEquals("asked only when it was turned on", listOf(listeningRequest()), asked.toList())
    }

    @Test fun permissionAlertsOptInSeparate() {
        val host = setUp()
        val screen = open()
        val alerts = Views.tagged(screen, "new_message_alerts") as Switch
        Views.tap(screen, "keep_listening")
        assertEquals(listOf(listeningRequest()), asked.toList())
        assertFalse("listening does not turn on alerts", core.settings.newMessageAlerts)
        assertFalse(TestCore.onMain { alerts.isChecked })
        serviceRuns(host)
        answer(screen, SettingsActivity.REQUEST_LISTENING, granted = false)
        assertFalse(core.settings.newMessageAlerts)
        assertFalse(TestCore.onMain { alerts.isChecked })
        // Alerts ask with their own request when their switch turns on.
        Views.tap(screen, "new_message_alerts")
        assertTrue(core.settings.newMessageAlerts)
        assertEquals(listOf(listeningRequest(), alertsRequest()), asked.toList())
        assertTrue(SettingsActivity.REQUEST_ALERTS != SettingsActivity.REQUEST_LISTENING)
        allow(host)
        answer(screen, SettingsActivity.REQUEST_ALERTS, granted = true)
        assertTrue("alerts stay on", core.settings.newMessageAlerts)
        assertTrue("listening is unchanged", core.settings.hubRoaming)
        assertTrue(core.roamingActive)
        assertEquals("no second service", 1, host.starts.size)
        assertEquals(2, asked.size)
        // Turning alerts off leaves listening alone, and listening off leaves alerts alone.
        Views.tap(screen, "new_message_alerts")
        assertFalse(core.settings.newMessageAlerts)
        assertTrue(core.settings.hubRoaming)
        Views.tap(screen, "keep_listening")
        assertFalse(core.settings.hubRoaming)
        assertFalse(core.settings.newMessageAlerts)
        assertEquals("nothing asked on the way off", 2, asked.size)
    }

    @Test fun listeningOffPreservesEnabledAlertsAndUsesSeparatePlatformCodes() {
        val host = setUp()
        val screen = open()
        Views.tap(screen, "new_message_alerts")
        Views.tap(screen, "keep_listening")
        assertEquals(listOf(alertsRequest(), listeningRequest()), asked.toList())
        assertTrue(asked[0].second != asked[1].second)
        serviceRuns(host)
        Views.tap(screen, "keep_listening")
        assertFalse(core.settings.hubRoaming)
        assertTrue(core.settings.newMessageAlerts)
        val alerts = Views.tagged(screen, "new_message_alerts") as Switch
        assertTrue(TestCore.onMain { alerts.isChecked })
        assertEquals(2, asked.size)
    }

    companion object {
        private const val RADIO = "AA:BB:CC:DD:EE:01"
    }
}
