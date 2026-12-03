package org.phonemesh.core.group

import org.phonemesh.core.PictureWire
import org.phonemesh.core.account.AccountId
import org.phonemesh.core.account.Avatar
import org.phonemesh.core.account.Profile
import org.phonemesh.core.wire.Body

/**
 * What [GroupPost] keeps. The app backs it with the sealed history and the Vault; tests with maps. [commit] applies a
 * whole [GroupPost.Change] in one transaction or nothing, so state is saved before anything leaves (review C8).
 */
interface GroupStore {
    /**
     * A group's name, colour, picture and setting before its first list (the maker's choice, or an invitation's), so
     * a group nobody has joined yet still shows (decision 72).
     */
    class Draft(val name: String, val colour: Int, val avatar: Avatar, val recentForNew: Boolean)

    /** A group's saved state: [state] is [GroupMember.encode]; [signer] this phone's public signing key for it. */
    class Saved(
        group: ByteArray, state: ByteArray, signer: ByteArray,
        /** People an admin invited who have not joined yet (account, identity key). */
        invited: List<Pair<AccountId, ByteArray>> = emptyList(),
        /** When this phone's next receipt goes, if one waits. */
        val receiptDue: Long? = null,
        /** When this phone's profile (and photo) goes to the group again, if it waits. */
        val profileDue: Long? = null,
        val draft: Draft? = null,
        /** When an admin's next epoch for people who joined or left is due (joins are batched), if one waits. */
        val adminDue: Long? = null,
        /** The epoch this phone last asked an admin to send again (asked once by itself). */
        val askedEpoch: Long = 0,
    ) {
        val group: ByteArray = group.copyOf()
        val state: ByteArray = state.copyOf()
        val signer: ByteArray = signer.copyOf()
        val invited: List<Pair<AccountId, ByteArray>> = invited.map { it.first to it.second.copyOf() }
    }

    /** An invitation shown with Join and Ignore (decision 72 c). */
    class Invitation(val from: AccountId, fromIdentity: ByteArray, val invite: GroupControl.Invite, val at: Long) {
        val fromIdentity: ByteArray = fromIdentity.copyOf()
    }

    fun groups(): List<ByteArray>
    fun saved(group: ByteArray): Saved?
    fun invitations(): List<Invitation>
    /** A new private signing key for [group], kept by the app; returns its public key (33 bytes). */
    fun newSigner(group: ByteArray): ByteArray
    /** Signs [data] with this phone's signing key for [group] (raw r || s). */
    fun sign(group: ByteArray, data: ByteArray): ByteArray
    /** A contact's identity key, or null when [account] is not a contact. */
    fun identityOf(account: AccountId): ByteArray?

    /** This phone's profile, if it has one. */
    fun myProfile(): Profile?
    /** This phone's photo as pieces sized for a group packet (head first), when its picture is a photo. */
    fun myPhotoPieces(): List<ByteArray>
    /** [group]'s photo as pieces sized for a group packet (head first), when its picture is a photo this phone has. */
    fun groupPhotoPieces(group: ByteArray): List<ByteArray>
    /** Messages to share with people who just joined (decision 74): newer than [sinceMs], at most [max], oldest first. */
    fun recent(group: ByteArray, sinceMs: Long, max: Int): List<GroupShared>
    /** All of [change] or nothing; false when refused. */
    fun commit(change: GroupPost.Change): Boolean
}

/**
 * The private-group engine (v0.1.2, draft GK4, decisions 47, 66, 69, 72, 74), pure Kotlin like the Postman:
 * invitations, joining, epochs, sending, reading, receipts, profiles, pictures and leaving, on top of [GroupMember].
 * It never sends: each call builds a [Change] that the store commits in one transaction; the app then gives the
 * private bodies to the Postman and the packets to the radio and a hub. Times are milliseconds. One caller at a time.
 */
