package com.pureguard.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.thread

/**
 * Hardware-backed Android Keystore (AES-256-GCM) credential & session vault.
 * Credentials are never written to plain-text SharedPreferences or logs.
 */
object SrmVault {
    private const val PREF = "srm_vault"
    private const val ALIAS = "cadence_srm_aes_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun sp(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String?): String {
        if (stored.isNullOrBlank() || !stored.contains(":")) return ""
        return try {
            val parts = stored.split(":", limit = 2)
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun saveCredentials(c: Context, netId: String, password: String) {
        val normalized = if (netId.contains("@")) netId.trim() else "${netId.trim()}@srmist.edu.in"
        sp(c).edit()
            .putString("netid_enc", encrypt(normalized))
            .putString("pass_enc", encrypt(password))
            .apply()
    }

    fun getNetId(c: Context): String = decrypt(sp(c).getString("netid_enc", null))
    fun getPassword(c: Context): String = decrypt(sp(c).getString("pass_enc", null))

    fun saveCookies(c: Context, cookies: String) {
        sp(c).edit().putString("cookies_enc", encrypt(cookies)).apply()
    }

    fun getCookies(c: Context): String = decrypt(sp(c).getString("cookies_enc", null))

    fun markSynced(c: Context, summary: String = "") {
        sp(c).edit()
            .putLong("last_sync", System.currentTimeMillis())
            .putString("last_summary", summary)
            .apply()
    }

    fun lastSyncLabel(c: Context): String {
        val ts = sp(c).getLong("last_sync", 0L)
        if (ts == 0L) return "Never"
        return SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(ts))
    }

    fun lastSummary(c: Context): String = sp(c).getString("last_summary", "") ?: ""

    fun hasSessionOrCreds(c: Context): Boolean =
        getNetId(c).isNotEmpty() || getCookies(c).isNotEmpty() || sp(c).getLong("last_sync", 0L) > 0L

    fun saveIcsUrl(c: Context, url: String) {
        sp(c).edit().putString("ics_enc", encrypt(url.trim())).apply()
    }

    fun getIcsUrl(c: Context): String = decrypt(sp(c).getString("ics_enc", null))

    fun wipe(c: Context) {
        sp(c).edit().clear().apply()
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        } catch (_: Exception) {}
        try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        } catch (_: Exception) {}
    }
}

/**
 * Parses SRM Academia tables (Attendance, Internal Marks, Timetable Slots, Academic Calendar)
 * as well as offline CSV/text imports into Courses, Timetable, DayOrder, and Marks.
 */
object SrmParser {
    private val slotTimes = listOf(
        480 to 530,   // 8:00 - 8:50
        530 to 580,   // 8:50 - 9:40
        585 to 635,   // 9:45 - 10:35
        640 to 690,   // 10:40 - 11:30
        695 to 745,   // 11:35 - 12:25
        750 to 800,   // 12:30 - 1:20
        805 to 855,   // 1:25 - 2:15
        860 to 910,   // 2:20 - 3:10
        915 to 965,   // 3:15 - 4:05
        970 to 1020   // 4:10 - 5:00
    )

    private val dayOrderSlots = mapOf(
        1 to listOf("A", "A", "F", "F", "G", "P6", "P7", "P8", "P9", "P10"),
        2 to listOf("P11", "P12", "P13", "P14", "P15", "B", "B", "G", "G", "A"),
        3 to listOf("C", "C", "A", "D", "B", "P26", "P27", "P28", "P29", "P30"),
        4 to listOf("P31", "P32", "P33", "P34", "P35", "D", "D", "B", "E", "C"),
        5 to listOf("E", "E", "C", "F", "D", "P46", "P47", "P48", "P49", "P50")
    )

