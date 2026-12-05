package com.pureguard.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

object Courses {
    class Mark(val n: String, val s: Double, val m: Double)
    class Course(
        val id: Long, var name: String, var credits: Int, var attended: Int, var total: Int,
        var handout: String, var handoutName: String, var grade: String, val marks: MutableList<Mark>,
        var code: String = "", var slot: String = ""
    )

    fun all(c: Context): MutableList<Course> {
        val a = Store.arr(c, "courses")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            val ms = o.optJSONArray("marks") ?: JSONArray()
            Course(o.getLong("id"), o.getString("n"), o.optInt("cr", 3), o.optInt("att", 0), o.optInt("tot", 0),
                o.optString("h", ""), o.optString("hn", ""), o.optString("g", "A"),
                (0 until ms.length()).map { i -> val m = ms.getJSONObject(i); Mark(m.getString("n"), m.getDouble("s"), m.getDouble("m")) }.toMutableList(),
                o.optString("cd", ""), o.optString("sl", ""))
        }.toMutableList()
    }
    private fun save(c: Context, l: List<Course>) {
        val a = JSONArray()
        l.forEach { x ->
            val ms = JSONArray()
            x.marks.forEach { ms.put(JSONObject().put("n", it.n).put("s", it.s).put("m", it.m)) }
            a.put(JSONObject().put("id", x.id).put("n", x.name).put("cr", x.credits).put("att", x.attended)
                .put("tot", x.total).put("cd", x.code).put("sl", x.slot)
                .put("h", x.handout).put("hn", x.handoutName).put("g", x.grade).put("marks", ms))
        }
        Store.putArr(c, "courses", a)
    }
    fun add(c: Context, name: String, credits: Int, code: String = "", slot: String = ""): Long {
        val l = all(c); val id = System.currentTimeMillis()
        l.add(Course(id, name, credits, 0, 0, "", "", "A", mutableListOf(), code, slot)); save(c, l)
        return id
    }
    fun update(c: Context, id: Long, f: (Course) -> Unit) {
        val l = all(c); l.firstOrNull { it.id == id }?.let(f); save(c, l)
    }
    fun remove(c: Context, id: Long) = save(c, all(c).filter { it.id != id })
    fun get(c: Context, id: Long): Course? = all(c).firstOrNull { it.id == id }
    fun percent(x: Course): Double = if (x.total == 0) 100.0 else x.attended * 100.0 / x.total
    fun skippable(x: Course): Int = maxOf(0, (4 * x.attended - 3 * x.total) / 3)
    fun needed(x: Course): Int = maxOf(0, 3 * x.total - 4 * x.attended)
    fun internalPercent(x: Course): Double? {
        val mx = x.marks.sumOf { it.m }
        return if (mx <= 0.0) null else (x.marks.sumOf { it.s } * 100.0 / mx)
    }
}

object Timetable {
    class P(val s: Int, val e: Int, val name: String)
    fun orders(c: Context) = Prefs.sp(c).getInt("do_count", 5)
    fun periods(c: Context, order: Int): List<P> {
        val a = Store.obj(c, "tt").optJSONArray(order.toString()) ?: return emptyList()
        return (0 until a.length()).map { val o = a.getJSONObject(it); P(o.getInt("s"), o.getInt("e"), o.getString("c")) }.sortedBy { it.s }
    }
    fun add(c: Context, order: Int, p: P) {
        val all = Store.obj(c, "tt")
        val a = all.optJSONArray(order.toString()) ?: JSONArray()
        a.put(JSONObject().put("s", p.s).put("e", p.e).put("c", p.name))
        all.put(order.toString(), a); Store.putObj(c, "tt", all)
    }
    fun remove(c: Context, order: Int, p: P) {
        val all = Store.obj(c, "tt")
        val a = all.optJSONArray(order.toString()) ?: return
        val n = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (!(o.getInt("s") == p.s && o.getInt("e") == p.e && o.getString("c") == p.name)) n.put(o)
        }
        all.put(order.toString(), n); Store.putObj(c, "tt", all)
    }
}

