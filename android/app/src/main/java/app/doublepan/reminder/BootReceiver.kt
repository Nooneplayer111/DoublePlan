package app.doublepan.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.doublepan.data.SessionStore

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val session = SessionStore(context).read()
        val userId = session.userId
        if (session.token.isNullOrBlank() || userId.isNullOrBlank()) {
            return
        }
        ReminderScheduler(context).reschedule(userId)
    }
}
