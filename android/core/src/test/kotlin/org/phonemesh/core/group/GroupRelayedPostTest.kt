package org.phonemesh.core.group

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.phonemesh.core.account.AccountId
import org.phonemesh.core.account.Avatar
import org.phonemesh.core.account.Profile
import org.phonemesh.core.crypto.P256
import org.phonemesh.core.wire.Body
import java.security.KeyPair
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey

/** Live relayed Ask/Leave through GroupPost, with decode-before-save storage and real signed chains. */
class GroupRelayedPostTest {
    private fun pub(k: KeyPair) = P256.compress(k.public as ECPublicKey)

    /** A phone's group storage in maps: what [GroupStore.commit] got, kept for the test to deliver. */
    private inner class MapStore(val phone: Phone) : GroupStore {
        val saved = LinkedHashMap<List<Byte>, GroupStore.Saved>()
        val invites = LinkedHashMap<List<Byte>, GroupStore.Invitation>()
        val keys = HashMap<List<Byte>, PrivateKey>()
        val private = ArrayList<Pair<AccountId, Body.Group>>()
        val packets = ArrayList<GroupPost.Packet>()
        val events = ArrayList<GroupPost.Event>()
        val commits = ArrayList<GroupPost.Change>()
        var refuse = false
        override fun groups() = saved.keys.map { it.toByteArray() }
        override fun saved(group: ByteArray): GroupStore.Saved? = saved[group.toList()]
        override fun invitations() = invites.values.toList()
        override fun newSigner(group: ByteArray): ByteArray { val k = P256.generate(); keys[group.toList()] = k.private; return pub(k) }
        override fun sign(group: ByteArray, data: ByteArray): ByteArray = P256.sign(keys.getValue(group.toList()), data)
        override fun identityOf(account: AccountId) = phone.contacts[account]
        override fun myProfile() = phone.profile
        override fun myPhotoPieces(): List<ByteArray> = phone.photoPieces
        override fun groupPhotoPieces(group: ByteArray): List<ByteArray> = emptyList()
        override fun recent(group: ByteArray, sinceMs: Long, max: Int): List<GroupShared> = emptyList()
        override fun commit(change: GroupPost.Change): Boolean {
            if (refuse) return false
            // AppGroupStore decodes before it writes: map tests must not admit states the app cannot reopen.
            change.saved?.let { s ->
                if (GroupMember.decode(phone.id, s.signer, { data -> sign(change.group, data) }, change.group, s.state) == null) return false
            }
            commits += change
            val g = change.group.toList()
            if (change.deleted) saved.remove(g) else change.saved?.let { saved[g] = it }
            change.invitation?.let { invites[g] = it }
            if (change.dropInvitation) invites.remove(g)
            private += change.private; packets += change.packets; events += change.events
            return true
        }
    }

    private inner class Phone(val name: String) {
        val identity = P256.generate()
        val id = pub(identity)
        val account = AccountId.of(id)
        val contacts = HashMap<AccountId, ByteArray>()
        var profile: Profile? = Profile(name, 0x336699)
        var photoPieces: List<ByteArray> = emptyList()
        val store = MapStore(this)
        var post = GroupPost(id, store, SecureRandom(), quietDelay = { 20_000L }, profileDelay = { 0L })
        fun know(vararg others: Phone) = others.forEach { contacts[it.account] = it.id }
    }

    private val phones = ArrayList<Phone>()
    private fun phones(vararg names: String): List<Phone> {
        val made = names.map { Phone(it) }
        phones += made
        // Everyone has a private session with the first phone (the admin); the others may not know each other.
        for (p in made.drop(1)) { made[0].know(p); p.know(made[0]) }
        return made
    }

    private val hub = ArrayList<ByteArray>()
    private var now = 1_000_000L

    /** Private bodies (reliable) and group packets, until nothing moves. */
    private fun settle() {
        repeat(50) {
            var moved = false
            for (p in phones) {
                val private = p.store.private.toList(); p.store.private.clear()
                for ((to, body) in private) {
                    val target = phones.single { it.account == to }
                    assertTrue("${target.name} takes ${body.kind}", target.post.takePrivate(p.account, body, now)); moved = true
                }
                val packets = p.store.packets.toList(); p.store.packets.clear()
                for (pk in packets) {
                    hub += pk.sealed.packet
                    for (q in phones) if (q !== p) q.post.receive(pk.sealed.packet, now)
                    moved = true
                }
            }
            now += 1_000
            if (!moved) return
        }
    }