object DayOrder {
    private fun dow(day: Long) = ((day + 4) % 7).toInt()   // 0 = Sunday (day 0 = Thursday)
    private fun reg(day: Long, hol: Set<Long>) = dow(day) in 1..5 && day !in hol

    fun holidays(c: Context): Set<Long> {
        val a = Store.arr(c, "hol"); return (0 until a.length()).map { a.getLong(it) }.toSet()
    }
    private fun saveHol(c: Context, l: Set<Long>) { val a = JSONArray(); l.forEach { a.put(it) }; Store.putArr(c, "hol", a) }
    fun isHoliday(c: Context, day: Long) = day in holidays(c)
    fun setHoliday(c: Context, day: Long, on: Boolean) {
        val l = holidays(c).toMutableSet(); if (on) l.add(day) else l.remove(day); saveHol(c, l)
    }
    fun addHolidays(c: Context, from: Long, to: Long) {
        val l = holidays(c).toMutableSet(); var d = from
        while (d <= to && d - from < 120) { l.add(d); d++ }
        saveHol(c, l)
    }
    fun removeHolidays(c: Context, from: Long, to: Long) {
        saveHol(c, holidays(c).filter { it < from || it > to }.toSet())
    }
    fun ranges(c: Context): List<Pair<Long, Long>> {
        val l = holidays(c).filter { it >= Clock.dayNumber() }.sorted()
        val out = mutableListOf<Pair<Long, Long>>(); var s = -1L; var p = -1L
        for (d in l) {
            if (s < 0) { s = d; p = d } else if (d == p + 1) p = d else { out.add(Pair(s, p)); s = d; p = d }
        }
        if (s >= 0) out.add(Pair(s, p))
        return out
    }

    /** Working Saturdays / special days that follow another day order. */
    fun special(c: Context): Map<Long, Int> {
        val o = Store.obj(c, "special"); val out = linkedMapOf<Long, Int>(); val k = o.keys()
        while (k.hasNext()) { val key = k.next(); val d = key.toLongOrNull() ?: continue; out[d] = o.optInt(key, 1) }
        return out
    }
    fun setSpecial(c: Context, day: Long, order: Int) { val o = Store.obj(c, "special"); o.put(day.toString(), order); Store.putObj(c, "special", o) }
    fun removeSpecial(c: Context, day: Long) { val o = Store.obj(c, "special"); o.remove(day.toString()); Store.putObj(c, "special", o) }

    fun isRegular(c: Context, day: Long) = reg(day, holidays(c))
    fun isWorking(c: Context, day: Long): Boolean = isRegular(c, day) || special(c).containsKey(day)

    fun setToday(c: Context, order: Int) {
        val hol = holidays(c)
        var d = Clock.dayNumber(); var g = 0
        while (!reg(d, hol) && g++ < 30) d++
        Prefs.sp(c).edit().putLong("do_anchor", d).putInt("do_val", order).apply()
    }

    fun orderOn(c: Context, day: Long): Int? {
        special(c)[day]?.let { return it }
        val hol = holidays(c)
        if (!reg(day, hol)) return null
        val anchor = Prefs.sp(c).getLong("do_anchor", 0L)
        if (anchor == 0L || day < anchor) return null
        val n = Timetable.orders(c)
        var cur = Prefs.sp(c).getInt("do_val", 1); var d = anchor; var g = 0
        while (d < day && g++ < 800) { d++; if (reg(d, hol)) cur = cur % n + 1 }
        return cur
    }
}

object Planner {
    class Block(val s: Int, val e: Int, val kind: String, val title: String, val customId: Long = 0L)
    class FocusNeed(val course: Courses.Course, val internalPct: Double?, val attPct: Double, val reason: String)

    fun isClubSkippedToday(c: Context): Boolean =
        Prefs.sp(c).getLong("club_skip_day", 0L) == Clock.dayNumber()

