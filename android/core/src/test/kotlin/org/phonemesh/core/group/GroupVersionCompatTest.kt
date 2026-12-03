package org.phonemesh.core.group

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
import org.phonemesh.core.v012.group.GroupMember as OldMember
import org.phonemesh.core.v012.group.GroupPost as OldPost
import org.phonemesh.core.v012.group.GroupShared as OldShared
import org.phonemesh.core.v012.group.GroupStore as OldStore

/**
 * Card 3, old and new versions in one group, both directions. The v0.1.2 phones run the group core of the prepared
 * v0.1.2 candidate `10492845` (a frozen copy under `org.phonemesh.core.v012.group`), and the v0.1.3 phones this tree's;
 * they meet only through bytes: private bodies and group packets.
 */
class GroupVersionCompatTest {
    private fun pub(k: KeyPair) = P256.compress(k.public as ECPublicKey)

    private abstract inner class Node(val name: String) {
        val identity = P256.generate()
        val id = pub(identity)
        val account = AccountId.of(id)
        val contacts = HashMap<AccountId, ByteArray>()
        val profile = Profile(name, 0x336699)
        private val signing = HashMap<List<Byte>, PrivateKey>()
        /** What this phone's engine gave out to send, for [settle] to deliver. */
        val outPrivate = ArrayList<Pair<AccountId, Body.Group>>()
        val outPackets = ArrayList<ByteArray>()
        fun know(vararg others: Node) = others.forEach { contacts[it.account] = it.id }
        fun newSigner(group: ByteArray): ByteArray { val k = P256.generate(); signing[group.toList()] = k.private; return pub(k) }
        fun sign(group: ByteArray, data: ByteArray): ByteArray = P256.sign(signing.getValue(group.toList()), data)
        abstract fun takePrivate(from: AccountId, body: Body.Group, now: Long): Boolean
        abstract fun receive(packet: ByteArray, now: Long): Boolean
        abstract fun tick(now: Long): Boolean
        abstract fun joinInvitation(now: Long): Boolean
    }

    /** A v0.1.3 phone: this tree's group core. */
    private inner class NewPhone(name: String) : Node(name) {
        val store = NewStore(this)
        val post = GroupPost(id, store, SecureRandom(), quietDelay = { 20_000L }, profileDelay = { 0L })
        override fun takePrivate(from: AccountId, body: Body.Group, now: Long) = post.takePrivate(from, body, now)
        override fun receive(packet: ByteArray, now: Long) = post.receive(packet, now)
        override fun tick(now: Long) = post.tick(now)
        override fun joinInvitation(now: Long) = post.join(store.invites.values.single(), now)
    }

    private inner class NewStore(val phone: NewPhone) : GroupStore {
        val saved = LinkedHashMap<List<Byte>, GroupStore.Saved>()
        val invites = LinkedHashMap<List<Byte>, GroupStore.Invitation>()
        val events = ArrayList<GroupPost.Event>()
        override fun groups() = saved.keys.map { it.toByteArray() }
        override fun saved(group: ByteArray): GroupStore.Saved? = saved[group.toList()]
        override fun invitations() = invites.values.toList()
        override fun newSigner(group: ByteArray) = phone.newSigner(group)
        override fun sign(group: ByteArray, data: ByteArray) = phone.sign(group, data)
        override fun identityOf(account: AccountId) = phone.contacts[account]
        override fun myProfile() = phone.profile
        override fun myPhotoPieces(): List<ByteArray> = emptyList()
        override fun groupPhotoPieces(group: ByteArray): List<ByteArray> = emptyList()
        override fun recent(group: ByteArray, sinceMs: Long, max: Int): List<GroupShared> = emptyList()
        override fun commit(change: GroupPost.Change): Boolean {
            val g = change.group.toList()
            if (change.deleted) saved.remove(g) else change.saved?.let { saved[g] = it }
            change.invitation?.let { invites[g] = it }
            if (change.dropInvitation) invites.remove(g)
            phone.outPrivate += change.private; change.packets.mapTo(phone.outPackets) { it.sealed.packet }; events += change.events
            return true
        }
    }

