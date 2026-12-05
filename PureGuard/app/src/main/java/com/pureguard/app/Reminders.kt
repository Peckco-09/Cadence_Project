package com.pureguard.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar

object Reminders {
    private const val CH = "pg_reminders"

    private fun triggerAt(daysAhead: Int, minute: Int): Long {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, daysAhead)
        c.set(Calendar.HOUR_OF_DAY, minute / 60); c.set(Calendar.MINUTE, minute % 60)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun nextTrigger(minute: Int): Long {
        var t = triggerAt(0, minute)
        if (t <= System.currentTimeMillis() + 1000) t = triggerAt(1, minute)
        return t
    }

    private fun pi(c: Context, id: Int, title: String? = null, text: String? = null): PendingIntent {
        val i = Intent(c, ReminderReceiver::class.java).putExtra("id", id)
        if (title != null) i.putExtra("t", title)
        if (text != null) i.putExtra("x", text)
        return PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun cancel(c: Context, id: Int) { c.getSystemService(AlarmManager::class.java).cancel(pi(c, id)) }

    fun atDay(c: Context, id: Int, daysAhead: Int, minute: Int, title: String, text: String) {
        val t = triggerAt(daysAhead, minute)
        if (t <= System.currentTimeMillis() + 1000) return
        c.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi(c, id, title, text))
    }

    fun scheduleAll(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val on = Prefs.sp(c).getBoolean("rem_on", true)
        cancel(c, 3)
        val times = mapOf(1 to (Sleep.bedClock(c) + 1440 - 45) % 1440, 2 to 22 * 60, 4 to 20 * 60 + 30, 5 to 5 * 60 + 30)
        for ((id, m) in times) {
            if (on || id == 5) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTrigger(m), pi(c, id))
            else am.cancel(pi(c, id))
        }
        val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        if (on) atDay(c, 6, (Calendar.SUNDAY - dow + 7) % 7, 18 * 60, "Weekly idea review 💡", "Decide which ideas deserve time this week.")
        try { Planner.scheduleToday(c); Planner.scheduleTests(c) } catch (_: Exception) {}
    }

    fun scheduleSessionEnd(c: Context, end: Long) {
        c.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi(c, 9))
    }
    fun cancelSessionEnd(c: Context) = cancel(c, 9)

    fun show(c: Context, id: Int, title: String, text: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "PureGuard reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(c, CH).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build()
        nm.notify(id, n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getIntExtra("id", 0)
        when {
            id == 1 -> Reminders.show(c, 1, "Wind-down time 🌙",
                "Bedtime is ${Clock.fmtMin(Sleep.bedClock(c))}. Park your ideas and charge the phone away from the bed.")
            id == 2 -> { val n = Cards.due(c).size; if (n > 0) Reminders.show(c, 2, "$n flashcards due", "Two minutes now locks it into memory.") }
            id == 4 -> if (!Habits.done(c, Clock.dateKey(), "duo")) Reminders.show(c, 4, "Duolingo time 🦉", "Five minutes keeps your streak alive.")
            id == 9 -> {
                Study.finalizeIfDone(c)
                if (Prefs.sp(c).getBoolean("sess_short", false)) Reminders.show(c, 9, "10 minutes done ✅", "You started, that was the hard part. Keep going for 25 more?")
                else Reminders.show(c, 9, "Session complete 🎉", "Take a 10-minute break. Water and stretch.")
            }
            id == 6 -> { val n = Ideas.inboxCount(c); if (n > 0) Reminders.show(c, 6, "Weekly idea review 💡", "$n idea(s) in your Inbox. Decide which deserve time this week.") }
            id >= 100 -> Reminders.show(c, id, i.getStringExtra("t") ?: "PureGuard", i.getStringExtra("x") ?: "")
        }
        if (id in 1..6) Reminders.scheduleAll(c)
    }
}
