package com.pureguard.app

import android.app.AlertDialog
import android.view.Gravity
import android.widget.LinearLayout

fun MainActivity.academicsTab(root: LinearLayout) {
    if (selCourse != 0L) {
        courseDetail(root)
        return
    }
    val p = Theme.palette(this)
    header(root, "Academics")

    root.addView(
        segmentedBar(listOf("Timetable", "Attendance", "Marks", "Exams"), acadSub) { idx ->
            acadSub = idx
            render()
        },
        lp().apply { bottomMargin = dp(14) }
    )

    when (acadSub) {
        0 -> timetableSubView(root, p)
        1 -> attendanceSubView(root, p)
        2 -> marksSubView(root, p)
        else -> examsSubView(root, p)
    }
}

private fun MainActivity.timetableSubView(root: LinearLayout, p: Theme.Palette) {
    val day = Clock.dayNumber()
    val cur = DayOrder.orderOn(this, day)

    val dc = card(
        root,
        "Day Order",
        "Set today's day order once. It advances automatically and skips weekends and holidays."
    )
    dc.addView(
        label(
            when {
                cur != null -> "Today: Day Order $cur"
                DayOrder.isHoliday(this, day) -> "Today: Holiday"
                DayOrder.isWorking(this, day) -> "Today: Not set yet"
                else -> "Today: Weekend (no classes)"
            },
            15f,
            p.accent,
            true
        )
    )
    val orderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    for (n in 1..Timetable.orders(this)) {
        orderRow.addView(button("$n", cur == n) {
            DayOrder.setToday(ctx, n)
            Reminders.scheduleAll(ctx)
            render()
        }, half())
    }
    dc.addView(orderRow, lp(10))
    dc.addView(check("Today is a holiday / no classes", DayOrder.isHoliday(this, day)) { v ->
        DayOrder.setHoliday(ctx, day, v)
        Reminders.scheduleAll(ctx)
        render()
    })

    val tc = card(root, "Class Schedule", "Select a day order to view or edit periods.")
    val sel = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    for (n in 1..Timetable.orders(this)) {
        sel.addView(button("DO $n", selOrder == n) { selOrder = n; render() }, half())
    }
    tc.addView(sel, lp().apply { bottomMargin = dp(8) })

    val periods = Timetable.periods(this, selOrder)
    if (periods.isEmpty()) {
        tc.addView(label("No periods added for Day Order $selOrder.", 13.5f, p.muted).apply {
            setPadding(0, dp(6), 0, dp(6))
        })
    } else {
        periods.forEachIndexed { idx, period ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener {
                    confirm("Remove ${period.name}?", "Remove") {
                        Timetable.remove(ctx, selOrder, period)
                        Reminders.scheduleAll(ctx)
                        render()
                    }
                }
            }
            row.addView(
                label("${Clock.fmtMin(period.s)} – ${Clock.fmtMin(period.e)}", 13f, p.muted),
                LinearLayout.LayoutParams(dp(130), -2)
            )
            row.addView(label(period.name, 14.5f, p.text, true), LinearLayout.LayoutParams(0, -2, 1f))
            tc.addView(row)
            if (idx < periods.lastIndex) divider(tc, 2, 2)
        }
    }
    tc.addView(button("＋ Add period", true) { addPeriod() }, lp(12))

    val ttName = prefs.getString("tt_name", null)
    val refRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    refRow.addView(button("Attach file", false) { pickFile(4) }, half())
    if (ttName != null) {
        refRow.addView(button("View: ${ttName.take(16)}", false) {
            openUri(prefs.getString("tt_uri", "") ?: "")
        }, half())
    }
    tc.addView(refRow, lp(8))

    academicCalendarCard(root, p)
}