    private fun tickAll(after: Long = 61_000) { now += after; for (p in phones) assertTrue(p.post.tick(now)); settle() }

    /**
     * Ama makes "Puits" with the others; they all join. The phones named in [silent] never tick, so they announce no
     * box key: that is what a v0.1.2 member looks like to this version.
     */
    private fun group(vararg names: String, silent: Set<String> = emptySet()): Pair<List<Phone>, ByteArray> {
        val ps = phones(*names)
        val g = ps[0].post.create("Puits", 0x2E7D32, Avatar.Letter, false, ps.drop(1).map { it.account }, now)!!
        settle()
        for (p in ps.drop(1)) {
            val invitation = p.store.invitations().single()
            assertTrue(p.post.join(invitation, now))
        }
        settle()
        repeat(2) {
            now += 61_000
            for (p in ps) if (p.name !in silent) assertTrue(p.post.tick(now))
            settle()
        }
        return ps to g
    }


    private fun reopen(p: Phone) {
        p.post = GroupPost(p.id, p.store, SecureRandom(), quietDelay = { 20_000L }, profileDelay = { 0L })
    }
    private fun clearTraffic() = phones.forEach { it.store.private.clear(); it.store.packets.clear(); it.store.events.clear() }
    private inner class Waiting(val g: ByteArray, val admin: Phone, val other: Phone, val member: Phone,
                                val at: Long, val envelope: GroupPost.Packet, val lists: List<GroupPost.Packet>)
    private fun waiting(promoteOther: Boolean = false): Waiting {
        val (ps, g) = group("Ama", "Kofi", "Esi")
        val (ama, kofi, esi) = ps
        if (promoteOther) { assertTrue(ama.post.makeAdmin(g, kofi.account, now)); settle() }
        ama.contacts.remove(esi.account); esi.contacts.remove(ama.account)
        assertTrue(ama.post.restyle(g, "New market", 0x336699, Avatar.Letter, false, now))
        val envelope = ama.store.packets.single { it.op == GroupEnvelope.OP }
        val lists = ama.store.packets.filter { it.op == GroupBody.ROSTER }
        assertTrue(esi.post.receive(envelope.sealed.packet, now))
        assertFalse("list absent: ordinary sends paused", esi.post.member(g)!!.canSend)
        assertNotNull("real pending envelope key", esi.post.member(g)!!.waitingOn())
        clearTraffic()
        return Waiting(g, ama, kofi, esi, now, envelope, lists)
    }
    private fun target(w: Waiting) = w.member.post.member(w.g)!!.roster!!.indexOf(w.admin.id)
    private fun ask(w: Waiting) = GroupRelayedControl.Ask(target(w), w.admin.post.member(w.g)!!.epoch).encode()
    /** A modified client on its REAL signed chain; the raw-op test seam does not authorize the operation. */
    private fun raw(p: Phone, g: ByteArray, body: ByteArray, hubOnly: Boolean = false): ByteArray {
        val s = p.store.saved(g)!!
        val m = p.post.member(g)!!
        val packet = m.sealUnchecked(body[0].toInt(), body.copyOfRange(1, body.size), hubOnly).packet
        assertTrue(p.store.commit(GroupPost.Change(g, saved = GroupStore.Saved(g, m.encode(), s.signer,
            s.invited, s.receiptDue, s.profileDue, s.draft, s.adminDue, s.askedEpoch))))
        return packet
    }
    private fun response(w: Waiting) {
        val packets = w.admin.store.packets
        assertEquals("the original retained envelope is offered once", 1, packets.count { it.op == GroupEnvelope.OP })
        val e = packets.single { it.op == GroupEnvelope.OP }
        assertArrayEquals(w.envelope.sealed.packet, e.sealed.packet)
        assertEquals(w.envelope.sealed.epoch, e.sealed.epoch)
        assertEquals(w.envelope.sealed.seq, e.sealed.seq)
        assertFalse(e.hubOnly); assertFalse(e.sealed.hub)
        assertTrue("app must rearm the existing row", e.retryEnvelope)
        assertEquals(w.lists.size, packets.count { it.op == GroupBody.ROSTER })
        for ((a, b) in w.lists.zip(packets.filter { it.op == GroupBody.ROSTER }))
            assertArrayEquals("complete original radio-chain list", a.sealed.packet, b.sealed.packet)
        assertTrue(w.admin.store.private.isEmpty())
        assertTrue(w.admin.store.events.none { it is GroupPost.Event.Message || it is GroupPost.Event.Delivered })
    }

