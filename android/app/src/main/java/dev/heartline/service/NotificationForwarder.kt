package dev.heartline.service

import dev.heartline.service.phone.CallForwarder
import android.app.Notification
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.heartline.HeartlineApp
import dev.heartline.app.health.NotificationDeduplicator
import dev.heartline.app.health.PhoneMessage
import dev.heartline.app.health.quietNow
import dev.heartline.protocol.NotificationKind
import dev.heartline.protocol.isSmsApp
import dev.heartline.protocol.watchIconFor
import androidx.core.app.NotificationCompat
import java.time.LocalTime

class NotificationForwarder : NotificationListenerService() {
    private val dedupe = NotificationDeduplicator()
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = application as HeartlineApp
        // The phone app's incoming call: its title is who is calling, for the watch's call alert (CallForwarder).
        if (sbn.notification.category == Notification.CATEGORY_CALL) {
            sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.let { CallForwarder.callerSeen(it) }
            return
        }
        val config = app.settings.notificationForwarding.value
        if (!config.enabled || sbn.packageName == packageName || sbn.packageName !in config.allowedPackages) return
        val flags = sbn.notification.flags
        if (flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY) != 0) return
        val minute = LocalTime.now().let { it.hour * 60 + it.minute }
        if (quietNow(minute, config.quietHoursStart, config.quietHoursEnd)) return
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(sbn.notification) }.getOrNull()
        val fresh = if (style != null && style.messages.isNotEmpty()) {
            val messages = style.messages.map { m -> PhoneMessage(messageHeading(style, m, sbn.notification), m.text?.toString().orEmpty(), m.timestamp) }
            dedupe.newMessages(sbn.key, messages)
        } else {
            val (title, text) = titleAndText(sbn.notification)
            val at = sbn.notification.`when`.takeIf { it > 0 } ?: sbn.postTime
            if (dedupe.accept(sbn.key, at, title, text, SystemClock.elapsedRealtime())) listOf(PhoneMessage(title, text, at)) else emptyList()
        }
        // A repost of what the watch already has (apps repost on every read, mute and reorder): nothing to send, and
        // nothing worth a line in the event log each time.
        if (fresh.isEmpty()) return
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        val kind = if (isSmsApp(sbn.packageName)) NotificationKind.GENERIC else NotificationKind.MESSAGE
        fresh.filter { it.title.isNotBlank() || it.text.isNotBlank() }.forEach {
            app.realController.forwardNotification(it.title, it.text, kind, label, watchIconFor(sbn.packageName))
        }
    }
}

/**
 * Who a chat message is from. Chat apps (WhatsApp, Telegram, Messages) post a MessagingStyle notification whose messages
 * carry the real sender; in a group the heading becomes "Sender · Group". The notification's title when neither is known.
 */
private fun messageHeading(style: NotificationCompat.MessagingStyle, m: NotificationCompat.MessagingStyle.Message, n: Notification): String {
    val sender = m.person?.name?.toString()?.takeIf { it.isNotBlank() } ?: style.user.name?.toString().orEmpty()
    val conversation = style.conversationTitle?.toString()?.takeIf { it.isNotBlank() && it != sender }
    val label = if (style.isGroupConversation && conversation != null) "$sender · $conversation" else sender.ifBlank { conversation.orEmpty() }
    return label.ifBlank { n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty() }
}

/** Title and text of a notification without chat messages (the caller has already read those through [messageHeading]). */
private fun titleAndText(n: Notification): Pair<String, String> {
    val extras = n.extras
    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
    val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
    return title to text
}