private fun MainActivity.attendanceSubView(root: LinearLayout, p: Theme.Palette) {
    val courses = Courses.all(this)
    val cc = card(root, "Courses & Attendance", "Tap a course for marks, handout, and details.")

    if (courses.isEmpty()) {
        cc.addView(label("No courses yet. Connect SRM Academia or add courses manually.", 13.5f, p.muted))
        cc.addView(button("Connect SRM Academia", true) {
            tab = 4
            mindSub = 2
            srmConnectOpen = true
            render()
        }, lp(10))
    } else {
        courses.forEachIndexed { idx, x ->
            val pct = Courses.percent(x)
            val low = x.total > 0 && pct < 75.0
            val margin = when {
                x.total == 0 -> "No classes marked"
                pct >= 75.0 -> "Can skip ${Courses.skippable(x)}"
                else -> "Need ${Courses.needed(x)} more"
            }

            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { selCourse = x.id; render() }
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(label(x.name, 15f, p.text, true), LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(
                label(
                    if (x.total == 0) "–" else "${"%.0f".format(pct)}%",
                    16f,
                    if (low) p.bad else p.good,
                    true
                )
            )
            box.addView(top)
            val codeTag = if (x.code.isNotEmpty()) "${x.code} · " else ""
            val slotTag = if (x.slot.isNotEmpty()) " · Slot ${x.slot}" else ""
            box.addView(
                label("$codeTag${x.credits} cr$slotTag  ·  ${x.attended}/${x.total}  ·  $margin", 12.5f, if (low) p.bad else p.muted)
                    .apply { setPadding(0, dp(2), 0, dp(8)) }
            )
            val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btns.addView(button("Present +1", true) {
                Courses.update(ctx, x.id) { it.attended++; it.total++ }
                render()
            }, half())
            btns.addView(button("Absent +1", false) {
                Courses.update(ctx, x.id) { it.total++ }
                render()
            }, half())
            box.addView(btns)
            cc.addView(box)
            if (idx < courses.lastIndex) divider(cc, 4, 4)
        }
    }
    cc.addView(button("＋ Add course", true) { addCourse() }, lp(10))
}

private fun MainActivity.marksSubView(root: LinearLayout, p: Theme.Palette) {
    val sems = Grades.sems(this)
    val cg = card(root, "Cumulative GPA")
    cg.addView(label(if (sems.isEmpty()) "–" else "%.2f".format(Grades.cgpa(this)), 36f, p.accent, true))
    cg.addView(
        label("${Grades.totalCredits(this)} credits across ${sems.size} semester(s)", 13f, p.muted)
            .apply { setPadding(0, dp(2), 0, 0) }
    )

    val courses = Courses.all(this)
    if (courses.any { it.marks.isNotEmpty() }) {
        val im = card(root, "Internal Marks", "Tap a course to add or edit internal test scores.")
        courses.filter { it.marks.isNotEmpty() }.forEachIndexed { idx, x ->
            val sc = x.marks.sumOf { it.s }
            val mx = x.marks.sumOf { it.m }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener { selCourse = x.id; render() }
            }
            row.addView(label(x.name, 14.5f, p.text, true), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label("${"%.1f".format(sc)} / ${"%.1f".format(mx)}", 14f, p.accent, true))
            im.addView(row)
            if (idx < courses.count { it.marks.isNotEmpty() } - 1) divider(im, 2, 2)
        }
    }

    val pc = card(root, "Semester Grade Predictor", "Tap a course to change its expected grade.")
    if (courses.isEmpty()) {
        pc.addView(label("Add courses in Attendance first.", 13.5f, p.muted))
    } else {
        courses.forEach { x ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener {
                    val g = Grades.pts.keys.toList()
                    choose("Expected grade for ${x.name}", g) { i ->
                        Courses.update(ctx, x.id) { it.grade = g[i] }
                        render()
                    }
                }
            }
            row.addView(label("${x.name} (${x.credits} cr)", 14f, p.text), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(x.grade, 14f, p.accent, true))
            pc.addView(row)
        }
        divider(pc, 6, 6)
        pc.addView(
            label(
                "Predicted SGPA ${"%.2f".format(Grades.predictedSgpa(this))}  ·  Projected CGPA ${"%.2f".format(Grades.projectedCgpa(this))}",
                14.5f,
                p.accent,
                true
            )
        )
        pc.addView(button("Target CGPA Calculator", false) {
            input("Target CGPA", "e.g. 8.5", decimal = true) { t ->
                val tg = t.toDoubleOrNull()
                val req = if (tg == null) null else Grades.requiredSgpa(ctx, tg)
                toast(
                    when {
                        req == null -> "Add courses or enter a valid number"
                        req > 10 -> "Needs SGPA %.2f (above 10.0)".format(req)
                        else -> "Required SGPA this semester: %.2f".format(req)
                    }
                )
            }
        }, lp(10))
    }

    val sc = card(root, "Completed Semesters", "Tap a semester to inspect or remove it.")
    sems.forEach { s ->
        sc.addView(
            label("Sem ${s.n}  ·  SGPA ${"%.2f".format(Grades.sgpa(s))}  ·  ${Grades.credits(s)} credits", 14.5f, p.text)
                .apply {
                    setPadding(0, dp(8), 0, 0)
                    setOnClickListener {
                        AlertDialog.Builder(ctx).setTitle("Semester ${s.n}")
                            .setMessage(s.courses.joinToString("\n") { "${it.first}  ·  ${it.second} cr  ·  ${it.third}" })
                            .setPositiveButton("OK", null)
                            .setNeutralButton("Delete") { _, _ -> Grades.removeSem(ctx, s.n); render() }
                            .show()
                    }
                }
        )
    }
    sc.addView(button("＋ Add semester results", true) {
        input("Semester number", "e.g. 3", numeric = true) { n ->
            input("Courses (one per line)", "Signals,4,A+\nMaths,4,O\nPhysics,3,B+", multiline = true) { t ->
                val k = Grades.addSem(ctx, n.toIntOrNull() ?: 1, t)
                toast(if (k == 0) "Use format: name,credits,grade" else "Saved $k courses")
                render()
            }
        }
    }, lp(10))
}

