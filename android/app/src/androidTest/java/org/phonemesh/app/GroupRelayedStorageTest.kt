package org.phonemesh.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.phonemesh.core.account.Avatar
import org.phonemesh.core.crypto.P256
import org.phonemesh.core.group.*
import java.security.interfaces.ECPublicKey

/** Live relayed controls through real Vault/SQLite and AppCore's outgoing consumers; emulator-only TestCore. */
@RunWith(AndroidJUnit4::class)
class GroupRelayedStorageTest {
    private val core get() = TestCore.core
    private class Fixture(val group: ByteArray, val post: GroupPost, val esi: GroupMember, val now: Long)
    @After fun tearDown() { TestCore.uninstall() }

    private fun prepare(): Fixture {
        TestCore.install(language = "en-US", voices = listOf("en-US"), connected = false)
        val (bea, _) = PersonFixture.meet("Bea")
        return TestCore.onMain {
            val now = System.currentTimeMillis()
            val post = GroupPost(core.accounts.identity, core.groupStore, profileDelay = { 0L })
            val group = post.create("Market", 0x2E7D32, Avatar.Letter, false, listOf(AppMailStore.idOf(bea.account)), now)!!
            val member = post.member(group)!!
            val signing = P256.generate()
            val esiId = P256.compress(P256.generate().public as ECPublicKey)
            val esiSigner = P256.compress(signing.public as ECPublicKey)
            val esi = GroupMember(esiId, esiSigner, { P256.sign(signing.private, it) }, group, core.accounts.identity)
            val roster = GroupRoster("Market", 0x2E7D32, listOf(
                GroupRoster.Member(core.accounts.identity, true, member.mySigner),
                GroupRoster.Member(bea.keys.identity, false, P256.compress(P256.generate().public as ECPublicKey)),
                GroupRoster.Member(esiId, false, esiSigner)))
            val out = member.newEpoch(roster, now)
            assertTrue(esi.receiveKey(core.accounts.identity, GroupKey.decode(out.keys.getValue(esiId.toList()))!!, now))
            out.rosterPackets.forEach { esi.receive(it, now) }
            assertTrue(core.groupStore.commit(GroupPost.Change(group,
                saved = GroupStore.Saved(group, member.encode(), member.mySigner, profileDue = now))))
            assertTrue(post.receive(esi.makeAndAnnounceBoxKey(now).second.packet, now))
            Fixture(group, post, esi, now)
        }
    }
    private fun envelope(f: Fixture): GroupRows.OutRow {
        assertTrue(f.post.restyle(f.group, "Relayed market", 0x336699, Avatar.Letter, false, f.now))
        return core.groupStore.rows.outAt(AppGroupStore.hex(f.group), 1).single()
    }
    private fun request(f: Fixture, original: GroupRows.OutRow): ByteArray {
        f.esi.receive(original.packet, f.now)
        assertNotNull("only the key arrived, not the list", f.esi.waitingOn())
        return f.esi.relayAsk(f.now)!!.packet
    }
    private fun failOutbox() = core.history.writableDatabase.execSQL(
        "CREATE TRIGGER fail_control_out BEFORE INSERT ON group_outbox BEGIN SELECT RAISE(ABORT, 'control insert failure'); END")
    private fun allowOutbox() = core.history.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_control_out")

    @Test fun aLiveAskRearmsOneOriginalEnvelopeAndPreservesEveryListPart() {
        val f = prepare()
        TestCore.onMain {
            val rows = core.groupStore.rows
            val original = envelope(f)
            core.groupStore.reachedHub(original.id)
            val parts = rows.outWaiting().filter { it.epoch == 2L && it.seq == -1L }
            assertTrue("positive multipart control", parts.size > 1)
            val ask = request(f, original)
            assertTrue(f.post.receive(ask, f.now))
            val radio = rows.outAt(original.groupId, original.epoch)
            assertEquals("no second row at the envelope identity", 1, radio.size)
            val again = radio.single()
            assertEquals(original.id, again.id); assertEquals(original.created, again.created)
            assertEquals(original.audience, again.audience); assertEquals(original.messageId, again.messageId)
            assertEquals(1, again.airings); assertEquals(AppGroupStore.STATE_WAITING, again.state)
            assertArrayEquals(original.packet, again.packet)
            val allParts = rows.outWaiting().filter { it.epoch == 2L && it.seq == -1L }
            assertEquals(parts.size * 2, allParts.size)
            assertEquals(parts.size, allParts.map { it.packet.toList() }.distinct().size)
            allParts.forEach { f.esi.receive(it.packet, f.now) }
            assertEquals("actual persisted list packets finish the pending key", 2L, f.esi.epoch)
            val reopened = AppGroupStore(core.history, core.accounts, Vault())
            val post = GroupPost(core.accounts.identity, reopened)
            val count = reopened.rows.outWaiting().size
            assertFalse("raw replay cannot move the saved reader twice", post.receive(ask, f.now))
            assertEquals(count, reopened.rows.outWaiting().size)
        }
    }