    @Test fun manualAskWithoutAdminContactUsesHeldRadioChainWhileSendsArePaused() {
        val w = waiting()
        val held = w.member.post.member(w.g)!!.epoch
        assertTrue(w.member.post.askAgain(w.g, now))
        assertEquals("non-contact Ask is a radio packet", 1, w.member.store.packets.count { it.op == GroupRelayedControl.ASK })
        assertTrue("never an undeliverable private body", w.member.store.private.isEmpty())
        val p = w.member.store.packets.single()
        assertEquals(held, p.sealed.epoch); assertFalse(p.hubOnly); assertFalse(p.sealed.hub)
        assertEquals("only request; no chat event", 0, w.member.store.events.size)
        assertTrue(w.admin.post.receive(p.sealed.packet, now))
        response(w)
        for (list in w.admin.store.packets.filter { it.op == GroupBody.ROSTER }) assertTrue(w.member.post.receive(list.sealed.packet, now))
        assertEquals(w.admin.post.member(w.g)!!.epoch, w.member.post.member(w.g)!!.epoch)
        assertTrue(w.member.post.member(w.g)!!.canSend)
    }
    @Test fun anIdlePendingMemberSchedulesItsAutomaticAsk() {
        val w = waiting()
        assertEquals("the app scheduler reaches Ask without unrelated traffic", w.at + GroupPost.ASK_AFTER_MS, w.member.post.nextDue())
    }
    @Test fun automaticAskIsDueAtTenMinutesAndSurvivesRestartOnlyOnce() {
        val w = waiting()
        assertTrue(w.member.post.tick(w.at + GroupPost.ASK_AFTER_MS - 1))
        assertTrue(w.member.store.packets.isEmpty()); assertTrue(w.member.store.private.isEmpty())
        assertTrue(w.member.post.tick(w.at + GroupPost.ASK_AFTER_MS))
        assertEquals("one relayed Ask at the exact deadline", 1, w.member.store.packets.count { it.op == GroupRelayedControl.ASK })
        assertEquals(w.admin.post.member(w.g)!!.epoch, w.member.store.saved(w.g)!!.askedEpoch)
        clearTraffic(); reopen(w.member)
        assertTrue(w.member.post.tick(w.at + GroupPost.ASK_AFTER_MS + 1))
        assertTrue(w.member.store.packets.isEmpty()); assertTrue(w.member.store.private.isEmpty())
    }
    @Test fun aRefusedRequestSavePublishesNothingAndTheRequestCanRetry() {
        val w = waiting(); val before = w.member.store.saved(w.g)!!.state
        w.member.store.refuse = true
        assertFalse(w.member.post.askAgain(w.g, now))
        assertArrayEquals(before, w.member.store.saved(w.g)!!.state)
        assertTrue(w.member.store.packets.isEmpty()); assertTrue(w.member.store.private.isEmpty())
        w.member.store.refuse = false
        assertTrue(w.member.post.askAgain(w.g, now))
        assertEquals("the refused request was not lost", 1, w.member.store.packets.count { it.op == GroupRelayedControl.ASK })
    }
    @Test fun anAdminAnswersARelayedAskWithOriginalEnvelopeAndCompleteList() {
        val w = waiting()
        assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w)), now))
        response(w)
    }
    @Test fun aSecondDistinctAskIsNotAnsweredAfterAdminRestart() {
        val w = waiting()
        assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w)), now)); response(w)
        clearTraffic(); reopen(w.admin)
        assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w)), now))
        assertTrue("once per member per issued epoch", w.admin.store.packets.isEmpty())
    }
    @Test fun aRefusedResponseSaveDoesNotSpendTheAnswerOrConsumeTheRequest() {
        val w = waiting(); val packet = raw(w.member, w.g, ask(w))
        val before = w.admin.store.saved(w.g)!!.state
        w.admin.store.refuse = true
        assertFalse(w.admin.post.receive(packet, now))
        assertArrayEquals(before, w.admin.store.saved(w.g)!!.state)
        assertTrue(w.admin.store.packets.isEmpty())
        w.admin.store.refuse = false
        assertTrue(w.admin.post.receive(packet, now)); response(w)
    }
    @Test fun relayedAndPrivateRequestsShareTheSameDurableOncePerEpochAnswer() {
        val w = waiting()
        assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w)), now)); response(w)
        clearTraffic(); w.admin.know(w.member)
        assertTrue(w.admin.post.takePrivate(w.member.account, Body.Group(GroupControl.ASK,
            GroupControl.Ask(w.g, w.admin.post.member(w.g)!!.epoch).encode()), now))
        assertTrue(w.admin.store.packets.isEmpty()); assertTrue(w.admin.store.private.isEmpty())
    }
    @Test fun malformedWrongTargetAndWrongEpochAsksDoNotSpendTheValidAnswer() {
        val changes: List<(ByteArray) -> ByteArray> = listOf(
            { b -> b.copyOf().also { it[1] = 2 } },
            { b -> b + byteArrayOf(0) },
            { b -> b.copyOf(6) },
            { b -> b.copyOf().also { it[2] = 19 } },
            { b -> b.copyOf().also { it[2] = 2 } },
            { b -> b.copyOf().also { java.nio.ByteBuffer.wrap(it, 3, 4).putInt(1) } },
            { b -> b.copyOf().also { java.nio.ByteBuffer.wrap(it, 3, 4).putInt(3) } }
        )
        for (change in changes) {
            phones.clear(); hub.clear()
            val w = waiting()
            assertTrue(w.admin.post.receive(raw(w.member, w.g, change(ask(w))), now))
            assertTrue(w.admin.store.packets.isEmpty()); assertTrue(w.admin.store.private.isEmpty())
            assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w)), now)); response(w)
        }
    }
    @Test fun anAskForgedOnTheHubChainDoesNotSpendTheValidRadioAnswer() {
        val w = waiting()
        assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w), true), now))
        assertTrue(w.admin.store.packets.isEmpty())
        assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w)), now)); response(w)
    }
    @Test fun aRemovedRequesterCannotReachTheAdminsRetainedReaders() {
        val w = waiting()
        assertTrue(w.admin.post.remove(w.g, w.member.account, now))
        clearTraffic()
        assertFalse(w.admin.post.receive(raw(w.member, w.g, ask(w)), now))
        assertTrue(w.admin.store.packets.isEmpty())
    }
    @Test fun anAskAtTheInclusiveIssuedHorizonStillWorks() {
        val w = waiting()
        assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w)), w.at + GroupMember.KEEP_MS)); response(w)
    }
    @Test fun anAskAfterTheIssuedHorizonProducesNoResponse() {
        val w = waiting()
        w.admin.post.receive(raw(w.member, w.g, ask(w)), w.at + GroupMember.KEEP_MS + 1)
        assertTrue(w.admin.store.packets.isEmpty()); assertTrue(w.admin.store.private.isEmpty())
    }
    @Test fun aContactStillUsesTheExistingPrivateAskPath() {
        val w = waiting(); w.member.know(w.admin)
        assertTrue(w.member.post.askAgain(w.g, now))
        assertEquals(1, w.member.store.private.count { it.second.kind == GroupControl.ASK })
        assertTrue(w.member.store.packets.isEmpty())
    }
    @Test fun aNonContactLeaveReachesAnAdminAndItsNextEpochDropsTheLeaver() {
        val (ps, g) = group("Ama", "Kofi", "Esi"); val (ama, kofi, esi) = ps
        ama.contacts.remove(esi.account); esi.contacts.remove(ama.account); clearTraffic()
        assertTrue(esi.post.leave(g, null, now))
        assertEquals("one relayed leaving notice", 1, esi.store.packets.count { it.op == GroupRelayedControl.LEAVE })
        val packet = esi.store.packets.single(); assertFalse(packet.hubOnly); assertFalse(packet.sealed.hub)
        assertEquals(GroupMember.State.LEFT, esi.post.member(g)!!.state)
        assertTrue(esi.store.private.isEmpty())
        assertTrue(ama.post.receive(packet.sealed.packet, now))
        assertTrue(kofi.post.receive(packet.sealed.packet, now))
        assertTrue("only named admin records the leaving", kofi.post.member(g)!!.leaving().isEmpty())
        assertTrue(ama.post.member(g)!!.leaving().any { it.contentEquals(esi.id) })
        reopen(ama); now += GroupPost.ADMIN_BATCH_MS
        assertTrue(ama.post.tick(now))
        assertNull(ama.post.member(g)!!.roster!!.member(esi.id))
    }
    @Test fun aRelayedLeaveIsNotAChatMessageAndReplayDoesNotActAgain() {
        val (ps, g) = group("Ama", "Kofi", "Esi"); val (ama, _, esi) = ps
        esi.contacts.remove(ama.account); clearTraffic()
        assertTrue(esi.post.leave(g, null, now))
        assertEquals("a leaving packet exists", 1, esi.store.packets.size)
        val packet = esi.store.packets.single().sealed.packet
        assertTrue(ama.post.receive(packet, now))
        assertFalse(ama.post.receive(packet, now))
        assertTrue(ama.store.events.none { it is GroupPost.Event.Message || it is GroupPost.Event.Delivered })
        assertNull("controls earn no receipt", ama.store.saved(g)!!.receiptDue)
    }
    @Test fun aTwoPersonNonContactAdminDepartureEndsTheOtherPersonsGroup() {
        val (ps, g) = group("Ama", "Kofi"); val (ama, kofi) = ps
        ama.contacts.clear(); kofi.contacts.clear(); clearTraffic()
        assertTrue(ama.post.leave(g, null, now))
        assertEquals("the only other person is named even though not admin", 1, ama.store.packets.size)
        assertTrue(kofi.post.receive(ama.store.packets.single().sealed.packet, now))
        assertEquals(GroupMember.State.ENDED, kofi.post.member(g)!!.state)
        assertEquals(1, kofi.store.events.count { it is GroupPost.Event.Ended })
        reopen(kofi); assertEquals(GroupMember.State.ENDED, kofi.post.member(g)!!.state)
    }
    @Test fun aTwoPersonNonContactMemberDepartureEndsTheAdminsGroup() {
        val (ps, g) = group("Ama", "Kofi"); val (ama, kofi) = ps
        ama.contacts.clear(); kofi.contacts.clear(); clearTraffic()
        assertTrue(kofi.post.leave(g, null, now))
        assertEquals("a relayed notice reaches the admin", 1, kofi.store.packets.size)
        assertTrue(ama.post.receive(kofi.store.packets.single().sealed.packet, now))
        assertEquals(GroupMember.State.ENDED, ama.post.member(g)!!.state)
    }
    @Test fun anAnsweredAutomaticRequestStillSchedulesPendingKeyRetirement() {
        val w = waiting()
        assertTrue(w.member.post.tick(w.at + GroupPost.ASK_AFTER_MS))
        assertEquals("retained pending key still has durable idle maintenance", w.at + GroupMember.KEEP_MS + 1, w.member.post.nextDue())
    }
    @Test fun aLateWakeExpiresThePendingKeyDurablyWithoutSendingAStaleAsk() {
        val w = waiting()
        assertTrue(w.member.post.tick(w.at + GroupMember.KEEP_MS + 1))
        reopen(w.member)
        assertNull("a restart cannot resurrect the expired waiting key", w.member.post.member(w.g)!!.waitingOn())
        assertTrue(w.member.store.private.isEmpty()); assertTrue(w.member.store.packets.isEmpty())
    }
    @Test fun anAskNamingAnotherRealAdminDoesNotSpendThisAdminsAnswer() {
        val w = waiting(promoteOther = true)
        val index = w.member.post.member(w.g)!!.roster!!.indexOf(w.other.id)
        assertTrue(w.admin.post.receive(raw(w.member, w.g, GroupRelayedControl.Ask(index, w.admin.post.member(w.g)!!.epoch).encode()), now))
        assertTrue("the target is another genuine admin, not an invalid role", w.admin.store.packets.isEmpty())
        assertTrue(w.admin.post.receive(raw(w.member, w.g, ask(w)), now)); response(w)
    }
    @Test fun onlyTheNamedCoAdminActsOnARelayedLeave() {
        val (ps, g) = group("Ama", "Kofi", "Esi"); val (ama, kofi, esi) = ps
        assertTrue(ama.post.makeAdmin(g, kofi.account, now)); settle(); clearTraffic()
        val held = esi.post.member(g)!!
        val packet = raw(esi, g, GroupRelayedControl.Leave(held.roster!!.indexOf(kofi.id), held.epoch).encode())
        assertTrue(ama.post.receive(packet, now)); assertTrue(kofi.post.receive(packet, now))
        assertTrue(ama.post.member(g)!!.leaving().isEmpty())
        assertTrue("only Kofi is named, both phones really are admins", kofi.post.member(g)!!.leaving().any { it.contentEquals(esi.id) })
    }
    @Test fun anAskForTheCurrentIssuedEpochOnThatSameEpochsChainIsIgnored() {
        val w = waiting()
        w.lists.forEach { assertTrue(w.member.post.receive(it.sealed.packet, now)) }
        assertTrue(w.member.post.member(w.g)!!.canSend)
        clearTraffic()
        val held = w.member.post.member(w.g)!!
        val body = GroupRelayedControl.Ask(held.roster!!.indexOf(w.admin.id), held.epoch).encode()
        assertTrue(w.admin.post.receive(raw(w.member, w.g, body), now))
        assertTrue("an issued copy is not enough: the carrying epoch must precede it", w.admin.store.packets.isEmpty())
        assertTrue(w.admin.store.private.isEmpty())
    }
    @Test fun anAskNamingANonAdminDoesNotEscapeTheCoreControlBoundary() {
        val (ps, g) = group("Ama", "Kofi", "Esi"); val (_, kofi, esi) = ps
        val held = kofi.post.member(g)!!
        val body = GroupRelayedControl.Ask(held.roster!!.indexOf(kofi.id), held.epoch + 1).encode()
        assertTrue("the signed chain position is consumed", held.receive(raw(esi, g, body), now).isEmpty())
        assertTrue(held.took)
    }
    @Test fun aPrivatePendingKeyDoesNotInventAnEnvelopeRouteAfterContactDeletion() {
        val (ps, g) = group("Ama", "Kofi", "Esi"); val (ama, _, esi) = ps
        assertTrue(ama.post.restyle(g, "Private pending", 0x336699, Avatar.Letter, false, now))
        val key = ama.store.private.single { it.first == esi.account && it.second.kind == GroupControl.KEY }.second
        assertTrue(esi.post.takePrivate(ama.account, key, now))
        ama.contacts.remove(esi.account); esi.contacts.remove(ama.account); clearTraffic()
        assertNotNull(esi.post.member(g)!!.waitingOn())
        assertFalse("no retained envelope was issued for this private key", esi.post.askAgain(g, now))
        assertTrue(esi.store.packets.isEmpty()); assertTrue(esi.store.private.isEmpty())
    }
    @Test fun wrongEpochLeavesCannotMarkTheMemberOrArmAnAdminBatch() {
        for (offset in listOf(-1L, 1L)) {
            phones.clear(); hub.clear()
            val (ps, g) = group("Ama", "Kofi", "Esi"); val (ama, kofi, esi) = ps
            assertTrue(ama.post.makeAdmin(g, kofi.account, now)); settle(); clearTraffic()
            val held = esi.post.member(g)!!
            val target = held.roster!!.indexOf(ama.id)
            val bad = GroupRelayedControl.Leave(target, held.epoch + offset).encode()
            assertTrue(ama.post.receive(raw(esi, g, bad), now))
            assertTrue("a signed wrong-epoch Leave confers no authority", ama.post.member(g)!!.leaving().isEmpty())
            assertNull(ama.store.saved(g)!!.adminDue)
            val good = GroupRelayedControl.Leave(target, held.epoch).encode()
            assertTrue(ama.post.receive(raw(esi, g, good), now))
            assertTrue(ama.post.member(g)!!.leaving().any { it.contentEquals(esi.id) })
        }
    }
    @Test fun aLeaveNamingANonAdminInAThreePersonGroupDoesNotMarkTheMember() {
        val (ps, g) = group("Ama", "Kofi", "Esi"); val (ama, kofi, esi) = ps; clearTraffic()
        val held = esi.post.member(g)!!
        val body = GroupRelayedControl.Leave(held.roster!!.indexOf(kofi.id), held.epoch).encode()
        assertTrue(kofi.post.receive(raw(esi, g, body), now))
        assertTrue("being named is not enough outside the two-person exception", kofi.post.member(g)!!.leaving().isEmpty())
        val good = GroupRelayedControl.Leave(held.roster!!.indexOf(ama.id), held.epoch).encode()
        assertTrue(ama.post.receive(raw(esi, g, good), now))
        assertTrue(ama.post.member(g)!!.leaving().any { it.contentEquals(esi.id) })
    }
    @Test fun aHubChainLeaveDoesNotMarkTheMemberButTheRadioControlStillWorks() {
        val (ps, g) = group("Ama", "Kofi", "Esi"); val (ama, _, esi) = ps; clearTraffic()
        val held = esi.post.member(g)!!
        val body = GroupRelayedControl.Leave(held.roster!!.indexOf(ama.id), held.epoch).encode()
        assertTrue(ama.post.receive(raw(esi, g, body, true), now))
        assertTrue(ama.post.member(g)!!.leaving().isEmpty()); assertNull(ama.store.saved(g)!!.adminDue)
        assertTrue(ama.post.receive(raw(esi, g, body), now))
        assertTrue(ama.post.member(g)!!.leaving().any { it.contentEquals(esi.id) })
    }
    @Test fun malformedLeavesDoNotMarkAMemberOrPreventTheNextValidControl() {
        val changes: List<(ByteArray) -> ByteArray> = listOf(
            { b -> b.copyOf().also { it[1] = 2 } }, { b -> b + byteArrayOf(0) }, { b -> b.copyOf(6) },
            { b -> b.copyOf().also { it[2] = 19 } })
        for (change in changes) {
            phones.clear(); hub.clear()
            val (ps, g) = group("Ama", "Kofi", "Esi"); val (ama, _, esi) = ps; clearTraffic()
            val held = esi.post.member(g)!!
            val good = GroupRelayedControl.Leave(held.roster!!.indexOf(ama.id), held.epoch).encode()
            assertTrue(ama.post.receive(raw(esi, g, change(good)), now))
            assertTrue(ama.post.member(g)!!.leaving().isEmpty()); assertNull(ama.store.saved(g)!!.adminDue)
            assertTrue(ama.post.receive(raw(esi, g, good), now))
            assertTrue(ama.post.member(g)!!.leaving().any { it.contentEquals(esi.id) })
        }
    }
    @Test fun aLegacyNonContactAdminIsNotSentAnUnusableRelayedLeave() {
        // Ama runs every epoch, but like a v0.1.2 admin her box key never leaves her phone. A silent Ama would make no
        // epoch at all, and Esi would then leave without a list, never reaching the relayed path this test is about.
        val ps = phones("Ama", "Kofi", "Esi"); val (ama, kofi, esi) = ps
        val g = ama.post.create("Puits", 0x2E7D32, Avatar.Letter, false, listOf(kofi.account, esi.account), now)!!
        settle()
        for (p in listOf(kofi, esi)) assertTrue(p.post.join(p.store.invitations().single(), now))
        settle()
        repeat(2) {
            now += 61_000
            for (p in ps) assertTrue(p.post.tick(now))
            ama.store.packets.removeAll { it.op == GroupBoxKey.OP }
            settle()
        }
        val held = esi.post.member(g)!!
        assertTrue("Esi holds a list and a writer: the relayed path is reachable", held.canSend)
        assertTrue("Ama is the only admin", held.roster!!.isAdmin(ama.id) && !held.roster!!.isAdmin(kofi.id))
        assertNull("older target never announced a box key", held.boxKeyOf(ama.id))
        assertNotNull("Kofi's announcement did arrive, so only Ama's is missing", held.boxKeyOf(kofi.id))
        esi.contacts.remove(ama.account); clearTraffic()
        assertTrue(esi.post.leave(g, null, now))
        assertEquals(GroupMember.State.LEFT, esi.post.member(g)!!.state)
        assertTrue("local departure does not pretend an old admin understands op11", esi.store.packets.isEmpty())
        assertTrue(esi.store.private.isEmpty())
    }
    @Test fun aContactLeaveKeepsItsPrivateFallback() {
        val (ps, g) = group("Ama", "Kofi"); val (_, kofi) = ps; clearTraffic()
        assertTrue(kofi.post.leave(g, null, now))
        assertEquals(1, kofi.store.private.count { it.second.kind == GroupControl.LEAVE })
        assertTrue(kofi.store.packets.isEmpty())
    }
}