private fun MainActivity.examsSubView(root: LinearLayout, p: Theme.Palette) {
    val day = Clock.dayNumber()

    val em = card(
        root,
        if (Detox.examActive(this)) "Exam / CT Mode Active" else "Exam / CT Mode",
        "Keeps distractions blocked all day and schedules extra study blocks."
    )
    if (Detox.examActive(this)) {
        val left = (prefs.getLong("exam_until", 0L) - day).toInt()
        em.addView(label(if (left <= 0) "Ends today" else "$left day(s) remaining", 15f, p.warn, true))
        em.addView(button("Turn off Exam mode", true) {
            prefs.edit().putLong("exam_until", 0L).apply()
            render()
        }, lp(10))
    } else {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r.addView(button("CT: Until tomorrow", true) {
            prefs.edit().putLong("exam_until", day + 1).apply()
            render()
        }, half())
        r.addView(button("Pick last exam date", false) {
            pickDate { d -> prefs.edit().putLong("exam_until", d).apply(); render() }
        }, half())
        em.addView(r)
    }

    val ts = card(root, "Upcoming Tests & Deadlines", "Tap an entry to remove it.")
    val tests = Tests.list(this)
    if (tests.isEmpty()) {
        ts.addView(label("No upcoming tests or deadlines.", 13.5f, p.muted))
    } else {
        tests.forEachIndexed { idx, t ->
            val left = (t.day - day).toInt()
            val col = if (left <= 3) p.bad else if (left <= 7) p.warn else p.text
            ts.addView(
                label(
                    "${t.name}${if (t.course.isNotEmpty()) " · ${t.course}" else ""}  ·  ${if (left == 0) "Today" else "$left d left"}",
                    14.5f,
                    col,
                    true
                ).apply {
                    setPadding(0, dp(6), 0, dp(6))
                    setOnClickListener {
                        confirm("Remove ${t.name}?", "Remove") {
                            Tests.remove(ctx, t.id)
                            Reminders.scheduleAll(ctx)
                            render()
                        }
                    }
                }
            )
            if (idx < tests.lastIndex) divider(ts, 2, 2)
        }
    }
    ts.addView(button("＋ Add test", true) { addTest(null) }, lp(10))
    ts.addView(button("Scan announcement / handout for dates", false) {
        input("Paste announcement or handout text", "Paste here", multiline = true) { showDates(it) }
    }, lp(8))
}

private fun MainActivity.addCourse() {
    input("Course name", "e.g. Signals and Systems") { name ->
        input("Credits", "e.g. 4", numeric = true) { cr ->
            Courses.add(ctx, name, cr.toIntOrNull() ?: 3)
            render()
        }
    }
}

