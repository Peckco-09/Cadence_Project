package com.pureguard.app

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.LinearLayout
import java.util.Calendar

fun MainActivity.mindVaultTab(root: LinearLayout) {
    if (srmConnectOpen) {
        srmConnectView(root)
        return
    }
    val p = Theme.palette(this)
    header(root, "Mind & Vault")

    root.addView(
        segmentedBar(listOf("Mind & Habits", "Idea Vault", "Settings"), mindSub) { idx ->
            mindSub = idx
            render()
        },
        lp().apply { bottomMargin = dp(14) }
    )

    when (mindSub) {
        0 -> mindHabitsSubView(root, p)
        1 -> ideaVaultSubView(root, p)
        else -> settingsIntegrationsSubView(root, p)
    }
}

private fun MainActivity.mindHabitsSubView(root: LinearLayout, p: Theme.Palette) {
    val today = Clock.dateKey()

    // Daily Motivator
    val mc = card(root, "Daily Reflection")
    mc.addView(label(Mind.motivator(this), 15f, p.text))

    // Breathing / Meditation
    val bc = card(root, "Breathing Reset", "4s inhale · 4s hold · 6s exhale")
    if (medEnd > 0L) {
        val tv = label("", 22f, p.accent, true)
        bc.addView(tv)
        live = {
            val now = System.currentTimeMillis()
            if (now >= medEnd) finishMeditation(true)
            else {
                val el = ((now - medStart) / 1000).toInt() % 14
                val phase = if (el < 4) "Breathe in…" else if (el < 8) "Hold…" else "Breathe out…"
                val left = (medEnd - now) / 1000
                tv.text = "$phase\n${left / 60}:${"%02d".format(left % 60)} left"
            }
        }
        live?.invoke()
        bc.addView(button("Stop", false) { finishMeditation(false) }, lp(10))
    } else {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(3, 5, 10).forEach { m ->
            r.addView(button("$m min", m == 3) {
                medStart = System.currentTimeMillis()
                medEnd = medStart + m * 60000L
                render()
            }, half())
        }
        bc.addView(r, lp(2))
        bc.addView(label("This week: ${Mind.medWeek(this)} min", 12.5f, p.muted).apply {
            setPadding(0, dp(8), 0, 0)
        })
    }

    // Mood Check-in
    val faces = listOf("😞", "😕", "😐", "🙂", "😄")
    val mo = card(root, "Mood Check-in")
    val cur = Mind.mood(this, today)
    val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    faces.forEachIndexed { i, e ->
        r2.addView(button(e, cur == i + 1) { Mind.setMood(ctx, today, i + 1); render() }, half())
    }
    mo.addView(r2)
    val line = (6 downTo 0).joinToString(" ") { d ->
        val m = Mind.mood(ctx, Clock.dateKey(System.currentTimeMillis() - d * 86400000L))
        if (m == 0) "·" else faces[m - 1]
    }
    mo.addView(label("Last 7 days:  $line", 14.5f, p.text).apply { setPadding(0, dp(10), 0, 0) })
    val lows = (0..2).count { d -> Mind.mood(ctx, Clock.dateKey(System.currentTimeMillis() - d * 86400000L)) in 1..2 }
    if (lows >= 3) {
        mo.addView(
            label(
                "You've had a few heavy days. Reach out to a friend or the campus counselling cell.",
                13f,
                p.warn
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
    }

    // Daily Habits & Duolingo
    val hc = card(root, "Daily Habits")
    val streakTv = label("", 14f, p.good, true)
    fun updStreak() {
        streakTv.text = "🔥 ${Habits.cleanStreak(this)} clean days  ·  🦉 ${Mind.streak(this, "duo")}d Duolingo"
    }
    updStreak()
    hc.addView(streakTv)
    divider(hc, 6, 4)

    val meals = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    listOf("breakfast" to "Breakfast", "lunch" to "Lunch", "dinner" to "Dinner").forEach { (id, t) ->
        meals.addView(check(t, Habits.done(this, today, id)) { v -> Habits.set(this, today, id, v) },
            LinearLayout.LayoutParams(0, -2, 1f))
    }
    hc.addView(meals)
    listOf(
        "water" to "Drank enough water",
        "move" to "Walked / exercised 20 min",
        "sleep" to "Slept on time last night",
        "duo" to "Duolingo (5 min)",
        "clean" to "Clean day (no adult content)"
    ).forEach { (id, t) ->
        hc.addView(check(t, Habits.done(this, today, id)) { v ->
            Habits.set(this, today, id, v)
            updStreak()
        })
    }
    hc.addView(button("Open Duolingo", false) {
        val i = packageManager.getLaunchIntentForPackage("com.duolingo")
        if (i != null) startActivity(i) else toast("Duolingo isn't installed")
    }, lp(6))

    // Win of the day
    val wc = card(root, "Wins", "Record one thing that went well today.")
    wc.addView(button("＋ Add win", true) {
        input("Today's win", "e.g. Finished the VLSI lab") { Mind.addWin(ctx, it); render() }
    })
    Mind.wins(this).take(4).forEach {
        wc.addView(label("•  $it", 13.5f, p.text).apply { setPadding(0, dp(7), 0, 0) })
    }

    // Sleep Schedule & Alarms
    val sl = card(
        root,
        "Sleep Schedule",
        "Tonight's bedtime: ${Clock.fmtMin(Sleep.bedClock(this))}  ·  Wake: ${Clock.fmtMin(Sleep.wakeClock(this))}"
    )
    val s1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    s1.addView(button("Start: ${Clock.fmtMin(Sleep.startBed(this))}", false) {
        pickBed(Sleep.startBed(ctx)) { v ->
            prefs.edit().putInt("bed_start", v).apply()
            Sleep.resetSchedule(ctx); Reminders.scheduleAll(ctx); render()
        }
    }, half())
    s1.addView(button("Target: ${Clock.fmtMin(Sleep.targetBed(this))}", false) {
        pickBed(Sleep.targetBed(ctx)) { v ->
            prefs.edit().putInt("bed_target", v).apply()
            Reminders.scheduleAll(ctx); render()
        }
    }, half())
    sl.addView(s1)

    val s2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    s2.addView(button("Wake WD: ${Clock.fmtMin(Sleep.wakeWeekday(this))}", false) {
        pickTime(Sleep.wakeWeekday(ctx)) { v -> prefs.edit().putInt("wake_wd", v).apply(); render() }
    }, half())
    s2.addView(button("Wake WE: ${Clock.fmtMin(Sleep.wakeWeekend(this))}", false) {
        pickTime(Sleep.wakeWeekend(ctx)) { v -> prefs.edit().putInt("wake_we", v).apply(); render() }
    }, half())
    sl.addView(s2, lp(8))

    val alRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    alRow.addView(button("Alarm Mon–Fri", false) { setWakeAlarm(Sleep.wakeWeekday(ctx), true) }, half())
    alRow.addView(button("Alarm Sat–Sun", false) { setWakeAlarm(Sleep.wakeWeekend(ctx), false) }, half())
    sl.addView(alRow, lp(8))
}

private fun MainActivity.ideaVaultSubView(root: LinearLayout, p: Theme.Palette) {
    val st = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    listOf("INBOX" to "Inbox", "PLANNED" to "Planned", "DOING" to "Doing", "DONE" to "Done").forEach { (k, n) ->
        st.addView(button(n, vaultStatus == k) { vaultStatus = k; render() }, half())
    }
    root.addView(st, lp().apply { bottomMargin = dp(12) })

    val list = Ideas.all(this).filter { it.status == vaultStatus }
    val c = card(
        root,
        "${list.size} idea(s) in ${vaultStatus.lowercase().replaceFirstChar { it.uppercase() }}",
        if (vaultStatus == "INBOX") "Move ideas to Planned to schedule them in Planner." else "Tap an idea to move, tag, or delete."
    )
    if (list.isEmpty()) {
        c.addView(label("Nothing here yet.", 13.5f, p.muted))
    } else {
        list.forEachIndexed { idx, i ->
            c.addView(label("•  [${i.tag}]  ${i.text}", 14f, p.text).apply {
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { ideaMenu(i) }
            })
            if (idx < list.lastIndex) divider(c, 2, 2)
        }
    }
    c.addView(button("＋ Capture idea", true) { captureIdea() }, lp(12))
}

private fun MainActivity.settingsIntegrationsSubView(root: LinearLayout, p: Theme.Palette) {
    // 1. SRM Connect Integration
    val srmCard = card(
        root,
        "SRM Connect",
        "Direct NetID sign-in for SRM Academia timetable, attendance, and internal marks."
    )
    val connected = SrmVault.hasSessionOrCreds(this)
    val lastSync = SrmVault.lastSyncLabel(this)
    val netId = SrmVault.getNetId(this)
    srmCard.addView(
        label(
            if (connected) "●  Connected${if (netId.isNotEmpty()) " ($netId)" else ""}\nLast sync: $lastSync"
            else "○  Not connected · Tap below to sign in with NetID or import",
            13.5f,
            if (connected) p.good else p.muted,
            connected
        ).apply { setPadding(0, 0, 0, dp(10)) }
    )
    srmCard.addView(button(if (connected) "Open SRM Connect" else "Connect SRM Academia", true) {
        srmConnectOpen = true
        render()
    })

    // 2. Appearance (Light / Dark / System)
    val thCard = card(root, "Appearance", "Full Light and Dark theme support.")
    val curTheme = Theme.mode(this)
    thCard.addView(
        segmentedBar(listOf("System", "Light", "Dark"), curTheme) { idx ->
            Theme.setMode(ctx, idx)
            applyThemeChrome()
            render()
        }
    )

    // 3. Protection & Permissions
    val pr = card(root, "Protection & Permissions", "Enable background services for DNS filtering and screen guard.")
    val vpnOn = DnsVpnService.running
    val a11yOn = (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
        .contains(packageName)
    val adminOn = (getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager)
        .isAdminActive(ComponentName(this, AdminReceiver::class.java))

    val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    r1.addView(button(if (vpnOn) "DNS Filter: ON" else "Enable DNS Filter", !vpnOn) { startVpn() }, half())
    r1.addView(button(if (a11yOn) "Screen Guard: ON" else "Enable Screen Guard", !a11yOn) {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }, half())
    pr.addView(r1)

    val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    r2.addView(button(if (adminOn) "Device Admin: ON" else "Enable Admin", !adminOn) {
        startActivity(
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(ctx, AdminReceiver::class.java))
        )
    }, half())
    r2.addView(button("Battery Unrestricted", false) {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }, half())
    pr.addView(r2, lp(8))
    pr.addView(button("Always-on VPN settings", false) {
        startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
    }, lp(8))

    // 4. Reminders & Backup
    val bk = card(root, "Reminders & Backup", "All data is stored locally on your device.")
    bk.addView(check("Enable reminders (wind-down, flashcards, study blocks)", prefs.getBoolean("rem_on", true)) { v ->
        prefs.edit().putBoolean("rem_on", v).apply()
        Reminders.scheduleAll(ctx)
    })
    val bRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    bRow.addView(button("Export backup", false) {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Backup.export(ctx)),
                "Save backup"
            )
        )
    }, half())
    bRow.addView(button("Import backup", false) {
        input("Paste backup JSON", "Paste here", multiline = true) { t ->
            toast(if (Backup.import(ctx, t)) "Backup restored" else "Invalid backup format")
            render()
        }
    }, half())
    bk.addView(bRow, lp(8))
}

fun MainActivity.finishMeditation(full: Boolean) {
    val now = System.currentTimeMillis()
    val mins = ((minOf(now, medEnd) - medStart) / 60000).toInt()
    medEnd = 0L
    if (mins >= 1) {
        Mind.addMed(this, mins)
        Habits.set(this, Clock.dateKey(), "meditate", true)
    }
    toast(if (full) "Well done" else "Session saved")
    render()
}

private fun MainActivity.setWakeAlarm(minutes: Int, weekdays: Boolean) {
    val days = if (weekdays) {
        arrayListOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
    } else {
        arrayListOf(Calendar.SATURDAY, Calendar.SUNDAY)
    }
    val i = Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, minutes / 60)
        .putExtra(AlarmClock.EXTRA_MINUTES, minutes % 60)
        .putExtra(AlarmClock.EXTRA_MESSAGE, "Wake up")
        .putExtra(AlarmClock.EXTRA_DAYS, days)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    try {
        startActivity(i)
        toast("Alarm added in your Clock app")
    } catch (_: Exception) {
        toast("No clock app found")
    }
}