    class SyncSummary(
        val coursesUpdated: Int,
        val periodsAdded: Int,
        val marksUpdated: Int,
        val holidaysAdded: Int,
        val dayOrderSet: Int?
    ) {
        fun isEmpty() = coursesUpdated == 0 && periodsAdded == 0 && marksUpdated == 0 && holidaysAdded == 0 && dayOrderSet == null
        fun describe(): String {
            val parts = mutableListOf<String>()
            if (coursesUpdated > 0) parts.add("$coursesUpdated course(s)")
            if (marksUpdated > 0) parts.add("$marksUpdated mark(s)")
            if (periodsAdded > 0) parts.add("$periodsAdded period(s)")
            if (holidaysAdded > 0) parts.add("$holidaysAdded holiday(s)")
            if (dayOrderSet != null) parts.add("Day Order $dayOrderSet")
            return if (parts.isEmpty()) "No records found" else parts.joinToString(" · ")
        }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()
    private val perfRe = Regex("([A-Za-z][A-Za-z0-9\\- ]{0,14}?)\\s*/\\s*([0-9]+(?:\\.[0-9]+)?)\\s+([0-9]+(?:\\.[0-9]+)?|Abs|AB)")
    private val fracRe = Regex("^([0-9]+(?:\\.[0-9]+)?)\\s*/\\s*([0-9]+(?:\\.[0-9]+)?)$")

    fun parseAndApplyTablesJson(c: Context, jsonStr: String): SyncSummary {
        val o = JSONObject(jsonStr)
        val text = o.optString("text", "")
        val tables = o.optJSONArray("tables") ?: JSONArray()

        var coursesUpdated = 0
        var periodsAdded = 0
        var marksUpdated = 0
        var holidaysAdded = 0
        val dayOrder = Regex("(?i)day\\s*order\\s*[:\\-]?\\s*(\\d)").find(text)?.groupValues?.get(1)?.toIntOrNull()
        if (dayOrder in 1..5) DayOrder.setToday(c, dayOrder!!)

        fun findCourse(code: String, title: String): Courses.Course? {
            val l = Courses.all(c)
            return l.firstOrNull { code.isNotEmpty() && it.code.equals(code, true) }
                ?: l.firstOrNull { title.isNotEmpty() && it.name.equals(title, true) }
                ?: l.firstOrNull { title.isNotEmpty() && (it.name.contains(title, true) || title.contains(it.name, true)) }
        }

        val slotToCourse = linkedMapOf<String, String>()

        for (t in 0 until tables.length()) {
            val tb = tables.getJSONArray(t)
            val rows = (0 until tb.length()).map { r ->
                val a = tb.getJSONArray(r)
                (0 until a.length()).map { a.getString(it) }
            }

            // Academic Planner / Calendar table detection
            val calHdrIdx = rows.indexOfFirst { r ->
                r.any { norm(it).contains("date") } && r.any { norm(it).contains("day order") || norm(it).contains("event") || norm(it).contains("holiday") }
            }
            if (calHdrIdx >= 0) {
                val hdr = rows[calHdrIdx].map { norm(it) }
                val dateCol = hdr.indexOfFirst { it.contains("date") }
                val doCol = hdr.indexOfFirst { it.contains("day order") }
                val evtCol = hdr.indexOfFirst { it.contains("event") || it.contains("holiday") || it.contains("remark") }
                for (r in rows.drop(calHdrIdx + 1)) {
                    val dateStr = r.getOrNull(dateCol)?.trim() ?: continue
                    val day = parseAnyDate(dateStr) ?: continue
                    val doStr = if (doCol >= 0) r.getOrNull(doCol)?.trim() ?: "" else ""
                    val evtStr = if (evtCol >= 0) r.getOrNull(evtCol)?.trim() ?: "" else ""
                    if (evtStr.contains("holiday", true) || doStr == "-" || doStr.equals("holiday", true)) {
                        DayOrder.setHoliday(c, day, true)
                        holidaysAdded++
                    } else {
                        val doNum = doStr.toIntOrNull()
                        if (doNum in 1..5 && !DayOrder.isRegular(c, day)) {
                            DayOrder.setSpecial(c, day, doNum!!)
                        }
                    }
                }
            }

            // Course / Attendance / Marks / Timetable table detection
            val hIdx = rows.indexOfFirst { r -> r.any { norm(it) == "course code" || norm(it) == "code" } }
            if (hIdx < 0) continue
            val hdr = rows[hIdx].map { norm(it) }
            fun col(vararg k: String) = hdr.indexOfFirst { h -> k.any { h.contains(it) } }
            val ci = col("course code", "code")
            val ni = col("course title", "course name", "title")
            val cond = col("conducted")
            val absent = col("absent")
            val cred = col("credit")
            val slotCol = col("slot")
            val perf = col("performance")

            for (r in rows.drop(hIdx + 1)) {
                val code = r.getOrNull(ci)?.trim() ?: continue
                if (code.isEmpty() || !code.any { it.isDigit() } || code.length > 24) continue
                val title = (if (ni >= 0) r.getOrNull(ni)?.trim() else null) ?: ""
                val slot = (if (slotCol >= 0) r.getOrNull(slotCol)?.trim()?.uppercase() else null) ?: ""

                if (title.isNotEmpty() && findCourse(code, title) == null) {
                    Courses.add(c, title.take(65), 3, code, slot)
                    coursesUpdated++
                }

                if (slot.isNotEmpty() && title.isNotEmpty()) {
                    slot.split("-", "/", ",", " ").map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                        slotToCourse[it] = title.take(65)
                    }
                }

                val target = findCourse(code, title)
                if (target != null) {
                    if (cond >= 0 && absent >= 0) {
                        val c1 = r.getOrNull(cond)?.trim()?.toDoubleOrNull()?.toInt()
                        val a1 = r.getOrNull(absent)?.trim()?.toDoubleOrNull()?.toInt()
                        if (c1 != null && a1 != null && c1 > 0) {
                            Courses.update(c, target.id) {
                                it.attended = (c1 - a1).coerceAtLeast(0)
                                it.total = c1
                                if (it.code.isEmpty()) it.code = code
                                if (slot.isNotEmpty()) it.slot = slot
                            }
                            coursesUpdated++
                        }
                    }
                    if (cred >= 0) {
                        val cr = r.getOrNull(cred)?.trim()?.toDoubleOrNull()?.toInt()
                        if (cr != null && cr in 1..10) {
                            Courses.update(c, target.id) {
                                it.credits = cr
                                if (it.code.isEmpty()) it.code = code
                                if (slot.isNotEmpty()) it.slot = slot
                            }
                        }
                    }
                    if (perf >= 0) {
                        val txt = r.drop(maxOf(perf, 1)).joinToString("\n")
                        perfRe.findAll(txt).forEach { m ->
                            val tName = m.groupValues[1].trim().uppercase()
                            val max = m.groupValues[2].toDoubleOrNull() ?: 0.0
                            val sc = m.groupValues[3].toDoubleOrNull() ?: 0.0
                            if (max > 0) {
                                Courses.update(c, target.id) { cs ->
                                    cs.marks.removeAll { it.n.equals(tName, true) }
                                    cs.marks.add(Courses.Mark(tName, sc, max))
                                }
                                marksUpdated++
                            }
                        }
                    } else if (cond < 0 && cred < 0) {
                        for (j in r.indices) {
                            if (j == ci || j == ni) continue
                            val m = fracRe.find(r[j].trim())
                            val hn = hdr.getOrNull(j) ?: ""
                            if (m != null && hn.isNotEmpty()) {
                                val sc = m.groupValues[1].toDoubleOrNull() ?: continue
                                val mx = m.groupValues[2].toDoubleOrNull() ?: continue
                                if (mx > 0) {
                                    Courses.update(c, target.id) { cs ->
                                        cs.marks.removeAll { it.n.equals(hn, true) }
                                        cs.marks.add(Courses.Mark(hn.uppercase(), sc, mx))
                                    }
                                    marksUpdated++
                                }
                            }
                        }
                    }
                }
            }
        }

        // Also map any courses that already have saved slots into Timetable
        Courses.all(c).forEach { cs ->
            if (cs.slot.isNotEmpty()) {
                cs.slot.split("-", "/", ",", " ").map { it.trim().uppercase() }.filter { it.isNotEmpty() }.forEach {
                    slotToCourse.putIfAbsent(it, cs.name)
                }
            }
        }

        if (slotToCourse.isNotEmpty()) {
            for (order in 1..5) {
                val slots = dayOrderSlots[order] ?: continue
                val existingPeriods = Timetable.periods(c, order)
                slots.forEachIndexed { idx, slotCode ->
                    val cname = slotToCourse[slotCode] ?: return@forEachIndexed
                    val (s, e) = slotTimes[idx]
                    if (existingPeriods.none { it.s == s && it.name.equals(cname, ignoreCase = true) }) {
                        Timetable.add(c, order, Timetable.P(s, e, cname))
                        periodsAdded++
                    }
                }
            }
        }

        val summary = SyncSummary(coursesUpdated, periodsAdded, marksUpdated, holidaysAdded, dayOrder)
        if (!summary.isEmpty()) {
            SrmVault.markSynced(c, summary.describe())
            Reminders.scheduleAll(c)
        }
        return summary
    }

