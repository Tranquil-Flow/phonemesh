package org.phonemesh.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.phonemesh.core.account.AccountId
import org.phonemesh.core.account.Avatar
import org.phonemesh.core.account.Profile
import org.phonemesh.core.crypto.P256
import org.phonemesh.core.group.GroupMember
import org.phonemesh.core.group.GroupPost
import org.phonemesh.core.group.GroupShared
import org.phonemesh.core.group.GroupStore
import org.phonemesh.core.wire.Body
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey

/**
 * Card 3, the design note's journey on the Android app and its storage: Kofi is this phone (real Vault and SQLite
 * through AppGroupStore). Ama made the group and promoted him, then left; Kofi removes Yaw, adds his contact Abla,
 * restyles, and as the last admin hands over to Esi, promoting her, though she is not his contact. Esi reads every
 * epoch, by envelope; Yaw reads nothing after his removal. The other phones run the same group core in memory.
 */
@RunWith(AndroidJUnit4::class)
class GroupHandoverJourneyTest {
    private val core get() = TestCore.core
    @After fun tearDown() { TestCore.uninstall() }

    /** Everything the app's engine gives out, kept for delivery, while AppGroupStore keeps the change as always. */
    private class Tap(val real: GroupStore) : GroupStore by real {
        val private = ArrayList<Pair<AccountId, Body.Group>>()
        val packets = ArrayList<ByteArray>()
        override fun commit(change: GroupPost.Change): Boolean {
            val kept = real.commit(change)
            if (kept) { private.addAll(change.private); for (p in change.packets) packets.add(p.sealed.packet) }
            return kept
        }
    }

    /** One of the other phones: the group core over maps. */
    private class Phone(val name: String, val id: ByteArray) : GroupStore {
        val account: AccountId = AccountId.of(id)
        val contacts = HashMap<AccountId, ByteArray>()
        val saved = LinkedHashMap<List<Byte>, GroupStore.Saved>()
        val invites = LinkedHashMap<List<Byte>, GroupStore.Invitation>()
        val keys = HashMap<List<Byte>, PrivateKey>()
        val private = ArrayList<Pair<AccountId, Body.Group>>()
        val packets = ArrayList<ByteArray>()
        val events = ArrayList<GroupPost.Event>()
        val post = GroupPost(id, this, SecureRandom(), quietDelay = { 20_000L }, profileDelay = { 0L })
        override fun groups() = saved.keys.map { it.toByteArray() }
        override fun saved(group: ByteArray): GroupStore.Saved? = saved[group.toList()]
        override fun invitations() = invites.values.toList()
        override fun newSigner(group: ByteArray): ByteArray {
            val k = P256.generate(); keys[group.toList()] = k.private
            return P256.compress(k.public as ECPublicKey)
        }
        override fun sign(group: ByteArray, data: ByteArray): ByteArray = P256.sign(keys.getValue(group.toList()), data)
        override fun identityOf(account: AccountId) = contacts[account]
        override fun myProfile() = Profile(name, 0x336699)
        override fun myPhotoPieces(): List<ByteArray> = emptyList()
        override fun groupPhotoPieces(group: ByteArray): List<ByteArray> = emptyList()
        override fun recent(group: ByteArray, sinceMs: Long, max: Int): List<GroupShared> = emptyList()
        override fun commit(change: GroupPost.Change): Boolean {
            val g = change.group.toList()
            if (change.deleted) saved.remove(g) else change.saved?.let { saved[g] = it }
            change.invitation?.let { invites[g] = it }
            if (change.dropInvitation) invites.remove(g)
            private.addAll(change.private); for (p in change.packets) packets.add(p.sealed.packet); events.addAll(change.events)
            return true
        }
        fun member(g: ByteArray) = post.member(g)!!
    }

    private lateinit var kofi: GroupPost
    private lateinit var tap: Tap
    private lateinit var kofiAccount: AccountId
    private val phones = ArrayList<Phone>()
    private var now = 0L

