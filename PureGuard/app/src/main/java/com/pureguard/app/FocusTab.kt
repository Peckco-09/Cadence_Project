package com.pureguard.app

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.provider.Settings
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar

fun MainActivity.focusTab(root: LinearLayout) {
    Study.finalizeIfDone(this)
    val p = Theme.palette(this)
    if (reviewing && reviewQueue.isEmpty()) {
        reviewing = false
        toast("Review complete")
    }
    if (reviewing) {
        reviewUi(root, p)
        return
    }

    header(root, "Focus", "Distraction-free study & strict wellbeing guard")

    // 1. Large Focus Timer Card
    val active = Study.active(this)
    val timerCard = card(root)
    timerCard.gravity = Gravity.CENTER_HORIZONTAL

    if (active) {
        val sessEnd = prefs.getLong("sess_end", 0L)
        val sessStart = prefs.getLong("sess_start", 0L)
        val totalMs = maxOf(1L, sessEnd - sessStart)

        val ring = ProgressRingView(this, 1f, p.ringTrack, p.accent, dp(10).toFloat())
        val timeTv = label("", 34f, p.text, true).apply { gravity = Gravity.CENTER }
        val subTv = label(Study.subject(this), 13.5f, p.accent, true).apply { gravity = Gravity.CENTER }

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(timeTv)
            addView(subTv)
        }
        val ringBox = FrameLayout(this).apply {
            addView(ring, FrameLayout.LayoutParams(dp(190), dp(190)))
            addView(centerCol, FrameLayout.LayoutParams(-1, -1))
        }
        timerCard.addView(ringBox, LinearLayout.LayoutParams(dp(190), dp(190)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(8)
            bottomMargin = dp(16)
        })

        live = {
            val rem = maxOf(0L, sessEnd - System.currentTimeMillis())
            val mins = rem / 60000
            val secs = (rem % 60000) / 1000
            timeTv.text = "%02d:%02d".format(mins, secs)
            ring.setProgress(rem.toFloat() / totalMs.toFloat())
        }
        live?.invoke()

        timerCard.addView(button("End Focus Session", false) {
            Study.stop(this)
            render()
        }, lp(4))
    } else {
        val ring = ProgressRingView(this, 0f, p.ringTrack, p.accent, dp(10).toFloat())
        val readyTv = label("25:00", 34f, p.text, true).apply { gravity = Gravity.CENTER }
        val hintTv = label("Ready", 13f, p.muted).apply { gravity = Gravity.CENTER }
        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(readyTv)
            addView(hintTv)
        }
        val ringBox = FrameLayout(this).apply {
            addView(ring, FrameLayout.LayoutParams(dp(170), dp(170)))
            addView(centerCol, FrameLayout.LayoutParams(-1, -1))
        }
        timerCard.addView(ringBox, LinearLayout.LayoutParams(dp(170), dp(170)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(6)
            bottomMargin = dp(14)
        })

        timerCard.addView(button("Subject: ${Study.selected(this)}  ▾", false) { pickSubject() }, lp(0))
        val durRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(10, 25, 45, 90).forEach { m ->
            durRow.addView(button("${m}m", m == 25) {
                Study.start(this, m)
                render()
            }, half())
        }
        timerCard.addView(durRow, lp(10))
    }

    // 2. Active Session & Guard Status
    val a11yOn = (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
        .contains(packageName)
    val adminOn = (getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager)
        .isAdminActive(ComponentName(this, AdminReceiver::class.java))
    val vpnOn = DnsVpnService.running

    val statusCard = card(root, "Guard Status", "Study apps (YouTube, WhatsApp, AI) remain accessible during Focus.")
    fun statusLine(name: String, on: Boolean, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        r.addView(
            label("●  $name", 14f, if (on) p.good else p.muted, on),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        if (!on && actionLabel != null && onAction != null) {
            r.addView(button(actionLabel, false, onAction))
        } else {
            r.addView(label(if (on) "Active" else "Off", 13f, if (on) p.good else p.muted, true))
        }
        statusCard.addView(r)
    }

    statusLine("Focus Detox", Detox.isActive(this))
    statusLine("Sleep Guard (${Clock.fmtMin(Sleep.bedClock(this))})", Sleep.enabled(this))
    statusLine("DNS Content Filter", vpnOn, "Enable") { startVpn() }
    statusLine("Screen Guard (Accessibility)", a11yOn, "Enable") {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
    statusLine("Uninstall Protection", adminOn, "Enable") {
        startActivity(
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(ctx, AdminReceiver::class.java))
        )
    }

    // 3. Strict Study / Sleep Mode Toggles
    val toggleCard = card(root, "Study & Sleep Controls", "Configure which apps close during Focus or Sleep windows.")
    toggleCard.addView(check("Sleep Guard enabled", Sleep.enabled(this)) { v ->
        prefs.edit().putBoolean("sleep_on", v).apply()
        render()
    })
    divider(toggleCard, 4, 4)
    Detox.apps.keys.forEach { name ->
        toggleCard.addView(check("Block $name in Focus", Detox.enabled(this, name)) { v ->
            prefs.edit().putBoolean("d_$name", v).apply()
        })
    }
    toggleCard.addView(check("Block Games in Focus & Sleep", Detox.gamesEnabled(this)) { v ->
        prefs.edit().putBoolean("d_Games", v).apply()
    })
    divider(toggleCard, 6, 6)
    toggleCard.addView(button(strictLabelText(), prefs.getBoolean("strict", false)) {
        handleStrictClick()
    })

    // 4. Weekly Goal & Flashcards
    val wk = Study.weekMinutes(this)
    val total = wk.values.sum()
    val goal = Study.goalHours(this) * 60
    val wkCard = card(root, "Weekly Study", "${hm(total)} of ${Study.goalHours(this)}h goal")
    wkCard.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = maxOf(1, goal)
        progress = minOf(total, goal)
        progressTintList = ColorStateList.valueOf(p.accent)
    }, lp(4))
    wk.entries.sortedByDescending { it.value }.take(4).forEach { (k, v) ->
        wkCard.addView(label("$k  ·  ${hm(v)}", 13f, p.muted).apply { setPadding(0, dp(6), 0, 0) })
    }
    wkCard.addView(button("Edit weekly goal", false) {
        input("Weekly goal (hours)", "e.g. 20", numeric = true) {
            prefs.edit().putInt("goal_h", it.toIntOrNull() ?: 20).apply()
            render()
        }
    }, lp(10))

    val due = Cards.due(this)
    val fc = card(root, "Flashcards", "${due.size} due  ·  ${Cards.all(this).size} total")
    if (due.isNotEmpty()) {
        fc.addView(button("Start review (${due.size})", true) {
            reviewQueue = due.toMutableList()
            reviewing = true
            showBack = false
            render()
        }, lp(4))
    }
    val f = edit("Question")
    val b = edit("Answer")
    fc.addView(f, lp(8))
    fc.addView(b, lp(8))
    fc.addView(button("Save card", false) {
        val ft = f.text.toString().trim()
        val bt = b.text.toString().trim()
        if (ft.isNotEmpty() && bt.isNotEmpty()) {
            Cards.add(this, ft, bt)
            render()
        } else toast("Fill both sides")
    }, lp(8))
}

