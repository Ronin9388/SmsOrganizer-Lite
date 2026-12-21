package app.smsorganizer.notify

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import app.smsorganizer.App
import app.smsorganizer.sms.SmsSender
import kotlinx.coroutines.launch

/**
 * The buttons under a message notification: Junk (the message goes to Junk and its words are learned), Read, Reply (inline box) and Junk sender.
 * Not exported: only our own PendingIntents reach it.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        if (id < 0) return
        val app = ctx.applicationContext as? App ?: return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()?.trim()
        // The notification disappears the instant the button is tapped; the database work follows in the background.
        // (A reply keeps the notification until it is sent, because Android shows a spinner on it meanwhile.)
        if (intent.action != ACTION_REPLY) nm?.cancel(id.toInt())
        val pending = goAsync()
        app.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                when (intent.action) {
                    ACTION_DELETE -> app.repo.deleteForever(listOf(id))
                    ACTION_READ -> app.repo.markRead(id)
                    ACTION_JUNK_SENDER -> app.repo.junkSender(id).forEach { nm?.cancel(it.toInt()) }
                    ACTION_REPLY -> {
                        val m = app.repo.message(id)
                        if (m != null && !reply.isNullOrEmpty()) {
                            SmsSender.send(ctx, m.sender, reply, m.subscriptionId)
                            app.repo.markRead(id)
                        }
                        // Clears the reply spinner; the sent text is now in the conversation.
                        nm?.cancel(id.toInt())
                    }
                }
            } catch (_: Exception) {
                // A failed button must never crash the receiver; the notification simply stays.
            } finally { pending.finish() }
        }
    }

    companion object {
        const val EXTRA_ID = "message_id"; const val KEY_REPLY = "reply_text"
        const val ACTION_DELETE = "app.smsorganizer.NOTIF_DELETE"; const val ACTION_READ = "app.smsorganizer.NOTIF_READ"
        const val ACTION_REPLY = "app.smsorganizer.NOTIF_REPLY"; const val ACTION_JUNK_SENDER = "app.smsorganizer.NOTIF_JUNK_SENDER"
    }
}
