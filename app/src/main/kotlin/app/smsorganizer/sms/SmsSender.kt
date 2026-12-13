package app.smsorganizer.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SmsMessage
import app.smsorganizer.App
import app.smsorganizer.domain.Senders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Outbound SMS. Every message is stored first as "sending"; the phone then reports back (sent / failed / delivered) and the
 * conversation shows the real result, with the reason and a Retry button when it fails.
 */
object SmsSender {
    const val ACTION_SENT = "app.smsorganizer.SMS_SENT"
    const val ACTION_DELIVERED = "app.smsorganizer.SMS_DELIVERED"
    const val EXTRA_ID = "messageId"
    const val EXTRA_PARTS = "parts"

    /** Starts a send. Returns an explanation when it can't even start (bad number), otherwise null: the outcome arrives later. */
    fun sendChecked(ctx: Context, to: String, text: String, subId: Int = -1): String? {
        val number = Senders.dialable(to) ?: return "This sender can't receive replies: it has a name, not a phone number."
        if (text.isBlank()) return "Nothing to send."
        val app = ctx.applicationContext as? App ?: return "App not ready."
        app.scope.launch(Dispatchers.IO) {
            val sub = if (subId >= 0) subId else app.repo.preferredSubscription(Senders.core(number))
            val pid = if (DefaultSmsRole.isDefault(ctx)) SmsProvider.insertSent(ctx, number, text, sub) else null
            val id = app.repo.recordOutgoing(number, text, sub, pid)
            dispatch(ctx.applicationContext, id, number, text, sub)
        }
        return null
    }

    fun send(ctx: Context, to: String, text: String, subId: Int = -1): Boolean = sendChecked(ctx, to, text, subId) == null

    /** Tries a failed message again. */
    fun retry(ctx: Context, id: Long) {
        val app = ctx.applicationContext as? App ?: return
        app.scope.launch(Dispatchers.IO) {
            val m = app.db.messages().byId(id) ?: return@launch
            val number = Senders.dialable(m.sender) ?: return@launch
            app.db.messages().setSendStatus(id, 1, null)
            dispatch(ctx.applicationContext, id, number, m.body, m.subscriptionId)
        }
    }

    private fun manager(ctx: Context, subId: Int): SmsManager {
        @Suppress("DEPRECATION")
        return when {
            subId >= 0 -> if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java).createForSubscriptionId(subId) else SmsManager.getSmsManagerForSubscriptionId(subId)
            Build.VERSION.SDK_INT >= 31 -> ctx.getSystemService(SmsManager::class.java)
            else -> SmsManager.getDefault()
        }
    }

    private fun pending(ctx: Context, action: String, id: Long, part: Int, parts: Int): PendingIntent {
        val i = Intent(ctx, SmsStatusReceiver::class.java).setAction(action).setData(Uri.parse("smsstatus://$action/$id/$part"))
            .putExtra(EXTRA_ID, id).putExtra(EXTRA_PARTS, parts)
        // Mutable: the phone adds the delivery report to the intent.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, (id * 31 + part).toInt() xor action.hashCode(), i, flags)
    }

    private suspend fun dispatch(ctx: Context, id: Long, to: String, text: String, subId: Int) {
        val db = (ctx as? App ?: ctx.applicationContext as App).db
        var error: String? = null
        for (attempt in 0..1) {
            val sub = if (attempt == 0) subId else -1
            try {
                val sm = manager(ctx, sub)
                val parts = sm.divideMessage(text)
                val n = parts.size.coerceAtLeast(1)
                val sent = ArrayList((0 until n).map { pending(ctx, ACTION_SENT, id, it, n) })
                val delivered = ArrayList((0 until n).map { pending(ctx, ACTION_DELIVERED, id, it, n) })
                if (n > 1) sm.sendMultipartTextMessage(to, null, parts, sent, delivered)
                else sm.sendTextMessage(to, null, text, sent[0], delivered[0])
                return
            } catch (e: Exception) {
                error = (e.message ?: e.javaClass.simpleName)
                if (attempt == 0 && subId < 0) break // nothing else to try
            }
        }
        db.messages().setSendStatus(id, -1, "Couldn't start sending: $error")
    }

    fun reason(code: Int, extra: Int): String = when (code) {
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "The phone refused to send. Check the SIM, your balance and the message centre number" + if (extra > 0) " (code $extra)." else "."
        SmsManager.RESULT_ERROR_RADIO_OFF -> "Radio is off (airplane mode?)."
        SmsManager.RESULT_ERROR_NULL_PDU -> "The message could not be encoded."
        SmsManager.RESULT_ERROR_NO_SERVICE -> "No network signal."
        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "Too many messages sent too fast. Wait and retry."
        7 -> "This number or short code is not allowed."
        8 -> "This type of number is blocked by the phone or carrier."
        else -> "Sending failed (error $code)."
    }
}

/** Receives the phone's report for each sent message. */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? App ?: return
        val id = intent.getLongExtra(SmsSender.EXTRA_ID, -1)
        if (id < 0) return
        val rc = resultCode
        val pdu = intent.getByteArrayExtra("pdu")
        val fmt = intent.getStringExtra("format")
        val extra = intent.getIntExtra("errorCode", 0)
        val pending = goAsync()
        app.scope.launch(Dispatchers.IO) {
            try {
                val dao = app.db.messages()
                when (intent.action) {
                    SmsSender.ACTION_SENT ->
                        if (rc == Activity.RESULT_OK) dao.markSent(id)
                        else {
                            dao.setSendStatus(id, -1, SmsSender.reason(rc, extra))
                            dao.byId(id)?.providerId?.let { markProviderFailed(context, it) }
                        }
                    SmsSender.ACTION_DELIVERED -> {
                        val ok = pdu == null || runCatching { SmsMessage.createFromPdu(pdu, fmt)?.status == 0 }.getOrDefault(true)
                        if (ok) dao.markDelivered(id) else dao.setSendStatus(id, 2, "Not delivered to the other phone.")
                    }
                }
            } finally { pending.finish() }
        }
    }

    private fun markProviderFailed(ctx: Context, pid: Long) {
        runCatching {
            ctx.contentResolver.update(Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, pid.toString()),
                ContentValues().apply { put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED) }, null, null)
        }
    }
}
