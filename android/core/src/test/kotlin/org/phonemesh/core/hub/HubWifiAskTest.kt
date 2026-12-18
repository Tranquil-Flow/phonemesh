package org.phonemesh.core.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.1.4 (Evi, 16 Dec, pick A): after the person cancels Android's hub Wi-Fi request, or it ends with "No devices found",
 * the app stops raising that request by itself for the same hub until the person opens Local hub (or scans a hub).
 */
class HubWifiAskTest {
    private val pin = HubCard.pinOf(ByteArray(91) { it.toByte() })
    private val card = HubCard("Village", "password1", 8443, pin)

    @Test fun nothingPausedMeansAsk() {
        assertTrue(HubWifiAsk.mayAsk(null, card))
    }

    @Test fun aDeclinedHubIsNotAskedAgainByItself() {
        assertFalse(HubWifiAsk.mayAsk(HubWifiAsk.key(card), card))
    }

    @Test fun anotherHubIsAskedEvenWhileTheOldOneIsPaused() {
        for (other in listOf(card.copy(wifi = "Village2"), card.copy(password = "password2"), card.copy(port = 8444),
                card.copy(pin = HubCard.pinOf(ByteArray(91) { (it + 1).toByte() })))) {
            assertTrue(other.toString(), HubWifiAsk.mayAsk(HubWifiAsk.key(card), other))
        }
    }

    @Test fun theKeyIsAStableDigestThatHoldsNoPasswordOrName() {
        val k = HubWifiAsk.key(card)
        assertEquals(k, HubWifiAsk.key(card.copy()))
        assertEquals(64, k.length)
        assertTrue(k.all { it in '0'..'9' || it in 'a'..'f' })
        assertFalse(k.contains("password1"))
        assertFalse(k.contains("Village"))
        assertNotEquals(k, HubWifiAsk.key(card.copy(password = "password2")))
    }

    @Test fun anUnreadableSavedKeyNeverPausesAsking() {
        for (junk in listOf("", "x", HubWifiAsk.key(card).uppercase(), HubWifiAsk.key(card) + "0")) {
            assertTrue(junk, HubWifiAsk.mayAsk(junk, card))
        }
    }
}
