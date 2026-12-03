package org.phonemesh.app

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import org.phonemesh.core.mail.Postman
import org.phonemesh.core.wire.Body
import java.security.PrivateKey
import java.security.interfaces.ECPublicKey
import java.util.concurrent.CopyOnWriteArrayList

/**
 * v0.1.3 N2: tapping the shared new-message alert (id 9) raised for a private group. A group text that is the only unread
 * chat opens that group's conversation; with several unread chats the tap opens the chat list. The group is real (Awa's
 * app and Bea's GroupPost over memory, as in GroupScreensTest); the alert is the real notification SystemAlertHost builds,
 * and its own PendingIntent is sent as the shade would send it.
 *
 * Tests run without Android's notification permission, so Android drops what is posted: the alert is taken from
 * NotificationManager.activeNotifications when Android kept it, else the very notification SystemAlertHost built for it.
 */
@RunWith(AndroidJUnit4::class)
class GroupAlertTapTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val core get() = TestCore.core
    private val system = SystemAlertHost(context)
    private val monitors = ArrayList<Instrumentation.ActivityMonitor>()
    private val opened = ArrayList<Activity>()

    @After fun tearDown() {
        monitors.forEach { inst.removeMonitor(it) }
        opened.forEach { Views.finish(it) }
        repeat(3) { Views.finish(Views.resumed()) }
        runCatching { system.clear() }
        TestCore.uninstall()
    }

    /** New-message alerts as Android's host makes them: the real notification for each alert, posted when Android allows it. */
    private class PostingHost(private val system: SystemAlertHost) : AlertHost {
        val alerts = CopyOnWriteArrayList<Alert>()
        val built = CopyOnWriteArrayList<Notification>()
        override fun allowed() = true
        override fun prepare(words: Context) { system.prepare(words) }
        override fun show(alert: Alert, words: Context) {
            alerts += alert
            built += system.build(alert, words)
            // Without the permission Android drops it; with it, this is the alert the shade shows.
            runCatching { system.show(alert, words) }
        }
        override fun clear() { runCatching { system.clear() } }
    }

    /** Bea's group side, as in GroupScreensTest: her own GroupPost over memory, its private bodies sent by her Postman to Awa. */
    private class BeaGroups(val bea: PersonFixture.Bea, val awaIdentity: ByteArray) : GroupStore {
        val saved = LinkedHashMap<List<Byte>, GroupStore.Saved>()
        val invites = LinkedHashMap<List<Byte>, GroupStore.Invitation>()
        val keys = HashMap<List<Byte>, PrivateKey>()
        val private = ArrayList<Pair<AccountId, Body.Group>>()
        val packets = ArrayList<GroupPost.Packet>()
        val events = ArrayList<GroupPost.Event>()
        val post = GroupPost(bea.keys.identity, this, quietDelay = { 20_000L }, profileDelay = { 0L })
        override fun groups() = saved.keys.map { it.toByteArray() }
        override fun saved(group: ByteArray) = saved[group.toList()]
        override fun invitations() = invites.values.toList()
        override fun newSigner(group: ByteArray): ByteArray { val k = P256.generate(); keys[group.toList()] = k.private; return P256.compress(k.public as ECPublicKey) }
        override fun sign(group: ByteArray, data: ByteArray) = P256.sign(keys.getValue(group.toList()), data)
        override fun identityOf(account: AccountId) = if (account == bea.awa) awaIdentity else null
        override fun myProfile() = Profile(bea.name, bea.colour, Avatar.Letter)
        override fun myPhotoPieces(): List<ByteArray> = emptyList()
        override fun groupPhotoPieces(group: ByteArray): List<ByteArray> = emptyList()
        override fun recent(group: ByteArray, sinceMs: Long, max: Int): List<GroupShared> = emptyList()
        override fun commit(change: GroupPost.Change): Boolean {
            val g = change.group.toList()
            if (change.deleted) saved.remove(g) else change.saved?.let { saved[g] = it }
            change.invitation?.let { invites[g] = it }
            if (change.dropInvitation) invites.remove(g)
            private += change.private; packets += change.packets; events += change.events
            return true
        }
    }

    private lateinit var bea: PersonFixture.Bea
    private lateinit var beaGroups: BeaGroups
    private lateinit var beaPostman: Postman
    private lateinit var host: PostingHost
    private var taken = 0

    private fun prepare() {
        TestCore.install(language = "en-US", voices = listOf("fr", "en-US"), connected = true)
        host = PostingHost(system)
        TestCore.onMain { core.alertHost = host }
        bea = PersonFixture.meet("Bea").first
        val awaIdentity = TestCore.onMain { core.accounts.identity.copyOf() }
        beaGroups = BeaGroups(bea, awaIdentity)
        beaPostman = Postman(bea.keys, bea.store, quietDelay = { 20_000L },
            groups = Postman.GroupInbox { from, body, now -> beaGroups.post.takePrivate(from, body, now) })
        TestCore.onMain { core.setNewMessageAlerts(true) }
    }

    /** Every broadcast Awa sent since last time goes to Bea's phone. */
    private fun toBea(now: Long) {
        val sent = TestCore.onMain { TestCore.radio.broadcasts.drop(taken).map { it.payload } }
        taken += sent.size
        for (p in sent) if (!beaGroups.post.receive(p, now)) beaPostman.receive(p, now)
    }

    /** Everything Bea's phone has to send goes to Awa: private bodies through her Postman, group packets by radio. */
    private fun toAwa(now: Long) {
        val private = beaGroups.private.filter { it.first == bea.awa }; beaGroups.private.removeAll(private)
        for ((to, body) in private) PersonFixture.deliver(checkNotNull(beaPostman.send(to, body, null, now)).packet)
        val packets = beaGroups.packets.toList(); beaGroups.packets.clear()
        for (p in packets) if (!p.hubOnly) PersonFixture.deliver(p.sealed.packet)
        beaPostman.due(now + 60_000).forEach { PersonFixture.deliver(it.packet) }
    }

    /** Polls [condition] on the test thread, so it may use TestCore.onMain. */
    private fun until(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = android.os.SystemClock.uptimeMillis() + timeoutMs
        while (!condition()) {
            check(android.os.SystemClock.uptimeMillis() < end) { "Condition not met in $timeoutMs ms" }
            Thread.sleep(50)
        }
        inst.waitForIdleSync()
    }

    /** Awa's group "Market" with Bea in it and active. Returns Awa's group chat and the group id. */
    private fun activeGroup(): Pair<Long, ByteArray> {
        val chatId = checkNotNull(TestCore.onMain { core.createGroup("Market", 0x2E7D32, Avatar.Letter, null, listOf(bea.account)) })
        toBea(2_000_000)
        assertTrue(beaGroups.post.join(beaGroups.invites.values.single(), 2_000_000))
        toAwa(2_000_000)
        TestCore.onMain { core.groups.tick(System.currentTimeMillis() + GroupPost.ADMIN_BATCH_MS + 1); core.runPostman() }
        until(10_000) {
            toBea(2_100_000); toAwa(2_100_000)
            beaGroups.post.member(beaGroups.saved.keys.single().toByteArray())?.state == GroupMember.State.ACTIVE
        }
        return chatId to beaGroups.saved.keys.single().toByteArray()
    }

    /** Bea writes in the group; Awa's phone keeps it unread. */
    private fun groupText(chatId: Long, group: ByteArray, words: String, now: Long) {
        assertNotNull(beaGroups.post.send(group, listOf(Body.encode(Body.Text("en-US", words)) to false), null, now))
        toAwa(now)
        until { TestCore.onMain { core.history.messages(chatId).any { it.text == words } } }
    }

    private fun unread(chatId: Long) = TestCore.onMain { checkNotNull(core.history.chat(chatId)).unread }

    /** The alert's own tap: the PendingIntent of notification id 9, as Android holds it when it was posted, else as built. */
    private fun alertTap(): PendingIntent {
        val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))
        val posted = manager.activeNotifications.firstOrNull { it.id == SystemAlertHost.ALERT_ID }?.notification
        return checkNotNull((posted ?: host.built.last()).contentIntent) { "the alert has no tap" }
    }

    private fun watch(type: Class<*>) = inst.addMonitor(type.name, null, false).also { monitors += it }

    /** As the shade would: the system lets a notification's own tap open the app; this test process asks the same. */
    private fun send(tap: PendingIntent) {
        val options = if (Build.VERSION.SDK_INT >= 34) android.app.ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            .toBundle() else null
        tap.send(context, 0, null, null, null, null, options)
    }

    /** The resumed activity of [type], read through the lifecycle registry; callable from the test thread. */
    private fun resumedOf(type: Class<*>): Activity? = TestCore.onMain {
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull { it.javaClass == type }
    }

    @Test fun tapOneUnreadOpensGroup() {
        prepare()
        val (chatId, group) = activeGroup()
        groupText(chatId, group, "Fresh bread today", 2_200_000)
        assertEquals(1, unread(chatId))
        assertEquals("the alert is for the group chat alone", Alert(chatId, 1, fresh = true), host.alerts.last())
        val conversation = watch(ConversationActivity::class.java)
        send(alertTap())
        val shown = checkNotNull(inst.waitForMonitorWithTimeout(conversation, 10_000)) { "the group chat did not open" }
        opened += shown
        until(10_000) { resumedOf(ConversationActivity::class.java) === shown }
        assertEquals(chatId, shown.intent.getLongExtra(ConversationActivity.EXTRA_CHAT_ID, -1))
        Views.waitUntil(10_000) { core.openChatId == chatId }
        assertEquals("the group's own conversation", "Market", Views.textOf(Views.tagged(shown, "title")!!))
        until { Views.withText(shown, "Fresh bread today") != null }
        assertEquals(ChatKind.PRIVATE_GROUP, TestCore.onMain { checkNotNull(core.history.chat(chatId)).kind })
    }

    @Test fun replacingAGroupAlertOpensTheSecondGroup() {
        prepare()
        fun group(name: String) = TestCore.onMain {
            checkNotNull(core.createGroup(name, 0x2E7D32, Avatar.Letter, null, listOf(bea.account)))
        }
        val first = group("Market")
        val second = group("Garden")
        val previous = system.build(Alert(first, 1, fresh = true), context).contentIntent
        val current = system.build(Alert(second, 1, fresh = true), context).contentIntent
        assertTrue("each destination owns its tap", previous != current)
        val conversation = watch(ConversationActivity::class.java)
        send(checkNotNull(current))
        val shown = checkNotNull(inst.waitForMonitorWithTimeout(conversation, 10_000))
        opened += shown
        assertEquals(second, shown.intent.getLongExtra(ConversationActivity.EXTRA_CHAT_ID, -1))
        Views.waitUntil(10_000) { core.openChatId == second }
    }

    @Test fun tapSeveralUnreadOpensList() {
        prepare()
        val (chatId, group) = activeGroup()
        groupText(chatId, group, "Fresh bread today", 2_200_000)
        // Bea also writes to Awa alone: two chats are unread now.
        PersonFixture.deliver(checkNotNull(beaPostman.send(bea.awa, Body.Text("en-US", "Are you coming?"), null, 2_300_000)).packet)
        val personChat = TestCore.onMain { core.history.chats().single { it.kind == ChatKind.PERSON }.id }
        until { unread(personChat) == 1 }
        assertEquals(1, unread(chatId))
        assertEquals("one alert for both, opening the chat list", Alert(null, 2, fresh = true), host.alerts.last())
        val chats = watch(ChatsActivity::class.java)
        val conversation = watch(ConversationActivity::class.java)
        send(alertTap())
        val shown = checkNotNull(inst.waitForMonitorWithTimeout(chats, 10_000)) { "the chat list did not open" }
        opened += shown
        until(10_000) { resumedOf(ChatsActivity::class.java) === shown }
        assertEquals("no chat is opened", 0, conversation.hits)
        assertEquals(null, TestCore.onMain { core.openChatId })
        assertEquals("both stay unread", 1, unread(chatId))
        assertEquals(1, unread(personChat))
    }
}
