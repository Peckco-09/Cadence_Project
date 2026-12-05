package com.pureguard.app

import android.content.Context
import java.util.Calendar

object Prefs {
    fun sp(c: Context) = c.getSharedPreferences("pg", Context.MODE_PRIVATE)
    private fun dayKey(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }
    fun incBlocked(c: Context) {
        val s = sp(c); val d = dayKey()
        val n = if (s.getInt("blk_day", 0) == d) s.getInt("blk_n", 0) + 1 else 1
        s.edit().putInt("blk_day", d).putInt("blk_n", n).apply()
    }
    fun blockedToday(c: Context): Int {
        val s = sp(c)
        return if (s.getInt("blk_day", 0) == dayKey()) s.getInt("blk_n", 0) else 0
    }
}

/** Focus mode: not strict, can be ended anytime. Study apps (YouTube, WhatsApp, AI) are never listed. */
object Detox {
    val apps = linkedMapOf(
        "Instagram" to listOf("com.instagram.android"),
        "Reddit" to listOf("com.reddit.frontpage"),
        "Snapchat" to listOf("com.snapchat.android"),
        "X (Twitter)" to listOf("com.twitter.android"),
        "Facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "OTT (Netflix, Prime, Hotstar)" to listOf("com.netflix.mediaclient", "com.amazon.avod.thirdpartyclient", "in.startv.hotstar")
    )
    fun enabled(c: Context, label: String) = Prefs.sp(c).getBoolean("d_$label", true)
    fun gamesEnabled(c: Context) = Prefs.sp(c).getBoolean("d_Games", true)
    fun packages(c: Context): Set<String> = apps.filter { enabled(c, it.key) }.values.flatten().toSet()
    fun allPackages(): Set<String> = apps.values.flatten().toSet()
    fun until(c: Context) = Prefs.sp(c).getLong("detox_until", 0L)
    fun examActive(c: Context): Boolean {
        val u = Prefs.sp(c).getLong("exam_until", 0L)
        return u > 0L && Clock.dayNumber() <= u
    }
    fun isActive(c: Context) = System.currentTimeMillis() < until(c) || examActive(c)
    fun start(c: Context, minutes: Int) =
        Prefs.sp(c).edit().putLong("detox_until", System.currentTimeMillis() + minutes * 60000L).apply()
    fun end(c: Context) = Prefs.sp(c).edit().putLong("detox_until", 0L).apply()
}
