package app.doublepan.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.doublepan.MainActivity
import app.doublepan.R
import app.doublepan.data.LocalStore
import app.doublepan.data.Todo
import java.time.Instant

/**
 * Posts one normal status-bar notification per todo at remind_at.
 * Uses inexact alarms so the app does not request the exact-alarm permission.
 * The system may deliver a notification a bit late while saving battery.
 */
class ReminderScheduler(context: Context) {
    private val app = context.applicationContext
    private val local = LocalStore(app)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)

    fun reschedule(userId: String) {
        ensureChannel()
        for (todo in local.allTodos(userId)) {
            val remindAt = todo.remindAt
            if (remindAt == null || todo.completedAt != null || todo.deleted) {
                cancelAlarm(todo.id)
                notifications.cancel(requestCode(todo.id))
                continue
            }
            if (sameInstant(todo.notifiedRemindAt, remindAt)) {
                cancelAlarm(todo.id)
                continue
            }
            val whenMillis = runCatching { Instant.parse(remindAt).toEpochMilli() }.getOrNull()
            if (whenMillis == null) {
                cancelAlarm(todo.id)
                continue
            }
            if (whenMillis <= System.currentTimeMillis()) {
                deliver(todo.id, remindAt)
            } else {
                notifications.cancel(requestCode(todo.id))
                schedule(todo.id, remindAt, whenMillis)
            }
        }
    }

    fun cancelAll(userId: String) {
        for (todo in local.allTodos(userId)) {
            cancelAlarm(todo.id)
            notifications.cancel(requestCode(todo.id))
        }
    }

    fun deliver(todoId: String, remindAt: String) {
        val todo = local.findTodo(todoId) ?: return
        if (todo.deleted || todo.completedAt != null || !sameInstant(todo.remindAt, remindAt)) {
            cancelAlarm(todoId)
            return
        }
        if (sameInstant(todo.notifiedRemindAt, remindAt)) {
            cancelAlarm(todoId)
            return
        }
        if (!canNotify()) {
            return
        }
        ensureChannel()
        notifications.notify(requestCode(todoId), notification(todo))
        local.markNotified(todoId, remindAt)
        cancelAlarm(todoId)
    }

    private fun schedule(todoId: String, remindAt: String, whenMillis: Long) {
        val pending = alarmIntent(todoId, remindAt)
        try {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMillis, pending)
        } catch (_: SecurityException) {
            alarms.set(AlarmManager.RTC_WAKEUP, whenMillis, pending)
        }
    }

    private fun cancelAlarm(todoId: String) {
        val pending = alarmIntent(todoId, remindAt = "")
        alarms.cancel(pending)
        pending.cancel()
    }

    private fun alarmIntent(todoId: String, remindAt: String): PendingIntent {
        val intent = Intent(app, ReminderReceiver::class.java)
            .putExtra(EXTRA_TODO_ID, todoId)
            .putExtra(EXTRA_REMIND_AT, remindAt)
        return PendingIntent.getBroadcast(
            app,
            requestCode(todoId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun notification(todo: Todo): Notification {
        val open = PendingIntent.getActivity(
            app,
            0,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(todo.title)
            .setContentText("待办提醒")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setShowWhen(true)
            .build()
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT < 33) {
            return true
        }
        return app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "待办提醒",
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        channel.description = "待办到提醒时间时出现在状态栏"
        notifications.createNotificationChannel(channel)
    }

    companion object {
        const val EXTRA_TODO_ID = "todo_id"
        const val EXTRA_REMIND_AT = "remind_at"
        private const val CHANNEL_ID = "todo-reminders"
    }
}

internal fun sameInstant(left: String?, right: String?): Boolean {
    if (left == null || right == null) {
        return left == right
    }
    val leftInstant = runCatching { Instant.parse(left) }.getOrNull() ?: return left == right
    val rightInstant = runCatching { Instant.parse(right) }.getOrNull() ?: return left == right
    return leftInstant == rightInstant
}

private fun requestCode(todoId: String): Int = todoId.hashCode()
