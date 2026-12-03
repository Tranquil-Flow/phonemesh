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

/**
 * Card 3: the last admin hands the group over to a member who is not its contact. Only entry points the starting code
 * already had are used, so each test runs there too and fails by assertion: the starting code refuses the handover.
 *
 * The topology is the design note's: Ama made "Puits" with her contacts Kofi and Esi and promoted Kofi; Kofi added his
 * own contact Yaw, whom Ama has never known; Ama then removed Kofi, so she is the last admin. Yaw announced a box key
 * on the list Ama holds, so she can seal the next epoch's key to him in an envelope.
 */
class GroupHandoverTest {
    private fun pub(k: KeyPair) = P256.compress(k.public as ECPublicKey)

    /** A phone's group storage in maps. Like AppGroupStore it decodes a state before keeping it. */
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
        override fun myPhotoPieces(): List<ByteArray> = emptyList()
        override fun groupPhotoPieces(group: ByteArray): List<ByteArray> = emptyList()
        override fun recent(group: ByteArray, sinceMs: Long, max: Int): List<GroupShared> = emptyList()
        override fun commit(change: GroupPost.Change): Boolean {
            if (refuse) return false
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
        val profile: Profile = Profile(name, 0x336699)
        val store = MapStore(this)
        var post = GroupPost(id, store, SecureRandom(), quietDelay = { 20_000L }, profileDelay = { 0L })
        fun know(vararg others: Phone) = others.forEach { contacts[it.account] = it.id }
        fun member(g: ByteArray) = post.member(g)!!
        /** A restart: the engine is made again from what the store kept. */
        fun reopen() { post = GroupPost(id, store, SecureRandom(), quietDelay = { 20_000L }, profileDelay = { 0L }) }
    }

    private val phones = ArrayList<Phone>()
    private val heldAnnouncements = ArrayList<GroupPost.Packet>()
    private var now = 1_000_000L