    @Test fun aLateRearmSqlFailureRollsBackTheAnswerReaderAndListThenTheSameAskRetries() {
        val f = prepare()
        TestCore.onMain {
            val rows = core.groupStore.rows
            val original = envelope(f)
            core.groupStore.reachedHub(original.id)
            val ask = request(f, original)
            val state = core.groupStore.saved(f.group)!!.state
            val count = rows.outWaiting().size
            core.history.writableDatabase.execSQL("CREATE TRIGGER fail_control_rearm BEFORE UPDATE OF state ON group_outbox " +
                "WHEN OLD.id = ${original.id} BEGIN SELECT RAISE(ABORT, 'late control rearm failure'); END")
            try { assertFalse(f.post.receive(ask, f.now)) }
            finally { core.history.writableDatabase.execSQL("DROP TRIGGER fail_control_rearm") }
            assertArrayEquals(state, core.groupStore.saved(f.group)!!.state)
            assertEquals(count, rows.outWaiting().size)
            assertEquals(AppGroupStore.STATE_HUB, rows.out(original.id)!!.state)
            assertEquals(1, rows.out(original.id)!!.airings)
            val reopened = AppGroupStore(core.history, core.accounts, Vault())
            val post = GroupPost(core.accounts.identity, reopened)
            assertTrue("same signed packet is usable after rollback and reopen", post.receive(ask, f.now))
            assertEquals(1, reopened.rows.outAt(original.groupId, original.epoch).size)
            assertEquals(AppGroupStore.STATE_WAITING, reopened.rows.out(original.id)!!.state)
            val answered = reopened.rows.outWaiting().size
            val another = f.esi.relayAsk(f.now)!!.packet
            val postAgain = GroupPost(core.accounts.identity, AppGroupStore(core.history, core.accounts, Vault()))
            assertTrue("fresh authenticated chain position is consumed", postAgain.receive(another, f.now))
            assertEquals("once-per-member answer survives reopen", answered, reopened.rows.outWaiting().size)
        }
    }

    @Test fun aLiveAskCannotRenewAnExhaustedEnvelopeBudgetButItsListStillWorks() {
        val f = prepare()
        TestCore.onMain {
            val rows = core.groupStore.rows
            val original = envelope(f)
            val ask = request(f, original)
            rows.outWaiting().filter { it.epoch == 2L && it.seq == -1L }.forEach { core.groupStore.aired(it.id) }
            rows.setOutState(original.id, AppGroupStore.STATE_SENT, AppGroupStore.MAX_AIRINGS)
            assertTrue(f.post.receive(ask, f.now))
            assertEquals(1, rows.outAt(original.groupId, original.epoch).size)
            assertEquals(AppGroupStore.MAX_AIRINGS, rows.out(original.id)!!.airings)
            assertEquals(AppGroupStore.STATE_SENT, rows.out(original.id)!!.state)
            val parts = rows.outWaiting().filter { it.epoch == 2L && it.seq == -1L }
            assertTrue(parts.isNotEmpty()); parts.forEach { f.esi.receive(it.packet, f.now) }
            assertEquals(2L, f.esi.epoch)
        }
    }

