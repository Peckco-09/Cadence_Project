package com.pureguard.app

import android.view.Gravity
import android.widget.LinearLayout

fun MainActivity.plannerTab(root: LinearLayout) {
    val p = Theme.palette(this)
    val day = Clock.dayNumber()
    val order = DayOrder.orderOn(this, day)
    val orderText = when {
        order != null -> "Day Order $order"
        DayOrder.isHoliday(this, day) -> "Holiday"
        DayOrder.isWorking(this, day) -> "Day Order not set"
        else -> "Weekend"
    }
    header(root, "Planner", "${Clock.dayLabel(day)}  ·  $orderText")

    // 1. Academic Focus Priority (based on Internal Marks & Attendance)
    val ranking = Planner.focusRanking(this)
    if (ranking.isNotEmpty()) {
        val fc = card(root, "Subject Focus Priority", "Ranked by internal marks & attendance risk.")
        ranking.take(4).forEachIndexed { idx, need ->
            val urgent = (need.internalPct != null && need.internalPct < 75.0) || (need.course.total > 0 && need.attPct < 75.0)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
                setOnClickListener {
                    prefs.edit().putString("sub_sel", need.course.name).apply()
                    Study.start(ctx, 45)
                    tab = 3
                    render()
                }
            }
            row.addView(label(need.course.name, 14f, p.text, true), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(need.reason, 12.5f, if (urgent) p.warn else p.good, urgent))
            fc.addView(row)
            if (idx < minOf(3, ranking.lastIndex)) divider(fc, 2, 2)
        }
    }

    // 2. Priority tasks (Top 3)
    val items = Top3.get(this)
    val tc = card(root, "Today's Priorities", "Complete these before free time. Long-press a task to remove it.")
    items.forEachIndexed { i, t ->
        tc.addView(check(t.t, t.done) { v ->
            Top3.toggle(ctx, i, v)
            render()
        }.apply {
            setOnLongClickListener {
                confirm("Remove this task?", "Remove") { Top3.remove(ctx, i); render() }
                true
            }
        })
    }
    if (items.size == 3 && items.all { it.done }) {
        tc.addView(label("All 3 priorities completed.", 13f, p.good, true).apply { setPadding(0, dp(6), 0, 0) })
    }
    val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    if (items.size < 3) {
        btnRow.addView(button("＋ Add priority", true) {
            input("Priority task", "e.g. Solve 10 VLSI problems") { Top3.add(ctx, it); render() }
        }, half())
    }
    if (items.isEmpty()) {
        btnRow.addView(button("Generate from plan", false) {
            val picks = Planner.forToday(ctx).filter { it.kind == "STUDY" || it.kind == "REVISE" }.take(3)
            if (picks.isEmpty()) toast("No study blocks in today's plan yet")
            else {
                picks.forEach { Top3.add(ctx, it.title.take(60)) }
                render()
            }
        }, half())
    }
    if (btnRow.childCount > 0) tc.addView(btnRow, lp(8))

    // 3. Mutable Chronological Daily Timeline
    val blocks = Planner.forToday(this)
    val nowM = Clock.minuteOfDay()
    val pc = card(root, "Daily Timeline", "Tap any study/project/custom block to edit, focus, or skip.")
    if (blocks.isEmpty()) {
        pc.addView(label("No blocks scheduled. Add a custom block or adjust sleep times.", 13.5f, p.muted))
    } else {
        blocks.forEachIndexed { idx, b ->
            val cur = nowM in b.s until b.e
            val past = nowM >= b.e
            val icon = when (b.kind) {
                "CLASS" -> "🎓"
                "STUDY" -> "📖"
                "REVISE" -> "🔁"
                "IDEA" -> "💡"
                "SKILL" -> "🛠"
                "CLUB" -> "🤖"
                else -> "🍽"
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                if (b.kind != "CLASS" && b.kind != "MEAL") {
                    setOnClickListener { blockMenu(b) }
                }
            }
            row.addView(
                label("${Clock.fmtMin(b.s)}\n${Clock.fmtMin(b.e)}", 11.5f, if (cur) p.accent else p.muted, cur),
                LinearLayout.LayoutParams(dp(74), -2)
            )
            val textCol = if (cur) p.accent else if (past) p.muted else p.text
            row.addView(
                label("$icon  ${b.title}", 14f, textCol, cur || (b.kind != "MEAL" && !past)),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            if (cur && (b.kind == "STUDY" || b.kind == "REVISE" || b.kind == "IDEA" || b.kind == "SKILL")) {
                row.addView(button("Focus", true) {
                    val dur = (b.e - nowM).coerceIn(10, 90)
                    Study.start(ctx, dur)
                    tab = 3
                    render()
                })
            }
            pc.addView(row)
            if (idx < blocks.lastIndex) divider(pc, 2, 2)
        }
    }
    val tlBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    tlBtns.addView(button("＋ Add block", true) { addCustomScheduleBlock() }, half())
    tlBtns.addView(button("Reflow plan", false) {
        Reminders.scheduleAll(this)
        toast("Schedule updated")
        render()
    }, half())
    pc.addView(tlBtns, lp(12))

    // 4. Items promoted from Idea Vault
    val plannedIdeas = Ideas.planned(this)
    val inboxIdeas = Ideas.all(this).filter { it.status == "INBOX" }
    val ic = card(root, "Projects & Idea Vault", "Promoted ideas are scheduled into your free gaps.")
    if (plannedIdeas.isEmpty()) {
        ic.addView(label("No ideas promoted to Planned yet.", 13.5f, p.muted))
    } else {
        plannedIdeas.take(5).forEach { idea ->
            ic.addView(label("•  [${idea.tag}]  ${idea.text}", 13.5f, p.text).apply {
                setPadding(0, dp(5), 0, 0)
            })
        }
    }
    val ideaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    if (inboxIdeas.isNotEmpty()) {
        ideaRow.addView(button("Promote (${inboxIdeas.size})", true) {
            choose("Move an idea to Planned", inboxIdeas.map { "[${it.tag}] ${it.text.take(45)}" }) { idx ->
                Ideas.update(ctx, inboxIdeas[idx].id, null, "PLANNED")
                Reminders.scheduleAll(ctx)
                toast("Promoted to Planned")
                render()
            }
        }, half())
    }
    ideaRow.addView(button("Open Vault", false) {
        tab = 4
        mindSub = 1
        vaultStatus = "PLANNED"
        render()
    }, half())
    ic.addView(ideaRow, lp(10))

    // 5. Flexible Club Schedule
    val cl = card(root, "Club Schedule", "Flexible per day—skip today or adjust hours anytime.")
    cl.addView(check("Reserve club hours", prefs.getBoolean("club_on", true)) { v ->
        prefs.edit().putBoolean("club_on", v).apply()
        Reminders.scheduleAll(ctx)
        render()
    })
    if (prefs.getBoolean("club_on", true)) {
        cl.addView(check("Skip club today (free up evening)", Planner.isClubSkippedToday(this)) { v ->
            Planner.setClubSkippedToday(ctx, v)
            Reminders.scheduleAll(ctx)
            render()
        })
    }
    val cr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    cr.addView(button("Weekdays: ${Clock.fmtMin(prefs.getInt("club_wd_s", 1020))}", false) {
        pickTime(prefs.getInt("club_wd_s", 1020)) { s ->
            pickTime(prefs.getInt("club_wd_e", 1260)) { e ->
                prefs.edit().putInt("club_wd_s", s).putInt("club_wd_e", e).apply()
                render()
            }
        }
    }, half())
    cr.addView(button("Weekends: ${Clock.fmtMin(prefs.getInt("club_we_s", 600))}", false) {
        pickTime(prefs.getInt("club_we_s", 600)) { s ->
            pickTime(prefs.getInt("club_we_e", 1320)) { e ->
                prefs.edit().putInt("club_we_s", s).putInt("club_we_e", e).apply()
                render()
            }
        }
    }, half())
    cl.addView(cr, lp(6))
}

