package com.pureguard.app

import android.accessibilityservice.AccessibilityService
import android.content.pm.ApplicationInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Privacy: nothing is stored or sent anywhere. The service only receives events from the apps
 * it is told to watch (see onServiceConnected). WhatsApp, AI apps, banking etc. are never included.
 */
class GuardAccessibilityService : AccessibilityService() {

    private val yt = "com.google.android.youtube"
    private val browsers = setOf(
        "com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser",
        "com.microsoft.emmx", "com.brave.browser", "com.opera.browser",
        "com.duckduckgo.mobile.android", "com.kiwibrowser.browser"
    )
    private val knownGames = listOf(
        "com.pubg.imobile", "com.dts.freefireth", "com.dts.freefiremax", "com.activision.callofduty.shooter",
        "com.mojang.minecraftpe", "com.supercell.clashofclans", "com.supercell.clashroyale",
        "com.supercell.brawlstars", "com.kiloo.subwaysurf", "com.king.candycrushsaga",
        "com.miniclip.eightballpool", "com.roblox.client", "com.garena.game.codm"
    )
    private val games = HashSet<String>()
    private var lastRun = 0L
    private var strikes = 0
    private var lastStrike = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        games.clear(); games.addAll(knownGames)
        try {
            for (ai in packageManager.getInstalledApplications(0)) if (isGame(ai)) games.add(ai.packageName)
        } catch (_: Exception) {}
        val watch = LinkedHashSet<String>()
        watch.add(yt); watch.add("com.instagram.android"); watch.add("com.reddit.frontpage")
        watch.addAll(browsers); watch.add("com.android.settings")
        watch.add("com.google.android.packageinstaller"); watch.add("com.android.packageinstaller")
        watch.add("com.samsung.android.packageinstaller")
        watch.addAll(Detox.allPackages()); watch.addAll(games)
        val info = serviceInfo ?: return
        info.packageNames = watch.toTypedArray()
        serviceInfo = info
    }

    @Suppress("DEPRECATION")
    private fun isGame(ai: ApplicationInfo) =
        ai.packageName != packageName &&
            (ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0)

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        val pkg = e?.packageName?.toString() ?: return
        if (pkg == packageName) return
        val now = System.currentTimeMillis()
        if (now - lastRun < 400) return
        lastRun = now

        val focus = Detox.isActive(this)
        val sleeping = Sleep.inWindow(this)

        if (pkg in games && ((focus && Detox.gamesEnabled(this)) || sleeping)) {
            block(true, if (sleeping) "Sleep time 🌙 Phone down." else "Focus mode is on. Back to studying 📚"); return
        }
        if (sleeping && (pkg == yt || pkg in Detox.allPackages())) {
            block(true, "Sleep time 🌙 Tomorrow-you will thank you."); return
        }
        if (focus && pkg in Detox.packages(this)) {
            block(true, "Focus mode is on. Back to studying 📚"); return
        }

        val isSettings = pkg == "com.android.settings" || pkg.contains("packageinstaller")
        val relevant = pkg == yt || pkg == "com.instagram.android" || pkg == "com.reddit.frontpage" ||
            pkg in browsers || (isSettings && isStrict())
        if (!relevant) return

        val root = rootInActiveWindow ?: return
        val hit = when {
            pkg == yt -> youtubeBad(root)
            pkg == "com.instagram.android" -> anyNode(root) { id(it).contains("clips_viewer") }
            pkg == "com.reddit.frontpage" -> anyNode(root) { Blocklist.isBlockedText(text(it)) }
            pkg in browsers -> browserBad(root)
            else -> anyNode(root, 800) { text(it).contains("PureGuard", ignoreCase = true) }
        }
        if (hit) block(isSettings, null)
    }

    private fun youtubeBad(root: AccessibilityNodeInfo): Boolean {
        val shorts = listOf("reel_player_page_container", "reel_recycler").any { id ->
            root.findAccessibilityNodeInfosByViewId("com.google.android.youtube:id/$id").any { it.isVisibleToUser }
        }
        if (shorts) return true
        return anyNode(root) { id(it).endsWith("search_edit_text") && Blocklist.isBlockedText(text(it)) }
    }

    private fun browserBad(root: AccessibilityNodeInfo): Boolean = anyNode(root) { n ->
        val t = text(n); val i = id(n)
        when {
            t.isBlank() -> false
            i.endsWith("url_bar") || i.contains("location_bar") || i.contains("url_bar_title") -> Blocklist.isBlockedUrl(t)
            t.length < 120 -> Blocklist.isBlockedText(t)
            else -> false
        }
    }

    private fun block(home: Boolean, msg: String?) {
        Prefs.incBlocked(this)
        val now = System.currentTimeMillis()
        strikes = if (now - lastStrike < 4000) strikes + 1 else 1
        lastStrike = now
        if (msg != null) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        if (home || strikes >= 3) { performGlobalAction(GLOBAL_ACTION_HOME); strikes = 0 }
        else performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun isStrict() = Prefs.sp(this).getBoolean("strict", false)
    private fun id(n: AccessibilityNodeInfo) = n.viewIdResourceName ?: ""
    private fun text(n: AccessibilityNodeInfo) = (n.text?.toString() ?: "") + " " + (n.contentDescription?.toString() ?: "")

    private fun anyNode(root: AccessibilityNodeInfo, limit: Int = 500, pred: (AccessibilityNodeInfo) -> Boolean): Boolean {
        var count = 0
        fun walk(n: AccessibilityNodeInfo?): Boolean {
            if (n == null || count++ > limit) return false
            if (pred(n)) return true
            for (i in 0 until n.childCount) if (walk(n.getChild(i))) return true
            return false
        }
        return walk(root)
    }

    override fun onInterrupt() {}
}