    /** A v0.1.2 phone: the group core of `10492845`. */
    private inner class OldPhone(name: String) : Node(name) {
        val store = OldMapStore(this)
        val post = OldPost(id, store, SecureRandom(), quietDelay = { 20_000L }, profileDelay = { 0L })
        override fun takePrivate(from: AccountId, body: Body.Group, now: Long) = post.takePrivate(from, body, now)
        override fun receive(packet: ByteArray, now: Long) = post.receive(packet, now)
        override fun tick(now: Long) = post.tick(now)
        override fun joinInvitation(now: Long) = post.join(store.invites.values.single(), now)
    }

    private inner class OldMapStore(val phone: OldPhone) : OldStore {
        val saved = LinkedHashMap<List<Byte>, OldStore.Saved>()
        val invites = LinkedHashMap<List<Byte>, OldStore.Invitation>()
        val events = ArrayList<OldPost.Event>()
        val commits = ArrayList<OldPost.Change>()
        override fun groups() = saved.keys.map { it.toByteArray() }
        override fun saved(group: ByteArray): OldStore.Saved? = saved[group.toList()]
        override fun invitations() = invites.values.toList()
        override fun newSigner(group: ByteArray) = phone.newSigner(group)
        override fun sign(group: ByteArray, data: ByteArray) = phone.sign(group, data)
        override fun identityOf(account: AccountId) = phone.contacts[account]
        override fun myProfile() = phone.profile
        override fun myPhotoPieces(): List<ByteArray> = emptyList()
        override fun groupPhotoPieces(group: ByteArray): List<ByteArray> = emptyList()
        override fun recent(group: ByteArray, sinceMs: Long, max: Int): List<OldShared> = emptyList()
        override fun commit(change: OldPost.Change): Boolean {
            commits += change
            val g = change.group.toList()
            if (change.deleted) saved.remove(g) else change.saved?.let { saved[g] = it }
            change.invitation?.let { invites[g] = it }
            if (change.dropInvitation) invites.remove(g)
            phone.outPrivate += change.private; change.packets.mapTo(phone.outPackets) { it.sealed.packet }; events += change.events
            return true
        }
    }

    private val nodes = ArrayList<Node>()
    private var now = 1_000_000L

    private fun settle() {
        repeat(50) {
            var moved = false
            for (p in nodes) {
                val private = p.outPrivate.toList(); p.outPrivate.clear()
                for ((to, body) in private) {
                    val target = nodes.single { it.account == to }
                    assertTrue("${target.name} takes ${body.kind}", target.takePrivate(p.account, body, now)); moved = true
                }
                val packets = p.outPackets.toList(); p.outPackets.clear()
                for (pk in packets) { for (q in nodes) if (q !== p) q.receive(pk, now); moved = true }
            }
            now += 1_000
            if (!moved) return
        }
    }

    private fun tickAll() { now += 61_000; for (p in nodes) assertTrue("${p.name} ticks", p.tick(now)); settle() }

    /** [admin] makes "Puits" with [others], all its contacts; they join and announce what their version announces. */
    private fun mixed(admin: Node, vararg others: Node): ByteArray {
        nodes += admin; nodes.addAll(others)
        admin.know(*others); for (o in others) o.know(admin)
        val people = others.map { it.account }
        val g = when (admin) {
            is NewPhone -> admin.post.create("Puits", 0x2E7D32, Avatar.Letter, false, people, now)!!
            is OldPhone -> admin.post.create("Puits", 0x2E7D32, Avatar.Letter, false, people, now)!!
            else -> throw IllegalStateException()
        }
        settle()
        for (o in others) assertTrue("${o.name} joins", o.joinInvitation(now))
        settle(); tickAll(); tickAll()
        return g
    }

    private fun text(s: String) = Body.encode(Body.Text("fr", s))

    @Test fun v013RelayedPacketsAreDroppedByTheV012CoreWithoutEventsOrReceipts() = verifyOldReader()

    @Test fun oldReaderConsumesEachControlExactlyOnce() = verifyOldReader(checkConsumption = true)

