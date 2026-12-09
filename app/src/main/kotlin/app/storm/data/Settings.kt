package app.storm.data

import android.content.Context
import app.storm.core.ReminderPrefs
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Account(val serverUrl: String, val email: String, val token: String?)

/**
 * Server address and sign-in token.
 * Guess / TODO: the token sits in app-private SharedPreferences (unreadable by other apps, excluded
 * from backup). The plan says Android Keystore; worth adding before the phone holds anything sensitive.
 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("storm", Context.MODE_PRIVATE)
    private val _account = MutableStateFlow(read())
    val account: StateFlow<Account> = _account

    val token: String? get() = _account.value.token

    private fun read() = Account(
        serverUrl = prefs.getString("serverUrl", "") ?: "",
        email = prefs.getString("email", "") ?: "",
        token = prefs.getString("token", null),
    )

    fun save(serverUrl: String = _account.value.serverUrl, email: String = _account.value.email, token: String?) {
        prefs.edit().putString("serverUrl", serverUrl).putString("email", email).putString("token", token).apply()
        _account.value = read().copy(serverUrl = serverUrl, email = email, token = token)
    }

    fun clearToken() = save(token = null)

    /** Read-only GitHub token used only by the app updater (the repo is private). */
    var githubToken: String
        get() = prefs.getString("githubToken", "") ?: ""
        set(value) { prefs.edit().putString("githubToken", value.trim()).apply() }

    // ---------- Reminders (this phone only, not synced) ----------

    private val _reminders = MutableStateFlow(readReminders())
    val reminders: StateFlow<ReminderPrefs> = _reminders

    private fun readReminders(): ReminderPrefs {
        val minutes = prefs.getInt("reminderEventMinutes", 10)
        val daily = prefs.getInt("reminderDailyMinute", 8 * 60)
        return ReminderPrefs(
            eventMinutes = minutes.takeIf { it >= 0 },
            dailyAt = daily.takeIf { it >= 0 }?.let { LocalTime.of(it / 60, it % 60) },
            enabled = prefs.getBoolean("remindersEnabled", true),
        )
    }

    fun saveReminders(value: ReminderPrefs) {
        prefs.edit()
            .putInt("reminderEventMinutes", value.eventMinutes ?: -1)
            .putInt("reminderDailyMinute", value.dailyAt?.let { it.hour * 60 + it.minute } ?: -1)
            .putBoolean("remindersEnabled", value.enabled)
            .apply()
        _reminders.value = value
    }

    /** Whether Storm already asked for the notification permission once (Android 13+). */
    var askedNotificationPermission: Boolean
        get() = prefs.getBoolean("askedNotificationPermission", false)
        set(value) { prefs.edit().putBoolean("askedNotificationPermission", value).apply() }
}