    @Test fun aLiveAnswerReallyReachesTheRadioConsumerWithOriginalBytes() {
        val f = prepare()
        val original = TestCore.onMain { envelope(f) }
        TestCore.onMain { TestCore.radio.acceptBroadcasts = true; TestCore.radio.connected(true); core.runPostman() }
        Views.waitUntil(15_000) { core.groupStore.rows.out(original.id)!!.state == AppGroupStore.STATE_SENT }
        TestCore.onMain { assertTrue(f.post.receive(request(f, original), f.now)); core.runPostman() }
        Views.waitUntil(15_000) { TestCore.radio.broadcasts.count { it.payload.contentEquals(original.packet) } == 2 }
        TestCore.onMain {
            assertEquals(2, core.groupStore.rows.out(original.id)!!.airings)
            assertEquals(1, core.groupStore.rows.outAt(original.groupId, original.epoch).size)
            val offers = TestCore.radio.broadcasts.filter { it.payload.contentEquals(original.packet) }
            assertEquals(2, offers.size)
            assertTrue(offers.all { it.port == org.phonemesh.ble.MeshRadio.ACCOUNT_PORT && it.channel == AppCore.PRIMARY_CHANNEL })
        }
    }

    @Test fun anAskDuringAnInFlightRetryCoalescesAndAcceptanceChargesOnlyOnce() {
        val f = prepare()
        val original = TestCore.onMain { envelope(f) }
        TestCore.onMain { TestCore.radio.acceptBroadcasts = true; TestCore.radio.connected(true); core.runPostman() }
        Views.waitUntil(15_000) { core.groupStore.rows.out(original.id)!!.state == AppGroupStore.STATE_SENT }
        TestCore.onMain { TestCore.radio.acceptBroadcasts = false; assertTrue(f.post.tick(f.now + 600_000)); core.runPostman() }
        Views.waitUntil(15_000) { TestCore.radio.broadcasts.count { it.payload.contentEquals(original.packet) } == 2 }
        val flight = TestCore.onMain { TestCore.radio.broadcasts.last { it.payload.contentEquals(original.packet) } }
        TestCore.onMain {
            assertTrue(f.post.receive(request(f, original), f.now + 600_000)); core.runPostman()
            assertEquals(2, TestCore.radio.broadcasts.count { it.payload.contentEquals(original.packet) })
            assertEquals(1, core.groupStore.rows.out(original.id)!!.airings)
            TestCore.radio.deliver(flight.packetId, org.phonemesh.ble.DeliveryState.QUEUED)
            TestCore.radio.deliver(flight.packetId, org.phonemesh.ble.DeliveryState.QUEUED)
            assertEquals(2, core.groupStore.rows.out(original.id)!!.airings)
            assertEquals(1, core.groupStore.rows.outAt(original.groupId, original.epoch).size)
        }
    }

    private class Wire : org.phonemesh.core.hub.HubWire {
        val sent = java.util.concurrent.CopyOnWriteArrayList<ByteArray>()
        override fun send(port: Int, packet: ByteArray): org.phonemesh.core.hub.HubClient.Sent {
            check(port == org.phonemesh.ble.MeshRadio.ACCOUNT_PORT)
            val old = sent.any { it.contentEquals(packet) }; sent += packet.copyOf()
            return if (old) org.phonemesh.core.hub.HubClient.Sent.ALREADY else org.phonemesh.core.hub.HubClient.Sent.STORED
        }
        override fun mail(since: Long, codes: Collection<String>, waitSeconds: Int, hellos: Boolean): List<org.phonemesh.core.hub.HubClient.Mail> = emptyList()
        override fun latest() = 0L
    }
    private class Link(val target: Wire) : HubLink {
        var up = true
        override fun wire(): org.phonemesh.core.hub.HubWire? = if (up) target else null
        override fun join(card: org.phonemesh.core.hub.HubCard, changed: () -> Unit) { up = true; changed() }
        override fun leave() { up = false }
    }
    @Test fun aLiveAnswerReusesTheHubRowAndAlreadyCustodyIsNotCalledRadioAiring() {
        val f = prepare()
        val original = TestCore.onMain { envelope(f) }
        val wire = Wire()
        TestCore.onMain {
            val pin = org.phonemesh.core.hub.HubCard.pinOf(ByteArray(91) { it.toByte() })
            core.settings.hubCard = org.phonemesh.core.hub.HubCard("Control fixture", "password1", 8443, pin).encode()
            core.hub = Link(wire); core.activityStarted(); core.runPostman()
        }
        Views.waitUntil(15_000) { core.groupStore.rows.out(original.id)!!.state == AppGroupStore.STATE_HUB }
        TestCore.onMain { assertTrue(f.post.receive(request(f, original), f.now)); core.runPostman() }
        Views.waitUntil(15_000) { wire.sent.count { it.contentEquals(original.packet) } == 2 }
        TestCore.onMain {
            assertEquals(AppGroupStore.STATE_HUB, core.groupStore.rows.out(original.id)!!.state)
            assertEquals(2, core.groupStore.rows.out(original.id)!!.airings)
            assertEquals(1, core.groupStore.rows.outAt(original.groupId, original.epoch).size)
            assertTrue("fake hub custody is not actual RF evidence", TestCore.radio.broadcasts.isEmpty())
        }
    }

