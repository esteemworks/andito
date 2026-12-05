package io.github.esteemworks.andito

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Makes this app the home screen without touching the one that came with the TV.
 *
 * On this TV the system's home screen always wins the Home button: it is a system app with a
 * higher rank, and Android does not even ask who holds the Home role. The usual answer is to
 * disable it over adb. Then there is no way back from inside the app, and a fault here could
 * leave the TV without a home screen. So this service does it the gentle way: when the system's
 * home screen comes to the front (Home button, after a restart, or when an app closes), it puts
 * this one in front of it. Switch "Use as home screen" off and the TV behaves as before, at once.
 *
 * It takes no keys. It used to take the Home button itself, and for that every key press of the
 * remote passed through it before reaching the app in front. On a slower TV (a Grundig,
 * 17.11.2026) the release of OK then came so late that the TV's own home screen took a click for
 * a long press and opened the menu of the app; a process of its own for the service did not help
 * (0.15.2). Now Home shows the system's home screen for a moment before this one covers it.
 *
 * It runs in a process of its own (":keys"), kept from that attempt: it is small and wakes for
 * window changes only. What the home screen has to tell it goes through [KeyState].
 *
 * It reads no window content. It is switched on once over adb:
 * settings put secure enabled_accessibility_services io.github.esteemworks.andito/io.github.esteemworks.andito.HomeKeyService
 * settings put secure accessibility_enabled 1
 */
class HomeKeyService : AccessibilityService() {

    companion object {
        /** Sent by the home screen when "Use as home screen" is switched off: the service switches itself off. */
        const val OFF = "io.github.esteemworks.andito.HOME_OFF"
    }