private fun MainActivity.strictLabelText(): String {
    val strict = prefs.getBoolean("strict", false)
    val req = prefs.getLong("req", 0)
    return when {
        !strict -> "Enable Strict Lock (24h cooldown)"
        req == 0L -> "Strict Lock ON · Request unlock (24h)"
        System.currentTimeMillis() - req >= DAY -> "Confirm Strict Unlock"
        else -> "Unlock pending · tap for time left"
    }
}

private fun MainActivity.handleStrictClick() {
    val strict = prefs.getBoolean("strict", false)
    val req = prefs.getLong("req", 0)
    val now = System.currentTimeMillis()
    when {
        !strict -> prefs.edit().putBoolean("strict", true).putLong("req", 0).apply()
        req == 0L -> {
            prefs.edit().putLong("req", now).apply()
            toast("Strict lock can be turned off in 24 hours")
        }
        now - req >= DAY -> prefs.edit().putBoolean("strict", false).putLong("req", 0).apply()
        else -> toast("Locked. About ${(DAY - (now - req)) / 3600000 + 1} hour(s) left")
    }
    render()
}

private fun MainActivity.pickSubject() {
    val list = Study.subjects(this)
    choose("Subject", list + "＋ Add subject") { i ->
        if (i == list.size) {
            input("New subject", "e.g. DSA, Signals") {
                Study.addSubject(this, it)
                prefs.edit().putString("sub_sel", it).apply()
                render()
            }
        } else {
            prefs.edit().putString("sub_sel", list[i]).apply()
            render()
        }
    }
}

private fun MainActivity.reviewUi(root: LinearLayout, p: Theme.Palette) {
    val cur = reviewQueue[0]
    val cc = card(root, "${reviewQueue.size} card(s) left")
    cc.addView(label(cur.front, 19f, p.text, true).apply { setPadding(0, dp(8), 0, 0) })
    if (!showBack) {
        cc.addView(button("Show answer", true) { showBack = true; render() }, lp(16))
    } else {
        cc.addView(label(cur.back, 16f, p.good).apply { setPadding(0, dp(14), 0, 0) })
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r.addView(button("Forgot", false) {
            Cards.answer(this, cur.id, false)
            reviewQueue.removeAt(0)
            showBack = false
            render()
        }, half())
        r.addView(button("Remembered", true) {
            Cards.answer(this, cur.id, true)
            reviewQueue.removeAt(0)
            showBack = false
            render()
        }, half())
        cc.addView(r, lp(16))
    }
    root.addView(button("Exit review", false) { reviewing = false; render() }, lp())
}