    /** Private bodies (reliable, as the Postman is) and group packets to every other phone, until nothing moves. */
    private fun settle() {
        repeat(50) {
            var moved = false
            val fromKofi = tap.private.toList(); tap.private.clear()
            for ((to, body) in fromKofi) {
                val target = phones.first { it.account == to }
                assertTrue("${target.name} takes ${body.kind} from Kofi", target.post.takePrivate(kofiAccount, body, now)); moved = true
            }
            val kofiPackets = tap.packets.toList(); tap.packets.clear()
            for (pk in kofiPackets) { for (q in phones) q.post.receive(pk, now); moved = true }
            for (p in phones) {
                val private = p.private.toList(); p.private.clear()
                for ((to, body) in private) {
                    moved = true
                    if (to == kofiAccount) assertTrue("Kofi takes ${body.kind} from ${p.name}", kofi.takePrivate(p.account, body, now))
                    else { val target = phones.first { it.account == to }; assertTrue("${target.name} takes ${body.kind}", target.post.takePrivate(p.account, body, now)) }
                }
                val packets = p.packets.toList(); p.packets.clear()
                for (pk in packets) {
                    kofi.receive(pk, now)
                    for (q in phones) if (q !== p) q.post.receive(pk, now)
                    moved = true
                }
            }
            now += 1_000
            if (!moved) return
        }
    }

    private fun tickAll() {
        now += 61_000
        assertTrue("Kofi ticks", kofi.tick(now))
        for (p in phones) assertTrue("${p.name} ticks", p.post.tick(now))
        settle()
    }

    private fun texts(p: Phone, g: ByteArray) = p.events.filterIsInstance<GroupPost.Event.Message>()
        .filter { it.group.contentEquals(g) }.map { (Body.decode(it.body) as Body.Text).text }