    private val off = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.i(TAG, "use as home screen switched off, the home key service switches itself off")
            disableSelf()
        }
    }

    private var systemHome: ComponentName? = null

    /**
     * The class names the system's home screen shows up with: its own name, and where it is an
     * alias, the activity behind it. The window reports the activity, not the alias.
     */
    private val homeClasses: Set<String>
        get() {
            val home = systemHome ?: return emptySet()
            val target = try {
                packageManager.getActivityInfo(home, 0).targetActivity
            } catch (e: Exception) {
                null
            }
            return setOfNotNull(home.className, target)
        }

    /**
     * When this service last saw a wanted visit to the system's home screen end, on the uptime clock.
     * Kept on disk as well: held only in memory, a new process of the service (after an update, or
     * when Android had stopped it) took a visit long over for one still going on, and Home led once
     * to the system's home screen, until an app was opened (seen on a Grundig, 01.12.2026).
     */
    private var visitEnded = 0L

    /** True while the user looks at the system's home screen on purpose, from the settings. */
    private fun visiting() = KeyState.visitSince(this) > visitEnded

    private fun endVisit() {
        if (!visiting()) return
        visitEnded = SystemClock.elapsedRealtime()
        KeyState.visitEnded(this, visitEnded)
    }

    /** True once this home screen has been on the screen since the TV started. */
    private fun shown() = KeyState.shownThisBoot(this)

    @android.annotation.SuppressLint("InlinedApi")
    override fun onServiceConnected() {
        // "Use as home screen" and this service go together: with the setting off, the service has
        // no business taking keys, so it switches itself off again.
        if (!Prefs(this, fresh = true).useAsHome) {
            Log.i(TAG, "home key service switched on while use as home screen is off, switching off again")
            disableSelf()
            return
        }
        // Not exported from Android 13 on; earlier versions ignore the flag, as they ignored it before.
        registerReceiver(off, IntentFilter(OFF), RECEIVER_NOT_EXPORTED)
        systemHome = Data.systemHome(this)
        visitEnded = KeyState.visitEndedThisBoot(this)
        lastFront = KeyState.lastFrontThisBoot(this)
        Log.i(TAG, "home key service connected, system home is $systemHome, shown since the start: ${shown()}, up ${SystemClock.elapsedRealtime() / 1000} s")
        // Switched on by the user, just now, from the setup of this app: back to it.
        if (KeyState.setupPending(this)) goHome()
        // After a restart the TV's own home screen can be up before this service listens: its
        // window came unseen, and nothing else would bring this screen to the front (seen on
        // 16.11.2026, the second restart; the first one happened to come in the right order).
        // So for the first minutes after a restart the service brings this screen to the front by
        // itself, every five seconds, until it has been on the screen once. Three tries were too few:
        // on the third restart of that day the TV's home screen came up after the last of them.
        //
        // It used to ask first what was in front, and acted only on the TV's home screen. In this
        // process of its own the answer is always empty (17.11.2026, five restarts on the TCL), so it
        // goes by what it has seen instead: right after a restart nothing but the home screen is in
        // front, until the user opens an app. Once an app was opened, the service leaves it alone.
        later.post(look)
        // After an update of this app Android takes this home screen away and shows its own, before
        // this service is back to see it. Nothing new comes to the front after that, so nothing led
        // Home back here until an app was opened (seen on a Grundig, 05.12.2026). So if this home
        // screen was the last thing in front when the service went, it comes back now, and once more
        // a little later should the TV's own home screen have come up after it.
        if (lastFront == packageName && shown() && active() && !visiting()) {
            Log.i(TAG, "connected again with this home screen last in front, bringing it back")
            goHome()
            later.postDelayed({ if (!backInFront && !appOpened && active() && !visiting()) goHome() }, 3_000)
        }
    }

    /** The last app this service saw in front: this home screen, the system's, or one the user can open. Kept on disk too. */
    private var lastFront: String? = null

    /** True once this home screen was seen in front since the service connected. */
    private var backInFront = false

    private val canOpen = HashMap<String, Boolean>()

    private fun sawInFront(pkg: String) {
        if (pkg == packageName) backInFront = true
        if (pkg == lastFront) return
        lastFront = pkg
        KeyState.inFront(this, pkg)
    }

    private val later = Handler(Looper.getMainLooper())

    /** True once an app the user can open came to the front since this service started. */
    private var appOpened = false

    private val look = object : Runnable {
        override fun run() {
            if (shown() || appOpened || SystemClock.elapsedRealtime() > 180_000) return
            if (active() && !visiting()) {
                Log.i(TAG, "after the restart, up ${SystemClock.elapsedRealtime() / 1000} s: not on the screen yet, coming to the front")
                goHome()
            }
            later.postDelayed(this, 5_000)
        }
    }

    /** An app with an icon among the apps, not a panel of the system or a popup of the TV maker. */
    private fun openable(pkg: String) =
        packageManager.getLeanbackLaunchIntentForPackage(pkg) != null || packageManager.getLaunchIntentForPackage(pkg) != null

    override fun onDestroy() {
        later.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(off)
        } catch (e: IllegalArgumentException) {
            // Never registered: the service switched itself off right at the start.
        }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val home = systemHome ?: return
        val pkg = event.packageName?.toString() ?: return
        // A wanted visit to the system's home screen ends when something else comes to the front.
        val opens = pkg != packageName && pkg != home.packageName && canOpen.getOrPut(pkg) { openable(pkg) }
        if (pkg != home.packageName && pkg != packageName && pkg != "com.android.systemui") {
            endVisit()
            if (opens) appOpened = true
        }
        // Panels, dialogs and the installer's question are not counted: what lies under them stays.
        if (pkg == packageName || pkg == home.packageName || opens) sawInFront(pkg)
        // Only the home screen itself, not a panel or dialog of the same app.
        if (pkg != home.packageName || event.className?.toString() !in homeClasses) return
        if (visiting() || !active()) return
        goHome()
    }

    override fun onInterrupt() = Unit

    /** Not while switched off, and not after two starts of the home screen that did not finish. */
    private fun active() = Prefs(this, fresh = true).let { prefs -> prefs.useAsHome && prefs.unfinishedStarts < 2 && !prefs.inCrashLoop }

    private fun goHome() {
        try {
            startActivity(
                Intent(this, HomeActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        } catch (e: Exception) {
            Log.w(TAG, "could not bring the home screen to the front", e)
        }
    }
}

/**
 * What the home screen tells the Home key service, across the two processes: whether a wanted
 * visit to the system's home screen is going on, and whether this home screen has been on the
 * screen since the TV started. Only the home screen writes it, so neither process can write over
 * what the other one wrote. The end of a visit is the one thing the service writes, into a file
 * of its own that the home screen never touches.
 *
 * No wall clock: right after a restart the TV's clock can be far off until it has the time from
 * the network, and "shown after the start" judged by it said yes when the answer was no (seen on
 * the TCL, 17.11.2026). Times are on the uptime clock, tied to Android's count of starts.
 */
object KeyState {
    @Suppress("DEPRECATION")
    private fun store(context: Context) = context.getSharedPreferences("keys", Context.MODE_MULTI_PROCESS)

    private fun boot(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** The user opens the system's home screen on purpose. Written at once: the service asks right after. */
    fun visit(context: Context) {
        store(context).edit().putInt("boot", boot(context)).putLong("visitSince", SystemClock.elapsedRealtime()).commit()
    }

    /** This home screen is on the screen: a visit is over, and since this start it has come up. */
    fun shown(context: Context) {
        store(context).edit().putInt("boot", boot(context)).putLong("visitSince", 0L).putLong("setupSince", 0L).putBoolean("shown", true).apply()
    }

    /** The user goes to the TV's accessibility settings to switch the service on. Once on, it brings them back. */
    fun setup(context: Context) {
        store(context).edit().putInt("boot", boot(context)).putLong("setupSince", SystemClock.elapsedRealtime()).commit()
    }

    /** True for ten minutes after [setup], until this home screen is on the screen again. */
    fun setupPending(context: Context): Boolean {
        if (!thisBoot(context)) return false
        val since = store(context).getLong("setupSince", 0L)
        return since > 0L && SystemClock.elapsedRealtime() - since < 600_000
    }

    private fun thisBoot(context: Context) = store(context).let { it.getInt("boot", -2) == boot(context) }

    /** When the current wanted visit began, on the uptime clock; 0 for none. */
    fun visitSince(context: Context) = if (thisBoot(context)) store(context).getLong("visitSince", 0L) else 0L

    fun shownThisBoot(context: Context) = thisBoot(context) && store(context).getBoolean("shown", false)

    /** Written by the Home key service alone, in its own process. */
    private fun serviceStore(context: Context) = context.getSharedPreferences("keys-service", Context.MODE_PRIVATE)

    /** The Home key service saw the wanted visit end. Written at once: rare, and the process may go soon after. */
    fun visitEnded(context: Context, at: Long) {
        serviceStore(context).edit().putInt("boot", boot(context)).putLong("visitEnded", at).commit()
    }

    /** When the service last saw a visit end since the TV started, on the uptime clock; 0 for never. */
    fun visitEndedThisBoot(context: Context) = serviceStore(context).let { if (it.getInt("boot", -2) == boot(context)) it.getLong("visitEnded", 0L) else 0L }

    /** The Home key service saw [pkg] come to the front: this home screen, the system's, or an app. */
    fun inFront(context: Context, pkg: String) {
        serviceStore(context).edit().putInt("frontBoot", boot(context)).putString("front", pkg).apply()
    }

    /** What the service last saw in front since the TV started; null for nothing yet. */
    fun lastFrontThisBoot(context: Context): String? = serviceStore(context).let { if (it.getInt("frontBoot", -2) == boot(context)) it.getString("front", null) else null }
}
