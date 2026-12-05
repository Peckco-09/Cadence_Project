package com.pureguard.app

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Calendar

class MainActivity : Activity() {
    val DAY = 24L * 60 * 60 * 1000

    val ctx: MainActivity get() = this
    var tab = 0
    var acadSub = 0
    var mindSub = 0
    var selOrder = 1
    var selCourse = 0L
    var pendingCourse = 0L
    var medStart = 0L
    var medEnd = 0L
    var live: (() -> Unit)? = null
    var reviewQueue: MutableList<Cards.Card> = mutableListOf()
    var reviewing = false
    var showBack = false
    var vaultStatus = "INBOX"
    var srmConnectOpen = false

    private lateinit var rootCol: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var navBar: LinearLayout
    private lateinit var navItems: List<LinearLayout>
    private val handler = Handler(Looper.getMainLooper())
    val prefs by lazy { Prefs.sp(this) }

    private val tick = object : Runnable {
        override fun run() {
            if (Study.finalizeIfDone(this@MainActivity)) render()
            live?.invoke()
            handler.postDelayed(this, 1000)
        }
    }

    fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    fun hm(min: Int) = if (min >= 60) "${min / 60}h ${min % 60}m" else "${min}m"

    fun confirm(title: String, yes: String, onYes: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setPositiveButton(yes) { _, _ -> onYes() }
            .setNegativeButton("Cancel", null).show()
    }

    fun choose(title: String, items: List<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setItems(items.toTypedArray<CharSequence>()) { _, i -> onPick(i) }.show()
    }

    fun pickTime(init: Int, cb: (Int) -> Unit) {
        val m = ((init % 1440) + 1440) % 1440
        TimePickerDialog(this, { _, h, mi -> cb(h * 60 + mi) }, m / 60, m % 60, false).show()
    }

    fun pickBed(init: Int, cb: (Int) -> Unit) = pickTime(init) { t -> cb(if (t >= 720) t - 1440 else t) }