private fun MainActivity.addPeriod() {
    pickTime(8 * 60) { s ->
        pickTime(s + 50) { e ->
            val names = Courses.all(ctx).map { it.name }
            choose("Subject for this period", names + "Other (type)") { i ->
                if (i < names.size) {
                    Timetable.add(ctx, selOrder, Timetable.P(s, e, names[i]))
                    Reminders.scheduleAll(ctx)
                    render()
                } else {
                    input("Period name", "e.g. Lab, Library") {
                        Timetable.add(ctx, selOrder, Timetable.P(s, e, it))
                        Reminders.scheduleAll(ctx)
                        render()
                    }
                }
            }
        }
    }
}

fun MainActivity.addTest(course: String?) {
    fun finish(cname: String) {
        input("Test name", "e.g. CT1, Model, Lab exam") { name ->
            pickDate { d ->
                Tests.add(ctx, name, d, cname)
                Reminders.scheduleAll(ctx)
                render()
            }
        }
    }
    if (course != null) { finish(course); return }
    val names = Courses.all(this).map { it.name }
    if (names.isEmpty()) { finish(""); return }
    choose("Which course?", names + "General") { i -> finish(if (i < names.size) names[i] else "") }
}

private fun MainActivity.courseDetail(root: LinearLayout) {
    val p = Theme.palette(this)
    val x = Courses.get(this, selCourse)
    if (x == null) {
        selCourse = 0L
        academicsTab(root)
        return
    }
    root.addView(button("← Back to Academics", false) { selCourse = 0L; render() }, lp())
    root.addView(label(x.name, 24f, p.text, true).apply { setPadding(0, dp(12), 0, dp(12)) })

    val pct = Courses.percent(x)
    val ac = card(root, "Attendance")
    ac.addView(label("${x.attended} / ${x.total}  ·  ${"%.1f".format(pct)}%", 18f, if (x.total > 0 && pct < 75) p.bad else p.good, true))
    ac.addView(
        label(
            when {
                x.total == 0 -> "Mark each class to track attendance."
                pct >= 75 -> "Can skip ${Courses.skippable(x)} class(es) and stay at 75%."
                else -> "Attend the next ${Courses.needed(x)} class(es) to reach 75%."
            },
            13f,
            p.muted
        ).apply { setPadding(0, dp(4), 0, dp(10)) }
    )
    val ar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    ar.addView(button("Present +1", true) { Courses.update(ctx, x.id) { it.attended++; it.total++ }; render() }, half())
    ar.addView(button("Absent +1", false) { Courses.update(ctx, x.id) { it.total++ }; render() }, half())
    ac.addView(ar)
    ac.addView(button("Set numbers (e.g. 42/50)", false) {
        input("Attended / total", "42/50") { t ->
            val m = Regex("^\\s*(\\d+)\\s*/\\s*(\\d+)\\s*$").find(t)
            if (m == null) toast("Use the format 42/50")
            else {
                Courses.update(ctx, x.id) {
                    it.attended = m.groupValues[1].toInt()
                    it.total = m.groupValues[2].toInt()
                }
                render()
            }
        }
    }, lp(8))

    val mc = card(root, "Internal Marks", "Tap an entry to remove it.")
    var sc = 0.0
    var mx = 0.0
    x.marks.forEachIndexed { idx, m ->
        sc += m.s
        mx += m.m
        mc.addView(label("${m.n}   ${"%.1f".format(m.s)} / ${"%.1f".format(m.m)}", 14f, p.text).apply {
            setPadding(0, dp(6), 0, 0)
            setOnClickListener {
                confirm("Remove ${m.n}?", "Remove") {
                    Courses.update(ctx, x.id) { it.marks.removeAt(idx) }
                    render()
                }
            }
        })
    }
    if (mx > 0) mc.addView(label("Total ${"%.1f".format(sc)} / ${"%.1f".format(mx)}", 15f, p.accent, true).apply { setPadding(0, dp(10), 0, 0) })
    mc.addView(button("＋ Add marks (e.g. CT1 18/25)", true) {
        input("Marks", "CT1 18/25") { t ->
            val m = Regex("^(.*?)\\s+([0-9.]+)\\s*/\\s*([0-9.]+)$").find(t.trim())
            if (m == null) toast("Use the format: CT1 18/25")
            else {
                Courses.update(ctx, x.id) {
                    it.marks.add(Courses.Mark(m.groupValues[1], m.groupValues[2].toDouble(), m.groupValues[3].toDouble()))
                }
                render()
            }
        }
    }, lp(10))

    val hc = card(root, "Course Handout")
    if (x.handoutName.isNotEmpty()) hc.addView(button("Open: ${x.handoutName}", true) { openUri(x.handout) })
    hc.addView(button(if (x.handoutName.isEmpty()) "Attach handout" else "Replace handout", false) {
        pendingCourse = x.id
        pickFile(3)
    }, lp(8))

    val tc = card(root, "Tests for this course")
    Tests.list(this).filter { it.course == x.name }.forEach { t ->
        val left = (t.day - Clock.dayNumber()).toInt()
        tc.addView(label("${t.name} · ${if (left == 0) "today" else "$left days left"}", 14f, if (left <= 3) p.bad else p.text).apply {
            setPadding(0, dp(6), 0, 0)
            setOnClickListener {
                confirm("Remove ${t.name}?", "Remove") {
                    Tests.remove(ctx, t.id)
                    Reminders.scheduleAll(ctx)
                    render()
                }
            }
        })
    }
    tc.addView(button("＋ Add test date", true) { addTest(x.name) }, lp(10))

    val gc = card(root, "Credits & Expected Grade")
    gc.addView(button("Credits: ${x.credits}", false) {
        input("Credits", "e.g. 4", numeric = true) { t ->
            Courses.update(ctx, x.id) { it.credits = t.toIntOrNull() ?: it.credits }
            render()
        }
    })
    gc.addView(button("Expected grade: ${x.grade}", false) {
        val g = Grades.pts.keys.toList()
        choose("Expected grade", g) { i ->
            Courses.update(ctx, x.id) { it.grade = g[i] }
            render()
        }
    }, lp(8))

    root.addView(button("Delete course", false) {
        confirm("Delete ${x.name}?", "Delete") {
            Courses.remove(ctx, x.id)
            selCourse = 0L
            render()
        }
    }, lp())
}