    /** Private bodies (reliable) and group packets to every other phone, until nothing moves. */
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
                    for (q in phones) if (q !== p) q.post.receive(pk.sealed.packet, now)
                    moved = true
                }
            }
            now += 1_000
            if (!moved) return
        }
    }

    private fun tickAll(after: Long = 61_000) { now += after; for (p in phones) assertTrue("${p.name} ticks", p.post.tick(now)); settle() }

    private inner class World(val g: ByteArray, val ama: Phone, val kofi: Phone, val esi: Phone, val yaw: Phone)

    /** The design note's topology, ending with Ama as the last admin and Yaw a member she has never known. */
    private fun world(withholdLastAnnouncement: Boolean = false): World {
        val ama = Phone("Ama"); val kofi = Phone("Kofi"); val esi = Phone("Esi"); val yaw = Phone("Yaw")
        phones += listOf(ama, kofi, esi, yaw)
        ama.know(kofi, esi); kofi.know(ama, yaw); esi.know(ama); yaw.know(kofi)
        val g = ama.post.create("Puits", 0x2E7D32, Avatar.Letter, false, listOf(kofi.account, esi.account), now)!!
        settle()
        for (p in listOf(kofi, esi)) assertTrue(p.post.join(p.store.invitations().single(), now))
        settle()
        tickAll() // Ama's first epoch
        tickAll() // names and box keys
        assertTrue("Ama promotes Kofi", ama.post.makeAdmin(g, kofi.account, now))
        settle(); tickAll()
        assertTrue("Kofi invites his own contact Yaw", kofi.post.invite(g, listOf(yaw.account), now))
        settle()
        assertTrue(yaw.post.join(yaw.store.invitations().single(), now))
        settle()
        tickAll() // Kofi's epoch adds Yaw (Esi by envelope: she is not Kofi's contact)
        tickAll() // Yaw's name and box key, on the list Ama holds
        assertNotNull("Yaw is on the list", ama.member(g).roster!!.member(yaw.id))
        assertNotNull("Ama read Yaw's box key on his own chain", ama.member(g).boxKeyOf(yaw.id))
        assertTrue("Ama removes Kofi (Yaw by envelope)", ama.post.remove(g, kofi.account, now))
        settle()
        repeat(2) {
            now += 61_000
            for (p in phones) assertTrue(p.post.tick(now))
            if (withholdLastAnnouncement) {
                heldAnnouncements += yaw.store.packets.filter { it.op == GroupBoxKey.OP }
                yaw.store.packets.removeAll { it.op == GroupBoxKey.OP }
            }
            settle()
        }
        val list = ama.member(g).roster!!
        assertEquals("Ama is the last admin", listOf(ama.id.toList()), list.members.filter { it.admin }.map { it.identity.toList() })
        assertEquals(3, list.members.size)
        assertNull("Yaw is not Ama's contact", ama.contacts[yaw.account])
        assertNull("and Ama is not Yaw's", yaw.contacts[ama.account])
        assertNotNull("Esi is Ama's contact", ama.contacts[esi.account])
        assertEquals("Yaw holds the list Ama holds", ama.member(g).epoch, yaw.member(g).epoch)
        for (p in phones) { p.store.private.clear(); p.store.packets.clear(); p.store.events.clear() }
        return World(g, ama, kofi, esi, yaw)
    }

    private fun envelopes(p: Phone) = p.store.packets.filter { it.op == GroupEnvelope.OP }
    private fun lists(p: Phone) = p.store.packets.filter { it.op == GroupBody.ROSTER }
    private fun bytes(packets: List<GroupPost.Packet>) = packets.map { it.sealed.packet.toList() }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return true
        }
        return false
    }

    @Test fun aMemberWhoAlreadyLeftCannotBeChosen() {
        val w = world()
        val abla = Phone("Abla")
        phones += abla
        w.ama.know(abla); abla.know(w.ama)
        assertTrue(w.ama.post.invite(w.g, listOf(abla.account), now))
        settle()
        assertTrue(abla.post.join(abla.store.invitations().single(), now))
        settle(); tickAll(); tickAll()
        assertTrue(w.esi.post.leave(w.g, null, now))
        settle()
        assertTrue(w.ama.member(w.g).leaving().any { it.contentEquals(w.esi.id) })
        w.ama.reopen()
        val commits = w.ama.store.commits.size
        assertFalse("a pending departure cannot inherit the group", w.ama.post.leave(w.g, w.esi.account, now))
        assertEquals(commits, w.ama.store.commits.size)
        assertTrue("handover can still reach the remaining two", w.ama.post.leave(w.g, w.yaw.account, now))
        settle()
        for (p in listOf(w.yaw, abla)) {
            val roster = p.member(w.g).roster!!
            assertNull(roster.member(w.esi.id))
            assertTrue(roster.isAdmin(w.yaw.id))
        }
    }

    @Test fun aHandoverWaitsForTheSuccessorsCurrentEpochAnnouncement() {
        val w = world(withholdLastAnnouncement = true)
        val remembered = w.ama.member(w.g).boxKeyOf(w.yaw.id)!!
        now += GroupMember.KEEP_MS + 1
        assertTrue(w.yaw.post.tick(now))
        assertFalse("the previous private half expired", w.yaw.member(w.g).ownBoxKeys(now).any { it.public.contentEquals(remembered) })
        w.ama.reopen()
        assertFalse("wait for a key confirmed in the held epoch", w.ama.post.leave(w.g, w.yaw.account, now))
        assertEquals(GroupMember.State.ACTIVE, w.ama.member(w.g).state)
        assertTrue(w.ama.post.receive(heldAnnouncements.single().sealed.packet, now))
        assertTrue(w.ama.post.leave(w.g, w.yaw.account, now))
        settle()
        assertTrue(w.yaw.member(w.g).roster!!.isAdmin(w.yaw.id))
    }

    @Test fun openingALegacyReaderDurablyRetiresItsSkippedSuccessor() {
        val w = world()
        fun send(text: String): ByteArray = w.yaw.post.send(w.g,
            listOf(Body.encode(Body.Text("fr", text)) to false), 1L, now)!!.single { !it.hubOnly }.sealed.packet
        val missed = send("un")
        assertTrue(w.esi.post.receive(send("deux"), now))
        val code = GroupCipher.codeOf(missed)!!
        val saved = w.esi.store.saved(w.g)!!
        val legacy = saved.state.copyOf()
        val at = (0..legacy.size - code.size).single { offset -> code.indices.all { legacy[offset + it] == code[it] } }
        // Old reader records reserved 32 bytes immediately after the skipped code.
        val marker = ByteArray(32) { (it + 1).toByte() }
        marker.copyInto(legacy, at + code.size)
        w.esi.store.saved[w.g.toList()] = GroupStore.Saved(w.g, legacy, saved.signer, saved.invited,
            saved.receiptDue, saved.profileDue, saved.draft, saved.adminDue, saved.askedEpoch)
        w.esi.reopen()
        assertTrue(w.esi.member(w.g).canSend)
        assertFalse("legacy material was removed from storage", contains(w.esi.store.saved(w.g)!!.state, marker))
        assertTrue("the missed packet still opens", w.esi.post.receive(missed, now))
    }

    @Test fun idleRestartRetiresOldRadioAndHubReaders() {
        val w = world()
        val p = w.esi
        val committed = now
        assertTrue(w.ama.post.restyle(w.g, "New", 0x336699, Avatar.Letter, false, now))
        settle(); tickAll()
        fun codes(time: Long, hub: Boolean) = p.member(w.g).expectedCodes(time, hub).map { it.toList() }.toSet()
        val late = committed + GroupMember.KEEP_MS + 1
        val currentRadio = codes(late, false)
        val currentAll = codes(late, true)
        val oldRadio = codes(now, false) - currentRadio
        val oldHub = (codes(now, true) - currentAll) - oldRadio
        assertTrue(oldRadio.isNotEmpty() && oldHub.isNotEmpty())
        p.reopen()
        assertTrue(p.post.tick(late - 1)) // clear earlier maintenance while both old reader sets still apply
        assertEquals("first instant outside the window", late, p.post.nextDue())
        assertTrue(p.post.tick(late))
        p.reopen()
        // Read at the earlier time so a transient expiry in expectedCodes cannot mask a stale save.
        assertEquals(currentRadio, codes(now, false))
        assertEquals(currentAll, codes(now, true))
    }

    @Test fun aLastAdminHandsOverToAMemberWhoIsNotAContact() {
        val w = world()
        val epoch = w.esi.member(w.g).epoch
        assertTrue("the handover to Yaw starts", w.ama.post.leave(w.g, w.yaw.account, now))
        assertEquals("Ama is out", GroupMember.State.LEFT, w.ama.member(w.g).state)
        settle()
        for (p in listOf(w.esi, w.yaw)) {
            val m = p.member(w.g)
            assertEquals("${p.name} took the handover epoch", epoch + 1, m.epoch)
            assertEquals(GroupMember.State.ACTIVE, m.state)
            assertNull("Ama is not on the new list", m.roster!!.member(w.ama.id))
            assertTrue("Yaw is the admin", m.roster!!.isAdmin(w.yaw.id))
        }
        assertArrayEquals("one list on both phones", w.esi.member(w.g).safetyCode(), w.yaw.member(w.g).safetyCode())
        assertTrue("Yaw can write", w.yaw.member(w.g).canSend)
        // The new admin runs the group without adding Esi as a contact: Esi announced a box key on the list he holds.
        tickAll()
        assertNull(w.yaw.contacts[w.esi.account])
        assertTrue("Yaw restyles", w.yaw.post.restyle(w.g, "Puits 2", 0x2E7D32, Avatar.Letter, false, now))
        settle()
        assertEquals("Esi reads Yaw's epoch", "Puits 2", w.esi.member(w.g).roster!!.name)
        assertEquals(epoch + 2, w.esi.member(w.g).epoch)
    }

    @Test fun aHandoverNamesExactlyOneSuccessorAndNoOneElse() {
        val w = world()
        val commits = w.ama.store.commits.size
        assertFalse("the last admin must choose", w.ama.post.leave(w.g, null, now))
        assertFalse("not herself", w.ama.post.leave(w.g, w.ama.account, now))
        assertFalse("not someone off the list", w.ama.post.leave(w.g, w.kofi.account, now))
        assertEquals("a refused handover saves nothing", commits, w.ama.store.commits.size)
        assertTrue(w.ama.post.leave(w.g, w.yaw.account, now))
        // Exactly one envelope, for Yaw, the one member Ama has no contact for; Esi's key goes privately, once.
        assertEquals("one envelope", 1, envelopes(w.ama).size)
        assertEquals("one private key, to Esi", listOf(w.esi.account),
            w.ama.store.private.filter { it.second.kind == GroupControl.KEY }.map { it.first })
        assertTrue("the list goes with it", lists(w.ama).isNotEmpty())
        settle()
        for (p in listOf(w.esi, w.yaw)) {
            val list = p.member(w.g).roster!!
            assertEquals("${p.name}: exactly one admin, the chosen one", listOf(w.yaw.id.toList()),
                list.members.filter { it.admin }.map { it.identity.toList() })
            assertFalse("Esi is not made an admin", list.isAdmin(w.esi.id))
        }
    }

    @Test fun theDepartedAdminHoldsNoGroupSecret() {
        val w = world()
        // Every epoch key Ama ever sent Esi privately: the secrets of all the epochs Ama held.
        val held = w.ama.store.commits.flatMap { it.private }.filter { it.first == w.esi.account && it.second.kind == GroupControl.KEY }
            .mapNotNull { GroupKey.decode(it.second.bytes) }
        assertTrue(held.isNotEmpty())
        assertTrue(w.ama.post.leave(w.g, w.yaw.account, now))
        val handed = w.ama.store.private.filter { it.first == w.esi.account && it.second.kind == GroupControl.KEY }
            .map { GroupKey.decode(it.second.bytes)!! }.single()
        val saved = w.ama.store.saved.getValue(w.g.toList()).state
        for (k in held + handed) {
            assertFalse("epoch ${k.epoch}: no secret in the saved state", contains(saved, k.secret))
            for (id in listOf(w.ama.id, w.esi.id, w.yaw.id)) {
                assertFalse("epoch ${k.epoch}: no radio chain", contains(saved, GroupCipher.chain0(w.g, k.epoch, k.secret, id)))
                assertFalse("epoch ${k.epoch}: no hub chain", contains(saved, GroupCipher.chain0(w.g, k.epoch, k.secret, id, hub = true)))
            }
        }
        w.ama.reopen()
        val m = w.ama.member(w.g)
        assertEquals(GroupMember.State.LEFT, m.state)
        assertFalse(m.canSend)
        assertTrue("it reads nothing", m.expectedCodes(now).isEmpty())
        assertTrue("no box key of its own", m.ownBoxKeys(now).isEmpty())
        assertNull("no epoch copy", m.issuedExpiry)
        assertNull(m.envelopeRetryDue)
        assertTrue("it can be asked for nothing", m.ask() == null)
        settle()
        assertTrue("the handover still completes", w.yaw.member(w.g).roster!!.isAdmin(w.yaw.id))
    }

    @Test fun aHandoverIsSavedWholeOrNotAtAll() {
        val w = world()
        val before = w.ama.store.saved.getValue(w.g.toList()).state.copyOf()
        val commits = w.ama.store.commits.size
        w.ama.store.refuse = true
        assertFalse("the store refused: no handover", w.ama.post.leave(w.g, w.yaw.account, now))
        w.ama.store.refuse = false
        assertArrayEquals("the saved state is untouched", before, w.ama.store.saved.getValue(w.g.toList()).state)
        assertEquals(commits, w.ama.store.commits.size)
        assertTrue("nothing left the phone", w.ama.store.packets.isEmpty() && w.ama.store.private.isEmpty())
        assertTrue("Ama is still the admin", w.ama.member(w.g).roster!!.isAdmin(w.ama.id))
        assertTrue(w.ama.member(w.g).canSend)
        // The same handover, now kept: one commit holds the left state, the private key, the envelope and the list.
        assertTrue(w.ama.post.leave(w.g, w.yaw.account, now))
        assertEquals("one commit", commits + 1, w.ama.store.commits.size)
        val change = w.ama.store.commits.last()
        assertEquals(1, change.packets.count { it.op == GroupEnvelope.OP })
        assertTrue(change.packets.any { it.op == GroupBody.ROSTER })
        assertEquals(1, change.private.count { it.second.kind == GroupControl.KEY })
        settle()
        assertTrue(w.yaw.member(w.g).roster!!.isAdmin(w.yaw.id))
        assertEquals(w.esi.member(w.g).epoch, w.yaw.member(w.g).epoch)
    }

    @Test fun retryAfterLosingTheSignerUsesOnlyTheCommittedCiphertexts() {
        val w = world()
        assertTrue(w.ama.post.leave(w.g, w.yaw.account, now))
        val packets = bytes(w.ama.store.packets)
        val privateKeys = w.ama.store.private.toList()
        assertEquals(1, privateKeys.size)
        val (to, key) = privateKeys.single()
        assertEquals(w.esi.account, to)
        assertTrue(w.esi.post.takePrivate(w.ama.account, key, now))
        w.ama.store.private.clear()
        w.ama.store.packets.clear()
        w.ama.store.keys.clear()
        w.ama.reopen()
        assertTrue(w.ama.post.tick(now + GroupMember.RETRY_FIRST_MS))
        assertTrue("retry needs no private key body", w.ama.store.private.isEmpty())
        assertEquals(packets, bytes(w.ama.store.packets))
        now += GroupMember.RETRY_FIRST_MS
        settle()
        assertTrue(w.yaw.member(w.g).roster!!.isAdmin(w.yaw.id))
        assertEquals(w.yaw.member(w.g).epoch, w.esi.member(w.g).epoch)
    }

    @Test fun queuedRetryCannotRenewItsDeadlineOnRestart() {
        val w = world()
        val left = now
        assertTrue(w.ama.post.leave(w.g, w.yaw.account, left))
        w.ama.store.packets.clear()
        assertTrue(w.ama.post.tick(left + GroupMember.RETRY_FIRST_MS))
        val queued = bytes(w.ama.store.packets)
        assertTrue(queued.isNotEmpty())
        w.ama.reopen()
        val expired = left + GroupMember.KEEP_MS + 1
        w.ama.store.refuse = true
        assertFalse("failed retirement remains owed", w.ama.post.tick(expired))
        w.ama.store.refuse = false
        w.ama.reopen()
        assertTrue(w.ama.post.tick(expired))
        assertEquals("no further packet was queued", queued, bytes(w.ama.store.packets))
        assertTrue(w.ama.store.commits.last().packets.isEmpty())
        w.ama.reopen()
        assertNull(w.ama.post.nextDue())
    }

    @Test fun aLostHandoverSurvivesARestartAndItsCopyExpires() {
        val w = world()
        val left = now
        assertTrue(w.ama.post.leave(w.g, w.yaw.account, now))
        val epoch = w.ama.member(w.g).epoch
        // The radio loses the envelope and the list; Esi's private key arrives, so she waits for the list.
        w.ama.store.packets.clear()
        settle()
        assertEquals("Esi still holds the old epoch", epoch, w.esi.member(w.g).epoch)
        assertEquals("Yaw too", epoch, w.yaw.member(w.g).epoch)
        // Every phone restarts.
        for (p in phones) p.reopen()
        assertEquals("the copy is due ten minutes after leaving", left + GroupMember.RETRY_FIRST_MS, w.ama.post.nextDue())
        now = left + GroupMember.RETRY_FIRST_MS
        assertTrue(w.ama.post.tick(now))
        assertEquals("the envelope again", 1, envelopes(w.ama).size)
        settle()
        assertEquals("Yaw took the epoch after the restart", epoch + 1, w.yaw.member(w.g).epoch)
        assertTrue(w.yaw.member(w.g).roster!!.isAdmin(w.yaw.id))
        assertEquals("Esi took it", epoch + 1, w.esi.member(w.g).epoch)
        // Expiry: one airing is left, but after the keeping time the copy is let go without a word.
        assertEquals(left + GroupMember.RETRY_LAST_MS, w.ama.post.nextDue())
        w.ama.reopen()
        now = left + GroupMember.KEEP_MS + 1
        assertTrue(w.ama.post.tick(now))
        assertTrue("nothing aired after expiry", w.ama.store.packets.isEmpty())
        assertNull("nothing left to do", w.ama.post.nextDue())
        w.ama.reopen()
        assertNull("and it stays gone after a restart", w.ama.post.nextDue())
        assertTrue(w.ama.post.tick(now + GroupMember.KEEP_MS))
        assertTrue(w.ama.store.packets.isEmpty())
    }

    @Test fun aHandoverIsAiredAgainAsTheSameBytesAtMostTwice() {
        val w = world()
        val left = now
        assertTrue(w.ama.post.leave(w.g, w.yaw.account, now))
        val firstEnvelopes = bytes(envelopes(w.ama))
        val firstLists = bytes(lists(w.ama))
        val position = envelopes(w.ama).single().sealed.seq
        assertEquals(1, firstEnvelopes.size)
        w.ama.store.packets.clear()
        settle() // only Esi's private key
        val aired = ArrayList<List<List<Byte>>>()
        for (at in listOf(left + GroupMember.RETRY_FIRST_MS - 1, left + GroupMember.RETRY_FIRST_MS, left + GroupMember.RETRY_FIRST_MS + 1,
                left + GroupMember.RETRY_LAST_MS - 1, left + GroupMember.RETRY_LAST_MS, left + GroupMember.RETRY_LAST_MS + 1,
                left + 2 * GroupMember.RETRY_LAST_MS, left + 3 * GroupMember.RETRY_LAST_MS)) {
            now = at
            assertTrue(w.ama.post.tick(now))
            if (w.ama.store.packets.isNotEmpty()) {
                val e = envelopes(w.ama)
                assertEquals("one envelope each time", 1, e.size)
                assertTrue("an outbox rearm, not a new row", e.single().retryEnvelope)
                assertEquals("the same chain position", position, e.single().sealed.seq)
                assertEquals("the same envelope bytes", firstEnvelopes, bytes(e))
                assertEquals("the same list bytes", firstLists, bytes(lists(w.ama)))
                aired.add(bytes(w.ama.store.packets))
            }
            w.ama.store.packets.clear() // lost again
        }
        assertEquals("aired again at most twice", GroupMember.MAX_RETRIES, aired.size)
        assertNull(w.ama.post.nextDue())
        // The bytes were never resealed, so the copy Esi and Yaw finally hear is the one Ama made when she left.
        val again = GroupMember.decode(w.ama.id, w.ama.store.saved.getValue(w.g.toList()).signer,
            { data -> w.ama.store.sign(w.g, data) }, w.g, w.ama.store.saved.getValue(w.g.toList()).state)
        assertNotNull(again)
        for (packet in firstEnvelopes + firstLists) for (p in listOf(w.esi, w.yaw)) p.post.receive(packet.toByteArray(), now)
        assertTrue("the first bytes still work", w.yaw.member(w.g).roster!!.isAdmin(w.yaw.id))
        assertEquals(w.esi.member(w.g).epoch, w.yaw.member(w.g).epoch)
    }
}