    fun setClubSkippedToday(c: Context, skip: Boolean) {
        Prefs.sp(c).edit().putLong("club_skip_day", if (skip) Clock.dayNumber() else 0L).apply()
    }

    fun customBlocks(c: Context, day: Long = Clock.dayNumber()): List<Block> {
        val a = Store.obj(c, "custom_blocks").optJSONArray(day.toString()) ?: return emptyList()
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Block(o.getInt("s"), o.getInt("e"), o.optString("k", "STUDY"), o.getString("t"), o.getLong("id"))
        }.sortedBy { it.s }
    }

    fun addCustomBlock(c: Context, s: Int, e: Int, kind: String, title: String, day: Long = Clock.dayNumber()) {
        val obj = Store.obj(c, "custom_blocks")
        val a = obj.optJSONArray(day.toString()) ?: JSONArray()
        a.put(JSONObject().put("id", System.currentTimeMillis()).put("s", s).put("e", e).put("k", kind).put("t", title))
        obj.put(day.toString(), a)
        Store.putObj(c, "custom_blocks", obj)
    }

    fun removeCustomBlock(c: Context, id: Long, day: Long = Clock.dayNumber()) {
        val obj = Store.obj(c, "custom_blocks")
        val a = obj.optJSONArray(day.toString()) ?: return
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.getLong("id") != id) out.put(o)
        }
        obj.put(day.toString(), out)
        Store.putObj(c, "custom_blocks", obj)
    }

    fun skipAutoKey(c: Context, title: String, day: Long = Clock.dayNumber()) {
        val obj = Store.obj(c, "skip_blocks")
        val a = obj.optJSONArray(day.toString()) ?: JSONArray()
        a.put(title)
        obj.put(day.toString(), a)
        Store.putObj(c, "skip_blocks", obj)
    }

    private fun skippedTitles(c: Context, day: Long): Set<String> {
        val a = Store.obj(c, "skip_blocks").optJSONArray(day.toString()) ?: return emptySet()
        return (0 until a.length()).map { a.getString(it) }.toSet()
    }

    /** Ranks courses by weakest internal marks and attendance risk so you know what to focus on most. */
    fun focusRanking(c: Context): List<FocusNeed> {
        return Courses.all(c).map { x ->
            val intPct = Courses.internalPercent(x)
            val attPct = Courses.percent(x)
            val reason = when {
                intPct != null && intPct < 60.0 -> "Internal ${"%.0f".format(intPct)}% · High priority"
                intPct != null && intPct < 75.0 -> "Internal ${"%.0f".format(intPct)}% · Needs boost"
                x.total > 0 && attPct < 75.0 -> "Attendance ${"%.0f".format(attPct)}% · Attend next ${Courses.needed(x)}"
                intPct != null -> "Internal ${"%.0f".format(intPct)}% · On track"
                else -> "Steady revision"
            }
            FocusNeed(x, intPct, attPct, reason)
        }.sortedWith(compareBy<FocusNeed> { it.internalPct ?: 85.0 }.thenBy { it.attPct })
    }

    private fun sub(free: MutableList<IntArray>, s: Int, e: Int) {
        val out = mutableListOf<IntArray>()
        for (f in free) {
            if (e <= f[0] || s >= f[1]) { out.add(f); continue }
            if (s > f[0]) out.add(intArrayOf(f[0], s))
            if (e < f[1]) out.add(intArrayOf(e, f[1]))
        }
        free.clear(); free.addAll(out)
    }

    private fun queue(c: Context, day: Long): List<Triple<String, String, Int>> {
        val q = mutableListOf<Triple<String, String, Int>>()
        val due = Cards.due(c).size
        if (due > 0) q.add(Triple("REVISE", "Flashcards review ($due due)", 15))

        val tests = Tests.list(c).filter { it.day - day <= 14 }
        for (t in tests) {
            val left = (t.day - day).toInt()
            val reps = if (left <= 3) 3 else if (left <= 7) 2 else 1
            val who = if (t.course.isNotEmpty()) t.course else t.name
            repeat(reps) {
                q.add(Triple("STUDY", "Prepare: $who · ${t.name} ${if (left == 0) "today" else "in $left d"}", 60))
            }
        }

        // Prioritize weaker subjects based on internal marks
        val ranked = focusRanking(c)
        ranked.filter { (it.internalPct ?: 100.0) < 75.0 }.forEach { need ->
            val pct = need.internalPct?.let { "${"%.0f".format(it)}%" } ?: ""
            q.add(Triple("STUDY", "Focus: ${need.course.name}${if (pct.isNotEmpty()) " (Internal $pct)" else ""}", 50))
        }

        val ideas = Ideas.planned(c)
        if (ideas.isNotEmpty()) {
            q.add(Triple("IDEA", "Project: ${ideas[(day % ideas.size).toInt()].text.take(55)}", 60))
        }

        if (tests.isEmpty()) {
            ranked.forEach { need -> q.add(Triple("REVISE", "Revise: ${need.course.name}", 45)) }
        }
        q.add(Triple("SKILL", "Skill & Lifestyle: coding / reading / fitness", 45))
        return q
    }

    fun forToday(c: Context): List<Block> {
        val day = Clock.dayNumber(); val now = Clock.minuteOfDay(); val sp = Prefs.sp(c)
        val working = DayOrder.isWorking(c, day)
        val order = DayOrder.orderOn(c, day)
        val blocks = mutableListOf<Block>()
        val wake = Sleep.wakeClock(c)
        val bedMin = Sleep.bedToday(c)
        val dayEnd = (if (bedMin < 300) bedMin + 1440 else bedMin) - 45
        val free = mutableListOf(intArrayOf(wake + 60, dayEnd))

        if (order != null) for (p in Timetable.periods(c, order)) {
            blocks.add(Block(p.s, p.e, "CLASS", p.name)); sub(free, p.s, p.e)
        }
        var clubE = 0
        if (sp.getBoolean("club_on", true) && !isClubSkippedToday(c)) {
            val cs = if (working) sp.getInt("club_wd_s", 1020) else sp.getInt("club_we_s", 600)
            clubE = if (working) sp.getInt("club_wd_e", 1260) else sp.getInt("club_we_e", 1320)
            blocks.add(Block(cs, clubE, "CLUB", "Club work")); sub(free, cs, clubE)
        }
        if (working) { blocks.add(Block(780, 810, "MEAL", "Lunch")); sub(free, 780, 810) }
        val dinS = if (clubE in 1140..1380) clubE else 1170
        blocks.add(Block(dinS, dinS + 40, "MEAL", "Dinner")); sub(free, dinS, dinS + 40)

        // Include user's custom/edited blocks and carve them out of auto-fill gaps
        for (cb in customBlocks(c, day)) {
            blocks.add(cb); sub(free, cb.s, cb.e)
        }

        val skipped = skippedTitles(c, day)
        val q = queue(c, day).filter { it.second !in skipped }
        if (q.isNotEmpty()) {
            val cap = maxOf(120, Study.goalHours(c) * 60 / 7) + (if (Detox.examActive(c)) 90 else 0)
            var qi = if (Tests.list(c).any { it.day - day <= 14 } || focusRanking(c).any { (it.internalPct ?: 100.0) < 75.0 }) 0 else (day % q.size).toInt()
            var used = 0
            free.sortBy { it[0] }
            for (f in free) {
                var s = maxOf(f[0], now)
                while (f[1] - s >= 35 && used < cap) {
                    val t = q[qi % q.size]; qi++
                    val len = minOf(t.third, f[1] - s)
                    blocks.add(Block(s, s + len, t.first, t.second)); used += len
                    s += len + 10
                }
            }
        }
        return blocks.sortedBy { it.s }
    }

    fun scheduleToday(c: Context) {
        for (i in 0 until 40) Reminders.cancel(c, 100 + i)
        if (!Prefs.sp(c).getBoolean("rem_on", true)) return
        val now = Clock.minuteOfDay(); var i = 0
        for (b in forToday(c)) {
            if (b.kind == "CLASS" || b.kind == "MEAL" || b.kind == "CLUB") continue
            if (b.s <= now || b.s >= 1440 || i >= 40) continue
            Reminders.atDay(c, 100 + i, 0, b.s, "Next: ${b.title}", "${b.e - b.s} min. Start a session in PureGuard so Focus mode turns on.")
            i++
        }
    }

    fun scheduleTests(c: Context) {
        for (i in 200 until 260) Reminders.cancel(c, i)
        var i = 0
        val today = Clock.dayNumber()
        for (t in Tests.list(c).take(19)) {
            val left = (t.day - today).toInt()
            val label = t.name + if (t.course.isNotEmpty()) " (${t.course})" else ""
            if (left >= 3) Reminders.atDay(c, 200 + i++, left - 3, 20 * 60, "3 days to go", "$label. Plan your revision now.")
            if (left >= 1) Reminders.atDay(c, 200 + i++, left - 1, 20 * 60, "Test tomorrow", "$label. Light revision, then sleep early.")
            Reminders.atDay(c, 200 + i++, left, 7 * 60, "Test today. All the best! 💪", label)
        }
    }
}