private fun MainActivity.academicCalendarCard(root: LinearLayout, p: Theme.Palette) {
    val today = Clock.dayNumber()
    val cc = card(root, "Academic Calendar", "Holidays and working Saturdays override the default weekday rotation.")
    val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    r.addView(button("＋ Holiday", false) {
        pickDate { d -> DayOrder.setHoliday(ctx, d, true); Reminders.scheduleAll(ctx); render() }
    }, half())
    r.addView(button("＋ Range", false) {
        pickDate { a -> pickDate { b -> DayOrder.addHolidays(ctx, a, maxOf(a, b)); Reminders.scheduleAll(ctx); render() } }
    }, half())
    cc.addView(r)
    cc.addView(button("＋ Working Saturday / Special Day", false) {
        pickDate { d ->
            choose("Follows which day order?", (1..Timetable.orders(ctx)).map { "Day Order $it" }) { i ->
                DayOrder.setSpecial(ctx, d, i + 1); Reminders.scheduleAll(ctx); render()
            }
        }
    }, lp(8))

    DayOrder.ranges(this).forEach { (s, e) ->
        cc.addView(label("Holiday  ${Clock.dayLabel(s)}${if (e > s) " → ${Clock.dayLabel(e)}" else ""}", 13.5f, p.text).apply {
            setPadding(0, dp(8), 0, 0)
            setOnClickListener { confirm("Remove this holiday?", "Remove") { DayOrder.removeHolidays(ctx, s, e); render() } }
        })
    }
    DayOrder.special(this).filter { it.key >= today }.toSortedMap().forEach { (d, o) ->
        cc.addView(label("Special  ${Clock.dayLabel(d)}: Day Order $o", 13.5f, p.text).apply {
            setPadding(0, dp(8), 0, 0)
            setOnClickListener { confirm("Remove this special day?", "Remove") { DayOrder.removeSpecial(ctx, d); render() } }
        })
    }
}
