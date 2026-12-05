package com.pureguard.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Clock {
    fun dateKey(t: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))
    fun dayNumber(t: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance(); c.timeInMillis = t
        return (t + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)) / 86400000L
    }
    fun minuteOfDay(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }
    fun isWeekend(): Boolean {
        val d = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return d == Calendar.SATURDAY || d == Calendar.SUNDAY
    }
    fun dayLabel(day: Long): String {
        val off = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis())
        return SimpleDateFormat("EEE d MMM", Locale.US).format(Date(day * 86400000L - off + 43200000L))
    }
    fun fmtMin(m: Int): String {
        val mm = ((m % 1440) + 1440) % 1440
        val h = mm / 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "%d:%02d %s".format(h12, mm % 60, if (h < 12) "AM" else "PM")
    }
}

object Store {
    fun arr(c: Context, k: String): JSONArray =
        try { JSONArray(Prefs.sp(c).getString(k, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
    fun obj(c: Context, k: String): JSONObject =
        try { JSONObject(Prefs.sp(c).getString(k, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
    fun putArr(c: Context, k: String, a: JSONArray) = Prefs.sp(c).edit().putString(k, a.toString()).apply()
    fun putObj(c: Context, k: String, o: JSONObject) = Prefs.sp(c).edit().putString(k, o.toString()).apply()
}

/** Bedtime is stored as minutes after midnight; negative means before midnight (e.g. -30 = 11:30 PM). */
object Sleep {
    fun enabled(c: Context) = Prefs.sp(c).getBoolean("sleep_on", true)
    fun startBed(c: Context) = Prefs.sp(c).getInt("bed_start", 90)
    fun targetBed(c: Context) = Prefs.sp(c).getInt("bed_target", 0)
    fun wakeWeekday(c: Context) = Prefs.sp(c).getInt("wake_wd", 360)
    fun wakeWeekend(c: Context) = Prefs.sp(c).getInt("wake_we", 480)
    private fun setupDay(c: Context): Long {
        val sp = Prefs.sp(c)
        var d = sp.getLong("bed_day", 0L)
        if (d == 0L) { d = Clock.dayNumber(); sp.edit().putLong("bed_day", d).apply() }
        return d
    }
    fun resetSchedule(c: Context) = Prefs.sp(c).edit().putLong("bed_day", Clock.dayNumber()).apply()
    fun bedToday(c: Context): Int {
        val weeks = ((Clock.dayNumber() - setupDay(c)) / 7).toInt()
        return maxOf(targetBed(c), startBed(c) - 15 * weeks)
    }
    fun bedClock(c: Context) = ((bedToday(c) % 1440) + 1440) % 1440
    fun wakeClock(c: Context) = if (Clock.isWeekend()) wakeWeekend(c) else wakeWeekday(c)
    fun inWindow(c: Context): Boolean {
        if (!enabled(c)) return false
        val now = Clock.minuteOfDay(); val bed = bedClock(c); val wake = wakeClock(c)
        return if (bed <= wake) now in bed until wake else (now >= bed || now < wake)
    }
}

object Habits {
    fun done(c: Context, day: String, id: String): Boolean {
        val a = Store.obj(c, "habits").optJSONArray(day) ?: return false
        for (i in 0 until a.length()) if (a.getString(i) == id) return true
        return false
    }
    fun set(c: Context, day: String, id: String, v: Boolean) {
        val o = Store.obj(c, "habits")
        val old = o.optJSONArray(day) ?: JSONArray()
        val list = (0 until old.length()).map { old.getString(it) }.filter { it != id }.toMutableList()
        if (v) list.add(id)
        o.put(day, JSONArray(list))
        Store.putObj(c, "habits", o)
    }
    fun cleanStreak(c: Context): Int {
        var n = 0
        var t = System.currentTimeMillis()
        if (!done(c, Clock.dateKey(t), "clean")) t -= 86400000L
        while (n < 3650 && done(c, Clock.dateKey(t), "clean")) { n++; t -= 86400000L }
        return n
    }
}

object Ideas {
    val tags = listOf("Random", "ARAN", "VLSI", "FPGA", "Robocon", "Research")
    class Idea(val id: Long, val text: String, val tag: String, val status: String)

    fun all(c: Context): List<Idea> {
        val a = Store.arr(c, "ideas")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Idea(o.getLong("id"), o.getString("t"), o.optString("g", "Random"), o.optString("s", "INBOX"))
        }.reversed()
    }
    private fun save(c: Context, l: List<Idea>) {
        val a = JSONArray()
        l.reversed().forEach { a.put(JSONObject().put("id", it.id).put("t", it.text).put("g", it.tag).put("s", it.status)) }
        Store.putArr(c, "ideas", a)
    }
    fun add(c: Context, text: String, tag: String = "Random") {
        val a = Store.arr(c, "ideas")
        a.put(JSONObject().put("id", System.currentTimeMillis()).put("t", text).put("g", tag).put("s", "INBOX"))
        Store.putArr(c, "ideas", a)
    }
    fun update(c: Context, id: Long, tag: String?, status: String?) {
        save(c, all(c).map { if (it.id == id) Idea(it.id, it.text, tag ?: it.tag, status ?: it.status) else it })
    }
    fun remove(c: Context, id: Long) = save(c, all(c).filter { it.id != id })
    fun planned(c: Context): List<Idea> = all(c).filter { it.status == "PLANNED" || it.status == "DOING" }
    fun inboxCount(c: Context): Int = all(c).count { it.status == "INBOX" }
}

object Top3 {
    class Item(val t: String, val done: Boolean)
    fun get(c: Context): List<Item> {
        val a = Store.obj(c, "top3").optJSONArray(Clock.dateKey()) ?: return emptyList()
        return (0 until a.length()).map { val o = a.getJSONObject(it); Item(o.getString("t"), o.optBoolean("d", false)) }
    }
    private fun put(c: Context, l: List<Item>) {
        val o = Store.obj(c, "top3"); val a = JSONArray()
        l.forEach { a.put(JSONObject().put("t", it.t).put("d", it.done)) }
        o.put(Clock.dateKey(), a); Store.putObj(c, "top3", o)
    }
    fun add(c: Context, t: String) { val l = get(c).toMutableList(); if (l.size < 3) { l.add(Item(t, false)); put(c, l) } }
    fun toggle(c: Context, i: Int, v: Boolean) { val l = get(c).toMutableList(); if (i in l.indices) { l[i] = Item(l[i].t, v); put(c, l) } }
    fun remove(c: Context, i: Int) { val l = get(c).toMutableList(); if (i in l.indices) { l.removeAt(i); put(c, l) } }
}

object Tests {
    class T(val id: Long, val name: String, val day: Long, val course: String)
    fun list(c: Context): List<T> {
        val a = Store.arr(c, "tests"); val today = Clock.dayNumber()
        return (0 until a.length()).map {
            val o = a.getJSONObject(it); T(o.getLong("id"), o.getString("n"), o.getLong("d"), o.optString("c", ""))
        }.filter { it.day >= today }.sortedBy { it.day }
    }
    fun add(c: Context, name: String, day: Long, course: String = "") {
        val a = Store.arr(c, "tests")
        a.put(JSONObject().put("id", System.currentTimeMillis()).put("n", name).put("d", day).put("c", course))
        Store.putArr(c, "tests", a)
    }
    fun remove(c: Context, id: Long) {
        val a = Store.arr(c, "tests"); val n = JSONArray()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getLong("id") != id) n.put(o) }
        Store.putArr(c, "tests", n)
    }
}

/** Spaced repetition: a remembered card returns after 1, 3, 7, 21, then 60 days. A forgotten card restarts. */
object Cards {
    val steps = intArrayOf(1, 3, 7, 21, 60)
    class Card(val id: Long, val front: String, val back: String, var stage: Int, var due: Long)

    fun all(c: Context): MutableList<Card> {
        val a = Store.arr(c, "cards")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Card(o.getLong("id"), o.getString("f"), o.getString("b"), o.getInt("s"), o.getLong("d"))
        }.toMutableList()
    }
    private fun save(c: Context, l: List<Card>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("f", it.front).put("b", it.back).put("s", it.stage).put("d", it.due)) }
        Store.putArr(c, "cards", a)
    }
    fun add(c: Context, front: String, back: String) {
        val l = all(c); l.add(Card(System.currentTimeMillis(), front, back, 0, Clock.dayNumber())); save(c, l)
    }
    fun due(c: Context): List<Card> = all(c).filter { it.due <= Clock.dayNumber() }
    fun answer(c: Context, id: Long, ok: Boolean) {
        val l = all(c); val x = l.firstOrNull { it.id == id } ?: return
        val today = Clock.dayNumber()
        if (ok) { x.due = today + steps[x.stage]; x.stage = minOf(x.stage + 1, steps.size - 1) }
        else { x.stage = 0; x.due = today + 1 }
        save(c, l)
    }
}

