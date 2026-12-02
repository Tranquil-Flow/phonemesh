package org.phonemesh.core.group

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.phonemesh.core.account.AccountId
import org.phonemesh.core.account.Avatar
import org.phonemesh.core.account.Profile
import org.phonemesh.core.crypto.P256
import org.phonemesh.core.wire.Body
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey

/**
 * Card 3: the app says "The group goes to …" only when leaving really hands the group over (decision 72 d). In a group
 * of two the last admin's leave dialog still names the other person, but leaving ends that group for them (G4): no one
 * takes it over, so [GroupPost.handsOver] is false there and [GroupPost.leave] takes the plain leave path.
 */
class GroupHandsOverTest {
    private class Phone(val name: String) : GroupStore {
        val id: ByteArray = P256.compress(P256.generate().public as ECPublicKey)
        val account: AccountId = AccountId.of(id)
        val contacts = HashMap<AccountId, ByteArray>()
        val saved = LinkedHashMap<List<Byte>, GroupStore.Saved>()
        val invites = LinkedHashMap<List<Byte>, GroupStore.Invitation>()
        val keys = HashMap<List<Byte>, PrivateKey>()
        val private = ArrayList<Pair<AccountId, Body.Group>>()
        val packets = ArrayList<GroupPost.Packet>()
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
            private += change.private; packets += change.packets
            return true
        }
        fun member(g: ByteArray) = post.member(g)!!
    }

    private val phones = ArrayList<Phone>()
    private var now = 1_000_000L

    private fun settle() {
        repeat(50) {
            var moved = false
            for (p in phones) {
                val private = p.private.toList(); p.private.clear()
                for ((to, body) in private) {
                    val target = phones.single { it.account == to }
                    assertTrue("${target.name} takes ${body.kind}", target.post.takePrivate(p.account, body, now)); moved = true
                }
                val packets = p.packets.toList(); p.packets.clear()
                for (pk in packets) { for (q in phones) if (q !== p) q.post.receive(pk.sealed.packet, now); moved = true }
            }
            now += 1_000
            if (!moved) return
        }
    }

    private fun tickAll() { now += 61_000; for (p in phones) assertTrue("${p.name} ticks", p.post.tick(now)); settle() }

    /** Ama makes a group with her contacts [others], who all join; every phone knows Ama and Ama knows them. */
    private fun group(vararg others: Phone): ByteArray {
        val ama = phones.first()
        for (p in others) { ama.contacts[p.account] = p.id; p.contacts[ama.account] = ama.id }
        val g = ama.post.create("Puits", 0x2E7D32, Avatar.Letter, false, others.map { it.account }, now)!!
        settle()
        for (p in others) assertTrue(p.post.join(p.invites.values.single(), now))
        settle(); tickAll(); tickAll()
        assertEquals(others.size + 1, ama.member(g).roster!!.members.size)
        return g
    }

    @Test fun inAGroupOfTwoTheLastAdminLeavingHandsNothingOver() {
        val ama = Phone("Ama"); val kofi = Phone("Kofi")
        phones += listOf(ama, kofi)
        val g = group(kofi)
        assertFalse("no one takes over a group of two", ama.post.handsOver(g, kofi.account))
        assertTrue(ama.post.leave(g, kofi.account, now))
        settle()
        assertEquals("Kofi's group ended: it was not handed to him", GroupMember.State.ENDED, kofi.member(g).state)
    }

    @Test fun theLastAdminOfALargerGroupHandsItToTheNamedMemberOnly() {
        val ama = Phone("Ama"); val kofi = Phone("Kofi"); val esi = Phone("Esi"); val stranger = Phone("Yaw")
        phones += listOf(ama, kofi, esi)
        val g = group(kofi, esi)
        assertTrue("Kofi takes it over", ama.post.handsOver(g, kofi.account))
        assertTrue("so does Esi", ama.post.handsOver(g, esi.account))
        assertFalse("no one named", ama.post.handsOver(g, null))
        assertFalse("not a member", ama.post.handsOver(g, stranger.account))
        assertFalse("not this phone itself", ama.post.handsOver(g, ama.account))
        assertFalse("a member is not an admin", kofi.post.handsOver(g, esi.account))
        assertFalse("not a group here", ama.post.handsOver(ByteArray(16), kofi.account))
        assertTrue(ama.post.leave(g, kofi.account, now))
        settle()
        assertEquals(GroupMember.State.ACTIVE, kofi.member(g).state)
        assertTrue("it was handed to Kofi", kofi.member(g).roster!!.isAdmin(kofi.id))
        assertFalse("and it is not handed over again once left", ama.post.handsOver(g, esi.account))
    }

    @Test fun withAnotherAdminLeavingHandsNothingOver() {
        val ama = Phone("Ama"); val kofi = Phone("Kofi"); val esi = Phone("Esi")
        phones += listOf(ama, kofi, esi)
        val g = group(kofi, esi)
        assertTrue(ama.post.makeAdmin(g, kofi.account, now)); settle(); tickAll()
        assertTrue(ama.member(g).roster!!.isAdmin(kofi.id))
        assertFalse("Kofi is already an admin", ama.post.handsOver(g, esi.account))
    }
}