    private fun parseAnyDate(s: String): Long? {
        val fmts = listOf("dd-MMM-yyyy", "dd/MM/yyyy", "dd-MM-yyyy", "yyyy-MM-dd", "d-MMM-yy", "dd MMM yyyy")
        for (f in fmts) {
            try {
                val d = SimpleDateFormat(f, Locale.US).parse(s.trim()) ?: continue
                val cal = Calendar.getInstance().apply { time = d; set(Calendar.HOUR_OF_DAY, 12) }
                return Clock.dayNumber(cal.timeInMillis)
            } catch (_: Exception) {}
        }
        return null
    }

    fun importCsvOrText(c: Context, raw: String): SyncSummary {
        var courses = 0
        var periods = 0
        var marks = 0
        var detectedDo: Int? = null

        val doMatch = Regex("day\\s*order\\s*[:\\-]?\\s*([1-5])", RegexOption.IGNORE_CASE).find(raw)
        if (doMatch != null) {
            val d = doMatch.groupValues[1].toInt()
            DayOrder.setToday(c, d)
            detectedDo = d
        }

        val slotMap = linkedMapOf<String, String>()
        for (rawLine in raw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("[,\\t|]+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue

            val doHeader = Regex("^(?:do|day\\s*order)?\\s*([1-5])$", RegexOption.IGNORE_CASE).find(parts[0])
            if (doHeader != null && parts.size >= 4) {
                val s = parseTimeMin(parts[1])
                val e = parseTimeMin(parts[2])
                if (s != null && e != null && e > s) {
                    val order = doHeader.groupValues[1].toInt()
                    val name = parts[3]
                    if (Timetable.periods(c, order).none { it.s == s && it.name.equals(name, ignoreCase = true) }) {
                        Timetable.add(c, order, Timetable.P(s, e, name))
                        periods++
                    }
                    continue
                }
            }

            if (parts.size >= 3 && parts[2].contains("/")) {
                val frac = Regex("^([0-9.]+)\\s*/\\s*([0-9.]+)$").find(parts[2])
                if (frac != null) {
                    val cname = parts[0]
                    val tname = parts[1]
                    val sc = frac.groupValues[1].toDoubleOrNull()
                    val mx = frac.groupValues[2].toDoubleOrNull()
                    if (sc != null && mx != null && mx > 0) {
                        var target = Courses.all(c).firstOrNull { it.name.equals(cname, ignoreCase = true) }
                        if (target == null) {
                            Courses.add(c, cname, 3)
                            target = Courses.all(c).lastOrNull()
                        }
                        if (target != null) {
                            Courses.update(c, target.id) { course ->
                                course.marks.removeAll { it.n.equals(tname, ignoreCase = true) }
                                course.marks.add(Courses.Mark(tname, sc, mx))
                            }
                            marks++
                        }
                        continue
                    }
                }
            }

            if (parts.size >= 4 && parts[1].toIntOrNull() != null && parts[2].toIntOrNull() != null && parts[3].toIntOrNull() != null) {
                val cname = parts[0]
                val cr = parts[1].toInt().coerceIn(1, 10)
                val att = parts[2].toInt().coerceAtLeast(0)
                val tot = parts[3].toInt().coerceAtLeast(0)
                val slot = if (parts.size >= 5) parts[4].uppercase() else ""
                if (slot.isNotEmpty()) {
                    slot.split("-", "/").map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                        slotMap[it] = cname
                    }
                }
                val existing = Courses.all(c).firstOrNull { it.name.equals(cname, ignoreCase = true) }
                if (existing != null) {
                    Courses.update(c, existing.id) { it.credits = cr; it.attended = att; it.total = tot; if (slot.isNotEmpty()) it.slot = slot }
                } else {
                    Courses.add(c, cname, cr, "", slot)
                    Courses.all(c).lastOrNull()?.let { added ->
                        Courses.update(c, added.id) { it.attended = att; it.total = tot }
                    }
                }
                courses++
            }
        }

        if (slotMap.isNotEmpty()) {
            for (order in 1..5) {
                val slots = dayOrderSlots[order] ?: continue
                val cur = Timetable.periods(c, order)
                slots.forEachIndexed { idx, slot ->
                    val cname = slotMap[slot] ?: return@forEachIndexed
                    val (s, e) = slotTimes[idx]
                    if (cur.none { it.s == s && it.name.equals(cname, ignoreCase = true) }) {
                        Timetable.add(c, order, Timetable.P(s, e, cname))
                        periods++
                    }
                }
            }
        }

        val summary = SyncSummary(courses, periods, marks, 0, detectedDo)
        if (!summary.isEmpty()) {
            SrmVault.markSynced(c, summary.describe())
            Reminders.scheduleAll(c)
        }
        return summary
    }