object Study {
    private val defaults = listOf("Class tests", "VLSI", "Coding", "Electronics", "Projects", "Other")
    fun subjects(c: Context): List<String> {
        val cs = Courses.all(c).map { it.name }
        val base = if (cs.isNotEmpty()) cs + listOf("Skills & projects", "Other") else defaults
        val a = Store.arr(c, "subjects")
        val extra = (0 until a.length()).map { a.getString(it) }.filter { it !in base }
        return base + extra
    }
    fun addSubject(c: Context, s: String) {
        val a = Store.arr(c, "subjects"); a.put(s); Store.putArr(c, "subjects", a)
    }
    fun selected(c: Context): String = Prefs.sp(c).getString("sub_sel", "Class tests") ?: "Class tests"
    fun goalHours(c: Context) = Prefs.sp(c).getInt("goal_h", 20)
    fun active(c: Context) = Prefs.sp(c).getLong("sess_end", 0L) > 0L
    fun subject(c: Context): String = Prefs.sp(c).getString("sess_sub", "") ?: ""
    fun minutesLeft(c: Context): Int =
        (((Prefs.sp(c).getLong("sess_end", 0L) - System.currentTimeMillis()) / 60000) + 1).toInt().coerceAtLeast(0)

    fun start(c: Context, minutes: Int) {
        val now = System.currentTimeMillis(); val end = now + minutes * 60000L
        Prefs.sp(c).edit().putLong("sess_start", now).putLong("sess_end", end).putString("sess_sub", selected(c)).putBoolean("sess_short", minutes <= 10).apply()
        Detox.start(c, minutes)
        Reminders.scheduleSessionEnd(c, end)
    }
    private fun clear(c: Context) {
        Prefs.sp(c).edit().putLong("sess_end", 0L).putLong("sess_start", 0L).apply()
        Reminders.cancelSessionEnd(c)
    }
    fun stop(c: Context) {
        val sp = Prefs.sp(c); val end = sp.getLong("sess_end", 0L)
        if (end > 0L) {
            val mins = ((minOf(System.currentTimeMillis(), end) - sp.getLong("sess_start", 0L)) / 60000).toInt()
            if (mins > 0) log(c, subject(c), mins)
            Detox.end(c); clear(c)
        }
    }
    fun finalizeIfDone(c: Context): Boolean {
        val sp = Prefs.sp(c); val end = sp.getLong("sess_end", 0L)
        if (end > 0L && System.currentTimeMillis() >= end) {
            log(c, subject(c), ((end - sp.getLong("sess_start", 0L)) / 60000).toInt())
            clear(c); return true
        }
        return false
    }
    private fun log(c: Context, sub: String, mins: Int) {
        val all = Store.obj(c, "study_log"); val day = Clock.dateKey()
        val d = all.optJSONObject(day) ?: JSONObject()
        d.put(sub, d.optInt(sub, 0) + mins); all.put(day, d)
        Store.putObj(c, "study_log", all)
    }
    fun todayMinutes(c: Context): Int {
        val d = Store.obj(c, "study_log").optJSONObject(Clock.dateKey()) ?: return 0
        var s = 0; val keys = d.keys()
        while (keys.hasNext()) s += d.optInt(keys.next(), 0)
        return s
    }
    fun weekMinutes(c: Context): Map<String, Int> {
        val log = Store.obj(c, "study_log"); val out = linkedMapOf<String, Int>()
        for (i in 0..6) {
            val d = log.optJSONObject(Clock.dateKey(System.currentTimeMillis() - i * 86400000L)) ?: continue
            val keys = d.keys()
            while (keys.hasNext()) { val k = keys.next(); out[k] = (out[k] ?: 0) + d.optInt(k, 0) }
        }
        return out
    }
}