    fun pickDate(cb: (Long) -> Unit) {
        val c = Calendar.getInstance()
        DatePickerDialog(this, { _, y, m, d ->
            val cal = Calendar.getInstance()
            cal.set(y, m, d, 12, 0, 0)
            cb(Clock.dayNumber(cal.timeInMillis))
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }

    fun pickFile(code: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, code)
    }

    fun openUri(s: String) {
        try {
            val u = Uri.parse(s)
            startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(u, contentResolver.getType(u) ?: "*/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (_: Exception) {
            toast("No app can open this file")
        }
    }

    private fun displayName(u: Uri): String = try {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "file"
    } catch (_: Exception) {
        "file"
    }

    fun applyThemeChrome() {
        val p = Theme.palette(this)
        val dark = Theme.isDark(this)
        window.statusBarColor = p.bg
        window.navigationBarColor = p.navBg
        if (Build.VERSION.SDK_INT >= 30) {
            val ctrl = window.insetsController
            val flag = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            ctrl?.setSystemBarsAppearance(if (dark) 0 else flag, flag)
        }
        if (::rootCol.isInitialized) rootCol.setBackgroundColor(p.bg)
        if (::navBar.isInitialized) navBar.setBackgroundColor(p.navBg)
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 2)

        val p = Theme.palette(this)
        rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
        }
        content = FrameLayout(this)
        rootCol.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(p.navBg)
            setPadding(dp(4), dp(6), dp(4), dp(8))
        }
        val tabs = listOf(
            "⌂" to "Home",
            "◫" to "Academics",
            "☰" to "Planner",
            "◎" to "Focus",
            "✦" to "Mind"
        )
        navItems = tabs.mapIndexed { i, (ico, title) ->
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(6), dp(2), dp(6))
                addView(TextView(ctx).apply { text = ico; textSize = 17f; gravity = Gravity.CENTER })
                addView(TextView(ctx).apply {
                    text = title
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
                })
                setOnClickListener {
                    tab = i
                    reviewing = false
                    selCourse = 0L
                    srmConnectOpen = false
                    render()
                }
            }
        }
        navItems.forEach { navBar.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        rootCol.addView(View(this).apply { setBackgroundColor(p.border) }, LinearLayout.LayoutParams(-1, dp(1)))
        rootCol.addView(navBar, LinearLayout.LayoutParams(-1, -2))
        setContentView(rootCol)
        applyThemeChrome()
        Reminders.scheduleAll(this)
    }

    override fun onResume() {
        super.onResume()
        Study.finalizeIfDone(this)
        applyThemeChrome()
        render()
        handler.postDelayed(tick, 1000)
        handleShare(intent)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        Reminders.scheduleAll(this)
    }

    override fun onActivityResult(r: Int, res: Int, d: Intent?) {
        if (res != RESULT_OK) return
        when (r) {
            1 -> startService(Intent(this, DnsVpnService::class.java))
            3, 4 -> {
                val u = d?.data ?: return
                try {
                    contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {}
                val name = displayName(u)
                if (r == 3) Courses.update(this, pendingCourse) { it.handout = u.toString(); it.handoutName = name }
                else prefs.edit().putString("tt_uri", u.toString()).putString("tt_name", name).apply()
                render()
            }
            5 -> {
                val u = d?.data ?: return
                try {
                    contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {}
                val name = displayName(u)
                val lower = name.lowercase()
                if (lower.endsWith(".csv") || lower.endsWith(".txt") || lower.endsWith(".tsv")) {
                    try {
                        val txt = contentResolver.openInputStream(u)?.use {
                            BufferedReader(InputStreamReader(it)).readText()
                        } ?: ""
                        val sum = SrmParser.importCsvOrText(this, txt)
                        toast("Imported ${sum.coursesUpdated} courses, ${sum.periodsAdded} periods, ${sum.marksUpdated} marks")
                    } catch (_: Exception) {
                        toast("Could not read $name")
                    }
                } else {
                    prefs.edit().putString("tt_uri", u.toString()).putString("tt_name", name).apply()
                    toast("Attached $name as reference timetable")
                }
                render()
            }
        }
    }

    fun startVpn() {
        val i = VpnService.prepare(this)
        if (i != null) startActivityForResult(i, 1) else startService(Intent(this, DnsVpnService::class.java))
    }

    fun render() {
        live = null
        val p = Theme.palette(this)
        navBar.setBackgroundColor(p.navBg)
        navItems.forEachIndexed { i, box ->
            val active = i == tab
            box.background = if (active) shape(p.accentSoft, 12) else null
            val ico = box.getChildAt(0) as TextView
            val lbl = box.getChildAt(1) as TextView
            ico.setTextColor(if (active) p.accent else p.muted)
            lbl.setTextColor(if (active) p.accent else p.muted)
        }
        content.removeAllViews()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(24))
        }
        when (tab) {
            0 -> homeTab(root)
            1 -> academicsTab(root)
            2 -> plannerTab(root)
            3 -> focusTab(root)
            else -> mindVaultTab(root)
        }
        content.addView(ScrollView(this).apply { addView(root) })
    }

    fun captureIdea() = input("New idea", "What popped into your mind?", multiline = true) {
        Ideas.add(this, it)
        toast("Saved to Idea Vault")
        render()
    }

    fun ideaMenu(i: Ideas.Idea) {
        val opts = listOf("Move to Inbox", "Move to Planned", "Move to Doing", "Mark Done", "Change tag", "Delete")
        choose(i.text.take(40), opts) { k ->
            if (k == 4) choose("Tag", Ideas.tags) { t -> Ideas.update(this, i.id, Ideas.tags[t], null); render() }
            else {
                when (k) {
                    0 -> Ideas.update(this, i.id, null, "INBOX")
                    1 -> Ideas.update(this, i.id, null, "PLANNED")
                    2 -> Ideas.update(this, i.id, null, "DOING")
                    3 -> Ideas.update(this, i.id, null, "DONE")
                    else -> Ideas.remove(this, i.id)
                }
                Reminders.scheduleAll(this)
                render()
            }
        }
    }

    private fun handleShare(i: Intent?) {
        val it2 = i ?: return
        if (it2.action != Intent.ACTION_SEND) return
        val t = it2.getStringExtra(Intent.EXTRA_TEXT)
        it2.action = Intent.ACTION_MAIN
        if (!t.isNullOrBlank()) showDates(t)
    }

    fun showDates(text: String) {
        val existing = Tests.list(this)
        val hits = DateScan.scan(this, text).filter { h -> existing.none { it.day == h.day && it.name == h.title } }
        if (hits.isEmpty()) {
            toast("No new dates found")
            return
        }
        val labels = hits.map { "${Clock.dayLabel(it.day)} · ${it.title}${if (it.course.isNotEmpty()) " (${it.course})" else ""}" }
            .toTypedArray<CharSequence>()
        val checked = BooleanArray(hits.size) { hits[it].likely }
        AlertDialog.Builder(this).setTitle("Found ${hits.size} date(s). Tick the real tests.")
            .setMultiChoiceItems(labels, checked) { _, idx, v -> checked[idx] = v }
            .setPositiveButton("Add selected") { _, _ ->
                var n = 0
                hits.forEachIndexed { idx, h -> if (checked[idx]) { Tests.add(this, h.title, h.day, h.course); n++ } }
                Reminders.scheduleAll(this)
                toast("Added $n")
                render()
            }
            .setNegativeButton("Cancel", null).show()
    }
}