    private fun parseTimeMin(s: String): Int? {
        val m = Regex("^(\\d{1,2}):(\\d{2})(?:\\s*(am|pm))?$", RegexOption.IGNORE_CASE).find(s.trim()) ?: return null
        var h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        val ampm = m.groupValues[3].lowercase()
        if (ampm == "pm" && h < 12) h += 12
        if (ampm == "am" && h == 12) h = 0
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }
}

// ---------- SRM Connect Native UI + Headless Auto-Sync ----------

fun MainActivity.srmConnectView(root: LinearLayout) {
    val p = Theme.palette(this)
    root.addView(button("← Back to Settings", false) { srmConnectOpen = false; render() }, lp())
    header(root, "SRM Connect", "Native sync for SRM Kattankulathur")

    // Connection Status Overview (separate statuses per spec)
    val connected = SrmVault.hasSessionOrCreds(this)
    val lastSync = SrmVault.lastSyncLabel(this)
    val lastSummary = SrmVault.lastSummary(this)
    val coursesCount = Courses.all(this).size
    val holidaysCount = DayOrder.ranges(this).size

    val statusCard = card(root, "Connection Status")
    fun statusItem(title: String, value: String, ok: Boolean) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        r.addView(label(title, 13.5f, p.text, true), LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(label(value, 12.5f, if (ok) p.good else p.muted, ok))
        statusCard.addView(r)
    }
    statusItem("SRM Academia", if (connected) "Connected ($lastSync)" else "Not connected", connected)
    statusItem("Academic Calendar", if (holidaysCount > 0) "$holidaysCount range(s) synced" else "Manual / Not synced", holidaysCount > 0)
    statusItem("Imported Records", "$coursesCount course(s) in database", coursesCount > 0)
    statusItem("Announcements", "Share-to-Cadence & DateScan ready", true)
    if (lastSummary.isNotEmpty()) {
        statusCard.addView(label("Last sync: $lastSummary", 12f, p.muted).apply { setPadding(0, dp(6), 0, 0) })
    }

    // 1. Direct NetID Sign-In (Headless sync, no raw portal shown unless CAPTCHA/OTP required)
    val loginCard = card(
        root,
        "Academia NetID Sign-In",
        "Syncs Attendance, Internal Marks, Timetable & Day Order directly into Cadence. Credentials stay encrypted on-device."
    )
    val netIdField = edit("SRM NetID or @srmist.edu.in email").apply {
        val saved = SrmVault.getNetId(this@srmConnectView)
        if (saved.isNotEmpty()) setText(saved)
    }
    val passField = edit("Password", password = true).apply {
        val saved = SrmVault.getPassword(this@srmConnectView)
        if (saved.isNotEmpty()) setText(saved)
    }
    loginCard.addView(netIdField, lp(4))
    loginCard.addView(passField, lp(8))

    val syncStatusTv = label("", 13f, p.accent, true).apply {
        visibility = View.GONE
        setPadding(0, dp(10), 0, dp(4))
    }
    val syncProg = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        isIndeterminate = true
        visibility = View.GONE
    }
    loginCard.addView(syncStatusTv)
    loginCard.addView(syncProg, lp(4))

    loginCard.addView(button(if (connected) "Sync Now" else "Sign in & Sync", true) {
        val id = netIdField.text.toString().trim()
        val pw = passField.text.toString()
        if (id.isEmpty() || pw.isEmpty()) {
            toast("Enter your SRM NetID and password")
        } else {
            SrmVault.saveCredentials(ctx, id, pw)
            startHeadlessSrmSync(id, pw, syncStatusTv, syncProg)
        }
    }, lp(10))

    if (connected) {
        loginCard.addView(button("Disconnect & Wipe Credentials", false) {
            confirm("Wipe stored NetID, password, and session cookies?", "Wipe") {
                SrmVault.wipe(ctx)
                toast("Credentials and session wiped")
                render()
            }
        }, lp(8))
    }

    // 2. Fallback Offline Importer (PDF / CSV / Excel / Screenshot)
    val impCard = card(
        root,
        "Offline & File Importer",
        "Import CSV/text tables directly or attach a PDF, Excel, or timetable screenshot."
    )
    val impRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    impRow.addView(button("Pick File", true) { pickFile(5) }, half())
    impRow.addView(button("Paste CSV / Table", false) {
        input(
            "Paste CSV or Academia table",
            "Course,Credits,Attended,Total,Slot\nSignals,4,28,32,A",
            multiline = true
        ) { text ->
            val res = SrmParser.importCsvOrText(ctx, text)
            toast(res.describe())
            render()
        }
    }, half())
    impCard.addView(impRow)

    // 3. Announcements & ICS Companion
    val gwCard = card(
        root,
        "Announcements & Calendar Feed",
        "Scan email/Classroom announcements for exam dates or pull a read-only .ics calendar."
    )
    gwCard.addView(button("Scan announcement text for exam dates", false) {
        input("Paste announcement / email", "Paste here", multiline = true) { showDates(it) }
    })
    val icsField = edit("Optional read-only .ics calendar URL").apply {
        val saved = SrmVault.getIcsUrl(this@srmConnectView)
        if (saved.isNotEmpty()) setText(saved)
    }
    gwCard.addView(icsField, lp(8))
    gwCard.addView(button("Fetch ICS deadlines", false) {
        val u = icsField.text.toString().trim()
        if (!u.startsWith("http")) {
            toast("Enter a valid https:// .ics URL")
        } else {
            SrmVault.saveIcsUrl(ctx, u)
            fetchIcsDeadlines(u)
        }
    }, lp(8))
}

