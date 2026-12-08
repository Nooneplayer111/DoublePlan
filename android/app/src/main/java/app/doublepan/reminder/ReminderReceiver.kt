package app.doublepan.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val todoId = intent.getStringExtra(ReminderScheduler.EXTRA_TODO_ID) ?: return
        val remindAt = intent.getStringExtra(ReminderScheduler.EXTRA_REMIND_AT) ?: return
        ReminderScheduler(context).deliver(todoId, remindAt)
    }
}
