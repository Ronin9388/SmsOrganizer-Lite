package app.smsorganizer.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import app.smsorganizer.domain.SenderKind
import app.smsorganizer.domain.Senders
import app.smsorganizer.App
import app.smsorganizer.R
import app.smsorganizer.data.notifyMode
import app.smsorganizer.data.AppSettings
import app.smsorganizer.data.MessageEntity
import app.smsorganizer.ui.MainActivity

class Notifier(private val ctx: Context) {
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    init {
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CH_MSG, "Messages", NotificationManager.IMPORTANCE_DEFAULT))
            nm.createNotificationChannel(NotificationChannel(CH_OTP, "Codes & priority", NotificationManager.IMPORTANCE_HIGH).apply { description = "One-time codes and priority people" })
        }
    }

    private fun openIntent(m: MessageEntity) = PendingIntent.getActivity(
        ctx, m.id.toInt(),
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_MESSAGE_ID, m.id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Silenced (junk / pending) messages never notify. Android 13+ requires the runtime permission. */
    fun notify(m: MessageEntity, st: AppSettings) {
        if (!st.notifyEnabled || m.seen || m.outgoing || m.senderCore in st.mutedSenders) return
        // A mode you set on the list wins over the list's Silence switch. Messages held back by Strict Sender Control stay quiet.
        val mode = st.notifyMode(m.categoryId)
        val quiet = when (mode) {
            "OFF" -> true
            "ON", "PRIORITY" -> m.silenced && m.bucket == app.smsorganizer.domain.Bucket.PENDING.name
            else -> m.silenced
        }
        if (quiet) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val code = m.otp
        val isOtp = code != null && !m.locked
        val who = (ctx.applicationContext as? App)?.contacts?.nameFor(m.sender) ?: m.sender
        val showText = st.notifyShowText && !m.locked
        val text = when {
            m.locked -> "Locked. Open the app and enter your PIN."
            isOtp && st.otpInNotification -> "Code: $code"
            isOtp -> "Verification code"
            showText -> m.body
            else -> "New message"
        }
        val loud = isOtp || m.priority || mode == "PRIORITY"
        val b = NotificationCompat.Builder(ctx, if (loud) CH_OTP else CH_MSG)
            .setSmallIcon(R.drawable.ic_stat_sms)
            .setContentTitle(if (m.locked) "New message" else who)
            .setContentText(text)
            .setPriority(if (loud) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            // Locked text and codes are PRIVATE: hidden on the lock screen, shown once the phone is unlocked.
            .setVisibility(if (isOtp || m.locked) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setPublicVersion(NotificationCompat.Builder(ctx, CH_MSG).setSmallIcon(R.drawable.ic_stat_sms).setContentTitle("New message").build())
            .setContentIntent(openIntent(m)).setAutoCancel(true)
        if (showText && !isOtp) b.setStyle(NotificationCompat.BigTextStyle().bigText(m.body))
        if (!m.locked) addButtons(b, m, st, if (isOtp) code else null)
        nm.notify(m.id.toInt(), b.build())
    }

    private fun isFarsi(st: AppSettings) = st.language == "fa" || (st.language == "system" && java.util.Locale.getDefault().language == "fa")

    private fun action(m: MessageEntity, act: String, mutable: Boolean = false) = PendingIntent.getBroadcast(
        ctx, (m.id.toInt() * 8) + act.hashCode().and(7),
        Intent(ctx, NotificationActionReceiver::class.java).setAction(act).putExtra(NotificationActionReceiver.EXTRA_ID, m.id),
        PendingIntent.FLAG_UPDATE_CURRENT or (if (mutable) (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) else PendingIntent.FLAG_IMMUTABLE),
    )

    /** Reply (inline box), Read and Delete under the message. Locked messages get none, so a locked text can't be acted on blind. */
    private fun addButtons(b: NotificationCompat.Builder, m: MessageEntity, st: AppSettings, code: String?) {
        val fa = isFarsi(st)
        fun l(en: String, faText: String) = if (fa) faText else en
        // Android shows three buttons. A code message gets the code itself as the first button (tap = copy), then Read and Delete.
        if (code != null) {
            val copy = Intent(ctx, CopyCodeReceiver::class.java).putExtra(CopyCodeReceiver.EXTRA_CODE, code).putExtra(CopyCodeReceiver.EXTRA_NOTIFICATION_ID, m.id.toInt())
            val label = if (st.otpInNotification) code else l("Copy code", "کپی کد")
            b.addAction(0, label, PendingIntent.getBroadcast(ctx, m.id.toInt(), copy, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else if (Senders.kind(m.sender) != SenderKind.ALPHANUMERIC) {
            val ri = RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY).setLabel(l("Type a reply", "پاسخ را بنویسید")).build()
            b.addAction(NotificationCompat.Action.Builder(0, l("Reply", "پاسخ"), action(m, NotificationActionReceiver.ACTION_REPLY, mutable = true))
                .addRemoteInput(ri).setAllowGeneratedReplies(false).build())
        }
        b.addAction(0, l("Read", "خوانده شد"), action(m, NotificationActionReceiver.ACTION_READ))
        b.addAction(0, l("Delete", "حذف"), action(m, NotificationActionReceiver.ACTION_DELETE))
    }

    private companion object { const val CH_MSG = "messages"; const val CH_OTP = "otp" }
}
