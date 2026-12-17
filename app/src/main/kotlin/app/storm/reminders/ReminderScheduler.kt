package app.storm.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.storm.R
import app.storm.core.PlannedReminder
import app.storm.core.ReminderPlanner
import app.storm.core.Task
import app.storm.data.Repository
import app.storm.data.Settings
import app.storm.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

/**
 * Event and task reminders, scheduled on the phone itself with AlarmManager from the local database, so they
 * fire with the Mac closed and the app swiped away. Rescheduled whenever the data or the settings change, after
 * every background sync (15 min), after a reboot and after the time zone changes.
 *
 * The Galaxy Watch gets these through Android's normal notification bridging (the watch app schedules nothing
 * itself), so each reminder shows once on the wrist and "Done" on the watch runs here on the phone.
 */
class ReminderScheduler(
    private val context: Context,
    private val repo: Repository,
    private val settings: Settings,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val prefs = context.getSharedPreferences("storm-reminders", Context.MODE_PRIVATE)
    private val lock = Mutex()

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        createChannels(context)
        scope.launch {
            combine(repo.tasks, repo.events, settings.reminders) { t, e, p -> Triple(t, e, p) }
                .debounce(1_000)
                .collect { (t, e, p) -> apply(ReminderPlanner.plan(t, e, p, Instant.now(), ZoneId.systemDefault()), t) }
        }
    }

    /** Plan from the current database right away (boot, background sync, time zone change). */
    suspend fun rescheduleNow() {
        val tasks = repo.tasks.first()
        apply(ReminderPlanner.plan(tasks, repo.events.first(), settings.reminders.value, Instant.now(), ZoneId.systemDefault()), tasks)
    }

    private suspend fun apply(plan: List<PlannedReminder>, tasks: List<Task>) = lock.withLock {
        val previous = prefs.getStringSet(KEYS, emptySet()).orEmpty()
        val wanted = plan.associateBy { it.key }
        for (key in previous - wanted.keys) {
            alarms.cancel(pendingFire(key, null, PendingIntent.FLAG_NO_CREATE) ?: continue)
        }
        for (r in plan) runCatching { setAlarm(r) }.onFailure { Log.w(TAG, "Could not schedule ${r.key}", it) }
        prefs.edit().putStringSet(KEYS, wanted.keys).apply()
        clearFinishedTaskNotifications(tasks)
    }

    private fun setAlarm(r: PlannedReminder) {
        val pi = pendingFire(r.key, r, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val time = r.at.toEpochMilli()
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
    }

    private fun pendingFire(key: String, r: PlannedReminder?, flag: Int): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_FIRE)
            // The data URI makes each reminder its own PendingIntent, so they can be replaced and cancelled one by one.
            .setData(Uri.parse("storm-reminder://r/" + Uri.encode(key)))
        if (r != null) {
            intent.putExtra(EXTRA_KEY, r.key).putExtra(EXTRA_KIND, r.kind.name).putExtra(EXTRA_TARGET, r.targetId)
                .putExtra(EXTRA_TITLE, r.title).putExtra(EXTRA_TEXT, r.text).putExtra(EXTRA_AT, r.at.toEpochMilli())
        }
        return PendingIntent.getBroadcast(context, 0, intent, flag or PendingIntent.FLAG_IMMUTABLE)
    }

    /** A task ticked off anywhere (Mac, watch, phone) takes its reminder off the screen too. */
    private fun clearFinishedTaskNotifications(tasks: List<Task>) {
        val open = tasks.filterNot { it.completed }.map { it.id }.toSet()
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.activeNotifications.forEach { sbn ->
            val tag = sbn.tag ?: return@forEach
            if (tag.startsWith("t:") && tag.split(':').getOrNull(1) !in open) nm.cancel(tag, sbn.id)
        }
    }

    companion object {
        private const val TAG = "StormReminders"
        private const val KEYS = "scheduledKeys"
        const val CHANNEL_EVENTS = "events"
        const val CHANNEL_TASKS = "tasks"
        const val EXTRA_KEY = "key"
        const val EXTRA_KIND = "kind"
        const val EXTRA_TARGET = "target"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_AT = "at"
        const val NOTIFICATION_ID = 1

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_EVENTS, "Event reminders", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Before calendar events start" },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_TASKS, "Task reminders", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Tasks due today (in the morning) or at their due time" },
            )
        }

        fun canNotify(context: Context): Boolean =
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                (Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

        /** Shows one reminder. Called by [ReminderReceiver] when its alarm goes off. */
        fun show(context: Context, intent: Intent) {
            if (!canNotify(context)) return
            val key = intent.getStringExtra(EXTRA_KEY) ?: return
            val kind = runCatching { PlannedReminder.Kind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: "") }.getOrNull() ?: return
            val target = intent.getStringExtra(EXTRA_TARGET) ?: return
            val at = intent.getLongExtra(EXTRA_AT, 0L)
            // An alarm delivered very late (phone was off) is no longer useful.
            if (at > 0 && System.currentTimeMillis() - at > 6 * 3600_000L) return

            val open = PendingIntent.getActivity(
                context, key.hashCode(),
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_TAB, if (kind == PlannedReminder.Kind.TASK) "Tasks" else "Calendar"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = NotificationCompat.Builder(context, if (kind == PlannedReminder.Kind.TASK) CHANNEL_TASKS else CHANNEL_EVENTS)
                .setSmallIcon(R.drawable.ic_stat_storm)
                .setColor(0xFF6D7BFF.toInt())
                .setContentTitle(intent.getStringExtra(EXTRA_TITLE) ?: "Storm")
                .setContentText(intent.getStringExtra(EXTRA_TEXT) ?: "")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(if (kind == PlannedReminder.Kind.TASK) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_EVENT)
                .setPriority(if (kind == PlannedReminder.Kind.TASK) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
                .setGroup(if (kind == PlannedReminder.Kind.TASK) "storm-tasks" else "storm-events")
                .setWhen(if (at > 0) at else System.currentTimeMillis())
            if (kind == PlannedReminder.Kind.TASK) {
                val done = PendingIntent.getBroadcast(
                    context, key.hashCode(),
                    Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_DONE)
                        .setData(Uri.parse("storm-reminder://done/" + Uri.encode(key)))
                        .putExtra(EXTRA_KEY, key).putExtra(EXTRA_TARGET, target),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_stat_done, "Done", done).build())
            }
            try {
                NotificationManagerCompat.from(context).notify(key, NOTIFICATION_ID, builder.build())
            } catch (e: SecurityException) {
                Log.w(TAG, "Notification permission missing", e)
            }
        }
    }
}