class GroupPost(
    private val me: ByteArray,
    private val store: GroupStore,
    private val random: java.security.SecureRandom = java.security.SecureRandom(),
    private val quietDelay: () -> Long = { MIN_QUIET_MS + random.nextInt((MAX_QUIET_MS - MIN_QUIET_MS + 1).toInt()) },
    private val profileDelay: () -> Long = { random.nextInt((MAX_PROFILE_DELAY_MS + 1).toInt()).toLong() },
) {
    /**
     * A group packet to send: by radio and to a hub, or ([hubOnly]) only to a hub (decisions 64, 69). [messageId] links
     * a chat message; [audience] is how many others were on the list when it was sealed ("of M").
     */
    class Packet(val group: ByteArray, val sealed: GroupMember.Sealed, val hubOnly: Boolean, val messageId: Long? = null, val audience: Int = 0,
                 /** The [GroupBody] op it carries (a list part for [GroupBody.ROSTER]). */
                 val op: Int = GroupBody.MESSAGE,
                 /** An identical retained radio envelope: rearm its existing outbox row, never insert a new one. */
                 val retryEnvelope: Boolean = false,
                 /** Last eligible transmission time for a departing admin’s envelopes and roster. */
                 val sendUntil: Long? = null)

    /** Something the app shows or records, in the same transaction as the state that read it. */
    sealed class Event {
        abstract val group: ByteArray
        /** A message (an app body, as a private one), or a recent message an admin shared ([shared] set; decision 74). */
        class Message(override val group: ByteArray, val sender: AccountId, val body: ByteArray, val epoch: Long, val seq: Long,
                      val oldEpoch: Boolean, val hub: Boolean, val shared: GroupShared? = null,
                      /** The packet's on-air code: the sender names its own bubble by it, so replies and reactions match. */
                      val code: ByteArray = ByteArray(0)) : Event()
        class ProfileOf(override val group: ByteArray, val member: AccountId, val profile: Profile) : Event()
        /** [member]'s receipt for this phone's radio chain in [epoch]: which of its positions they read. */
        class Delivered(override val group: ByteArray, val member: AccountId, val epoch: Long, val entry: GroupReceipt.Entry) : Event()
        /** A piece of [sender]'s photo, or of the group photo ([ofGroup]; only from an admin). */
        class Photo(override val group: ByteArray, val sender: AccountId, val ofGroup: Boolean, val piece: ByteArray) : Event()
        /** A new list: who joined and who left since the list before. */
        class ListChanged(override val group: ByteArray, val epoch: Long, val roster: GroupRoster, val joined: List<AccountId>, val left: List<AccountId>) : Event()
        class StateChanged(override val group: ByteArray, val state: GroupMember.State, val successor: AccountId? = null) : Event()
        class InvitationArrived(override val group: ByteArray, val from: AccountId) : Event()
        /** An epoch did not start because keys go privately and these members are not contacts (review G9-7). */
        class CannotReach(override val group: ByteArray, val people: List<AccountId>) : Event()
        /** The only other person of a two-person group ([by]) left: the group ended on this phone (G4, review G9-14). */
        class Ended(override val group: ByteArray, val by: AccountId) : Event()
    }

    /**
     * One transaction: the group's new [saved] state (or [deleted]), an [invitation] to keep or [dropInvitation],
     * private bodies for contacts, group packets and events. Private bodies may go twice after a crash: receivers take
     * each twice without harm.
     */
    class Change(
        val group: ByteArray,
        val saved: GroupStore.Saved? = null,
        val deleted: Boolean = false,
        val invitation: GroupStore.Invitation? = null,
        val dropInvitation: Boolean = false,
        val private: List<Pair<AccountId, Body.Group>> = emptyList(),
        val packets: List<Packet> = emptyList(),
        val events: List<Event> = emptyList(),
    )

    /** One group opened for a change: its member state and what the change will hold. */
    private inner class Open(val saved: GroupStore.Saved, val member: GroupMember) {
        val group: ByteArray get() = saved.group
        var invited = saved.invited.toMutableList()
        var receiptDue = saved.receiptDue
        var profileDue = saved.profileDue
        var draft = saved.draft
        var adminDue = saved.adminDue
        var askedEpoch = saved.askedEpoch
        val private = ArrayList<Pair<AccountId, Body.Group>>()
        val packets = ArrayList<Packet>()
        val events = ArrayList<Event>()
        val epochBefore = member.epoch
        val stateBefore = member.state
        fun change(dropInvitation: Boolean = false) = Change(
            group, GroupStore.Saved(group, member.encode(), saved.signer, invited, receiptDue, profileDue, draft, adminDue, askedEpoch),
            dropInvitation = dropInvitation, private = private, packets = packets, events = events,
        )
        fun send(op: Int, body: ByteArray, hubOnly: Boolean, messageId: Long? = null) {
            val sealed = member.seal(op, body, hub = hubOnly)
            packets += Packet(group, sealed, hubOnly, messageId, (member.roster?.members?.size ?: 1) - 1, op)
        }
    }

    private fun open(group: ByteArray): Open? {
        val saved = store.saved(group) ?: return null
        val m = GroupMember.decode(me, saved.signer, { store.sign(group, it) }, group, saved.state) ?: return null
        val opened = Open(saved, m)
        // Rewrite legacy skipped keys before exposing this reader, even if the group stays idle.
        if (m.requiresReaderRewrite && !store.commit(opened.change())) return null
        return opened
    }

    private fun account(identity: ByteArray) = AccountId.of(identity)

    // ---- the codes this phone reads (review G9-6): kept in memory so a packet for no group of this phone costs no decode

    /** On-air code (its first 8 bytes) -> the group that reads it. Never saved; rebuilt by [expectedCodes] and after each change a group makes. */
    private val codeOwner = HashMap<Long, ByteArray>()
    private val codesOf = HashMap<List<Byte>, List<Long>>()
    private var indexed = false

    private fun codeKey(code: ByteArray): Long = java.nio.ByteBuffer.wrap(code, 0, 8).long

    private fun index(group: ByteArray, member: GroupMember, now: Long) {
        unindex(group)
        val keys = member.expectedCodes(now).map(::codeKey)
        for (k in keys) codeOwner[k] = group.copyOf()
        codesOf[group.toList()] = keys
    }

    private fun unindex(group: ByteArray) {
        codesOf.remove(group.toList())?.forEach { k -> if (codeOwner[k]?.contentEquals(group) == true) codeOwner.remove(k) }
    }

    /** Saves [o]'s change; when the store keeps it, the codes this group reads are worked out again from the member in hand. */
    private fun commit(o: Open, now: Long, change: Change? = null): Boolean {
        // Indexing also expires state: persist the whole-Issued cleanup before building the save.
        o.member.expireIssued(now)
        o.member.expireOldReaders(now)
        val savedChange = change ?: o.change()
        if (!store.commit(savedChange)) return false
        if (savedChange.deleted) unindex(o.group) else index(o.group, o.member, now)
        return true
    }

    /** The name, colour and picture a group shows now: its list's, else its draft's. */
    fun looks(group: ByteArray): GroupStore.Draft? {
        val o = open(group) ?: return null
        return o.member.roster?.let { GroupStore.Draft(it.name, it.colour, it.avatar, it.recentForNew) } ?: o.draft
    }

    /** The member state of [group], for the screens (read only: changes go through this engine). */
    fun member(group: ByteArray): GroupMember? = open(group)?.member

    // ---- making a group, inviting, joining

    /**
     * A new group with this phone as its admin, inviting [people] (contacts, 1..19). Returns its id, or null when the
     * store refused. Nobody is in it until someone joins: the first list is made then (decision 72 c).
     */
    fun create(name: String, colour: Int, avatar: Avatar, recentForNew: Boolean, people: List<AccountId>, now: Long): ByteArray? {
        require(people.isNotEmpty() && people.size < GroupRoster.MAX_MEMBERS && people.distinct().size == people.size)
        require(store.groups().size < MAX_GROUPS) { "too many groups" }
        val identities = people.map { a -> a to requireNotNull(store.identityOf(a)) { "only contacts are invited" } }
        require(identities.none { it.second.contentEquals(me) })
        val group = ByteArray(GroupCipher.GROUP_ID).also(random::nextBytes)
        val signer = store.newSigner(group)
        val member = GroupMember(me, signer, { store.sign(group, it) }, group)
        val draft = GroupStore.Draft(name, colour, avatar, recentForNew)
        val o = Open(GroupStore.Saved(group, member.encode(), signer, identities, draft = draft), member)
        val invite = GroupControl.Invite(group, signer, people.size + 1, name, colour, avatar)
        for (a in people) o.private += a to Body.Group(GroupControl.INVITE, invite.encode())
        return if (commit(o, now)) group else null
    }

    /** As an admin: invite more [people] (contacts not on the list or invited yet). */
    fun invite(group: ByteArray, people: List<AccountId>, now: Long): Boolean {
        val o = open(group) ?: return false
        if (!isAdmin(o)) return false
        val list = o.member.roster
        val fresh = people.distinct().filter { a -> o.invited.none { it.first == a } && list?.members?.none { account(it.identity) == a } != false }
        if (fresh.isEmpty()) return false
        val total = (list?.members?.size ?: 1) + o.invited.size + fresh.size
        if (total > GroupRoster.MAX_MEMBERS) return false
        for (a in fresh) o.invited += a to (store.identityOf(a) ?: return false)
        val looks = list?.let { GroupStore.Draft(it.name, it.colour, it.avatar, it.recentForNew) } ?: o.draft ?: return false
        val invite = GroupControl.Invite(group, o.member.mySigner, total, looks.name, looks.colour, looks.avatar)
        for (a in fresh) o.private += a to Body.Group(GroupControl.INVITE, invite.encode())
        return commit(o, now)
    }

    /** Join: this phone makes its signing key for the group and sends it to the admin who invited it. */
    fun join(invitation: GroupStore.Invitation, now: Long): Boolean {
        val group = invitation.invite.group
        if (store.saved(group) != null) return store.commit(Change(group, dropInvitation = true))
        if (store.groups().size >= MAX_GROUPS) return false
        val signer = store.newSigner(group)
        val member = GroupMember(me, signer, { store.sign(group, it) }, group, invitation.fromIdentity)
        val i = invitation.invite
        val o = Open(GroupStore.Saved(group, member.encode(), signer, draft = GroupStore.Draft(i.name, i.colour, i.avatar, false)), member)
        o.private += invitation.from to Body.Group(GroupControl.SIGNER, member.introduce())
        return commit(o, now, o.change(dropInvitation = true))
    }

    /** Ignore: the invitation goes; nothing is sent. */
    fun ignore(invitation: GroupStore.Invitation): Boolean = store.commit(Change(invitation.invite.group, dropInvitation = true))

    // ---- what arrives over private sessions (the Postman's GroupInbox)

    /**
     * A private group body from contact [from]. True when taken (and saved): the Postman then receipts it. A body for
     * a group this phone does not hold is taken and dropped, so the sender's session does not stall on it.
     */
    fun takePrivate(from: AccountId, body: Body.Group, now: Long): Boolean {
        val fromIdentity = store.identityOf(from) ?: return false
        if (body.kind == GroupControl.KEY) {
            val key = GroupKey.decode(body.bytes) ?: return false
            try {
                val o = open(key.group) ?: return true
                o.member.receiveKey(fromIdentity, key, now)
                return finish(o, now)
            } finally { key.wipe() }
        }
        val control = GroupControl.decode(body.kind, body.bytes) ?: return false
        if (control is GroupControl.Invite) {
            if (store.saved(control.group) != null) return true
            // The first invitation for a group stays (a later one, from anyone, is dropped), one contact may leave only a few,
            // and one that waited too long no longer counts (review G9-8).
            val known = store.invitations().filter { now - it.at <= INVITATION_TTL_MS }
            if (known.any { it.invite.group.contentEquals(control.group) }) return true
            if (known.size >= MAX_INVITATIONS || known.count { it.from == from } >= MAX_INVITATIONS_PER_SENDER) return true
            return store.commit(Change(control.group, invitation = GroupStore.Invitation(from, fromIdentity, control, now),
                events = listOf(Event.InvitationArrived(control.group, from))))
        }
        val o = open(control.group) ?: return true
        val (taken, resend) = o.member.receiveControl(fromIdentity, control, now)
        controlResult(o, fromIdentity, control, taken, resend, now)
        return finish(o, now)
    }

    private fun controlResult(o: Open, fromIdentity: ByteArray, control: GroupControl, taken: Boolean,
                              resend: GroupMember.Outgoing?, now: Long) {
        val from = account(fromIdentity)
        if (taken && resend != null) {
            for ((id, k) in resend.keys) o.private += account(id.toByteArray()) to Body.Group(GroupControl.KEY, k)
            for (p in resend.rosterPackets) o.packets += Packet(o.group, GroupMember.Sealed(p, o.member.epoch, -1, false), false, op = GroupBody.ROSTER)
            for (p in resend.envelopes) o.packets += Packet(o.group, p, false, op = GroupEnvelope.OP, retryEnvelope = true)
        }
        // Someone this phone invited said Join, or a member left: as an admin, the next epoch goes soon, with every
        // join and leaving that came meanwhile (one epoch for many: each costs a key per member and the list).
        val forAdmin = (control is GroupControl.Signer && o.invited.any { it.first == from }) || control is GroupControl.Leave
        if (taken && forAdmin && isAdmin(o) && o.adminDue == null) o.adminDue = now + ADMIN_BATCH_MS
        // The other person of a group of two left: nobody is left to write to, so the group ends here too (G4, review
        // G9-14). Not while someone invited may still join: the admin's next epoch then adds them without the leaver.
        if (taken && control is GroupControl.Leave && o.invited.isEmpty() && o.member.endedBy(fromIdentity, control.epoch)) {
            o.member.end()
            o.events += Event.Ended(o.group, from)
        }
    }

    /**
     * As an admin able to send: one epoch adding every invited person whose Join (signing key) has arrived. A joiner whose
     * key is already in use is dropped (review G9-1), and when a member's key cannot be sent the epoch waits and the admin
     * is told (review G9-7).
     */
    private fun addJoined(o: Open, now: Long): Boolean {
        if (!isAdmin(o) || o.member.waitingOn() != null) return false
        val list = o.member.roster
        if (list != null && !o.member.canSend) return false
        val used = HashSet<List<Byte>>()
        used += o.member.mySigner.toList()
        list?.members?.forEach { used += it.signer.toList() }
        val ready = ArrayList<Triple<AccountId, ByteArray, ByteArray>>()
        val bad = HashSet<AccountId>()
        for ((a, id) in o.invited) {
            val key = o.member.signerOf(id) ?: continue
            if (list?.member(id) != null) continue
            if (used.add(key.toList())) ready += Triple(a, id, key) else bad += a
        }
        o.invited.removeAll { it.first in bad }
        if (ready.isEmpty()) return bad.isNotEmpty()
        val base: List<GroupRoster.Member>
        val build: (List<GroupRoster.Member>) -> GroupRoster
        if (list == null) {
            val d = o.draft ?: return false
            base = listOf(GroupRoster.Member(me, true, o.member.mySigner))
            build = { GroupRoster(d.name, d.colour, it, d.avatar, d.recentForNew) }
        } else {
            // Someone who said they left is not carried into the next list: an epoch for the leaving alone cannot be
            // made when only one person would stay (a group of two whose other person left while someone was invited).
            val gone = o.member.leaving()
            base = list.members.filter { mem -> gone.none { it.contentEquals(mem.identity) } }
            build = { GroupRoster(list.name, list.colour, it, list.avatar, list.recentForNew) }
        }
        val room = GroupRoster.MAX_MEMBERS - base.size
        // Add joiners one by one: one that the list refuses is dropped, never an exception for the others.
        val taken = ArrayList<Triple<AccountId, ByteArray, ByteArray>>()
        var next: GroupRoster? = null
        for (r in ready) {
            if (taken.size >= room) break
            val members = base + (taken + r).map { (_, id, key) -> GroupRoster.Member(id, false, key) }
            val candidate = try { build(members) } catch (_: IllegalArgumentException) { o.invited.removeAll { it.first == r.first }; continue }
            taken += r; next = candidate
        }
        if (next == null) return true
        val unreachable = unreachable(o, next)
        if (unreachable.isNotEmpty()) {
            o.events += Event.CannotReach(o.group, unreachable)
            return true
        }
        o.invited.removeAll { inv -> taken.any { it.first == inv.first } }
        startEpoch(o, next, now)
        return true
    }

    private fun isAdmin(o: Open): Boolean {
        val list = o.member.roster
        return if (list == null) o.member.inviter == null && o.member.state == GroupMember.State.INVITED else
            list.isAdmin(me) && (o.member.state == GroupMember.State.ACTIVE || o.member.state == GroupMember.State.CONFLICT)
    }

    /**
     * Whether this phone can give every other member of [next] the new key: over the private session when it is a
     * contact, and in an envelope when that member announced a box key on the list held. A member with neither cannot
     * be reached, so the change does not start (the screens ask to add them first).
     */
    private fun canReach(o: Open, next: GroupRoster): Boolean = unreachable(o, next).isEmpty()

    /** The members of [next] this phone cannot reach at all: neither a contact nor a box key on the list held. */
    private fun unreachable(o: Open, next: GroupRoster): List<AccountId> =
        o.member.reachPlan(next) { store.identityOf(account(it)) != null }.unreachable.map { account(it) }

    /** As an admin: a new epoch, sent as keys/envelopes, the list and removal notices, then what new people need. */
    private fun startEpoch(o: Open, next: GroupRoster, now: Long) {
        val before = o.member.roster
        // The plan decides how each member of the next list is reached: a contact over the private session, a member
        // that announced a box key in an envelope. A member with neither stops the change before this is called.
        val plan = o.member.reachPlan(next) { store.identityOf(account(it)) != null }
        val byEnvelope = plan.choices.filter { plan.pathOf(it) == GroupReach.Path.ENVELOPE }
        val out = o.member.newEpoch(next, now, random, envelopeFor = byEnvelope)
        for ((id, k) in out.keys) o.private += account(id.toByteArray()) to Body.Group(GroupControl.KEY, k)
        // The envelopes ride this phone's own radio chain of the epoch held, before the new epoch: the member reads
        // them on the chain it already reads. They are group packets, like the list packets.
        for (e in out.envelopes) o.packets += Packet(o.group, e, false, op = GroupEnvelope.OP)
        // A removed person this phone does not know gets no notice: they find out when keys stop coming.
        for ((id, r) in out.removed) if (store.identityOf(account(id.toByteArray())) != null) o.private += account(id.toByteArray()) to Body.Group(GroupControl.REMOVED, r)
        for (p in out.rosterPackets) o.packets += Packet(o.group, GroupMember.Sealed(p, o.member.epoch, -1, false), false, op = GroupBody.ROSTER)
        val joined = next.members.filter { before?.member(it.identity) == null && !it.identity.contentEquals(me) }
        // Recent messages for the people who just joined (decision 74): hub only, from this admin.
        if (joined.isNotEmpty() && next.recentForNew && before != null) {
            for (s in store.recent(o.group, now - RECENT_MS, RECENT_MAX)) o.send(GroupBody.SHARED, s.encode(), hubOnly = true)
        }
        // The group photo (decision 69): its sketch by radio, the rest through a hub; again whenever people join.
        val photoChanged = (next.avatar as? Avatar.Photo)?.let { before?.avatar != it } ?: false
        if (next.avatar is Avatar.Photo && (joined.isNotEmpty() || photoChanged)) {
            store.groupPhotoPieces(o.group).forEachIndexed { i, piece -> o.send(GroupBody.GROUP_PHOTO, piece, hubOnly = i > 0) }
        }
    }

    // ---- group packets (radio or hub)

    /** Every on-air code this phone can read in its groups, its own included (review C6): for listening and hubs. */
    fun expectedCodes(now: Long): Set<String> {
        codeOwner.clear(); codesOf.clear()
        val out = LinkedHashSet<String>()
        for (g in store.groups()) {
            val o = open(g) ?: continue
            val m = o.member
            // A code-index refresh can be the first work after the horizon. Commit the cleanup
            // before expectedCodes prunes this transient instance; refusal leaves maintenance owed.
            val retiredReaders = m.expireOldReaders(now)
            if (m.expireIssued(now) || retiredReaders) commit(o, now)
            index(g, m, now)
            m.expectedCodes(now).mapTo(out) { c -> c.joinToString("") { "%02x".format(it) } }
        }
        indexed = true
        return out
    }

    /** A packet from the radio or a hub. True when one of this phone's groups read it (and saved what it says). */
    fun receive(packet: ByteArray, now: Long): Boolean {
        val code = GroupCipher.codeOf(packet) ?: return false
        if (!indexed) expectedCodes(now)
        // Only the group that expects this code is opened (review G9-6): a stranger's packet costs a table look-up.
        val g = codeOwner[codeKey(code)] ?: return false
        val o = open(g) ?: return false
        val read = o.member.receive(packet, now)
        if (!o.member.took) return false
        for (m in read) read(o, m, now, code)
        return finish(o, now)
    }

    private fun read(o: Open, m: GroupMember.Message, now: Long, code: ByteArray) {
        val sender = account(m.sender)
        val list = o.member.roster
        when (m.op) {
            GroupBody.MESSAGE -> {
                if (m.body.isEmpty()) return
                o.events += Event.Message(o.group, sender, m.body, m.epoch, m.seq, m.oldEpoch, m.hub, code = code.copyOf())
                if (!m.hub && !m.oldEpoch && o.receiptDue == null) o.receiptDue = now + quietDelay()
            }
            GroupBody.PROFILE -> Profile.decode(m.body)?.let { o.events += Event.ProfileOf(o.group, sender, it) }
            GroupBody.RECEIPT -> o.member.receiptForMe(m)?.let { o.events += Event.Delivered(o.group, sender, m.epoch, it) }
            GroupBody.SHARED -> {
                // Only for a phone new in the epoch it was sent in (also read while the epoch after it is new: its old hub
                // readers are kept), only from an admin, only through a hub, at most RECENT_MAX of them, never dated later
                // than now (decision 74, review G9-9). Admins are never demoted, and a removed one has no old reader.
                if (!m.hub || m.epoch != o.member.joinedEpoch || list?.isAdmin(m.sender) != true) return
                val s = GroupShared.decode(m.body) ?: return
                if (!o.member.takeShared()) return
                val clamped = GroupShared(s.author, minOf(s.atSeconds, maxOf(0L, now / 1000)), s.body)
                o.events += Event.Message(o.group, sender, s.body, m.epoch, m.seq, false, true, clamped)
            }
            // A piece that is not a whole group-cut piece never reaches the photo table (review G9-3).
            GroupBody.MEMBER_PHOTO -> if (m.hub && PictureWire.decodeGroup(m.body) != null) o.events += Event.Photo(o.group, sender, false, m.body)
            GroupBody.GROUP_PHOTO -> if (list?.isAdmin(m.sender) == true && PictureWire.decodeGroup(m.body) != null) o.events += Event.Photo(o.group, sender, true, m.body)
            GroupRelayedControl.ASK -> {
                val control = GroupRelayedControl.decode(byteArrayOf(m.op.toByte()) + m.body) as? GroupRelayedControl.Ask ?: return
                val out = o.member.answerRelayedAsk(m.sender, control.epoch, now) ?: return
                controlResult(o, m.sender, GroupControl.Ask(o.group, control.epoch), true, out, now)
            }
            GroupRelayedControl.LEAVE -> {
                val relayed = GroupRelayedControl.decode(byteArrayOf(m.op.toByte()) + m.body) as? GroupRelayedControl.Leave ?: return
                val control = GroupControl.Leave(o.group, relayed.epoch)
                val (taken, out) = o.member.receiveControl(m.sender, control, now)
                controlResult(o, m.sender, control, taken, out, now)
            }
        }
    }

    /** Saves [o] with what changed in it: a new list's news and the profile it calls for, or a new state. */
    private fun finish(o: Open, now: Long, successor: AccountId? = null): Boolean {
        val m = o.member
        if (m.epoch != o.epochBefore && m.roster != null) {
            val list = m.roster!!
            val before = m.previous
            val joined = list.members.filter { before?.member(it.identity) == null && !it.identity.contentEquals(me) }.map { account(it.identity) }
            val left = before?.members.orEmpty().filter { list.member(it.identity) == null }.map { account(it.identity) }
            o.events += Event.ListChanged(o.group, m.epoch, list, joined, left)
            o.draft = null
            // New people need everyone's name and picture again; a phone new on the list sends its own (decision 72 b).
            if ((joined.isNotEmpty() || m.joinedThisEpoch || m.needsBoxKey) && o.profileDue == null) o.profileDue = now + profileDelay()
            // Invited people already on the list are no longer waiting.
            o.invited.removeAll { inv -> list.member(inv.second) != null }
            // A phone that just became an admin acts on joins and leavings that reached it before.
            val pending = m.leaving().isNotEmpty() || o.invited.any { m.signerOf(it.second) != null }
            if (pending && isAdmin(o) && o.adminDue == null) o.adminDue = now + ADMIN_BATCH_MS
        }
        if (m.state != o.stateBefore) {
            o.events += Event.StateChanged(o.group, m.state, successor)
            if (m.gone) { o.receiptDue = null; o.profileDue = null; o.invited.clear() }
        }
        return commit(o, now)
    }

    // ---- sending

    /**
     * [bodies] (app bodies, as a private message's) to the whole group, each with whether it goes only through a hub:
     * a text is one radio body; a picture is its head by radio and its parts through a hub (decision 69). Null when
     * this phone cannot send in the group now (not joined, a change waiting, two lists) or the store refused.
     */
    fun send(group: ByteArray, bodies: List<Pair<ByteArray, Boolean>>, messageId: Long?, now: Long): List<Packet>? {
        require(bodies.isNotEmpty())
        val o = open(group) ?: return null
        if (!o.member.canSend || bodies.isEmpty()) return null
        if (bodies.any { it.first.isEmpty() || it.first.size >= GroupCipher.MAX_BODY }) return null
        for ((b, hub) in bodies) o.send(GroupBody.MESSAGE, b, hub, messageId)
        return if (commit(o, now)) o.packets.toList() else null
    }

    /**
     * Receipts and profiles that are due now, and an admin's epochs for people who joined or said they left. False
     * when the store refused a change.
     */
    fun tick(now: Long): Boolean {
        var ok = true
        // An invitation nobody answered in a month goes (review G9-8).
        for (i in store.invitations()) if (now - i.at > INVITATION_TTL_MS) ok = store.commit(Change(i.invite.group, dropInvitation = true)) && ok
        for (g in store.groups()) {
            val o = open(g) ?: continue
            val m = o.member
            var work = m.expireIssued(now)
            if (m.expirePending(now)) work = true
            if (m.expireBoxKeys(now)) work = true
            if (m.expireOldReaders(now)) work = true
            if (m.expireDeparture(now)) work = true
            // The last admin that handed the group over airs its lost envelopes and list again (card 3): the same
            // bytes, a bounded number of times, from what it kept without any secret.
            if (m.gone) {
                val sendUntil = m.departureSendUntil
                val again = m.dueDepartureRetries(now)
                if (again.isNotEmpty()) {
                    for (r in again) o.packets += Packet(o.group, r.sealed, false, op = r.op, retryEnvelope = r.op == GroupEnvelope.OP, sendUntil = sendUntil)
                    work = true
                }
            }
            val due = o.adminDue
            if (due != null && due <= now && isAdmin(o) && m.waitingOn() == null && (m.roster == null || m.canSend)) {
                // Whatever an admin's epoch runs into, the batch is done afterwards: a bad joiner must not make this repeat
                // at every tick (review G9-1).
                try {
                    if (m.leaving().isNotEmpty()) {
                        val list = m.roster!!
                        val gone = m.leaving()
                        val stay = list.members.filter { mem -> gone.none { it.contentEquals(mem.identity) } }
                        // A list holds at least two people: with one left there is no epoch for the leaving alone, and
                        // making one would throw before anyone invited is added below (G4).
                        if (stay.size >= 2) {
                            val next = GroupRoster(list.name, list.colour, stay, list.avatar, list.recentForNew)
                            val unreachable = unreachable(o, next)
                            if (unreachable.isEmpty()) startEpoch(o, next, now) else o.events += Event.CannotReach(o.group, unreachable)
                        }
                    }
                    addJoined(o, now)
                } catch (_: IllegalArgumentException) {
                    // Nothing of it was kept; the batch below is still marked done.
                }
                o.adminDue = null; work = true
            } else if (due != null && !isAdmin(o)) { o.adminDue = null; work = true }
            else if (due == null && isAdmin(o) && m.waitingOn() == null && (m.roster == null || m.canSend) && joinersReachable(o)) {
                // Joiners that waited for a contact to be added: their epoch goes again now that every key has a way.
                o.adminDue = now + ADMIN_BATCH_MS; work = true
            }
            // A list that has not come after a while: ask its admin once to send it again (review C4).
            val waiting = m.waiting()
            if (waiting != null && now - waiting.first >= ASK_AFTER_MS && o.askedEpoch != waiting.second) {
                if (requestAgain(o, now)) { o.askedEpoch = waiting.second; work = true }
            }
            val r = o.receiptDue
            if (r != null && r <= now && m.canSend) {
                m.receipt()?.let { o.send(GroupBody.RECEIPT, it, hubOnly = false) }
                o.receiptDue = null; work = true
            }
            // A member announces its own box key once it is in a group: that is what lets an admin that has not added
            // it reach it by an envelope. After an epoch it reached by envelope it makes a new one, which is the
            // admin's sign that the envelope arrived (decision 79, D3a).
            val p = o.profileDue
            if (p != null && p <= now && m.canSend) {
                if (m.needsBoxKey) {
                    val (_, sealed) = m.makeAndAnnounceBoxKey(now, random)
                    o.packets += Packet(o.group, sealed, false, op = GroupBoxKey.OP)
                }
                store.myProfile()?.let { profile ->
                    o.send(GroupBody.PROFILE, profile.encode(), hubOnly = false)
                    // A photo goes only through a hub (decision 64).
                    if (profile.avatar is Avatar.Photo) for (piece in store.myPhotoPieces()) o.send(GroupBody.MEMBER_PHOTO, piece, hubOnly = true)
                }
                o.profileDue = null; work = true
            }
            // The admin airs an envelope again for a member that has not taken the epoch (v0.1.3 G3i): the same
            // bytes as before, so the chain position and the nonce are not used twice.
            if (m.canSend) {
                val retries = m.dueRetries(now)
                if (retries.isNotEmpty()) {
                    for (r in retries) o.packets += Packet(o.group, r.sealed, false, op = r.op, retryEnvelope = r.op == GroupEnvelope.OP)
                    work = true
                }
            }
            if (work || m.epoch != o.epochBefore) ok = finish(o, now) && ok
        }
        return ok
    }

    /** Whether a joiner sent a signing key and everyone has a route: contacts for joiners, either path for members. */
    private fun joinersReachable(o: Open): Boolean {
        val list = o.member.roster
        val joiners = o.invited.filter { (_, id) -> o.member.signerOf(id) != null && list?.member(id) == null }
        if (joiners.isEmpty()) return false
        // The joiners need a contact (they are not on the list held); the members of the list held are reached by
        // contact or by a box key they announced there.
        val joinersOk = joiners.all { (_, id) -> store.identityOf(account(id)) != null }
        val membersOk = list?.members.orEmpty().none { member ->
            !member.identity.contentEquals(me) && store.identityOf(account(member.identity)) == null &&
                o.member.boxKeyOf(member.identity) == null
        }
        return joinersOk && membersOk
    }

    /** When [tick] has work next; null when nothing waits. */
    fun nextDue(): Long? = store.groups().mapNotNull { g ->
        val o = open(g) ?: return@mapNotNull null
        val waiting = o.member.waiting()
        val to = o.member.waitingOn()
        val askDue = if (waiting != null && o.askedEpoch != waiting.second && to != null &&
            (store.identityOf(account(to)) != null || o.member.canRelayAsk)) waiting.first + ASK_AFTER_MS else null
        listOfNotNull(o.receiptDue, o.profileDue, o.adminDue, o.member.boxKeyExpiry, o.member.issuedExpiry, o.member.departureRetryDue,
            o.member.oldReaderExpiry, o.member.envelopeRetryDue, o.member.pendingExpiry, askDue).minOrNull()
    }.minOrNull()

    /** This phone's name or picture changed: every group gets the new profile soon. */
    fun profileChanged(now: Long): Boolean = store.groups().all { g ->
        val o = open(g) ?: return@all true
        if (o.member.roster == null || o.member.gone) return@all true
        o.profileDue = now + profileDelay()
        commit(o, now)
    }

    // ---- admin actions (decision 72): each is a new epoch

    private fun edit(group: ByteArray, now: Long, next: (GroupRoster) -> GroupRoster?): Boolean {
        val o = open(group) ?: return false
        val list = o.member.roster ?: return false
        if (!isAdmin(o) || o.member.waitingOn() != null) return false
        val n = try { next(list) } catch (_: IllegalArgumentException) { null } ?: return false
        if (!canReach(o, n)) return false
        // A list the engine itself refuses (review G9-13) is a refusal, never an exception out of the admin's call.
        try { startEpoch(o, n, now) } catch (_: IllegalArgumentException) { return false }
        return finish(o, now)
    }

    fun remove(group: ByteArray, person: AccountId, now: Long) = person != account(me) && edit(group, now) { l ->
        l.members.filterNot { account(it.identity) == person }.takeIf { it.size < l.members.size && it.size >= 2 }
            ?.let { GroupRoster(l.name, l.colour, it, l.avatar, l.recentForNew) }
    }

    fun makeAdmin(group: ByteArray, person: AccountId, now: Long) = edit(group, now) { l ->
        if (l.members.none { account(it.identity) == person && !it.admin }) null
        else GroupRoster(l.name, l.colour, l.members.map { if (account(it.identity) == person) GroupRoster.Member(it.identity, true, it.signer) else it }, l.avatar, l.recentForNew)
    }

    /** New name, colour, picture or "New members see recent messages" setting. */
    fun restyle(group: ByteArray, name: String, colour: Int, avatar: Avatar, recentForNew: Boolean, now: Long) = edit(group, now) { l ->
        GroupRoster(name, colour, l.members, avatar, recentForNew)
    }

    /** "Fix the group" after two lists at once: the next epoch from the list this admin holds (review C3). */
    fun fix(group: ByteArray, now: Long): Boolean {
        val o = open(group) ?: return false
        if (o.member.state != GroupMember.State.CONFLICT) return false
        return edit(group, now) { it }
    }

    /** "Ask Kofi again": the admin whose key waits for its list is asked to send them again. */
    fun askAgain(group: ByteArray, now: Long): Boolean {
        val o = open(group) ?: return false
        if (!requestAgain(o, now)) return false
        return commit(o, now)
    }

    private fun requestAgain(o: Open, now: Long): Boolean {
        o.member.expirePending(now)
        val (to, body) = o.member.ask() ?: return false
        if (store.identityOf(account(to)) != null) o.private += account(to) to Body.Group(GroupControl.ASK, body)
        else {
            val sealed = o.member.relayAsk(now) ?: return false
            o.packets += Packet(o.group, sealed, false, op = GroupRelayedControl.ASK)
        }
        return true
    }

    /**
     * This phone leaves. The last admin names [nextAdmin] (decision 72 d): one epoch makes them an admin and leaves this
     * phone out. Others tell one admin, who drops them at its next epoch. A group nobody joined yet is simply dropped.
     */
    /**
     * Whether [leave] with [nextAdmin] hands the group over (decision 72 d; card 3): this phone is its only admin, at least
     * two others stay, and [nextAdmin] is one of them. In a group of two leaving ends it for the other person (G4) instead.
     */
    fun handsOver(group: ByteArray, nextAdmin: AccountId?): Boolean {
        val member = open(group)?.member ?: return false
        val list = member.roster ?: return false
        val rest = remainingMembers(member, list)
        return !member.gone && list.isAdmin(me) && rest.size >= 2 && rest.none { it.admin } &&
            rest.any { account(it.identity) == nextAdmin }
    }

    private fun remainingMembers(member: GroupMember, list: GroupRoster): List<GroupRoster.Member> {
        val leaving = member.leaving().map { it.toList() }.toSet()
        return list.members.filter { !it.identity.contentEquals(me) && it.identity.toList() !in leaving }
    }

    fun leave(group: ByteArray, nextAdmin: AccountId?, now: Long): Boolean {
        val o = open(group) ?: return false
        val list = o.member.roster
        if (list == null) {
            if (o.member.inviter == null) return commit(o, now, Change(group, deleted = true))
            o.member.leave()
            return finish(o, now)
        }
        val rest = remainingMembers(o.member, list)
        val otherAdmins = rest.filter { it.admin }
        if (list.isAdmin(me) && otherAdmins.isEmpty() && list.members.size > 2) {
            // Wait for the pending batch if only a two-person group would remain.
            if (rest.size < 2) return false
            // The last admin names the next one and leaves in the same epoch (decision 72 d).
            val chosen = rest.firstOrNull { account(it.identity) == nextAdmin } ?: return false
            if (!o.member.canSend) return false
            val next = GroupRoster(list.name, list.colour, rest.map { if (it === chosen) GroupRoster.Member(it.identity, true, it.signer) else it },
                list.avatar, list.recentForNew)
            // Each member gets the key the way any change reaches it (card 3): a contact over the private session, a
            // member that announced a box key on the list held in an envelope on this phone's chain of that list, which
            // every member reads. A member with neither would never get one (review G9-7): then nothing starts.
            val plan = o.member.reachPlan(next) { store.identityOf(account(it)) != null }
            if (!plan.canStart) return false
            if (plan.pathOf(chosen.identity) == GroupReach.Path.ENVELOPE && !o.member.hasCurrentBoxKey(chosen.identity)) return false
            val byEnvelope = plan.choices.filter { plan.pathOf(it) == GroupReach.Path.ENVELOPE }
            val out = try { o.member.newEpoch(next, now, random, leaving = true, envelopeFor = byEnvelope) } catch (_: IllegalArgumentException) { return false }
            for ((id, k) in out.keys) o.private += account(id.toByteArray()) to Body.Group(GroupControl.KEY, k)
            // The envelopes go first: a member reads the list only with the key one of them gives it.
            val sendUntil = now + GroupMember.KEEP_MS
            for (e in out.envelopes) o.packets += Packet(o.group, e, false, op = GroupEnvelope.OP, sendUntil = sendUntil)
            for (p in out.rosterPackets) o.packets += Packet(o.group, GroupMember.Sealed(p, o.epochBefore + 1, -1, false), false, op = GroupBody.ROSTER, sendUntil = sendUntil)
            return finish(o, now, nextAdmin)
        }
        val privateTarget = otherAdmins.any { store.identityOf(account(it.identity)) != null } ||
            (rest.size == 1 && store.identityOf(account(rest.single().identity)) != null)
        if (privateTarget) {
            o.member.leave { store.identityOf(account(it)) != null }?.let { (to, body) -> o.private += account(to) to Body.Group(GroupControl.LEAVE, body) }
        } else {
            val sealed = o.member.relayLeave()
            if (sealed != null) o.packets += Packet(o.group, sealed, false, op = GroupRelayedControl.LEAVE)
            else o.member.leave { false } // No capable target: retain the existing local-leave behavior.
        }
        return finish(o, now)
    }

    /** Drop a group this phone left, was removed from or saw end (its chat is the app's). */
    fun forget(group: ByteArray): Boolean {
        val o = open(group) ?: return false
        if (!o.member.gone) return false
        return commit(o, 0L, Change(group, deleted = true))
    }

    companion object {
        const val MAX_GROUPS = 32
        const val MAX_INVITATIONS = 16
        /** Invitations kept from one contact, and how long any invitation waits (review G9-8). */
        const val MAX_INVITATIONS_PER_SENDER = 4
        const val INVITATION_TTL_MS = 30 * 86_400_000L
        const val MIN_QUIET_MS = 15_000L
        const val MAX_QUIET_MS = 60_000L
        const val MAX_PROFILE_DELAY_MS = 60_000L
        /** Joins and leavings an admin gathers into one epoch. */
        const val ADMIN_BATCH_MS = 60_000L
        /** How long a phone waits for a list before asking its admin once to send it again. */
        const val ASK_AFTER_MS = 10 * 60_000L
        /** Recent messages for new members (decision 74): the last 7 days, at most 50. */
        const val RECENT_MS = 7 * 86_400_000L
        const val RECENT_MAX = 50
    }
}