private const val EXTRACT_TABLES_JS = """(function(){
 function docs(){var a=[document];var f=document.querySelectorAll('iframe');for(var i=0;i<f.length;i++){try{if(f[i].contentDocument)a.push(f[i].contentDocument);}catch(e){}}return a;}
 var out={url:location.href,text:'',tables:[],links:[],needsChallenge:false};
 docs().forEach(function(d){
  var b=d.body?d.body.innerText:'';
  out.text+=b+'\n';
  if(d.querySelector('img[src*="captcha"],#captcha,input[name*="captcha"],input[name*="otp"]')||/enter captcha|verification code|one time password/i.test(b)){out.needsChallenge=true;}
  var as=d.querySelectorAll('a[href]');
  for(var i=0;i<as.length;i++){var h=as[i].getAttribute('href')||'';if(h.includes('Page:'))out.links.push(h);}
  var ts=d.querySelectorAll('table');
  for(var t=0;t<ts.length;t++){
   var tb=ts[t];var rows=tb.querySelectorAll('tr');var rr=[];
   for(var r=0;r<rows.length;r++){
    if(rows[r].closest('table')!==tb)continue;
    var cells=rows[r].children;var cc=[];
    for(var c=0;c<cells.length;c++){cc.push((cells[c].innerText||'').trim());}
    if(cc.length)rr.push(cc);
   }
   if(rr.length)out.tables.push(rr);
  }
 });
 out.text=out.text.slice(0,200000);
 return JSON.stringify(out);
})()"""

