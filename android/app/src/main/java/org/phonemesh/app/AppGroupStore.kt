package org.phonemesh.app

import org.phonemesh.core.DeliveryStatus
import org.phonemesh.core.PictureWire
import org.phonemesh.core.account.AccountId
import org.phonemesh.core.account.AvatarPhotos
import org.phonemesh.core.account.Profile
import org.phonemesh.core.crypto.P256
import org.phonemesh.core.group.GroupAvatar
import org.phonemesh.core.group.GroupControl
import org.phonemesh.core.group.GroupEnvelope
import org.phonemesh.core.group.GroupKey
import org.phonemesh.core.group.GroupMember
import org.phonemesh.core.group.GroupPost
import org.phonemesh.core.group.GroupRoster
import org.phonemesh.core.group.GroupShared
import org.phonemesh.core.group.GroupStore
import org.phonemesh.core.mail.Postman
import org.phonemesh.core.session.KeyPairBytes
import org.phonemesh.core.session.Ratchet
import org.phonemesh.core.wire.Body
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * [GroupPost]'s storage on the phone (v0.1.2): each group's state and signing key sealed by the [Vault] (labels bind
 * them to their group), private bodies sealed while they wait for the Postman, packets in the group outbox, and every
 * event written into the group's chat, all in one transaction per change (review C8). Main thread only.
 */