object Grades {
    val pts = linkedMapOf("O" to 10, "A+" to 9, "A" to 8, "B+" to 7, "B" to 6, "C" to 5, "F" to 0)
    class Sem(val n: Int, val courses: List<Triple<String, Int, String>>)

    fun sems(c: Context): List<Sem> {
        val a = Store.arr(c, "sems")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it); val cs = o.getJSONArray("cs")
            Sem(o.getInt("n"), (0 until cs.length()).map { j ->
                val x = cs.getJSONObject(j); Triple(x.getString("n"), x.getInt("cr"), x.getString("g"))
            })
        }.sortedBy { it.n }
    }
    fun addSem(c: Context, n: Int, text: String): Int {
        val cs = JSONArray(); var count = 0
        for (line in text.lines()) {
            val p = line.split(",").map { it.trim() }
            if (p.size < 3) continue
            val cr = p[1].toIntOrNull() ?: continue
            val g = p[2].uppercase()
            if (g !in pts) continue
            cs.put(JSONObject().put("n", p[0]).put("cr", cr).put("g", g)); count++
        }
        if (count == 0) return 0
        val a = Store.arr(c, "sems"); val out = JSONArray()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getInt("n") != n) out.put(o) }
        out.put(JSONObject().put("n", n).put("cs", cs)); Store.putArr(c, "sems", out)
        return count
    }
    fun removeSem(c: Context, n: Int) {
        val a = Store.arr(c, "sems"); val out = JSONArray()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getInt("n") != n) out.put(o) }
        Store.putArr(c, "sems", out)
    }
    fun points(s: Sem): Int = s.courses.sumOf { (pts[it.third] ?: 0) * it.second }
    fun credits(s: Sem): Int = s.courses.sumOf { it.second }
    fun sgpa(s: Sem): Double = if (credits(s) == 0) 0.0 else points(s).toDouble() / credits(s)
    fun cgpa(c: Context): Double {
        val l = sems(c); val cr = l.sumOf { credits(it) }
        return if (cr == 0) 0.0 else l.sumOf { points(it) }.toDouble() / cr
    }
    fun totalCredits(c: Context): Int = sems(c).sumOf { credits(it) }
    fun currentCredits(c: Context): Int = Courses.all(c).sumOf { it.credits }
    fun predictedSgpa(c: Context): Double {
        val cs = Courses.all(c); val cr = cs.sumOf { it.credits }
        return if (cr == 0) 0.0 else cs.sumOf { (pts[it.grade] ?: 0) * it.credits }.toDouble() / cr
    }
    fun projectedCgpa(c: Context): Double {
        val l = sems(c); val cr = currentCredits(c)
        val prevCr = l.sumOf { credits(it) }; val prevPts = l.sumOf { points(it) }
        if (prevCr + cr == 0) return 0.0
        return (prevPts + predictedSgpa(c) * cr) / (prevCr + cr)
    }
    fun requiredSgpa(c: Context, target: Double): Double? {
        val l = sems(c); val cr = currentCredits(c)
        if (cr == 0) return null
        val prevCr = l.sumOf { credits(it) }; val prevPts = l.sumOf { points(it) }
        return (target * (prevCr + cr) - prevPts) / cr
    }
}