    private fun promote(f: Fixture) {
        assertTrue(f.post.makeAdmin(f.group, org.phonemesh.core.account.AccountId.of(f.esi.roster!!.members[2].identity), f.now))
        core.groupStore.rows.outWaiting().forEach { f.esi.receive(it.packet, f.now) }
        assertEquals(2L, f.esi.epoch)
        assertTrue(f.esi.roster!!.isAdmin(f.esi.roster!!.members[2].identity))
    }
    @Test fun aNonContactLeaveStaysInTheDurableQueueAfterLocalStateBecomesLeft() {
        val f = prepare()
        val packet = TestCore.onMain {
            promote(f)
            val before = core.groupStore.rows.outWaiting().map { it.id }.toSet()
            assertTrue(f.post.leave(f.group, null, f.now))
            assertEquals(GroupMember.State.LEFT, f.post.member(f.group)!!.state)
            val reopened = AppGroupStore(core.history, core.accounts, Vault())
            assertEquals(GroupMember.State.LEFT, GroupPost(core.accounts.identity, reopened).member(f.group)!!.state)
            val queued = reopened.rows.outWaiting().filter { it.id !in before }
            assertEquals("the leave survives erasing this phone's group writer", 1, queued.size)
            queued.single()
        }
        TestCore.onMain { TestCore.radio.acceptBroadcasts = true; TestCore.radio.connected(true); core.runPostman() }
        Views.waitUntil(15_000) { TestCore.radio.broadcasts.any { it.payload.contentEquals(packet.packet) } }
        TestCore.onMain {
            val read = f.esi.receive(packet.packet, f.now).single()
            assertEquals(GroupRelayedControl.LEAVE, read.op)
            val body = GroupRelayedControl.decode(byteArrayOf(read.op.toByte()) + read.body) as GroupRelayedControl.Leave
            assertTrue(f.esi.receiveControl(core.accounts.identity, GroupControl.Leave(f.group, body.epoch), f.now).first)
            assertTrue(f.esi.leaving().any { it.contentEquals(core.accounts.identity) })
        }
    }
    @Test fun aRefusedLeaveDoesNotLoseTheWriterAndReopenCanQueueItExactlyOnce() {
        val f = prepare()
        TestCore.onMain {
            promote(f)
            val before = core.groupStore.saved(f.group)!!.state
            val ids = core.groupStore.rows.outWaiting().map { it.id }.toSet()
            failOutbox()
            try { assertFalse(f.post.leave(f.group, null, f.now)) } finally { allowOutbox() }
            assertArrayEquals(before, core.groupStore.saved(f.group)!!.state)
            assertEquals(ids, core.groupStore.rows.outWaiting().map { it.id }.toSet())
            val reopened = AppGroupStore(core.history, core.accounts, Vault())
            val post = GroupPost(core.accounts.identity, reopened)
            assertTrue(post.leave(f.group, null, f.now))
            assertEquals(GroupMember.State.LEFT, post.member(f.group)!!.state)
            val packet = reopened.rows.outWaiting().filter { it.id !in ids }.single()
            assertEquals(GroupRelayedControl.LEAVE, f.esi.receive(packet.packet, f.now).single().op)
        }
    }
}
