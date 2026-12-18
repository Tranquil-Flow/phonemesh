package org.phonemesh.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.phonemesh.ble.BleMeshTransport
import org.phonemesh.ble.MeshRadio
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AppBoundaryTest {
    /** The Phase 2 empty-state screenshot moved to the screenshot build (Task 16). */
    @Test fun appStartsWithoutPacksAndNeverRecordsOrSendsByItself() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        TestCore.install(voices=emptyList(),connected=false)
        val chats=Views.start(ChatsActivity::class.java)
        try {
            assertNotNull(Views.tagged(chats,"card_voice"))
            // The numbered guide has one current card; the later radio step (3, after the name) is a slim row.
            assertNotNull(Views.tagged(chats,"step_row:3"))
            val conversation=Views.launch<ConversationActivity>(ConversationActivity.intent(context,TestCore.core.groupChatId()))
            val mic=checkNotNull(Views.tagged(conversation,"mic"))
            assertTrue(mic.alpha<0.5f)
            Views.tap(conversation,"mic")
            assertTrue(conversation.isFinishing)
            assertEquals(0,TestCore.speech.recordings)
            assertTrue(TestCore.speech.spoken.isEmpty())
            assertTrue(TestCore.radio.sent.isEmpty())
            assertEquals(PackageManager.PERMISSION_DENIED,context.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        } finally {
            Views.finish(chats)
            TestCore.uninstall()
        }
    }

    @Test fun requestedPermissionsAreExactlyMicrophoneRadioPackDownloadsAndPlannedSending() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val requested=context.packageManager.getPackageInfo(context.packageName,PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()
        // Network: setup-time pack downloads (PackDownloads), and pinned HTTPS to a hub's local Wi-Fi (HubClient, WifiHubLink).
        // Only what the code calls: requestNetwork needs CHANGE_NETWORK_STATE, its callbacks ACCESS_NETWORK_STATE, and
        // WifiNetworkSpecifier CHANGE_WIFI_STATE; WifiManager's exact existing-SSID visibility check ACCESS_WIFI_STATE.
        val expected=mutableSetOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.INTERNET,
            Manifest.permission.ACCESS_NETWORK_STATE,Manifest.permission.CHANGE_NETWORK_STATE,Manifest.permission.CHANGE_WIFI_STATE,
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,
            // Planned messages sent while the app is closed (owner decision, 2026-10-12): an exact alarm and a short
            // foreground service. The notification permission is asked for only by the opt-in new-message alerts switch
            // in Settings (v0.1.3 N2), never at start-up.
            Manifest.permission.USE_EXACT_ALARM,Manifest.permission.FOREGROUND_SERVICE,Manifest.permission.POST_NOTIFICATIONS,
            // Opt-in hub/radio roaming uses the approved connected-device foreground service, and comes back after a phone
            // restart when the person had it on (owner, 18 Dec 2026).
            Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE,Manifest.permission.CAMERA,
            Manifest.permission.RECEIVE_BOOT_COMPLETED)
        if(Build.VERSION.SDK_INT<=32) expected+=Manifest.permission.SCHEDULE_EXACT_ALARM
        // Legacy radio permissions are declared with maxSdkVersion and only requested on old Android.
        if(Build.VERSION.SDK_INT<=30) expected+=listOf(Manifest.permission.BLUETOOTH,
            Manifest.permission.BLUETOOTH_ADMIN,Manifest.permission.ACCESS_FINE_LOCATION)
        if(Build.VERSION.SDK_INT<=28) expected+=Manifest.permission.ACCESS_COARSE_LOCATION
        assertEquals(expected,requested)
        // Negative controls: permissions the hub path was tempted to take but does not need at runtime.
        for(refused in listOf("android.permission.NEARBY_WIFI_DEVICES",
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,Manifest.permission.CHANGE_WIFI_MULTICAST_STATE,
            Manifest.permission.ACCESS_MEDIA_LOCATION)) assertFalse("$refused is not needed",refused in requested)
        assertEquals(PackageManager.PERMISSION_GRANTED,context.checkSelfPermission(Manifest.permission.INTERNET))
    }

    @Test fun missingBluetoothPermissionCannotStartAScanOrAdmitASend() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(PackageManager.PERMISSION_DENIED,context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN))
        val latch=CountDownLatch(1)
        var reason=""
        val transport=BleMeshTransport(context,object:MeshRadio.Listener {
            override fun onState(connected:Boolean,detail:String) {
                assertFalse(connected); reason=detail; latch.countDown()
            }
            override fun onText(sender:String,text:String,channel:Int,direct:Boolean) { fail("Unexpected radio message") }
            override fun onDevice(address:String,name:String,rssi:Int) { fail("Scan ran without permission") }
        })
        try {
            transport.scan()
            assertTrue(latch.await(5,TimeUnit.SECONDS))
            assertTrue(reason.contains("permission",ignoreCase=true))
            assertThrows(IllegalStateException::class.java) { transport.send("hello","!12345678",0) }
        } finally { transport.close() }
    }

    // Review (GLM-5.3, 18 Dec): the restart receiver is registered, private, and hears only a restart and an update.
    @Test fun restartReceiverIsPrivateAndHearsOnlyBootAndAppUpdate() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val pm=context.packageManager
        val name=android.content.ComponentName(context,ListeningRestartReceiver::class.java)
        assertFalse("not exported",pm.getReceiverInfo(name,0).exported)
        for (action in listOf(android.content.Intent.ACTION_BOOT_COMPLETED,android.content.Intent.ACTION_MY_PACKAGE_REPLACED)) {
            val found=pm.queryBroadcastReceivers(android.content.Intent(action).setPackage(context.packageName),0)
            assertEquals(action,listOf(name.className),found.map { it.activityInfo.name })
        }
        val other=pm.queryBroadcastReceivers(android.content.Intent(android.content.Intent.ACTION_PACKAGE_ADDED).setPackage(context.packageName),0)
        assertTrue(other.none { it.activityInfo.name==name.className })
    }
}
