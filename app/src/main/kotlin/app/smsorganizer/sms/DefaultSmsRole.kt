package app.smsorganizer.sms

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Telephony

/**
 * Default-SMS-app role helpers. The role is ONLY requested from an explicit user tap
 * (see OnboardingScreen) and the app degrades gracefully when the user declines.
 */
object DefaultSmsRole {
    /** Checks both the classic default-SMS setting and the Android 10+ role, since some phones only report one of them. */
    fun isDefault(ctx: Context): Boolean {
        if (Telephony.Sms.getDefaultSmsPackage(ctx) == ctx.packageName) return true
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS) && rm.isRoleHeld(RoleManager.ROLE_SMS)) return true
        }
        return false
    }

    /** Null when the role is unavailable or already held. */
    fun requestIntent(ctx: Context): Intent? =
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS) && !rm.isRoleHeld(RoleManager.ROLE_SMS))
                rm.createRequestRoleIntent(RoleManager.ROLE_SMS) else null
        } else {
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, ctx.packageName)
        }
}