private const val FILL_LOGIN_JS = """(function(u,p){
 function docs(){var a=[document];var f=document.querySelectorAll('iframe');for(var i=0;i<f.length;i++){try{if(f[i].contentDocument)a.push(f[i].contentDocument);}catch(e){}}return a;}
 var res='';
 docs().forEach(function(d){
  try{
   if(!d.location.hostname.endsWith('srmist.edu.in')&&!d.location.hostname.endsWith('zoho.in')&&!d.location.hostname.endsWith('zoho.com'))return;
   var pe=d.querySelector('input[type="password"]');
   var ue=d.querySelector('input[name="LOGIN_ID"],input[id="login_id"],input[type="email"],input[name="username"]');
   function setv(el,v){el.focus();try{var s=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;s.call(el,v);}catch(e){el.value=v;}
    el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}
   function go(){var b=d.querySelector('#nextbtn,button[type="submit"],input[type="submit"]');if(b)b.click();}
   if(pe&&pe.offsetParent!==null&&p){setv(pe,p);go();res='p';}
   else if(ue&&ue.offsetParent!==null&&!ue.value){setv(ue,u);go();res='u';}
  }catch(e){}
 });
 return res;
})"""

/**
 * Headless CampusWeb/GradeX-style background sync.
 * Runs in an off-screen 1x1 WebView and only surfaces a verification dialog if Zoho prompts for CAPTCHA/OTP.
 */
