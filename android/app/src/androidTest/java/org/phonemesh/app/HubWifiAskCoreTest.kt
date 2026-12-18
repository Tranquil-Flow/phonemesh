package org.phonemesh.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.phonemesh.core.hub.HubCard
import org.phonemesh.core.hub.HubWifiAsk

/**
 * v0.1.4 (Evi, 16 Dec, pick A): Android 10 shows a "connect to device" dialog for every hub Wi-Fi request, and 0.1.3
 * raised it again every minute while any screen was open ("No devices found" on the Fairphone). After a Cancel or an
 * unanswered request the app stops asking by itself for that hub; opening Local hub, or scanning a hub, asks again.
 */
@RunWith(AndroidJUnit4::class)
class HubWifiAskCoreTest {
    private val core get() = TestCore.core
    private val card = HubCard("Fixture", "password1", 8443, HubCard.pinOf(ByteArray(91) { it.toByte() }))
    private val other = card.copy(wifi = "Fixture2")

    @Before fun setUp() { TestCore.install() }
    @After fun tearDown() = TestCore.uninstall()

    @Test fun aDeclineIsRememberedAcrossARestartForThatHubOnly() {
        TestCore.onMain { core.settings.hubCard = card.encode() }
        assertTrue(TestCore.onMain { core.hubWifiMayAsk(card) })
        TestCore.onMain { core.hubWifiDeclined(card) }
        assertFalse(TestCore.onMain { core.hubWifiMayAsk(card) })
        assertTrue("another hub is still asked", TestCore.onMain { core.hubWifiMayAsk(other) })
        TestCore.restart()
        assertFalse("the pause survives the app being closed", TestCore.onMain { core.hubWifiMayAsk(card) })
        assertEquals(HubWifiAsk.key(card), TestCore.onMain { core.settings.hubWifiAskPaused })
    }

    @Test fun openingLocalHubAsksAgain() {
        TestCore.onMain { core.settings.hubCard = card.encode(); core.hubWifiDeclined(card) }
        TestCore.onMain { core.askHubWifiAgain() }
        assertTrue(TestCore.onMain { core.hubWifiMayAsk(card) })
        assertNull(TestCore.onMain { core.settings.hubWifiAskPaused })
    }

    @Test fun scanningOrForgettingAHubClearsThePause() {
        TestCore.onMain { core.settings.hubCard = card.encode(); core.hubWifiDeclined(card) }
        TestCore.onMain { core.useHub(card) }
        assertTrue("scanning the same hub in person is an explicit ask", TestCore.onMain { core.hubWifiMayAsk(card) })
        TestCore.onMain { core.hubWifiDeclined(card) }
        TestCore.onMain { core.forgetHub() }
        assertNull(TestCore.onMain { core.settings.hubWifiAskPaused })
    }

    @Test fun theSavedPauseHoldsNoPasswordOrNetworkName() {
        TestCore.onMain { core.settings.hubCard = card.encode(); core.hubWifiDeclined(card) }
        val saved = TestCore.onMain { core.settings.hubWifiAskPaused }!!
        assertFalse(saved.contains("password1"))
        assertFalse(saved.contains("Fixture"))
    }
}