private fun MainActivity.blockMenu(b: Planner.Block) {
    val opts = mutableListOf("Start Focus (${(b.e - b.s).coerceIn(10, 90)} min)", "Reschedule / Replace")
    if (b.customId != 0L) opts.add("Remove custom block") else opts.add("Skip this block today")

    choose(b.title.take(40), opts) { idx ->
        when (idx) {
            0 -> {
                val matched = Courses.all(ctx).firstOrNull { b.title.contains(it.name, ignoreCase = true) }?.name
                if (matched != null) prefs.edit().putString("sub_sel", matched).apply()
                Study.start(ctx, (b.e - b.s).coerceIn(10, 90))
                tab = 3
                render()
            }
            1 -> {
                pickTime(b.s) { ns ->
                    pickTime(ns + (b.e - b.s).coerceAtLeast(30)) { ne ->
                        input("Block title", b.title) { nt ->
                            if (b.customId != 0L) Planner.removeCustomBlock(ctx, b.customId)
                            else Planner.skipAutoKey(ctx, b.title)
                            Planner.addCustomBlock(ctx, ns, maxOf(ns + 15, ne), b.kind, nt)
                            Reminders.scheduleAll(ctx)
                            render()
                        }
                    }
                }
            }
            else -> {
                if (b.customId != 0L) Planner.removeCustomBlock(ctx, b.customId)
                else Planner.skipAutoKey(ctx, b.title)
                Reminders.scheduleAll(ctx)
                render()
            }
        }
    }
}

private fun MainActivity.addCustomScheduleBlock() {
    val kinds = listOf("STUDY" to "Study", "IDEA" to "Project", "CLUB" to "Club", "SKILL" to "Lifestyle / Fitness")
    choose("Block type", kinds.map { it.second }) { kIdx ->
        val kind = kinds[kIdx].first
        pickTime(Clock.minuteOfDay()) { s ->
            pickTime(s + 45) { e ->
                input("Title", "e.g. VLSI revision / Robocon CAD") { title ->
                    Planner.addCustomBlock(ctx, s, maxOf(s + 15, e), kind, title)
                    Reminders.scheduleAll(ctx)
                    render()
                }
            }
        }
    }
}
