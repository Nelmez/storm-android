package app.storm.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import app.storm.StormApp
import app.storm.core.Collections
import app.storm.core.jsonOf
import kotlinx.coroutines.launch

/** Alarm went off, "Done" was tapped (on the phone or the watch), or the phone rebooted / changed time zone. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as StormApp).container
        when (intent.action) {
            ACTION_FIRE -> ReminderScheduler.show(context, intent)
            ACTION_DONE -> {
                val key = intent.getStringExtra(ReminderScheduler.EXTRA_KEY)
                val id = intent.getStringExtra(ReminderScheduler.EXTRA_TARGET) ?: return
                if (key != null) NotificationManagerCompat.from(context).cancel(key, ReminderScheduler.NOTIFICATION_ID)
                val pending = goAsync()
                container.scope.launch {
                    try {
                        container.repo.update(Collections.TASKS, id, jsonOf("completed" to true))
                    } finally {
                        pending.finish()
                    }
                }
            }
            else -> {
                // BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIMEZONE_CHANGED, TIME_SET: alarms are gone or at the wrong time.
                val pending = goAsync()
                container.scope.launch {
                    try { container.reminders.rescheduleNow() } finally { pending.finish() }
                }
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "app.storm.reminders.FIRE"
        const val ACTION_DONE = "app.storm.reminders.DONE"
    }
}
