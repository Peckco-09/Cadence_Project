package com.pureguard.app

import android.content.Context
import java.util.Calendar

/** Finds dates in pasted or shared text (emails, handouts). Always shown for confirmation, never added silently. */
object DateScan {
    class Hit(val day: Long, val title: String, val course: String, val likely: Boolean)

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val mon = "(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*"
    private val numeric = Regex("\\b(\\d{1,2})[/\\-.](\\d{1,2})[/\\-.](\\d{2,4})\\b")
    private val dmy = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)?\\s*(?:of\\s+)?$mon\\.?,?\\s*(\\d{4})?\\b", RegexOption.IGNORE_CASE)
    private val mdy = Regex("\\b$mon\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s*(\\d{4}))?\\b", RegexOption.IGNORE_CASE)
    private val key = Regex("\\b(ct\\d?|cycle test|unit test|model|internal|exam|assessment|quiz|test|lab|assignment|deadline|viva|submission)\\b", RegexOption.IGNORE_CASE)

    private fun toDay(yIn: Int?, m: Int, d: Int): Long? {
        if (m !in 0..11 || d !in 1..31) return null
        val now = Clock.dayNumber()
        val cal = Calendar.getInstance()
        var y = yIn ?: cal.get(Calendar.YEAR)
        if (y < 100) y += 2000
        cal.clear(); cal.set(y, m, d, 12, 0, 0)
        var day = Clock.dayNumber(cal.timeInMillis)
        if (yIn == null && day < now - 30) { cal.set(y + 1, m, d, 12, 0, 0); day = Clock.dayNumber(cal.timeInMillis) }
        return day
    }

    fun scan(c: Context, text: String): List<Hit> {
        val today = Clock.dayNumber()
        val courses = Courses.all(c).map { it.name }
        val out = mutableListOf<Hit>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.length < 4) continue
            val days = mutableListOf<Pair<Long, String>>()
            numeric.findAll(line).forEach { m ->
                toDay(m.groupValues[3].toIntOrNull(), m.groupValues[2].toInt() - 1, m.groupValues[1].toInt())?.let { days.add(Pair(it, m.value)) }
            }
            dmy.findAll(line).forEach { m ->
                toDay(m.groupValues[3].toIntOrNull(), months.indexOf(m.groupValues[2].lowercase()), m.groupValues[1].toInt())?.let { days.add(Pair(it, m.value)) }
            }
            mdy.findAll(line).forEach { m ->
                toDay(m.groupValues[3].toIntOrNull(), months.indexOf(m.groupValues[1].lowercase()), m.groupValues[2].toInt())?.let { days.add(Pair(it, m.value)) }
            }
            for ((d, matched) in days.distinctBy { it.first }) {
                if (d < today) continue
                var title = line.replace(matched, " ").replace(Regex("\\s+"), " ").trim(' ', '-', ':', ',', '.', '|', '•')
                if (title.length < 3) title = "Test / deadline"
                val course = courses.firstOrNull { line.contains(it, ignoreCase = true) } ?: ""
                out.add(Hit(d, title.take(70), course, key.containsMatchIn(line)))
            }
        }
        return out.sortedBy { it.day }
    }
}