    private fun verifyOldReader(checkConsumption: Boolean = false) {
        val ama = NewPhone("Ama"); val kofi = OldPhone("Kofi"); val esi = NewPhone("Esi")
        val g = mixed(ama, kofi, esi)
        assertEquals(OldMember.State.ACTIVE, kofi.post.member(g)!!.state)
        assertNotNull("Ama holds Esi's box key", ama.post.member(g)!!.boxKeyOf(esi.id))
        // A chat message, and Kofi's receipt for it: Kofi owes no receipt before the v0.1.3 packets come.
        assertNotNull(ama.post.send(g, listOf(text("bonjour") to false), 1L, now))
        settle(); tickAll()
        val held = kofi.post.member(g)!!
        assertNull("Kofi owes no receipt", held.receipt())
        val epoch = held.epoch
        // Packets made by v0.1.3, one of each relayed op, each on its maker's own radio chain of the epoch Kofi holds.
        val a = ama.post.member(g)!!
        val list = a.roster!!
        val envelope = a.newEpoch(GroupRoster("Puits 2", list.colour, list.members, list.avatar, list.recentForNew), now,
            envelopeFor = listOf(esi.id)).envelopes.single()
        val e = esi.post.member(g)!!
        val boxKey = e.makeAndAnnounceBoxKey(now).second
        val ask = e.sealBody(GroupRelayedControl.Ask(list.indexOf(ama.id), epoch + 1).encode())
        val control = e.seal(GroupBody.MESSAGE, text("contrôle"))
        val leave = e.relayLeave()
        assertNotNull(leave)
        val relayed = listOf(GroupEnvelope.OP to envelope.packet, GroupBoxKey.OP to boxKey.packet,
            GroupRelayedControl.ASK to ask.packet, GroupRelayedControl.LEAVE to leave!!.packet)
        kofi.store.events.clear()
        val commits = kofi.store.commits.size
        for ((op, packet) in relayed) {
            val consumed = kofi.receive(packet, now)
            if (checkConsumption) {
                assertTrue("op $op consumed", consumed)
                assertFalse("op $op replay", kofi.receive(packet, now))
            }
            assertTrue("op $op: no event on the v0.1.2 phone", kofi.store.events.isEmpty())
        }
        val changes = kofi.store.commits.drop(commits)
        if (checkConsumption) assertEquals("one commit per original", relayed.size, changes.size)
        assertTrue("no change carried an event", changes.all { it.events.isEmpty() })
        assertTrue("nothing was sent back", changes.all { it.packets.isEmpty() && it.private.isEmpty() } && kofi.outPackets.isEmpty())
        val after = kofi.post.member(g)!!
        assertNull("no receipt owed for them", after.receipt())
        assertNull("no receipt due", kofi.store.saved.getValue(g.toList()).receiptDue)
        assertEquals("the epoch held is unchanged", epoch, after.epoch)
        assertTrue("Kofi still writes in it", after.canSend)
        assertTrue("nobody is marked as leaving", after.leaving().isEmpty())
        // Positive control: an ordinary message from the same v0.1.3 chain is read, and earns a receipt.
        assertTrue(kofi.receive(control.packet, now))
        val read = kofi.store.events.filterIsInstance<OldPost.Event.Message>()
        assertEquals(listOf("contrôle"), read.map { (Body.decode(it.body) as Body.Text).text })
        assertNotNull("a receipt is due for the message", kofi.store.saved.getValue(g.toList()).receiptDue)
    }