    @Test fun journeyKofiRemovesYawAddsRestylesAndHandsOverToNonContactEsi() {
        TestCore.install(language = "en-US", voices = listOf("en-US"), connected = false)
        val (amaPerson, _) = PersonFixture.meet("Ama")
        val (ablaPerson, _) = PersonFixture.meet("Abla")
        TestCore.onMain {
            now = System.currentTimeMillis()
            val me = core.accounts.identity
            kofiAccount = AccountId.of(me)
            tap = Tap(core.groupStore)
            kofi = GroupPost(me, tap, SecureRandom(), quietDelay = { 20_000L }, profileDelay = { 0L })
            val ama = Phone("Ama", amaPerson.keys.identity)
            val abla = Phone("Abla", ablaPerson.keys.identity)
            val esi = Phone("Esi", P256.compress(P256.generate().public as ECPublicKey))
            val yaw = Phone("Yaw", P256.compress(P256.generate().public as ECPublicKey))
            phones.addAll(listOf(ama, esi, yaw, abla))
            // Ama knows everyone; Esi and Yaw know only Ama; Abla knows only Kofi. Kofi's contacts are the app's: Ama, Abla.
            ama.contacts[kofiAccount] = me
            for (p in listOf(esi, yaw)) { ama.contacts[p.account] = p.id; p.contacts[ama.account] = ama.id }
            abla.contacts[kofiAccount] = me
            assertNull("Esi is not Kofi's contact", core.groupStore.identityOf(esi.account))
            assertNull("Yaw is not Kofi's contact", core.groupStore.identityOf(yaw.account))
            assertNotNull("Ama is", core.groupStore.identityOf(ama.account))

            val g = ama.post.create("Puits", 0x2E7D32, Avatar.Letter, false, listOf(kofiAccount, esi.account, yaw.account), now)!!
            settle()
            assertTrue("Kofi joins on the app", kofi.join(core.groupStore.invitations().single { it.invite.group.contentEquals(g) }, now))
            for (p in listOf(esi, yaw)) assertTrue(p.post.join(p.invites.values.single(), now))
            settle(); tickAll(); tickAll()
            assertEquals(GroupMember.State.ACTIVE, kofi.member(g)!!.state)

            // Ama promotes Kofi and leaves: Kofi is the last admin, and drops her in his own epoch.
            assertTrue(ama.post.makeAdmin(g, kofiAccount, now)); settle(); tickAll()
            assertTrue(kofi.member(g)!!.roster!!.isAdmin(me))
            assertTrue(ama.post.leave(g, null, now)); settle(); tickAll(); tickAll()
            assertNull("Ama is off Kofi's list", kofi.member(g)!!.roster!!.member(ama.id))
            val epochs = ArrayList<Long>()
            fun inStep(what: String) {
                val k = kofi.member(g)!!
                assertEquals("$what: Esi holds Kofi's epoch", k.epoch, esi.member(g).epoch)
                assertArrayEquals("$what: Esi holds Kofi's list", k.safetyCode(), esi.member(g).safetyCode())
                epochs.add(k.epoch)
            }
            inStep("Ama left")

            // Kofi removes Yaw: Esi is reached by an envelope, Yaw by nothing.
            assertTrue("Kofi removes Yaw", kofi.remove(g, yaw.account, now)); settle(); tickAll()
            inStep("Yaw removed")
            val yawEpoch = yaw.member(g).epoch
            assertTrue("Yaw holds an older epoch", yawEpoch < kofi.member(g)!!.epoch)
            assertNull(esi.member(g).roster!!.member(yaw.id))

            // Kofi adds his contact Abla.
            assertTrue("Kofi invites Abla", kofi.invite(g, listOf(abla.account), now)); settle()
            assertTrue(abla.post.join(abla.invites.values.single(), now)); settle(); tickAll(); tickAll()
            inStep("Abla added")
            assertEquals(kofi.member(g)!!.epoch, abla.member(g).epoch)

            // Kofi restyles.
            assertTrue("Kofi restyles", kofi.restyle(g, "Puits du marché", 0x1565C0, Avatar.Letter, false, now)); settle(); tickAll()
            inStep("restyled")
            assertEquals("Puits du marché", esi.member(g).roster!!.name)

            // Kofi hands over to Esi, promoting her, without ever adding her as a contact.
            assertNull(core.groupStore.identityOf(esi.account))
            assertTrue("Kofi hands over to Esi", kofi.leave(g, esi.account, now)); settle()
            assertEquals(GroupMember.State.LEFT, kofi.member(g)!!.state)
            val e = esi.member(g)
            assertEquals("Esi took the handover", epochs.last() + 1, e.epoch)
            assertTrue("Esi is the admin", e.roster!!.isAdmin(esi.id))
            assertEquals(listOf(esi.id.toList()), e.roster!!.members.filter { it.admin }.map { it.identity.toList() })
            assertArrayEquals(e.safetyCode(), abla.member(g).safetyCode())
            for (i in 1 until epochs.size) assertTrue("Esi read every epoch in turn", epochs[i] > epochs[i - 1])

            // Esi runs the group; Abla reads her, Yaw reads nothing new.
            tickAll()
            assertNotNull(esi.post.send(g, listOf(Body.encode(Body.Text("fr", "Je suis là")) to false), 7L, now)); settle()
            assertTrue("Abla reads Esi", "Je suis là" in texts(abla, g))
            assertTrue("Yaw reads nothing new", "Je suis là" !in texts(yaw, g))
            assertEquals("Yaw stays at the epoch he was removed from", yawEpoch, yaw.member(g).epoch)
            assertTrue("Yaw never held a later list", yaw.events.filterIsInstance<GroupPost.Event.ListChanged>().none { it.epoch > yawEpoch })
            // This phone keeps the group as left, in its own storage.
            val reopened = GroupPost(me, AppGroupStore(core.history, core.accounts, Vault()))
            assertEquals(GroupMember.State.LEFT, reopened.member(g)!!.state)
        }
    }
}