object Mind {
    private val quotes = listOf(
        "Discipline is choosing what you want most over what you want now.",
        "You don't need motivation. You need the next small step.",
        "Consistency beats intensity. Show up today.",
        "Sleep is part of studying. Protect it.",
        "Every flashcard is a small deposit in your future memory.",
        "Your attention is your most valuable asset. Spend it on purpose.",
        "A slip is data, not defeat. Restart the count and keep going.",
        "Done is better than perfect. Start the 25 minutes.",
        "Small wins every day turn into big results.",
        "You are building the person you'll be proud of.",
        "Focus for 45 minutes now, enjoy the break after.",
        "Be kind to yourself and strict with your habits.",
        "Progress, not perfection.",
        "The best time to start was yesterday. The next best is now."
    )

    fun motivator(c: Context): String {
        val day = Clock.dayNumber()
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val study = Study.todayMinutes(c)
        val t = Tests.list(c).firstOrNull()
        val left = if (t != null) (t.day - day).toInt() else 99
        return when {
            t != null && left <= 3 -> "${t.name} is ${if (left == 0) "today" else "in $left days"}. Calm, steady revision wins."
            study >= 120 -> "You've studied ${study / 60}h ${study % 60}m today. That's a strong day."
            study == 0 && h >= 17 -> "One 25-minute session still keeps today alive."
            else -> quotes[(day % quotes.size).toInt()]
        }
    }