@SuppressLint("SetJavaScriptEnabled")
private fun MainActivity.startHeadlessSrmSync(
    netId: String,
    password: String,
    statusTv: android.widget.TextView,
    prog: ProgressBar
) {
    val handler = Handler(Looper.getMainLooper())
    statusTv.visibility = View.VISIBLE
    prog.visibility = View.VISIBLE
    statusTv.text = "Connecting to SRM Academia…"

    val rootDecor = window.decorView as ViewGroup
    val wv = WebView(this).apply {
        alpha = 0f
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
    }
    rootDecor.addView(wv, FrameLayout.LayoutParams(1, 1))
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

    var challengeDialog: AlertDialog? = null
    var signedIn = false
    var loginTries = 0
    var pageStep = 0
    var pagePollTries = 0
    var totalCourses = 0
    var totalPeriods = 0
    var totalMarks = 0
    var totalHolidays = 0

    val pagesToCrawl = mutableListOf(
        "https://academia.srmist.edu.in/#Page:My_Attendance",
        "https://academia.srmist.edu.in/#Page:My_Time_Table_2025_26",
        "https://academia.srmist.edu.in/#Page:My_Time_Table_2024_25",
        "https://academia.srmist.edu.in/#Page:Academic_Planner_2025_26"
    )

    fun cleanup() {
        handler.removeCallbacksAndMessages(null)
        challengeDialog?.dismiss()
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.destroy()
        prog.visibility = View.GONE
    }

    fun showChallengeIfNeeded() {
        if (challengeDialog != null) return
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.alpha = 1f
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(wv, LinearLayout.LayoutParams(-1, dp(420)))
        }
        challengeDialog = AlertDialog.Builder(ctx)
            .setTitle("Verification required")
            .setMessage("Complete CAPTCHA or OTP below. Sync will continue automatically.")
            .setView(box)
            .setNegativeButton("Cancel") { _, _ -> cleanup(); statusTv.text = "Sync cancelled." }
            .setCancelable(false)
            .show()
    }

    fun crawlNextPage() {
        if (pageStep >= pagesToCrawl.size) {
            cleanup()
            val msg = "Synced $totalCourses course(s), $totalMarks mark(s), $totalPeriods period(s), $totalHolidays holiday(s)"
            SrmVault.markSynced(ctx, msg)
            statusTv.text = msg
            toast(msg)
            render()
            return
        }
        val target = pagesToCrawl[pageStep]
        statusTv.text = when (pageStep) {
            0 -> "Syncing Attendance & Internal Marks…"
            1, 2 -> "Syncing Timetable & Slots…"
            else -> "Syncing Academic Calendar…"
        }
        pagePollTries = 0
        wv.loadUrl(target)

        val pollTable = object : Runnable {
            override fun run() {
                wv.evaluateJavascript(EXTRACT_TABLES_JS) { raw ->
                    val json = try { JSONTokener(raw).nextValue() as? String } catch (_: Exception) { null }
                    if (json != null) {
                        val obj = JSONObject(json)
                        val links = obj.optJSONArray("links")
                        if (links != null) {
                            for (i in 0 until links.length()) {
                                val h = links.getString(i)
                                val full = if (h.startsWith("http")) h else "https://academia.srmist.edu.in/$h"
                                if ((h.contains("Time_Table", true) || h.contains("Academic_Planner", true)) && full !in pagesToCrawl) {
                                    pagesToCrawl.add(full)
                                }
                            }
                        }
                        val sum = SrmParser.parseAndApplyTablesJson(ctx, json)
                        totalCourses += sum.coursesUpdated
                        totalPeriods += sum.periodsAdded
                        totalMarks += sum.marksUpdated
                        totalHolidays += sum.holidaysAdded
                        if (!sum.isEmpty() || pagePollTries >= 4) {
                            pageStep++
                            crawlNextPage()
                            return@evaluateJavascript
                        }
                    }
                    if (++pagePollTries < 5) handler.postDelayed(this, 1800)
                    else { pageStep++; crawlNextPage() }
                }
            }
        }
        handler.postDelayed(pollTable, 2600)
    }

    val loginPoll = object : Runnable {
        override fun run() {
            if (signedIn) return
            if (loginTries++ > 35) {
                cleanup()
                statusTv.text = "Sign-in timed out. Check your NetID/password or use CSV/File Importer."
                return
            }
            wv.evaluateJavascript(EXTRACT_TABLES_JS) { raw ->
                val json = try { JSONTokener(raw).nextValue() as? String } catch (_: Exception) { null }
                if (json != null) {
                    val obj = JSONObject(json)
                    val curUrl = obj.optString("url", "")
                    val txt = obj.optString("text", "")
                    if (obj.optBoolean("needsChallenge", false)) {
                        statusTv.text = "Waiting for CAPTCHA / OTP…"
                        showChallengeIfNeeded()
                    } else if (curUrl.contains("academia.srmist.edu.in") && !curUrl.contains("accounts.zoho") &&
                        (txt.contains("Day Order", true) || txt.contains("Attendance", true) || obj.optJSONArray("links")?.length() ?: 0 > 2)
                    ) {
                        signedIn = true
                        challengeDialog?.dismiss()
                        challengeDialog = null
                        (wv.parent as? ViewGroup)?.removeView(wv)
                        wv.alpha = 0f
                        rootDecor.addView(wv, FrameLayout.LayoutParams(1, 1))
                        CookieManager.getInstance().getCookie("https://academia.srmist.edu.in")?.let {
                            if (it.isNotBlank()) SrmVault.saveCookies(ctx, it)
                        }
                        SrmParser.parseAndApplyTablesJson(ctx, json)
                        crawlNextPage()
                        return@evaluateJavascript
                    } else {
                        statusTv.text = "Signing in to SRM Academia…"
                        wv.evaluateJavascript("($FILL_LOGIN_JS)(${JSONObject.quote(netId)},${JSONObject.quote(password)})", null)
                    }
                }
                handler.postDelayed(this, 1100)
            }
        }
    }

    wv.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val host = r.url.host ?: return true
            return !(host.endsWith("srmist.edu.in") || host.endsWith("zoho.in") || host.endsWith("zoho.com"))
        }
    }

    wv.loadUrl("https://academia.srmist.edu.in/")
    handler.postDelayed(loginPoll, 1500)
}

