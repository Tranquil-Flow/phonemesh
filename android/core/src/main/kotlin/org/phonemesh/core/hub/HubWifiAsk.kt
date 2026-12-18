package org.phonemesh.core.hub

import org.phonemesh.core.crypto.Bytes

/**
 * v0.1.4 (Evi, 16 Dec, pick A): whether the app may raise Android's hub Wi-Fi request by itself. After the person
 * cancels it, or it ends unanswered ("No devices found"), that hub is paused until the person opens Local hub or scans a
 * hub. The saved value is a SHA-256 of the card text, so it holds neither the Wi-Fi name nor its password.
 */
object HubWifiAsk {
    fun key(card: HubCard): String =
        Bytes.sha256(card.encode().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun mayAsk(paused: String?, card: HubCard): Boolean = paused != key(card)
}