class AppGroupStore(
    private val history: History,
    private val accounts: AccountStore,
    private val vault: Vault,
    private val now: () -> Long = System::currentTimeMillis,
) : GroupStore {
    val rows = GroupRows(history, now)
    private val me: ByteArray get() = accounts.identity
    private val myAccount: String get() = accounts.accountId.toString()
    internal val pictures = GroupPictures(history, rows)
    private val alerts = IncomingAlerts(history)
    private val mail by lazy { AppMailStore(history, accounts) }
    private val pairwise by lazy { Postman(accounts, mail) }
    /** Signing keys made for a group whose first change is not committed yet. */
    private val pendingSigners = HashMap<String, ByteArray>()

    init {
        // Pre-upgrade terminal groups may already have left private keys in the staging queue.
        history.transaction { retireStagedKeys() }
    }

    override fun groups(): List<ByteArray> = rows.groups().map { hexBytes(it.groupId) } + rows.detachedIds().map(::hexBytes)

    override fun saved(group: ByteArray): GroupStore.Saved? {
        val g = hex(group)
        val row = rows.group(g)
        if (row == null) {
            val detached = rows.detached(g) ?: return null
            val state = vault.open(detached.sealed, stateLabel(g)) ?: return null
            return GroupStore.Saved(group, state, detached.signer)
        }
        val state = vault.open(row.sealed, stateLabel(row.groupId)) ?: return null
        return GroupStore.Saved(group, state, row.signer, decodeInvited(row.invited), row.receiptDue, row.profileDue,
            row.draft?.let(::decodeDraft), row.adminDue, row.askedEpoch)
    }

    override fun invitations(): List<GroupStore.Invitation> = rows.invitations().mapNotNull { r ->
        val invite = GroupControl.decode(GroupControl.INVITE, r.invite) as? GroupControl.Invite ?: return@mapNotNull null
        GroupStore.Invitation(AppMailStore.idOf(r.fromAccount), r.fromIdentity, invite, r.at)
    }

    override fun newSigner(group: ByteArray): ByteArray {
        val pair = KeyPairBytes.generate()
        pendingSigners[hex(group)] = vault.seal(pair.scalar, signerLabel(hex(group)))
        pair.scalar.fill(0)
        return pair.public
    }

    override fun sign(group: ByteArray, data: ByteArray): ByteArray {
        val g = hex(group)
        val row = rows.group(g)
        check(row?.left != true) { "group signing key retired" }
        val sealed = row?.signerSealed ?: pendingSigners[g] ?: error("no signing key for this group")
        val scalar = checkNotNull(vault.open(sealed, signerLabel(g))) { "the group signing key cannot be opened" }
        return try { P256.sign(P256.privateKey(scalar), data) } finally { scalar.fill(0) }
    }

    override fun identityOf(account: AccountId): ByteArray? = history.contactRow(account.toString())?.let { Accounts.identityOf(it.card) }

    override fun myProfile(): Profile? = accounts.profile()

    override fun myPhotoPieces(): List<ByteArray> = history.ownPhoto()?.let {
        runCatching { AvatarPhotos.pieces(it.webp, it.width, it.height, it.sketch, group = true) }.getOrNull()
    }.orEmpty()

    override fun groupPhotoPieces(group: ByteArray): List<ByteArray> = rows.photo(hex(group), "")?.let {
        runCatching { AvatarPhotos.pieces(it.webp, it.width, it.height, it.sketch, group = true) }.getOrNull()
    }.orEmpty()

    override fun recent(group: ByteArray, sinceMs: Long, max: Int): List<GroupShared> {
        val chat = rows.group(hex(group))?.chatId ?: return emptyList()
        return history.messages(chat, limit = 500).filter { it.kind == MessageKind.TEXT && it.time >= sinceMs }.mapNotNull { m ->
            val language = m.language ?: return@mapNotNull null
            val author = if (m.direction == Direction.OUT) myAccount else (m.senderId ?: return@mapNotNull null)
            val body = runCatching { Body.encode(Body.Text(language, m.text)) }.getOrNull() ?: return@mapNotNull null
            if (body.size > GroupShared.MAX_BODY || author.length != 16) return@mapNotNull null
            GroupShared(hexBytes(author), (m.time / 1000).coerceIn(0, 0xFFFF_FFFFL), body)
        }.takeLast(max)
    }

    override fun commit(change: GroupPost.Change): Boolean = try {
        val db = history.writableDatabase
        if (db.inTransaction()) {
            // Inside another transaction (a hub letter and the cursor that moves past it): a change that fails undoes
            // itself alone. Ending an inner transaction without success would roll the outer one back with it, so the
            // hub cursor would never move past the letter (review G9-3).
            db.execSQL("SAVEPOINT group_change")
            try {
                apply(change)
                db.execSQL("RELEASE group_change")
                true
            } catch (e: RuntimeException) {
                db.execSQL("ROLLBACK TO group_change")
                db.execSQL("RELEASE group_change")
                throw e
            }
        } else history.transaction { apply(change); true }
    } catch (e: RuntimeException) {
        if (e is IllegalStateException || e is IllegalArgumentException || e is android.database.SQLException) {
            // Nothing of the change was kept; the engine tries again later. The kind only: never group content.
            android.util.Log.w("PhonemeshGroups", "group change not kept: ${e.javaClass.simpleName}")
            false
        } else throw e
    }

    private fun apply(change: GroupPost.Change) {
        val g = hex(change.group)
        change.invitation?.let { i ->
            rows.putInvitation(GroupRows.InvitationRow(g, i.from.toString(), i.fromIdentity, i.invite.encode(), i.at))
        }
        if (change.dropInvitation) rows.dropInvitation(g)
        if (change.deleted) {
            val existing = rows.group(g)
            if (existing != null && existing.left) {
                val state = checkNotNull(vault.open(existing.sealed, stateLabel(g)))
                val member = checkNotNull(GroupMember.decode(me, existing.signer, { error("retired") }, change.group, state))
                if (member.departureRetryDue != null) rows.keepDetached(g, existing.sealed, existing.signer)
            }
            rows.deleteGroup(g)
            pendingSigners.remove(g)
        }
        val wasLeft = rows.group(g)?.left
        change.saved?.let { save(g, it) }
        val row = rows.group(g)
        val chat = row?.chatId
        if (row?.left == true && wasLeft != true) retireStagedKeys(change.group)
        for ((to, body) in change.private) {
            if (row?.left == true && body.kind == GroupControl.KEY) sealForDeparture(to, body)
            else rows.addPrivate(to.toString(), body.kind, vault.seal(body.bytes, privateLabel(to.toString(), body.kind)), now())
        }
        var named = false
        for (p in change.packets) {
            val id = if (p.retryEnvelope) {
                check(p.op == GroupEnvelope.OP && !p.hubOnly && !p.sealed.hub && p.messageId == null && p.sealed.seq >= 0)
                check(p.group.contentEquals(change.group))
                rows.rearmEnvelope(g, p.sealed.packet, p.sealed.epoch, p.sealed.seq)
            } else rows.addOut(g, p.sealed.packet, p.hubOnly, p.messageId, p.sealed.epoch, p.sealed.seq, p.audience, now(), p.sendUntil)
            check(id > 0)
            // The radio head names the bubble: replies and reactions to it point at its reference.
            val messageId = p.messageId
            if (messageId != null && !p.hubOnly && !named) {
                history.attachPacket(messageId, AppMailStore.refNumber(Ratchet.reference(p.sealed.packet.copyOfRange(1, 9))))
                named = true
            }
        }
        for (e in change.events) event(g, chat, e)
    }

    private fun sealForDeparture(to: AccountId, body: Body.Group) {
        val at = now()
        val out = checkNotNull(pairwise.send(to, body, null, at)) { "private send window full" }
        // The group transaction kept the initial packet without pushing it. Wake the normal mail sender.
        history.updateOutbox(out.outboxId, 0, at, Postman.Status.WAITING.name)
    }

    private fun retireStagedKeys(onlyGroup: ByteArray? = null) {
        for (row in rows.privates()) {
            if (row.kind != GroupControl.KEY) continue
            val bytes = vault.open(row.sealed, privateLabel(row.accountId, row.kind)) ?: continue
            try {
                val key = GroupKey.decode(bytes) ?: continue
                val id = try { key.group } finally { key.wipe() }
                if (onlyGroup != null && !id.contentEquals(onlyGroup)) continue
                val group = rows.group(hex(id))
                if (group != null && !group.left) continue
                val to = AppMailStore.idOf(row.accountId)
                val state = accounts.session(to)
                if (state == null || now() - row.at > GroupMember.KEEP_MS) {
                    group?.let { history.addNote(it.chatId, GroupNotes.unreachable(listOf(row.accountId)), now()) }
                } else {
                    val body = Body.Group(row.kind, bytes)
                    try {
                        if (Ratchet.maySealNew(state, mail.lastAck(to))) {
                            checkNotNull(pairwise.send(to, body, null, row.at))
                        } else {
                            mail.keepPastWindow(to, state, body, row.at)
                        }
                    } finally { body.wipe() }
                }
                rows.dropPrivate(row.id)
            } finally { bytes.fill(0) }
        }
    }

    private fun save(g: String, s: GroupStore.Saved) {
        val existing = rows.group(g)
        val member = GroupMember.decode(me, s.signer, { error("not for signing") }, s.group, s.state) ?: error("bad state")
        if (existing == null && rows.detached(g) != null) {
            check(member.gone)
            if (member.departureRetryDue == null) rows.dropDetached(g)
            else rows.keepDetached(g, vault.seal(s.state, stateLabel(g)), s.signer)
            return
        }
        val list = member.roster
        val looks = list?.let { GroupStore.Draft(it.name, it.colour, it.avatar, it.recentForNew) } ?: s.draft ?: error("a group without a name")
        val chatId = existing?.chatId ?: history.privateGroupChat(g, looks.name).id
        if (existing != null && existing.name != looks.name) history.renameChat(chatId, looks.name)
        val signerSealed = if (member.gone) ByteArray(0) else
            existing?.signerSealed ?: pendingSigners.remove(g) ?: error("no signing key for this group")
        val waiting = member.waitingOn()?.let { AccountId.of(it).toString() }
        rows.putGroup(GroupRows.GroupRow(
            g, chatId, vault.seal(s.state, stateLabel(g)), s.signer, signerSealed, encodeInvited(s.invited), s.receiptDue, s.profileDue,
            s.adminDue, s.askedEpoch, s.draft?.let(::encodeDraft), member.state.name, member.epoch, list?.isAdmin(me) ?: (member.inviter == null),
            looks.name, looks.colour, GroupAvatar.encode(looks.avatar), looks.recentForNew, waiting,
            member.gone,
        ))
        if (existing == null && member.inviter == null) history.addNote(chatId, GroupNotes.MADE, now())
    }

    private fun event(g: String, chatId: Long?, e: GroupPost.Event) {
        val chat = chatId ?: return
        when (e) {
            is GroupPost.Event.Message -> message(g, chat, e)
            is GroupPost.Event.ProfileOf -> rows.setProfile(g, e.member.toString(), e.profile.encode(), e.profile.revision)
            is GroupPost.Event.Delivered -> delivered(g, e)
            is GroupPost.Event.Photo -> photo(g, e)
            is GroupPost.Event.ListChanged -> {
                rows.setMembers(g, e.roster.members.map { AccountId.of(it.identity).toString() to it.admin })
                val mine = e.roster.member(me) != null
                when {
                    mine && e.joined.size == e.roster.members.size - 1 && rows.group(g)?.admin == false && e.epoch >= 1 && isNewHere(g, e) ->
                        history.addNote(chat, GroupNotes.YOU_JOINED, now())
                    e.joined.isNotEmpty() -> history.addNote(chat, GroupNotes.joined(e.joined.map { it.toString() }), now())
                }
                if (e.left.isNotEmpty()) history.addNote(chat, GroupNotes.left(e.left.map { it.toString() }), now())
            }
            is GroupPost.Event.StateChanged -> when (e.state) {
                GroupMember.State.REMOVED -> history.addNote(chat, GroupNotes.REMOVED, now())
                GroupMember.State.LEFT -> {
                    history.addNote(chat, GroupNotes.YOU_LEFT, now())
                    e.successor?.let { history.addNote(chat, GroupNotes.handedOver(it.toString()), now()) }
                }
                else -> Unit
            }
            is GroupPost.Event.InvitationArrived -> Unit
            is GroupPost.Event.CannotReach -> history.addNote(chat, GroupNotes.unreachable(e.people.map { it.toString() }), now())
            is GroupPost.Event.Ended -> history.addNote(chat, GroupNotes.ended(e.by.toString()), now())
        }
    }

    /** This phone's first list in the group: every other person is new to it. */
    private fun isNewHere(g: String, e: GroupPost.Event.ListChanged): Boolean {
        val chat = rows.group(g)?.chatId ?: return false
        return history.messages(chat, 50).none { it.kind == MessageKind.NOTE && it.text == GroupNotes.YOU_JOINED } && e.left.isEmpty()
    }

    private fun message(g: String, chat: Long, e: GroupPost.Event.Message) {
        val body = Body.decode(e.body) ?: return
        val sender = e.sender.toString()
        val shared = e.shared
        val author = shared?.let { hex(it.author) } ?: sender
        val at = shared?.let { it.atSeconds * 1000 } ?: now()
        val ref = if (shared == null) AppMailStore.refNumber(Ratchet.reference(e.code)) else null
        when (body) {
            // A fresh group text or reply is an alert event in this change's transaction; a shared older one is not (N1).
            is Body.Text -> history.addIncoming(chat, author, body.text, body.language, at, shared == null, packetId = ref,
                sharedBy = if (shared != null) sender else null).also { if (shared == null) alerts.record(it) }
            is Body.Reply -> history.addIncoming(chat, author, body.text, body.language, at, shared == null, packetId = ref,
                replyTo = AppMailStore.refNumber(body.ref), sharedBy = if (shared != null) sender else null).also { if (shared == null) alerts.record(it) }
            is Body.Reaction -> if (shared == null) history.addReaction(chat, sender, body.emoji, AppMailStore.refNumber(body.ref), at)
            is Body.PictureHead, is Body.PicturePart -> if (shared == null) pictures.accept(g, chat, sender, body, ref, at)
            else -> Unit
        }
    }

    /**
     * A member's receipt: this phone's messages it covers count once for that member; positions it says are missing go
     * by radio again, a few times at most (selective repair, as AE2 does for private mail).
     */
    private fun delivered(g: String, e: GroupPost.Event.Delivered) {
        val who = e.member.toString()
        val touched = HashSet<Long>()
        for (row in rows.outAt(g, e.epoch)) {
            if (e.entry.covers(row.seq)) {
                row.messageId?.let { rows.delivered(it, who); touched += it }
            } else if (row.seq < e.entry.highest && e.entry.highest - row.seq <= 32 && row.airings < MAX_AIRINGS && row.state != STATE_WAITING) {
                rows.setOutState(row.id, STATE_WAITING)
            }
        }
        for (id in touched) {
            val audience = rows.audience(id) ?: continue
            if (audience > 0 && rows.deliveredCount(id) >= audience) history.setStatus(id, DeliveryStatus.DELIVERED)
        }
    }

    private fun photo(g: String, e: GroupPost.Event.Photo) {
        val who = if (e.ofGroup) "" else e.sender.toString()
        rows.keepPhotoPiece(g, who, e.ofGroup, e.piece, now())
        val pieces = rows.photoPieces(g, who, e.ofGroup)
        // Any run of pieces from one head that makes a whole, checked photo (as for contacts, decision 50).
        for (from in pieces.indices.reversed()) {
            val run = pieces.subList(from, pieces.size)
            val photo = AvatarPhotos.join(run, group = true) ?: continue
            val head = run.mapNotNull { PictureWire.decodeGroup(it) as? PictureWire.Head }.firstOrNull() ?: continue
            rows.setPhoto(g, who, GroupRows.Photo(photo.webp, photo.width, photo.height, head.sketch))
            return
        }
    }

    // ---- what the transport does with the group outbox

    /** The radio took group outbox row [id]. */
    fun aired(id: Long) {
        val row = rows.out(id) ?: return
        if (row.state != STATE_WAITING) return
        rows.setOutState(id, STATE_SENT, row.airings + 1)
        row.messageId?.let { m -> if (history.message(m)?.status == DeliveryStatus.WAITING) history.setStatus(m, DeliveryStatus.SENT) }
    }

    /** A pinned hub took group outbox row [id]: it airs it (unless hub only) and keeps it for phones that ask. */
    fun reachedHub(id: Long) {
        val row = rows.out(id) ?: return
        if (row.state != STATE_WAITING) return
        rows.setOutState(id, STATE_HUB, row.airings + 1)
        row.messageId?.let { m ->
            val status = history.message(m)?.status
            if (status == DeliveryStatus.WAITING || status == DeliveryStatus.SENT) history.setStatus(m, DeliveryStatus.HUB)
        }
    }

    /** What [prune] let go of that the person should hear about: people who never got a group key. */
    class Pruned(val keysNotSent: List<AccountId>)

    /**
     * Old state goes (review G9-10): finished outbox rows, private bodies and hub-only packets that waited past the
     * 72-hour horizon (an epoch's key is wiped after that anyway), and picture pieces whose picture never completed.
     */
    fun prune(now: Long): Pruned = history.transaction {
        val horizon = now - GroupMember.KEEP_MS
        mail.expireWindowWait(horizon)
        rows.pruneOut(now - OUT_KEEP_MS, now)
        val unsent = rows.expirePrivate(horizon)
        rows.expireHubOnly(horizon)
        rows.expirePhotoPieces(horizon)
        pictures.expire(horizon)
        Pruned(unsent.filter { it.second == GroupControl.KEY }.map { AppMailStore.idOf(it.first) }.distinct())
    }

    /** The private bodies waiting for the Postman, opened: (row id, contact, body). */
    fun privates(): List<Triple<Long, AccountId, Body.Group>> = rows.privates().mapNotNull { r ->
        val bytes = vault.open(r.sealed, privateLabel(r.accountId, r.kind)) ?: run { rows.dropPrivate(r.id); return@mapNotNull null }
        Triple(r.id, AppMailStore.idOf(r.accountId), Body.Group(r.kind, bytes))
    }

    companion object {
        const val STATE_WAITING = "WAITING"
        const val STATE_SENT = "SENT"
        const val STATE_HUB = "HUB"
        /** A hub-only packet that no hub took within the reading horizon (nobody can read it any more). */
        const val STATE_EXPIRED = "EXPIRED"
        /** Finished outbox rows of no shown message are kept this long. */
        const val OUT_KEEP_MS = 7 * 86_400_000L
        /** How many times one group packet goes by radio at most (first airing plus repairs). */
        const val MAX_AIRINGS = 3

        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        fun hexBytes(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        private fun stateLabel(g: String) = "group-state:$g"
        private fun signerLabel(g: String) = "group-signer:$g"
        private fun privateLabel(account: String, kind: Int) = "group-private:$account:$kind"

        fun encodeInvited(list: List<Pair<AccountId, ByteArray>>): ByteArray {
            val o = ByteArrayOutputStream()
            o.write(list.size)
            for ((a, id) in list) { o.write(a.toBytes()); o.write(id) }
            return o.toByteArray()
        }

        fun decodeInvited(b: ByteArray): List<Pair<AccountId, ByteArray>> {
            val n = b[0].toInt() and 0xFF
            require(b.size == 1 + n * (AccountId.SIZE + P256.POINT))
            return List(n) { i ->
                val at = 1 + i * (AccountId.SIZE + P256.POINT)
                AccountId.fromBytes(b.copyOfRange(at, at + AccountId.SIZE)) to b.copyOfRange(at + AccountId.SIZE, at + AccountId.SIZE + P256.POINT)
            }
        }

        /** name length | name | RGB | picture | recent flag. */
        fun encodeDraft(d: GroupStore.Draft): ByteArray {
            val n = d.name.toByteArray(Charsets.UTF_8)
            return byteArrayOf(n.size.toByte()) + n + byteArrayOf((d.colour ushr 16).toByte(), (d.colour ushr 8).toByte(), d.colour.toByte()) +
                GroupAvatar.encode(d.avatar) + byteArrayOf(if (d.recentForNew) 1 else 0)
        }

        fun decodeDraft(b: ByteArray): GroupStore.Draft? = runCatching {
            val n = b[0].toInt() and 0xFF
            val name = String(b, 1, n, Charsets.UTF_8)
            val c = ByteBuffer.wrap(b, 1 + n, 3).let { ((it.get().toInt() and 0xFF) shl 16) or ((it.get().toInt() and 0xFF) shl 8) or (it.get().toInt() and 0xFF) }
            val (avatar, used) = GroupAvatar.decode(b, 4 + n)
            require(b.size == 4 + n + used + 1)
            GroupStore.Draft(name, c, avatar, b[b.size - 1].toInt() == 1)
        }.getOrNull()
    }
}

/** Codes of the lines the app writes into a group's chat ([MessageKind.NOTE]); the chat screen shows them in words. */
object GroupNotes {
    const val MADE = "made"
    const val YOU_JOINED = "you-joined"
    const val YOU_LEFT = "you-left"
    const val REMOVED = "removed"
    fun joined(accounts: List<String>) = "joined:" + accounts.joinToString(",")
    fun left(accounts: List<String>) = "left:" + accounts.joinToString(",")
    /** People an admin's epoch could not reach because they are no longer contacts (review G9-7). */
    fun unreachable(accounts: List<String>) = "unreachable:" + accounts.joinToString(",")
    /** The other person of a group of two left, so it ended on this phone (G4). */
    fun ended(account: String) = "ended:$account"
    /** The last admin handed the group to [account] and left (card 3): its envelope may still be on its way. */
    fun handedOver(account: String) = "handed:$account"
}