    @Test fun aV013PhoneRefusesUnsupportedOrMalformedV012Traffic() {
        val ama = NewPhone("Ama"); val kofi = OldPhone("Kofi"); val esi = NewPhone("Esi")
        val g = mixed(ama, kofi, esi)
        // In step with the v0.1.2 phone first: its ordinary message is read (the positive control).
        assertNotNull(kofi.post.send(g, listOf(text("bonjour") to false), 2L, now))
        settle()
        assertEquals(listOf("bonjour"), ama.store.events.filterIsInstance<GroupPost.Event.Message>().map { (Body.decode(it.body) as Body.Text).text })
        tickAll()
        val before = ama.post.member(g)!!
        val epoch = before.epoch
        assertNull("a v0.1.2 phone announces no box key", before.boxKeyOf(kofi.id))
        ama.store.events.clear()
        // What a v0.1.2 phone (or a modified one) could put on its own chain: ops v0.1.2 never sends, badly formed.
        val k = kofi.post.member(g)!!
        val index = before.roster!!.indexOf(ama.id)
        val forged = listOf(
            "an envelope that opens with no key" to k.sealUnchecked(GroupEnvelope.OP, ByteArray(GroupEnvelope.SIZE - 1) { 7 }, hub = false),
            "a box key of the wrong size" to k.sealUnchecked(GroupBoxKey.OP, ByteArray(10) { 3 }, hub = false),
            "an Ask of an unknown version" to k.sealUnchecked(GroupRelayedControl.ASK, byteArrayOf(2, index.toByte(), 0, 0, 0, (epoch + 1).toByte()), hub = false),
            "a Leave naming nobody" to k.sealUnchecked(GroupRelayedControl.LEAVE, byteArrayOf(1, 19, 0, 0, 0, epoch.toByte()), hub = false),
            "a Leave with a short body" to k.sealUnchecked(GroupRelayedControl.LEAVE, byteArrayOf(1, index.toByte()), hub = false),
            "an op no version knows" to k.sealUnchecked(200, byteArrayOf(1, 2, 3), hub = false),
            "a list part on a member's chain" to k.sealUnchecked(GroupBody.ROSTER, byteArrayOf(0, 1, 2, 3), hub = false),
        )
        for ((what, sealed) in forged) {
            ama.receive(sealed.packet, now)
            assertTrue("$what: no event", ama.store.events.isEmpty())
        }
        // Badly formed private bodies from the same v0.1.2 contact are refused, so its session does not count them.
        assertFalse("a cut key", ama.takePrivate(kofi.account, Body.Group(GroupControl.KEY, ByteArray(20)), now))
        assertFalse("an Ask of another version", ama.takePrivate(kofi.account, Body.Group(GroupControl.ASK, byteArrayOf(2) + g + ByteArray(4)), now))
        assertFalse("a short Leave", ama.takePrivate(kofi.account, Body.Group(GroupControl.LEAVE, byteArrayOf(1) + g), now))
        val after = ama.post.member(g)!!
        assertEquals("the epoch is unchanged", epoch, after.epoch)
        assertNull("no box key was taken", after.boxKeyOf(kofi.id))
        assertTrue("nobody is marked as leaving", after.leaving().isEmpty())
        assertNull("no key waits", after.waitingOn())
        assertTrue(after.canSend)
        val saved = ama.store.saved.getValue(g.toList())
        assertNull("no batch armed", saved.adminDue)
        assertNull("no receipt due", saved.receiptDue)
        assertTrue(ama.store.events.isEmpty())
    }

    @Test fun aV013PhoneReadsValidV012Traffic() {
        // A v0.1.2 admin and two v0.1.3 members: invitation, join, epoch, list, messages both ways, receipts, a change.
        val ama = OldPhone("Ama"); val kofi = NewPhone("Kofi"); val esi = NewPhone("Esi")
        val g = mixed(ama, kofi, esi)
        for (p in listOf(kofi, esi)) {
            val m = p.post.member(g)!!
            assertEquals("${p.name} took the v0.1.2 epoch", GroupMember.State.ACTIVE, m.state)
            assertTrue(m.roster!!.isAdmin(ama.id))
            assertEquals(ama.post.member(g)!!.epoch, m.epoch)
        }
        assertTrue("names arrived from the v0.1.2 phone",
            kofi.store.events.filterIsInstance<GroupPost.Event.ProfileOf>().any { it.member == ama.account && it.profile.name == "Ama" })
        val sent = ama.post.send(g, listOf(text("bonjour") to false), 1L, now)!!.single()
        settle()
        for (p in listOf(kofi, esi)) assertEquals("bonjour",
            (Body.decode(p.store.events.filterIsInstance<GroupPost.Event.Message>().last().body) as Body.Text).text)
        assertNotNull(kofi.post.send(g, listOf(text("merci") to false), 2L, now))
        settle()
        assertEquals("merci", (Body.decode(ama.store.events.filterIsInstance<OldPost.Event.Message>().last().body) as Body.Text).text)
        tickAll()
        // The v0.1.3 receipts for Ama's message are read by v0.1.2, and Ama's own receipt by v0.1.3.
        assertTrue(ama.store.events.filterIsInstance<OldPost.Event.Delivered>().any { it.member == kofi.account && it.entry.covers(sent.sealed.seq) })
        assertTrue(kofi.store.events.filterIsInstance<GroupPost.Event.Delivered>().any { it.member == ama.account })
        // A change made by the v0.1.2 admin reaches both v0.1.3 members.
        assertTrue(ama.post.restyle(g, "Puits 2", 0x2E7D32, Avatar.Letter, false, now))
        settle()
        for (p in listOf(kofi, esi)) assertEquals("Puits 2", p.post.member(g)!!.roster!!.name)
        assertEquals(ama.post.member(g)!!.epoch, esi.post.member(g)!!.epoch)
    }
}
