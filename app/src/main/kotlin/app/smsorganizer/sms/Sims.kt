package app.smsorganizer.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager

data class SimInfo(val subId: Int, val slot: Int, val name: String) {
    val label get() = "SIM ${slot + 1}" + if (name.isNotBlank()) " · $name" else ""
}

/** The phone's active SIMs. Needs the phone-state permission; without it the list is empty. */
object Sims {
    const val PERMISSION = Manifest.permission.READ_PHONE_STATE

    fun hasPermission(ctx: Context) = ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun list(ctx: Context): List<SimInfo> {
        if (!hasPermission(ctx)) return emptyList()
        return runCatching {
            val sm = ctx.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
            @Suppress("MissingPermission")
            sm.activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }
                .map { SimInfo(it.subscriptionId, it.simSlotIndex, (it.displayName ?: it.carrierName)?.toString().orEmpty()) }
        }.getOrDefault(emptyList())
    }

    /** The SIM Android uses for texts when you don't choose. */
    fun defaultSms(): Int = runCatching { SubscriptionManager.getDefaultSmsSubscriptionId() }.getOrDefault(-1)
}
