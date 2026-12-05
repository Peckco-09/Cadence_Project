package com.pureguard.app

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

fun MainActivity.homeTab(root: LinearLayout) {
    val p = Theme.palette(this)
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = when {
        h < 12 -> "Good morning"
        h < 17 -> "Good afternoon"
        else -> "Good evening"
    }
    val day = Clock.dayNumber()
    val order = DayOrder.orderOn(this, day)
    val dateStr = Clock.dayLabel(day)
    val orderBadge = when {
        order != null -> "Day Order $order"
        DayOrder.isHoliday(this, day) -> "Holiday"
        DayOrder.isWorking(this, day) -> "Day Order not set"
        else -> "Weekend"
    }
    header(root, greet, "$dateStr  ·  $orderBadge")

    // Card 1: What do I have today? (Day Order + Today's Timetable classes)
    val classes = if (order != null) Timetable.periods(this, order) else emptyList()
    val nowM = Clock.minuteOfDay()
    val todayCard = card(root, "Today's Classes", if (order != null) "Day Order $order" else orderBadge)
    if (classes.isEmpty()) {
        val msg = if (DayOrder.isWorking(this, day) && order == null) {
            "Set today's Day Order in Academics to see your classes."
        } else if (DayOrder.isWorking(this, day)) {
            "No classes scheduled for Day Order $order."
        } else {
            "No classes today."
        }
        todayCard.addView(label(msg, 13.5f, p.muted))
        if (DayOrder.isWorking(this, day) && order == null) {
            todayCard.addView(button("Set Day Order", false) {
                tab = 1
                acadSub = 0
                render()
            }, lp(10))
        }
    } else {
        classes.forEachIndexed { idx, period ->
            val active = nowM in period.s until period.e
            val past = nowM >= period.e
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            val timeTv = label(Clock.fmtMin(period.s), 13f, if (active) p.accent else p.muted, active)
            val nameTv = label(
                period.name,
                14.5f,
                when {
                    active -> p.accent
                    past -> p.muted
                    else -> p.text
                },
                active
            )
            row.addView(timeTv, LinearLayout.LayoutParams(dp(74), -2))
            row.addView(nameTv, LinearLayout.LayoutParams(0, -2, 1f))
            if (active) {
                row.addView(label("NOW", 11f, p.accent, true))
            }
            todayCard.addView(row)
            if (idx < classes.lastIndex) divider(todayCard, 2, 2)
        }
    }

    // Card 2: What should I do now? (Single primary CTA: "Up Next" study/focus block)
    val blocks = Planner.forToday(this)
    val focusBlocks = blocks.filter { it.kind == "STUDY" || it.kind == "REVISE" || it.kind == "IDEA" || it.kind == "SKILL" }
    val currentBlock = focusBlocks.firstOrNull { nowM in it.s until it.e }
    val nextBlock = currentBlock ?: focusBlocks.firstOrNull { it.s >= nowM }

    val nextCard = card(root, "Up Next")
    if (Study.active(this)) {
        val statusTv = label("", 17f, p.accent, true)
        nextCard.addView(statusTv)
        live = {
            statusTv.text = "${Study.subject(this)}  ·  ${Study.minutesLeft(this)} min left"
        }
        live?.invoke()
        nextCard.addView(button("Open Focus Timer", true) { tab = 3; render() }, lp(12))
    } else if (nextBlock != null) {
        val isNow = nowM in nextBlock.s until nextBlock.e
        val dur = (nextBlock.e - nextBlock.s).coerceIn(10, 90)
        nextCard.addView(label(nextBlock.title, 16f, p.text, true))
        nextCard.addView(
            label(
                "${if (isNow) "Now" else Clock.fmtMin(nextBlock.s)}  ·  $dur min",
                13f,
                p.muted
            ).apply { setPadding(0, dp(3), 0, dp(12)) }
        )
        nextCard.addView(button("▶  Start $dur min Focus", true) {
            val matchedCourse = Courses.all(ctx).firstOrNull { nextBlock.title.contains(it.name, ignoreCase = true) }?.name
            if (matchedCourse != null) prefs.edit().putString("sub_sel", matchedCourse).apply()
            Study.start(ctx, dur)
            tab = 3
            render()
        })
    } else {
        nextCard.addView(label("Ready for a calm focus block?", 15f, p.text, true))
        nextCard.addView(label("Start a 25-minute distraction-free session.", 13f, p.muted).apply {
            setPadding(0, dp(3), 0, dp(12))
        })
        nextCard.addView(button("▶  Start 25 min Focus", true) {
            Study.start(ctx, 25)
            tab = 3
            render()
        })
    }

    // Card 3: Am I on track? (Compact daily progress ring + summary)
    val items = Top3.get(this)
    val doneCount = items.count { it.done }
    val totalPriorities = maxOf(items.size, 3)
    val ringProgress = if (items.isEmpty()) 0f else doneCount.toFloat() / items.size.toFloat()

    val trackCard = card(root, "On Track")
    val ringRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))
    }
    val ring = ProgressRingView(this, ringProgress, p.ringTrack, if (doneCount == items.size && items.isNotEmpty()) p.good else p.accent, dp(7).toFloat())
    val ringBox = android.widget.FrameLayout(this).apply {
        addView(ring, android.widget.FrameLayout.LayoutParams(dp(64), dp(64)))
        addView(label("$doneCount/${items.size.coerceAtLeast(0)}", 15f, p.text, true).apply {
            gravity = Gravity.CENTER
        }, android.widget.FrameLayout.LayoutParams(-1, -1))
    }
    val summaryCol = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), 0, 0, 0)
    }
    val summaryTitle = if (items.isEmpty()) "No priorities set yet"
    else "$doneCount/$totalPriorities priorities completed"
    summaryCol.addView(label(summaryTitle, 15f, p.text, true))
    val statsTv = label(
        "Studied ${hm(Study.todayMinutes(this))}  ·  ${Cards.due(this).size} cards due  ·  ${Prefs.blockedToday(this)} blocked",
        12.5f,
        p.muted
    ).apply { setPadding(0, dp(3), 0, 0) }
    summaryCol.addView(statsTv)

    ringRow.addView(ringBox, LinearLayout.LayoutParams(dp(64), dp(64)))
    ringRow.addView(summaryCol, LinearLayout.LayoutParams(0, -2, 1f))
    trackCard.addView(ringRow)

    if (items.isNotEmpty()) {
        divider(trackCard, 8, 4)
        items.forEachIndexed { idx, item ->
            trackCard.addView(check(item.t, item.done) { v ->
                Top3.toggle(ctx, idx, v)
                render()
            })
        }
    } else {
        trackCard.addView(button("Set today's priorities", false) {
            tab = 2
            render()
        }, lp(8))
    }

    // Card 4: Quick-capture chip for Idea Vault
    val inbox = Ideas.inboxCount(this)
    val chipRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = shape(p.card, 16, p.border, 1)
        setPadding(dp(16), dp(12), dp(14), dp(12))
    }
    val captureLabel = TextView(this).apply {
        text = "💡  Quick capture to Idea Vault"
        textSize = 14f
        setTextColor(p.text)
        setOnClickListener { captureIdea() }
    }
    val vaultLink = label("${inbox} in inbox  ›", 13f, p.accent, true).apply {
        setPadding(dp(10), dp(4), dp(4), dp(4))
        setOnClickListener {
            tab = 4
            mindSub = 1
            vaultStatus = "INBOX"
            render()
        }
    }
    chipRow.addView(captureLabel, LinearLayout.LayoutParams(0, -2, 1f))
    chipRow.addView(vaultLink)
    root.addView(chipRow, lp(2))
}
