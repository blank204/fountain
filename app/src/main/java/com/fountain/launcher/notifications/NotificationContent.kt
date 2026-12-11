package com.fountain.launcher.notifications

import android.app.Notification
import androidx.core.app.NotificationCompat

/**
 * Pulls the most complete title and body out of a posted notification, so the inbox
 * shows what the expanded notification would have shown rather than its one-line
 * collapsed preview.
 */
internal object NotificationContent {

    /** Conversations keep only their latest few messages; the app holds the rest. */
    private const val MAX_MESSAGES = 6

    fun title(notification: Notification): String {
        val extras = notification.extras
        // Group chats: the conversation name ("Family") beats "Family: Alex".
        return (
            extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)
            )?.toString()?.trim().orEmpty()
    }

    fun body(notification: Notification, title: String): String =
        messages(notification, title)
            ?: inboxLines(notification)
            ?: notification.extras.let {
                (it.getCharSequence(Notification.EXTRA_BIG_TEXT)
                    ?: it.getCharSequence(Notification.EXTRA_TEXT))
                    ?.toString()?.trim().orEmpty()
            }

    /** MessagingStyle: one line per recent message, prefixed by its sender when useful. */
    private fun messages(notification: Notification, title: String): String? {
        val style = NotificationCompat.MessagingStyle
            .extractMessagingStyleFromNotification(notification) ?: return null
        val lines = style.messages.takeLast(MAX_MESSAGES).mapNotNull { message ->
            val text = message.text?.toString()?.trim()
            if (text.isNullOrEmpty()) return@mapNotNull null
            // A null person is the device's user, replying.
            val sender = (message.person ?: style.user).name?.toString()?.trim()
            // In a one-to-one chat the title already names the sender.
            if (sender.isNullOrEmpty() || sender == title) text else "$sender: $text"
        }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** InboxStyle (e.g. several emails summarised in one notification). */
    private fun inboxLines(notification: Notification): String? =
        notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { line -> line?.toString()?.trim()?.takeIf { it.isNotEmpty() } }
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString("\n")
}