    fun streak(c: Context, id: String): Int {
        var n = 0; var t = System.currentTimeMillis()
        if (!Habits.done(c, Clock.dateKey(t), id)) t -= 86400000L
        while (n < 3650 && Habits.done(c, Clock.dateKey(t), id)) { n++; t -= 86400000L }
        return n
    }

    fun mood(c: Context, day: String): Int = Store.obj(c, "moods").optInt(day, 0)
    fun setMood(c: Context, day: String, m: Int) { val o = Store.obj(c, "moods"); o.put(day, m); Store.putObj(c, "moods", o) }

    fun addMed(c: Context, minutes: Int) {
        val o = Store.obj(c, "med_log"); val k = Clock.dateKey()
        o.put(k, o.optInt(k, 0) + minutes); Store.putObj(c, "med_log", o)
    }
    fun medWeek(c: Context): Int {
        val o = Store.obj(c, "med_log"); var s = 0
        for (i in 0..6) s += o.optInt(Clock.dateKey(System.currentTimeMillis() - i * 86400000L), 0)
        return s
    }

    fun wins(c: Context): List<String> {
        val a = Store.arr(c, "wins"); return (0 until a.length()).map { a.getString(it) }.reversed()
    }
    fun addWin(c: Context, t: String) { val a = Store.arr(c, "wins"); a.put("${Clock.dateKey()}: $t"); Store.putArr(c, "wins", a) }
}

object Backup {
    fun export(c: Context): String {
        val o = JSONObject()
        for ((k, v) in Prefs.sp(c).all) if (v is String) o.put(k, v)
        return o.toString()
    }
    fun import(c: Context, text: String): Boolean = try {
        val o = JSONObject(text); val e = Prefs.sp(c).edit(); val keys = o.keys()
        while (keys.hasNext()) { val k = keys.next(); val v = o.get(k); if (v is String) e.putString(k, v) }
        e.apply(); true
    } catch (_: Exception) { false }
}