private fun MainActivity.fetchIcsDeadlines(urlStr: String) {
    toast("Fetching calendar feed…")
    thread {
        try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
            }
            val text = BufferedReader(InputStreamReader(conn.inputStream)).readText()
            conn.disconnect()
            val hits = mutableListOf<Triple<String, Long, String>>()
            val events = text.split("BEGIN:VEVENT").drop(1)
            val today = Clock.dayNumber()
            val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
            for (ev in events) {
                val sum = Regex("SUMMARY(?:;[^:]*)?:(.+)").find(ev)?.groupValues?.get(1)?.trim() ?: continue
                val dt = Regex("DTSTART(?:;[^:]*)?:(\\d{8})").find(ev)?.groupValues?.get(1) ?: continue
                val date = fmt.parse(dt) ?: continue
                val cal = Calendar.getInstance().apply { time = date; set(Calendar.HOUR_OF_DAY, 12) }
                val day = Clock.dayNumber(cal.timeInMillis)
                if (day >= today) {
                    val matchedCourse = Courses.all(ctx).firstOrNull { sum.contains(it.name, ignoreCase = true) }?.name ?: ""
                    hits.add(Triple(sum.take(70), day, matchedCourse))
                }
            }
            runOnUiThread {
                if (hits.isEmpty()) toast("No upcoming events found in ICS feed")
                else {
                    var added = 0
                    val existing = Tests.list(ctx)
                    hits.forEach { (title, day, course) ->
                        if (existing.none { it.day == day && it.name == title }) {
                            Tests.add(ctx, title, day, course)
                            added++
                        }
                    }
                    Reminders.scheduleAll(ctx)
                    toast("Added $added upcoming deadline(s)")
                    render()
                }
            }
        } catch (_: Exception) {
            runOnUiThread { toast("Could not fetch ICS feed") }
        }
    }
}
