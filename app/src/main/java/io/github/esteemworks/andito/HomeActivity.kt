package io.github.esteemworks.andito

import io.github.esteemworks.tv.ReadingPane
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.session.MediaController
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * The home screen. It can hold the TV's Home role: the Home button and a restart then land here.
 * Two things keep that safe. With "Use as home screen" off it steps aside and opens the home
 * screen that came with the TV. And if it failed to come up twice in a row, it steps aside once
 * by itself, so a fault in this app never locks the TV.
 */
class HomeActivity : Activity() {

    private companion object {
        /** The Kit's update point, 14 across. */
        const val UPDATE_DOT = 14
        const val FAVORITES = "#favorites"
        const val CONTINUE = "#continue"

        /** What a start from the workbench may carry to set, see [freshFromWorkbench]. */
        val WORKBENCH = listOf("clock", "mode", "motion", "wallpaper", "world", "sheet")
    }

    private class ChannelRow(val title: String, val programs: List<Program>, val pkg: String, val name: String, val key: String)
    private class MenuItem(val label: String, val value: String? = null, val checked: Boolean = false, val symbol: Int? = null, val action: () -> Unit)

    private val io = Executors.newFixedThreadPool(3)
    private val ui = Handler(Looper.getMainLooper())
    // Written while loading, away from the screen, and read on it.
    private val labels = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val banners = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private val covers = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val posters = HashMap<Tile, String>()
    private val covered = HashSet<Tile>()
    private val overlays = ArrayList<View>()
    private val openers = ArrayList<View?>()

    private lateinit var prefs: Prefs
    private lateinit var root: HomeRoot
    private lateinit var home: FrameLayout
    private lateinit var backdrop: SceneView
    private lateinit var blurred: Bitmap
    private lateinit var bar: GlassPanel
    private lateinit var shelf: GlassPanel
    private lateinit var rows: Rows
    private lateinit var edges: Edges
    private var picture: Bitmap? = null
    private var sheet: GlassPanel? = null
    private var sheetShade: View? = null
    private var sheetPage: String? = null
    private var flipped: String? = null
    private var resumedAt = 0L
    private var jumpedAt = 0L
    private var chosenRow: View? = null
    private var appsView: View? = null
    private var apps: List<AppEntry> = emptyList()
    private var favorites: List<String> = emptyList()
    private var shownLook = ""
    private var asHome = false
    private var steppedAside = false
    private var loadedAt = 0L
    private var screenW = 1920
    private var screenH = 1080

    // ----- life -----

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        CrashGuard.arm(this)
        asHome = intent?.hasCategory(Intent.CATEGORY_HOME) == true
        if (asHome && mustStepAside()) {
            steppedAside = true
            openSystemHome()
            finish()
            return
        }
        watchPackages()
        // The backdrop covers everything, a window background below it would only cost drawing time.
        window.setBackgroundDrawable(null)
        val size = Point()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealSize(size)
        screenW = size.x
        screenH = size.y
        S.k = size.x / 1920f
        Motion.read(this)
        nowPlaying = NowPlaying(this) { showPlaying(it) }
        // The shelf is up for as long as one is in it. Leaving it for the bar, the inputs or the
        // settings, lets it down again, like Back does (16.11.2026). One listener for the
        // window: the screen is built anew now and then, the window stays.
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, now ->
            // Not while the rows are being built anew: taking them away sends the focus to the bar
            // for a moment, and that is nobody leaving the shelf.
            if (now != null && raised && !refilling && ::bar.isInitialized && (now.isInside(bar) || nowChip?.let(now::isInside) == true)) setRaised(false)
            syncBar()
            syncNowKeys()
        }
        // For looking at a clock from the workbench: am start ... --es clock stacked, wide or small
        val workbench = freshFromWorkbench()
        if (workbench) {
            intent?.getStringExtra("clock")?.let { prefs.clock = it }
            intent?.getStringExtra("mode")?.let { prefs.mode = it }
            intent?.getStringExtra("motion")?.let { prefs.motion = it == "on" }
            intent?.getStringExtra("wallpaper")?.let { prefs.wallpaper = it }
            intent?.getStringExtra("world")?.let { prefs.world = it }
        }
        build()
        if (workbench) intent?.getStringExtra("sheet")?.let(::sheets)
        load()
        // Every 6 hours, if switched on: Andito updates itself while the TV rests (UpdateJob). With the manager
        // or in a .dev build it only looks, and About shows what it found.
        UpdateJob.settle(this)
        UpdateJob.schedule(this)
        getSharedPreferences("home", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(updateFound)
        watchRest()
        if (!UpdateJob.mine(this, prefs) && Updates.due(prefs)) io.execute { Updates.check(this, prefs) }
        // Asked for by the family's app manager: About, at once.
        if (intent?.action == Updates.ACTION_APP) ui.post { if (!isDestroyed) openSettings("about", null) }
        // The rows of other apps need READ_TV_LISTINGS. On a TV set up without adb the app asks for it
        // itself, once, after the screen stands. Declined, it can be asked again from Settings, About.
        // Then, once, whether this app shall be the home screen: that needs its accessibility service,
        // which only the user can switch on. With the rows' question pending, this one follows it.
        if (!listingsAllowed() && !prefs.listingsAsked) ui.postDelayed({
            if (!isDestroyed && !listingsAllowed()) askListings() else askHome()
        }, 1_500)
        else ui.postDelayed({ if (!isDestroyed) askHome() }, 1_500)
    }

    /** True when the accessibility service that takes the Home button is switched on. */
    private fun serviceOn() =
        Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.contains("$packageName/") == true

    /** Given over adb only (pm grant ... WRITE_SECURE_SETTINGS): then the switch needs no trip to the settings. */
    private fun maySwitchService() = checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    private val serviceName get() = "$packageName/${HomeKeyService::class.java.name}"

    /** Asks once, at the first start, whether this app shall be the home screen. */
    private fun askHome() {
        if (prefs.homeAsked || serviceOn() || overlays.isNotEmpty()) return
        val anchor = barItems.lastOrNull()?.view ?: return
        prefs.homeAsked = true
        openMenu(anchor, listOf(
            MenuItem(getString(R.string.home_ask_set_up), symbol = R.drawable.ic_home) { turnHomeOn() },
            MenuItem(getString(R.string.not_now)) { prefs.useAsHome = false },
        ), width = 560, title = getString(R.string.home_ask_title))
    }

    /**
     * "Use as home screen" on: the setting, and the accessibility service with it. Only the user may
     * switch that on, in the TV's settings; the service brings this screen back once it is on.
     */
    private fun turnHomeOn() {
        prefs.useAsHome = true
        if (!serviceOn() && maySwitchService()) {
            val others = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.filter { it.isNotBlank() && !it.startsWith("$packageName/") }.orEmpty()
            Settings.Secure.putString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (others + serviceName).joinToString(":"))
            Settings.Secure.putInt(contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }
        if (serviceOn()) {
            Toast.makeText(this, R.string.home_now_on, Toast.LENGTH_LONG).show()
            if (sheetPage == null && sheet != null) fillSheet(null, "useAsHome")
            return
        }
        KeyState.setup(this)
        val page = accessibilityPage()
        if (page != null) {
            Toast.makeText(this, R.string.home_switch_on_here, Toast.LENGTH_LONG).show()
            open(page)
            return
        }
        setupSteps()
    }

    /**
     * No way straight to the accessibility page: the steps stand in a menu until the user has read
     * them, and its first entry opens the TV's settings. A toast was gone before it was read.
     */
    private fun setupSteps() {
        val anchor = barItems.lastOrNull()?.view ?: return
        val settings = reachable(Intent(Settings.ACTION_SETTINGS))
        openMenu(anchor, listOfNotNull(
            settings?.let { MenuItem(getString(R.string.setup_open_settings), symbol = R.drawable.ic_gear) { open(it) } },
            // Android TV calls it Device Preferences, Google TV calls it System.
            MenuItem(getString(R.string.setup_step_device), symbol = R.drawable.ic_chevron_right) {},
            MenuItem(getString(R.string.setup_step_accessibility), symbol = R.drawable.ic_chevron_right) {},
            MenuItem(getString(R.string.setup_step_andito), symbol = R.drawable.ic_check) {},
        ), width = 640, title = getString(R.string.setup_title))
    }

    /**
     * May this app open that screen: shown to others, and no right asked for that this app lacks.
     * Neither an "oemlink" screen, which only passes the request on to the TV maker's own page, nor
     * a stub of Android TV, which only says the TV cannot do it. On the TCL the accessibility
     * intent is answered by exactly these two (18.11.2026); on a Grundig it ended in "no app can
     * perform this action".
     */
    private fun mayOpen(info: android.content.pm.ActivityInfo) =
        info.exported && info.enabled && info.packageName != "android" && !info.name.contains(".oemlink.") &&
            !info.packageName.contains("stubs", ignoreCase = true) && !info.name.contains("Stub") &&
            (info.permission == null || checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)

    /**
     * The intent pointed at the first screen that answers it and that this app may open. Without
     * that, Android shows its picker, and when it may open none of them the picker says "no app can
     * perform this action" (a Grundig, 18.11.2026).
     */
    private fun reachable(intent: Intent): Intent? =
        packageManager.queryIntentActivities(intent, 0).map { it.activityInfo }.firstOrNull(::mayOpen)
            ?.let { Intent(intent).setClassName(it.packageName, it.name) }

    /**
     * The TV's accessibility page. Asked for by its intent first; where that leads nowhere, the
     * page is looked for among the screens of the TV's settings app itself.
     */
    private fun accessibilityPage(): Intent? {
        val asked = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        Log.i(TAG, "accessibility intent answered by: " + packageManager.queryIntentActivities(asked, 0).joinToString {
            "${it.activityInfo.packageName}/${it.activityInfo.name} exported ${it.activityInfo.exported} permission ${it.activityInfo.permission}"
        })
        reachable(asked)?.let { return it }
        val apps = (packageManager.queryIntentActivities(Intent(Settings.ACTION_SETTINGS), 0).map { it.activityInfo.packageName } + "com.android.tv.settings")
            .filter { it != "android" }.distinct()
        for (pkg in apps) {
            val screens = try {
                packageManager.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            } catch (e: Exception) {
                continue
            }
            val page = screens.firstOrNull { mayOpen(it) && (it.name.endsWith(".AccessibilityActivity") || it.name.endsWith(".AccessibilitySettingsActivity")) } ?: continue
            Log.i(TAG, "accessibility page found in the TV's settings: ${page.name}")
            return Intent().setClassName(pkg, page.name)
        }
        Log.w(TAG, "no accessibility page found on this TV")
        return null
    }

    /** "Use as home screen" off: the service switches itself off, and the TV is as it was. */
    private fun turnHomeOff() {
        prefs.useAsHome = false
        if (maySwitchService()) {
            val rest = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.filter { it.isNotBlank() && !it.startsWith("$packageName/") }.orEmpty()
            Settings.Secure.putString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, rest.joinToString(":"))
        }
        sendBroadcast(Intent(HomeKeyService.OFF).setPackage(packageName))
        Toast.makeText(this, R.string.home_now_off, Toast.LENGTH_LONG).show()
    }

    private fun listingsAllowed() = checkSelfPermission(LISTINGS) == PackageManager.PERMISSION_GRANTED

    /**
     * Asks the TV whether this app may read what other apps offer. Declined twice, Android no longer
     * shows the question; then the app's page in the TV's settings opens, where it can be allowed.
     */
    private fun askListings() {
        if (prefs.listingsAsked && !shouldShowRequestPermissionRationale(LISTINGS)) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            return
        }
        prefs.listingsAsked = true
        requestPermissions(arrayOf(LISTINGS), 8)
    }

    /**
     * True when this screen was just started from the workbench with settings to take. The system
     * keeps the intent that first made the screen and hands it in again each time it builds the
     * screen anew, after it ended the process to free memory for instance. Taken again then, a
     * picture set once for a screenshot came back days later over the one chosen since
     * (01.12.2026). A screen built anew stays in its task, a new start from the workbench gets a
     * new one, so the task and the boot say which of the two it is.
     */
    private fun freshFromWorkbench(): Boolean {
        val start = intent ?: return false
        if (WORKBENCH.none { start.hasExtra(it) }) return false
        val boot = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0)
        val mark = "$boot:$taskId"
        if (prefs.workbenchMark == mark) {
            Log.i(TAG, "built anew from an old workbench start, its settings are not taken again")
            return false
        }
        prefs.workbenchMark = mark
        return true
    }

    /** True when the Home button should lead to the TV's own home screen instead of this one. */
    private fun mustStepAside(): Boolean {
        if (!prefs.useAsHome) return true
        if (prefs.inCrashLoop) {
            Log.w(TAG, "crashed twice in a row, stepping aside for a while")
            return true
        }
        val unfinished = prefs.unfinishedStarts
        if (unfinished >= 2) {
            Log.w(TAG, "two starts did not finish, stepping aside once")
            prefs.unfinishedStarts = 0
            return true
        }
        prefs.unfinishedStarts = unfinished + 1
        ui.postDelayed({ prefs.unfinishedStarts = 0 }, 5000)
        return false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        asHome = intent.hasCategory(Intent.CATEGORY_HOME)
        if (intent.action == Updates.ACTION_APP) {
            endArrange()
            while (closeTop()) Unit
            openSettings("about", null)
            return
        }
        intent.getStringExtra("sheet")?.let(::sheets)
        // From the workbench, both without going back to the start of the screen, which is what
        // they are for: --es refill now builds the rows anew where one stands, as a change in
        // "Continue watching" does; --es turn light, dark or auto changes the light the way the
        // day does, prepared aside and faded in.
        if (intent.hasExtra("refill")) {
            shown = ""
            fillRows(lastContinuing, lastChannels)
            return
        }
        intent.getStringExtra("turn")?.let {
            prefs.mode = it
            rebuildSoon()
            return
        }
        if (intent.hasExtra("clock") || intent.hasExtra("mode") || intent.hasExtra("motion") || intent.hasExtra("wallpaper") || intent.hasExtra("world")) {
            intent.getStringExtra("world")?.let { prefs.world = it }
            intent.getStringExtra("wallpaper")?.let { prefs.wallpaper = it }
            intent.getStringExtra("motion")?.let { prefs.motion = it == "on" }
            intent.getStringExtra("clock")?.let { prefs.clock = it }
            intent.getStringExtra("mode")?.let { prefs.mode = it }
            rebuild(null, null)
        }
        if (asHome && !prefs.useAsHome) {
            openSystemHome()
            return
        }
        // Home pressed while this is on screen: back to the start of it, the first favorite, as
        // Back leads there. It went to the favorite last looked at, so from further along the row
        // Home seemed to do nothing (18.11.2026).
        endArrange()
        while (closeTop()) Unit
        rows.toTop()
        val first = (rows.getChildAt(0) as? Section)?.row?.getChildAt(0)
        if (first != null) first.requestFocus() else focusHome()
        setRaised(false)
    }

    override fun onResume() {
        super.onResume()
        if (steppedAside) return
        KeyState.shown(this)
        resumedAt = SystemClock.elapsedRealtime()
        Motion.read(this)
        if (dueLook() != shownLook && overlays.isEmpty()) {
            // Coming back from somewhere else, the screen was not seen meanwhile: it comes back
            // in the light that is due, at once, and nothing of the change is seen. That holds
            // while the picture is kept and only has to be read; drawing one takes too long to
            // wait for, then the old look shows first and the new one fades in.
            if (wasAway && pictureIsKept()) rebuild(null, null) else rebuildSoon()
        }
        wasAway = false
        if (SystemClock.elapsedRealtime() - loadedAt > 20_000) load()
        ui.removeCallbacks(minute)
        ui.postDelayed(minute, 60_000)
        onScreen = true
        syncMotion()
        syncNowPlaying()
    }

    override fun onPause() {
        onScreen = false
        syncMotion()
        syncNowPlaying()
        endArrange()
        ui.removeCallbacks(minute)
        super.onPause()
    }

    override fun onStop() {
        wasAway = true
        super.onStop()
    }

    /** True from the moment the screen was no longer shown, until it shows again. */
    private var wasAway = false

    /** Screen off or the screen saver on: a waiting update may install now. Only the system sends these. */
    private val rest = UpdateJob.Rest()

    /** The point on the settings in the bar while a found update waits, and its point; built with the bar. */
    private var gearDot: View? = null
    private var gearItem: View? = null

    /** The update point of the Kit: a disc in the accent, 14 across. */
    private fun updateDot() = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Look.ACCENT)
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Shows the point while an update waits, and takes it away once it is installed. */
    private fun syncUpdateDot() {
        val ready = Updates.ready(this, prefs)
        gearDot?.visibility = if (ready) View.VISIBLE else View.GONE
        gearItem?.contentDescription = getString(if (ready) R.string.settings_update_ready else R.string.settings)
    }

    /** The accent as words on the glass: drawn a third of the way toward the text color, so it reads in light and dark. */
    private fun accentInk(): Int {
        val a = Look.ACCENT
        val t = Look.TEXT
        fun mix(x: Int, y: Int) = (x + (y - x) * 0.33f).toInt()
        return Color.rgb(mix(Color.red(a), Color.red(t)), mix(Color.green(a), Color.green(t)), mix(Color.blue(a), Color.blue(t)))
    }

    /** An update found by the look in the background shows at once, while the home screen is up. */
    private val updateFound = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "updateCode") ui.post { if (!isDestroyed) syncUpdateDot() }
    }

    @android.annotation.SuppressLint("InlinedApi")
    private fun watchRest() {
        // Sent by the system alone; earlier versions ignore the flag.
        registerReceiver(rest, UpdateJob.Rest.filter(), RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroy() {
        if (watchingPackages) unregisterReceiver(packages)
        getSharedPreferences("home", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(updateFound)
        if (!steppedAside) try {
            unregisterReceiver(rest)
        } catch (e: IllegalArgumentException) {
            // Not registered: the screen stepped aside before it was built.
        }
        nowPlaying?.stop()
        dropVeil()
        stopScene()
        ui.removeCallbacksAndMessages(null)
        io.shutdownNow()
        super.onDestroy()
    }

    /** Once a minute: has the day moved on to another light? */
    private val minute = object : Runnable {
        override fun run() {
            if (dueLook() != shownLook && overlays.isEmpty()) rebuildSoon()
            ui.postDelayed(this, 60_000)
        }
    }

    /**
     * The look that is due at this moment, by name. Only asked: the colors on the screen stay as
     * they are. Asking used to set them as well, and then the glass and every tile built from
     * then on had the colors of the day while the picture behind them was still the night's
     * (17.11.2026).
     */
    private fun dueLook(): String {
        val (light, phase) = Look.kindAt(prefs, Sun.phase(prefs.lightShift, prefs.darkShift))
        val turn = if (prefs.wallpaper == "photos") Photos.turn(prefs.photoEvery) else 0
        return "$light $phase ${prefs.world} ${prefs.wallpaper} ${prefs.glass} ${prefs.accent} ${prefs.clock} ${prefs.motion} $turn"
    }

    /** Sets the colors to the look that is due, and names it. */
    private fun lookKey(): String {
        Look.set(prefs, Sun.phase(prefs.lightShift, prefs.darkShift), getString(R.string.own_picture))
        val turn = if (prefs.wallpaper == "photos") Photos.turn(prefs.photoEvery) else 0
        return "${Look.light} ${Look.phase} ${prefs.world} ${prefs.wallpaper} ${prefs.glass} ${prefs.accent} ${prefs.clock} ${prefs.motion} $turn"
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (sheet != null && overlays.lastOrNull() === sheet && sheetPage != null) {
            val from = sheetPage
            fillSheet(from?.let(::parentOf), from)
            return
        }
        if (closeTop()) return
        // Started as a normal app, Back leaves as usual.
        if (!asHome) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
            return
        }
        // A home screen has nothing behind it. Back leads to where the screen begins: the first
        // favorite, with the shelf down where it rests. From there, with nowhere left to go, it
        // leads to the screen saver, as on the TV's own home screen.
        val first = (rows.getChildAt(0) as? Section)?.row?.getChildAt(0)
        val now = SystemClock.elapsedRealtime()
        if ((first != null && currentFocus !== first) || raised) {
            first?.requestFocus()
            setRaised(false)
            jumpedAt = now
            return
        }
        // Back is pressed in a row to get out of an app. One press too many must not switch the
        // picture off: for a moment after coming back, and after the jump above, Back does nothing.
        if (now - resumedAt < 1200 || now - jumpedAt < 1200) return
        startScreenSaver()
    }

    /** The system's own way in for apps without the right to start a dream themselves. */
    private fun startScreenSaver() {
        try {
            startActivity(
                Intent(Intent.ACTION_MAIN)
                    .setClassName("com.android.systemui", "com.android.systemui.Somnambulator")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        } catch (e: Exception) {
            Log.w(TAG, "could not start the screen saver", e)
        }
    }

    /**
     * For looking at the pictures away from the TV: each one in the four lights of the day on one
     * sheet, and once at full size in the light of the hour. Written to the app's own files, asked
     * for over adb only: am start -n io.github.esteemworks.andito/.HomeActivity --es sheet all
     */
    /**
     * For the workbench: every picture in the four lights of the day, as files to fetch. Drawn
     * away from the screen, one after the other: on the screen's own thread the pictures in
     * sheets took so long that the system took the app for hung and ended it (17.11.2026).
     * The colors are borrowed meanwhile, so the screen is built anew in its own light afterwards.
     */
    private fun sheets(which: String) {
        val dir = java.io.File(filesDir, "sheets").apply { mkdirs() }
        val kinds = Wallpaper.kinds.filter { which == "all" || which == it }
        io.execute {
            try {
                // The picture of the screen first, if it is still being drawn: both set the colors.
                coming?.get()
                for (kind in kinds) {
                    val sheet = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(sheet)
                    Phase.values().forEachIndexed { i, phase ->
                        Look.set(prefs, phase, getString(R.string.own_picture))
                        val one = Wallpaper.render(kind, 960, 540)
                        // The rule of the light hours (Depth.CLOCK): at least 4.5 to 1 behind the dark clock.
                        if (phase.light) Log.i(TAG, "sheet $kind $phase: clock contrast ${(Depth.clockContrast(one) * 10).roundToInt() / 10f} to 1")
                        canvas.drawBitmap(one, (i % 2) * 960f, (i / 2) * 540f, null)
                        one.recycle()
                    }
                    java.io.FileOutputStream(java.io.File(dir, "$kind.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    sheet.recycle()
                    Look.set(prefs, Sun.phase(prefs.lightShift, prefs.darkShift), getString(R.string.own_picture))
                    val started = SystemClock.elapsedRealtime()
                    val full = Wallpaper.render(kind, 1920, 1080)
                    Log.i(TAG, "sheet $kind written, full size drawn in ${SystemClock.elapsedRealtime() - started} ms")
                    java.io.FileOutputStream(java.io.File(dir, "$kind-full.png")).use { full.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    full.recycle()
                }
                Log.i(TAG, "sheets done")
            } catch (t: Throwable) {
                Log.w(TAG, "sheets failed", t)
            }
            ui.post {
                if (isDestroyed) return@post
                shown = ""
                rebuildSoon()
            }
        }
    }

    // ----- building the screen -----

    private fun rebuild(reopenPage: String?, focusTag: String?, reopen: Boolean = false) {
        build()
        fillRows(lastContinuing, lastChannels)
        if (reopen) openSettings(reopenPage, focusTag, arrive = false)
    }

    private var filledOnce = false

    /**
     * A drawn picture, from the file it was kept in or drawn now. Drawing one at the size of the
     * screen takes this TV between one and two seconds, and that would be the wait every time the
     * home screen starts. So each picture is kept after its first drawing, one file for each
     * picture, light of the day and color world, and the next start only reads it.
     */
    private fun drawnPicture(kind: String): Bitmap {
        val file = pictureFile(kind, Look.phase)
        keptPicture(kind, Look.phase)?.let { return it }
        val made = Wallpaper.render(kind, screenW, screenH)
        val copy = made.copy(Bitmap.Config.ARGB_8888, false)
        io.execute {
            try {
                val part = java.io.File(cacheDir, file.name + ".part")
                java.io.FileOutputStream(part).use { copy.compress(Bitmap.CompressFormat.JPEG, 96, it) }
                part.renameTo(file)
                // The last sixteen are kept, older ones go: every light of the day for a few pictures.
                cacheDir.listFiles { f -> f.name.startsWith("picture-") && f.name.endsWith(".jpg") }
                    ?.sortedByDescending { it.lastModified() }?.drop(16)?.forEach { it.delete() }
            } catch (e: Exception) {
                Log.w(TAG, "could not keep the picture", e)
            } finally {
                copy.recycle()
            }
        }
        return made
    }

    /** Counts the screens built, so a picture drawn for one that has gone since is let go. */
    private var comingTurn = 0

    /** True while the screen stands on the plain ground and its picture is being drawn, see [comingPicture]. */
    private var pictureComing = false

    /** The drawing of the picture that is coming; the workbench waits for it, so it borrows no colors meanwhile. */
    @Volatile private var coming: java.util.concurrent.Future<*>? = null

    /**
     * The picture of a screen that is built now, when it is not kept and has to be drawn first.
     * Some pictures take the TV a second or two to draw, and on the screen's own thread that held
     * up the first start, long enough for the system to take the app for hung (06.12.2026). So the
     * screen stands at once, on the plain ground of the picture's colors, the picture is drawn away
     * from the screen and fades in when it is there, as a new light of the day does.
     */
    private fun comingPicture(): Bitmap {
        val turn = comingTurn
        val kind = drawnKind()
        val glass = prefs.glass
        pictureComing = true
        coming = io.submit {
            val made = try {
                drawnPicture(kind)
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "no memory to draw the picture")
                null
            } catch (e: Exception) {
                Log.w(TAG, "could not draw the picture", e)
                null
            } ?: return@submit
            val soft = Wallpaper.blur(made, glass)
            ui.post {
                if (isDestroyed || turn != comingTurn) {
                    made.recycle()
                    soft.recycle()
                    return@post
                }
                // Into the blurred copy that is there, not a new one: every glass built so far holds that one.
                fun change() {
                    pictureComing = false
                    Canvas(blurred).drawBitmap(soft, null, Rect(0, 0, blurred.width, blurred.height), Paint(Paint.FILTER_BITMAP_FLAG))
                    soft.recycle()
                    picture?.recycle()
                    picture = made
                    if (glassNow == null) return
                    val plain = backdrop.still
                    bake()
                    // The plain ground as it was baked is shown no more: some eight megabytes, let go at once.
                    if (plain !== backdrop.still) plain?.recycle()
                }
                // Not baked yet (glassNow comes with the baking): the screen is still being laid out, and its baking takes this picture.
                if (glassNow == null) return@post change()
                fadeInto(quick = false) {
                    if (!isDestroyed && turn == comingTurn) {
                        change()
                    } else {
                        made.recycle()
                        soft.recycle()
                    }
                }
            }
        }
        // The size of a picture does not matter for a plain ground, only its shape: its blurred copy comes out as large as the picture's.
        return Bitmap.createBitmap(640, 640 * screenH / screenW, Bitmap.Config.ARGB_8888).apply { eraseColor(Look.wallBase) }
    }

    private fun pictureFile(kind: String, phase: Phase): java.io.File {
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            "0"
        }
        return java.io.File(cacheDir, "picture-$kind-$phase-${prefs.world}-$version.jpg")
    }

    /** A drawn picture as it was kept, or null. It is read as it is: no colors need to be set for it. */
    private fun keptPicture(kind: String, phase: Phase): Bitmap? {
        val file = pictureFile(kind, phase)
        if (!file.exists()) return null
        val kept = android.graphics.BitmapFactory.decodeFile(file.path) ?: return null
        if (kept.width != screenW || kept.height != screenH) {
            kept.recycle()
            return null
        }
        file.setLastModified(System.currentTimeMillis())
        return kept
    }

    private fun drawnKind() = if (prefs.wallpaper == "photos") "bloom" else prefs.wallpaper

    /** True when the picture of the look that is due only has to be read. Own pictures count as not kept: they are large. */
    private fun pictureIsKept(): Boolean {
        if (prefs.wallpaper == "photos") return false
        val (_, phase) = Look.kindAt(prefs, Sun.phase(prefs.lightShift, prefs.darkShift))
        return pictureFile(drawnKind(), phase).exists()
    }

    /** The own picture whose turn it is, or null: none chosen, none found, or not readable. */
    private fun ownPicture(): Bitmap? {
        if (prefs.wallpaper != "photos") return null
        val files = Photos.list(this)
        if (files.isEmpty()) return null
        return Photos.load(files[Photos.due(files.size, prefs.photoEvery)], screenW, screenH)
    }

    private var preparing = 0

    /**
     * A new look, prepared away from the screen. Drawing a picture takes up to two seconds, and
     * done on the spot that froze the screen whenever a color, the glass or the picture was
     * changed (16.11.2026). Now the old look stays and can be used until the new picture is
     * there, then the two change places. A later wish overtakes an earlier one.
     */
    private fun rebuildSoon() {
        val turn = ++preparing
        io.execute {
            try {
                val photo = ownPicture()
                val tones = photo?.let(Photos::tones)
                // A picture that is kept is only read, and the colors on the screen stay as they
                // are until the new look takes their place, whole. Only a picture that is drawn
                // for the first time needs the new colors before that.
                val (_, phase) = Look.kindAt(prefs, Sun.phase(prefs.lightShift, prefs.darkShift))
                // A picture still being drawn for the screen has the colors set: they are not changed under it.
                coming?.get()
                var drawn = photo ?: keptPicture(drawnKind(), phase)
                if (drawn == null) {
                    lookKey()
                    drawn = drawnPicture(drawnKind())
                }
                val picture: Bitmap = drawn
                val soft = Wallpaper.blur(picture, prefs.glass)
                // Overtaken, or something else is open over the screen: this one is let go, the next minute asks again.
                fun stillDue() = turn == preparing && !isDestroyed && (overlays.isEmpty() || (sheet != null && overlays.lastOrNull() === sheet))
                ui.post {
                    if (!stillDue()) return@post
                    fadeInto(quick = sheet != null) {
                        if (!stillDue()) return@fadeInto
                        val settings = sheet != null && overlays.lastOrNull() === sheet
                        val page = sheetPage
                        val tag = currentFocus?.tag as? String
                        Look.photoTones = tones
                        build(picture to soft)
                        fillRows(lastContinuing, lastChannels)
                        if (settings) openSettings(page, tag, arrive = false)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "could not prepare the new look", e)
            }
        }
    }

    // ----- one look fades into the next -----

    private var veil: android.graphics.drawable.BitmapDrawable? = null
    private var veilFade: android.animation.ValueAnimator? = null
    private var onBaked: (() -> Unit)? = null

    private fun dropVeil() {
        val fade = veilFade
        veilFade = null
        fade?.cancel()
        val old = veil ?: return
        veil = null
        window.decorView.overlay.remove(old)
        old.bitmap.recycle()
    }

    /**
     * Does [change], which puts a new look on the screen, and lets the old look fade into it
     * instead of jumping (17.11.2026). The screen as it stands is kept as one picture, laid
     * over the new one and taken away slowly: slowly where the day turns, which nobody asked
     * for, and [quick] where a setting was changed and its answer is waited for. The picture lies
     * over the window, not in it, so focus and keys go on underneath as ever.
     */
    private fun fadeInto(quick: Boolean, change: () -> Unit) {
        val decor = window.decorView
        if (!Motion.allowed || !onScreen || decor.width == 0 || decor.height == 0) {
            change()
            return
        }
        val shot = try {
            Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            null
        }
        if (shot == null) {
            change()
            return
        }
        try {
            android.view.PixelCopy.request(window, shot, { result ->
                if (isDestroyed) {
                    shot.recycle()
                    return@request
                }
                if (result != android.view.PixelCopy.SUCCESS) {
                    shot.recycle()
                    change()
                    return@request
                }
                dropVeil()
                val old = android.graphics.drawable.BitmapDrawable(resources, shot).apply { setBounds(0, 0, decor.width, decor.height) }
                decor.overlay.add(old)
                veil = old
                change()
                val fade = android.animation.ValueAnimator.ofInt(255, 0).apply {
                    duration = Motion.ms(if (quick) 360 else 1400)
                    interpolator = if (quick) Motion.easeOut else android.view.animation.AccelerateDecelerateInterpolator()
                    addUpdateListener { old.alpha = it.animatedValue as Int }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            if (veil === old) dropVeil()
                        }
                    })
                }
                veilFade = fade
                // It begins once the new look stands, glass and all: building it holds the screen
                // for a moment, and a fade begun before that would lose its first half.
                val begin = { if (veilFade === fade && !fade.isStarted) fade.start() }
                onBaked = { ui.post(begin) }
                ui.postDelayed(begin, 1500)
            }, ui)
        } catch (e: IllegalArgumentException) {
            // The window has nothing to copy from at this moment.
            shot.recycle()
            change()
        }
    }

    private var carryKey: String? = null
    private var carryAt = -1

    /** Builds the screen. With [ready] the picture and its blurred copy are already there, see [rebuildSoon]. */
    private fun build(ready: Pair<Bitmap, Bitmap>? = null) {
        // Where the focus stands goes along into the screen that is built now: a change of light
        // must not throw someone who is choosing in a lower row back to the first favorite.
        if (::rows.isInitialized) {
            val stood = (0 until rows.childCount).map { rows.getChildAt(it) }.filterIsInstance<Section>().firstOrNull { it.hasFocus() }
            carryKey = stood?.key
            carryAt = stood?.row?.let { it.indexOfChild(it.focusedChild) } ?: -1
        }
        // An own picture brings its colors with it, so it is read before the colors are set.
        val photo = if (ready == null) ownPicture() else null
        if (ready == null) Look.photoTones = photo?.let(Photos::tones)
        stopScene()
        shownLook = lookKey()
        filledOnce = false
        posters.clear()
        covered.clear()
        overlays.clear()
        openers.clear()
        sheet = null
        appsView = null

        val started = SystemClock.elapsedRealtime()
        // At the full size of the screen: the picture is drawn once and then only shown, so the
        // sharper edges cost nothing while the screen is in use.
        // Own pictures chosen but none there: Bloom stands in, so the screen is never bare.
        comingTurn++
        pictureComing = false
        val drawn = ready?.first ?: photo ?: keptPicture(drawnKind(), Look.phase) ?: comingPicture()
        picture = drawn
        blurred = ready?.second ?: Wallpaper.blur(drawn, prefs.glass)

        root = HomeRoot(this)
        // The shelf throws its shadow past its own edge, so what holds it must not cut it off there.
        home = FrameLayout(this).apply { clipChildren = false }
        backdrop = SceneView(this).apply { still = drawn }
        home.addView(backdrop, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        buildClock()
        buildBar()
        buildShelf()
        root.addView(home, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)

        // Once everything has its place, the glass of bar and shelf goes into the backdrop for good.
        root.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (bar.width == 0 || shelf.width == 0 || clockChip?.width == 0) return
                root.viewTreeObserver.removeOnGlobalLayoutListener(this)
                bake()
                Log.i(TAG, "look $shownLook drawn in ${SystemClock.elapsedRealtime() - started} ms")
            }
        })
    }

    /**
     * One opaque picture for the whole screen: background, and the glass of every panel that
     * stays where it is. The shelf does not: it rests low and comes up, so it draws its glass
     * itself, from a small picture that already holds blur and tint.
     */
    private fun bake() {
        val source = picture ?: return
        val full = Bitmap.createBitmap(screenW, screenH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(full)
        canvas.drawBitmap(source, null, Rect(0, 0, screenW, screenH), Paint(Paint.FILTER_BITMAP_FLAG))
        clockChip?.bakeInto(canvas, screenW, screenH)
        backdrop.still = full
        val frame = Bitmap.createBitmap(blurred.width, blurred.height, Bitmap.Config.ARGB_8888)
        Canvas(frame).apply {
            drawBitmap(blurred, 0f, 0f, null)
            drawColor(Look.GLASS_TINT)
        }
        glassNow = frame
        // The bar grows and shrinks with the point that has the focus, so it draws its glass and
        // its shadow itself, like the shelf, and is not painted into the picture.
        bar.goLive(frame, ownShadow = true)
        nowChip?.goLive(frame, ownShadow = true)
        shelf.goLive(frame, ownEdge = false, ownShadow = true)
        edges.goLive(frame, shelf.left, shelfTop, screenW, screenH)
        placeShelf()
        source.recycle()
        picture = null
        // The plain ground of a picture still being drawn does not move: the picture will, once it is there.
        if (!pictureComing) prepareScene()
        onBaked?.invoke()
        onBaked = null
    }

    // ----- the shelf rests low and comes up -----

    private var shelfTop = 0

    /** True while the shelf stands at its full height. At rest it is down and shows the favorites alone. */
    private var raised = false
    private var shelfSlide: android.animation.ValueAnimator? = null

    /** How far down the shelf rests: so that the favorites show, with air below them. */
    private fun shelfDown() = (screenH - S.px(272) - shelfTop).coerceAtLeast(0)

    /**
     * Everything that depends on where the shelf stands at this moment: where the picture behind
     * it shows, where its fading edges take their glass from, and how much of the rows below
     * the favorites is there. They come with the shelf and go with it.
     */
    private fun placeShelf() {
        val top = shelfTop + shelf.translationY.toInt()
        val round = shelf.rounding.toInt()
        backdrop.open.clear()
        backdrop.open.add(Rect(0, 0, screenW, top + round))
        backdrop.open.add(Rect(0, top + round, shelf.left + 2, screenH))
        backdrop.open.add(Rect(shelf.left + shelf.width - 2, top + round, screenW, screenH))
        edges.moved(top)
        showRows()
        backdrop.invalidate()
        shelf.invalidate()
    }

    /** How much of the rows below the favorites is there, 0 to 1: as much as the shelf is up. */
    private fun rowsShown(): Float {
        val down = shelfDown()
        return if (down == 0) 1f else (1f - shelf.translationY / down).coerceIn(0f, 1f)
    }

    private fun showRows() {
        val up = rowsShown()
        for (i in 1 until rows.childCount) rows.getChildAt(i).alpha = up
    }

    /**
     * Brings the shelf up to its full height or lets it down to where it rests. At rest the
     * screen belongs to the picture and the favorites; going down a row asks for more and brings
     * the shelf up (16.11.2026).
     */
    private fun setRaised(up: Boolean, glide: Boolean = true) {
        val to = if (up) 0f else shelfDown().toFloat()
        raised = up
        shelfSlide?.cancel()
        shelfSlide = null
        if (shelf.translationY == to) {
            // It stands there already. The rows may not: they can have been built in between.
            showRows()
            return
        }
        if (!glide || !Motion.allowed || !shelf.isLaidOut) {
            shelf.translationY = to
            placeShelf()
            return
        }
        shelfSlide = android.animation.ValueAnimator.ofFloat(shelf.translationY, to).apply {
            duration = Motion.ms(Motion.GLIDE)
            interpolator = Motion.easeOut
            addUpdateListener {
                shelf.translationY = it.animatedValue as Float
                placeShelf()
            }
            start()
        }
    }

    // ----- a picture that moves -----

    private var scene: Scene? = null
    private var glassNow: Bitmap? = null
    private var sceneTime = 0f
    private var lastFrame = 0L
    private var ticking = false
    private var skipped = false
    private var onScreen = false

    /**
     * Until then the glass of bar and shelf holds still: a key was pressed, and what the key moves
     * needs the time. The picture itself moves on. It used to hold still too, and with the koi,
     * which swim where you can see it, every stop showed (18.11.2026).
     */
    private var quietUntil = 0L
    private val softCanvas = Canvas()

    /** Where the glass of the next moment is put together before it is taken over, see [stepScene]. */
    private var nextGlass: Bitmap? = null
    private var glassPixels: IntArray? = null
    private var glassTurn = 0

    /**
     * The picture that stands still is on the screen first, at once, as ever. If the picture is
     * to move, its parts are drawn meanwhile, away from the screen, and when they are there the
     * still picture is exchanged for the scene. At its first second a scene looks like the still
     * picture, so the exchange is not seen.
     */
    private fun prepareScene() {
        if (!prefs.motion || !Motion.allowed) return
        val key = shownLook
        val glass = prefs.glass
        val kind = prefs.wallpaper
        io.execute {
            val started = SystemClock.elapsedRealtime()
            val made: Scene? = try {
                val photo = if (kind == "photos") ownPicture() else null
                when {
                    photo != null -> ZoomScene(photo, Wallpaper.blur(photo, glass))
                    kind == "photos" -> Wallpaper.scene("bloom", screenW, screenH, glass)
                    else -> Wallpaper.scene(kind, screenW, screenH, glass)
                }
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "no memory for a moving picture, it stays still")
                null
            } catch (e: Exception) {
                Log.w(TAG, "could not make the moving picture", e)
                null
            }
            ui.post {
                if (made == null) return@post
                // Another look has come meanwhile, or this one moves already.
                if (isDestroyed || key != shownLook || scene != null) {
                    made.recycle()
                    return@post
                }
                Log.i(TAG, "moving picture $kind ready in ${SystemClock.elapsedRealtime() - started} ms")
                startScene(made)
            }
        }
    }

    private fun startScene(made: Scene) {
        // The shelf draws from this small picture already. Now it is filled anew for every frame,
        // and bar and clock, which were painted into the still picture, draw from it too.
        val frame = glassNow ?: return
        scene = made
        sceneTime = 0f
        backdrop.casts.clear()
        for (panel in listOfNotNull(clockChip)) {
            backdrop.casts.add(SceneView.Cast(SoftShadow.panel(panel.rounding), panel.shadowPlace()))
            panel.goLive(frame)
        }
        backdrop.scene = made
        glassTurn = 0
        stepScene()
        // The finished still picture is let go: it is some eight megabytes that nothing shows anymore.
        backdrop.still = null
        syncMotion()
    }

    private fun stopScene() {
        ticking = false
        android.view.Choreographer.getInstance().removeFrameCallback(ticker)
        // Let go, not thrown away by hand: views that are on their way out may still draw once,
        // and a picture taken from under them would end the app.
        scene = null
        glassNow = null
    }

    /**
     * One step: the glass of this moment is put together, small, and everything that shows the
     * picture draws again. Without [glass], right after a key, the picture moves on and the glass
     * waits.
     */
    private fun stepScene(glass: Boolean = true) {
        val moving = scene ?: return
        val frame = glassNow ?: return
        // The glass is put together anew only for every third step, ten times a second. Behind
        // glass nothing moves faster than a few pixels a second, so nobody sees the difference,
        // and it is the costly part: every sheet of the picture is drawn once more, small, by the
        // processor. With eight wide sheets (Dunes) that took a third of every frame.
        // Under all apps nothing of the picture is seen but its glass. There the picture is not
        // drawn, and the glass, the only thing that moves then, goes on while keys are pressed.
        val hidden = appsView != null
        val glassToo = if (!glass && !hidden) {
            // Once the keys rest, the first step brings the glass up to date.
            glassTurn = 0
            false
        } else {
            glassTurn++ % 3 == 0
        }
        if (glassToo) {
            // Put together aside, then taken over in one step. The graphics chip may read the glass
            // while the next one is drawn: drawn straight into it, the clock of Shapes on Glow showed
            // for one frame only the light ground, before the sheets lay over it (13.12.2026, Leon:
            // "das helle ist das flackern"), now and then while keys moved through a menu.
            val next = nextGlass?.takeIf { it.width == blurred.width && it.height == blurred.height }
                ?: Bitmap.createBitmap(blurred.width, blurred.height, Bitmap.Config.ARGB_8888).also { nextGlass = it }
            next.eraseColor(Color.TRANSPARENT)
            softCanvas.setBitmap(next)
            softCanvas.save()
            softCanvas.scale(next.width / 1920f, next.height / 1080f)
            moving.drawSoft(softCanvas, sceneTime)
            softCanvas.restore()
            softCanvas.setBitmap(null)
            val pixels = glassPixels?.takeIf { it.size == next.width * next.height } ?: IntArray(next.width * next.height).also { glassPixels = it }
            next.getPixels(pixels, 0, next.width, 0, 0, next.width, next.height)
            blurred.setPixels(pixels, 0, next.width, 0, 0, next.width, next.height)
            // With the tint already on it: one picture less for the graphics chip to lay over the other.
            softCanvas.setBitmap(next)
            softCanvas.drawColor(Look.GLASS_TINT)
            softCanvas.setBitmap(null)
            if (frame.width == next.width && frame.height == next.height) {
                next.getPixels(pixels, 0, next.width, 0, 0, next.width, next.height)
                frame.setPixels(pixels, 0, next.width, 0, 0, next.width, next.height)
            }
        }
        backdrop.t = sceneTime
        if (!hidden) backdrop.invalidate()
        if (glassToo) {
            if (!hidden) {
                bar.invalidate()
                if (nowChip?.visibility == View.VISIBLE) nowChip?.invalidate()
                clockChip?.invalidate()
                faceClock?.refresh()
                shelf.invalidate()
                edges.invalidate()
            }
            for (view in overlays) refreshGlass(view)
        }
    }

    /** Menus and the settings lie over the moving picture as glass of their own: it is drawn again. */
    private fun refreshGlass(view: View) {
        if (view is LiveGlass) view.refresh()
        if (view is ViewGroup) for (i in 0 until view.childCount) refreshGlass(view.getChildAt(i))
    }

    private val ticker = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!ticking) return
            android.view.Choreographer.getInstance().postFrameCallback(this)
            // Every second frame. Thirty pictures a second are plenty for something this slow.
            skipped = !skipped
            if (skipped) return
            if (lastFrame != 0L) sceneTime += ((now - lastFrame) / 1e9f).coerceAtMost(0.1f)
            lastFrame = now
            // Under a menu or the settings the glass goes on while keys are pressed: there it is
            // large, and catching up after the keys showed as a jump (18.11.2026, Canopy).
            // Nothing glides behind a menu that would need the time.
            stepScene(glass = overlays.isNotEmpty() || SystemClock.uptimeMillis() >= quietUntil)
        }
    }

    /**
     * The picture moves while this home screen is on the screen, behind menus and the settings
     * too, not while another app is in front. It used to hold still behind a menu, to leave the
     * menu every frame; with the koi that showed (18.11.2026).
     */
    private fun syncMotion() {
        val should = scene != null && onScreen && Motion.allowed
        if (should == ticking) return
        ticking = should
        lastFrame = 0L
        val choreographer = android.view.Choreographer.getInstance()
        choreographer.removeFrameCallback(ticker)
        if (should) choreographer.postFrameCallback(ticker)
    }

    /** The glass of the small clock, baked into the backdrop like the bar. Null with the other clocks. */
    private var clockChip: GlassPanel? = null

    /** One of the clocks that draw themselves; those of glass draw again with the moving picture. */
    private var faceClock: FaceClock? = null

    /**
     * The clock, in the form chosen in the settings. All of them are set in one weight. The first
     * clock here had heavy hours beside light, narrow minutes, a rule and the date below: that
     * is how a clock looked on a phone ten years ago (16.11.2026).
     *
     * - "stacked": hours over minutes, as large as the open corner allows, the minutes in the
     *   tone of the picture. The date stands beside them, on the minutes' baseline.
     * - "wide": the date small on top, the time in one line below it.
     * - "small": time and date in a chip of glass, the twin of the bar on the other side.
     */
    private fun buildClock() {
        clockChip = null
        faceClock = null
        // The clocks that draw themselves, see Clocks.kt.
        if (prefs.clock in FaceClock.names) {
            val face = FaceClock(this, prefs.clock) { blurred }
            home.addView(face, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                // The view holds room for shadows around the clock, see FaceClock.ROOM.
                leftMargin = S.px(84 - FaceClock.ROOM.toInt())
                topMargin = S.px(44 - FaceClock.ROOM.toInt())
            })
            faceClock = face
            return
        }
        fun figures(format: String, size: Int, weight: Int) = TextClock(this).apply {
            format24Hour = format
            // The TV's own choice between 12 and 24 hours holds here too.
            format12Hour = format.replace("HH", "h")
            setTextColor(Look.CLOCK)
            sizePx(size)
            typeface = if (size >= 96) Display.face(context, weight, 100) else Display.text(context, weight, size)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            letterSpacing = -0.03f
        }
        fun words(format: String, size: Int, weight: Int, color: Int) = TextClock(this).apply {
            format24Hour = format
            format12Hour = format
            setTextColor(color)
            sizePx(size)
            typeface = Display.text(context, weight, size)
            includeFontPadding = false
        }
        // The minutes carry the tone of the picture and the hour, light to deep down the figures.
        fun toned(minutes: TextClock) {
            val from = if (Look.light && Look.CLOCK != Color.WHITE) Look.LINE_END else Look.LINE_START
            val to = if (Look.light && Look.CLOCK != Color.WHITE) Look.ACCENT else mix(Look.LINE_START, Look.LINE_END, 0.35f)
            minutes.addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
                (v as TextView).paint.shader = LinearGradient(0f, (bottom - top) * 0.2f, 0f, (bottom - top) * 0.85f, from, to, Shader.TileMode.CLAMP)
            }
        }
        val quiet = alpha(Look.CLOCK, 0.72f)
        when (prefs.clock) {
            "small" -> {
                val chip = GlassPanel(this, blurred, S.f(28f), baked = true)
                val line = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(S.px(32), 0, S.px(32), 0)
                }
                // Inside glass the words take the colors of the glass, like the bar's.
                line.addView(figures("HH:mm", 40, 700).apply {
                    setTextColor(Look.TEXT)
                    letterSpacing = 0f
                })
                line.addView(View(this).apply { setBackgroundColor(alpha(Look.TEXT, 0.22f)) }, LinearLayout.LayoutParams(S.px(2), S.px(28)).apply {
                    leftMargin = S.px(20)
                    rightMargin = S.px(20)
                })
                line.addView(words(getString(R.string.date_short), 28, 500, Look.TEXT_SOFT))
                chip.addView(line, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
                home.addView(chip, FrameLayout.LayoutParams(WRAP_CONTENT, S.px(88)).apply {
                    leftMargin = S.px(40)
                    topMargin = S.px(40)
                })
                clockChip = chip
            }
            "wide" -> {
                val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                box.addView(words(getString(R.string.date_long_comma), 32, 600, quiet).apply { setPadding(S.px(6), 0, 0, 0) }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                val time = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                time.addView(figures("HH", 168, 700))
                // The colon is a sign of its own: the font sets it on the baseline, for running text.
                // Between figures it belongs in the middle of their height, with air on both sides.
                time.addView(TextView(this).apply {
                    text = ":"
                    setTextColor(Look.CLOCK)
                    sizePx(168)
                    typeface = Display.face(context, 700, 100)
                    includeFontPadding = false
                    setPadding(S.px(6), 0, S.px(6), 0)
                    translationY = -S.f(12f)
                })
                // In the tone of the picture, as in the stacked clock (17.11.2026).
                time.addView(figures("mm", 168, 700).also { toned(it) })
                // Wrap-content on purpose: a linear layout ignores children that fill it when it sizes itself.
                box.addView(time, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = -S.px(18) })
                home.addView(box, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    leftMargin = S.px(92)
                    topMargin = S.px(48)
                })
            }
            else -> {
                val size = 184
                val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                stack.addView(figures("HH", size, 800), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                val minutes = figures("mm", size, 800).also { toned(it) }
                // The two rows of figures stand close: the font's line is far taller than its figures.
                stack.addView(minutes, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = -S.px((size * 0.40f).toInt()) })
                val date = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    // On the baseline of the minutes, not on the lower end of their line.
                    setPadding(S.px(28), 0, 0, S.px((size * 0.22f).toInt()))
                }
                date.addView(words("EEEE", 26, 700, quiet).apply {
                    isAllCaps = true
                    letterSpacing = 0.14f
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                date.addView(words(getString(R.string.date_day_month), 40, 600, Look.CLOCK).apply { setPadding(0, S.px(4), 0, 0) }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.BOTTOM
                }
                box.addView(stack, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                box.addView(date, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                home.addView(box, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    leftMargin = S.px(90)
                    topMargin = S.px(8)
                })
            }
        }
    }

    /** One point of the bar: the words beside its symbol, how wide they are, and whether they show. */
    private class BarItem(val view: View, val words: View, val full: Int) {
        var out = false
        var slide: android.animation.ValueAnimator? = null
    }

    private val barItems = ArrayList<BarItem>()

    /** The curve of the bar's room: one for the point that opens and the one that closes. */
    private val barCurve = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)

    /**
     * Top right: search, all apps, the inputs as a menu, and the settings. At rest the bar shows
     * symbols alone. The point with the focus says what it is: its words come out beside it, with
     * an arrow where it opens a menu, and go in again when the focus moves on (17.11.2026).
     */
    private fun buildBar() {
        bar = GlassPanel(this, blurred, S.f(28f), baked = true)
        barItems.clear()
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(S.px(8), S.px(8), S.px(8), S.px(8))
        }
        fun point(symbol: Int, size: Int, name: String, menu: Boolean, act: (View) -> Unit): FrameLayout {
            val words = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                alpha = 0f
                addView(label(context, name, 26).apply {
                    // One line whatever room there is: while the room opened, the words broke into
                    // two lines and only the first showed ("All" for "All apps").
                    setSingleLine()
                    setPadding(0, 0, S.px(if (menu) 14 else 26), 0)
                })
                if (menu) addView(icon(context, R.drawable.ic_chevron_down, 24).apply {
                    (layoutParams as LinearLayout.LayoutParams).rightMargin = S.px(20)
                })
            }
            words.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // The bar is the frame. A second frame around each button inside it was one frame too many.
                focusLook(Color.TRANSPARENT, S.f(20f), Color.TRANSPARENT)
                contentDescription = name
            }
            val tile = FrameLayout(this).apply {
                addView(icon(context, symbol, size, Look.TEXT), FrameLayout.LayoutParams(S.px(size), S.px(size), Gravity.CENTER))
            }
            item.addView(tile, LinearLayout.LayoutParams(S.px(72), S.px(72)))
            item.addView(words, LinearLayout.LayoutParams(0, S.px(72)))
            item.setOnClickListener { act(item) }
            line.addView(item, LinearLayout.LayoutParams(WRAP_CONTENT, S.px(72)).apply { if (barItems.isNotEmpty()) leftMargin = S.px(4) })
            barItems.add(BarItem(item, words, words.measuredWidth))
            return tile
        }
        point(R.drawable.ic_search, 32, getString(R.string.bar_search), false) { openSearch() }
        point(R.drawable.ic_grid, 30, getString(R.string.all_apps), false) { openApps() }
        point(R.drawable.ic_input, 32, getString(R.string.bar_inputs), true) { openInputs(it) }
        // A found update shows at the settings, as Andito has no bell (Kit, tv/STYLESHEET.md, Rules, "A found update
        // shows where one looks for it", Leon 10.12.2026): the point, 12 in from the tile's upper right.
        val gear = point(R.drawable.ic_gear, 34, getString(R.string.settings), false) { openSettings(null, null) }
        gearItem = barItems.last().view
        gearDot = updateDot().also {
            gear.addView(it, FrameLayout.LayoutParams(S.px(UPDATE_DOT), S.px(UPDATE_DOT), Gravity.TOP or Gravity.END).apply {
                topMargin = S.px(12)
                rightMargin = S.px(12)
            })
        }
        syncUpdateDot()
        bar.addView(line)
        // Now playing stands right of the bar, in one row with it, anchored at the right edge: when
        // its keys or the bar's words come out, the row grows to the left in the same step.
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Both throw their shadows past their edges.
            clipChildren = false
            clipToPadding = false
        }
        top.addView(bar, LinearLayout.LayoutParams(WRAP_CONTENT, S.px(88)))
        // Moved along when Now playing grows, its glass shows what lies behind its new place.
        bar.addOnLayoutChangeListener { v, l, _, _, _, oldL, _, _, _ -> if (l != oldL) v.invalidate() }
        buildNowChip(top)
        home.addView(top, FrameLayout.LayoutParams(WRAP_CONTENT, S.px(88), Gravity.TOP or Gravity.END).apply {
            rightMargin = S.px(40)
            topMargin = S.px(40)
        })
    }

    /**
     * Every point of the bar shows its words while it has the focus, and while the menu it
     * opened is still open over it: a menu hangs on its point and must not lose it.
     */
    private fun syncBar() {
        if (!::bar.isInitialized) return
        for (item in barItems) {
            val out = item.view.hasFocus() || (overlays.isNotEmpty() && openers.lastOrNull() === item.view)
            if (out == item.out) continue
            item.out = out
            item.slide?.cancel()
            val params = item.words.layoutParams
            val to = if (out) item.full else 0
            if (!Motion.allowed || !bar.isLaidOut) {
                params.width = to
                item.words.layoutParams = params
                item.words.alpha = if (out) 1f else 0f
                continue
            }
            val from = params.width
            val fromAlpha = item.words.alpha
            item.slide = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                // The point that closes and the point that opens move as one: same time, same
                // curve. The room one gives up is the room the other takes, so the bar goes from
                // one width to the other in a single movement. Before, the new room opened faster
                // than the old one closed, and the bar grew and shrank again at every step
                // (18.11.2026).
                duration = Motion.ms(280)
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener {
                    val t = it.animatedValue as Float
                    // Slow at both ends: the words that leave are gone before the room has
                    // closed much, and the step from width to width has no jolt at its start.
                    val room = barCurve.getInterpolation(t)
                    params.width = (from + (to - from) * room).toInt()
                    item.words.layoutParams = params
                    // The words whole and at once, not letter by letter at the edge of the room
                    // (17.11.2026): going, they leave before the room closes; coming, they
                    // show once the room is nearly open.
                    item.words.alpha = if (out) ((t - 0.6f) / 0.4f).coerceIn(0f, 1f) else fromAlpha * (1f - t / 0.2f).coerceIn(0f, 1f)
                }
                start()
            }
        }
    }

    /** The search of the TV itself: it looks through what every app offers, by voice or by keyboard. */
    private fun openSearch() {
        val search = Intent("android.search.action.GLOBAL_SEARCH")
        if (packageManager.resolveActivity(search, 0) == null) {
            Toast.makeText(this, R.string.no_search, Toast.LENGTH_LONG).show()
            return
        }
        open(search)
    }

    private fun buildShelf() {
        // Favorites and what there is to continue show whole, words and all, on the first screen.
        val top = S.px(448)
        shelfTop = top
        shelf = GlassPanel(this, blurred, S.f(44f), topOnly = true, baked = true)
        // Built anew after a change of look, it stands where the last one stood.
        shelf.translationY = if (raised) 0f else shelfDown().toFloat()
        val pane = Pane(this)
        rows = Rows(this).apply { visibleHeight = screenH - top }
        // Going down from the favorites asks for more: the shelf comes up.
        rows.onRow = { row -> if (row >= 1 && !raised) setRaised(true) }
        pane.addView(rows, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // The rows end at the glass's own shape, its rounded upper corners too, not at a rectangle:
        // scrolled up, they showed past the curve at the corners (Leon, 06.12.2026). An outline
        // clip costs the graphics chip next to nothing, unlike a path.
        pane.roundClip(S.f(44f), topOnly = true)
        shelf.addView(pane, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        edges = Edges(this)
        edges.roundClip(S.f(44f), topOnly = true)
        edges.rows = rows
        rows.onScrolled = { edges.track.wake() }
        shelf.addView(edges, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        home.addView(shelf, FrameLayout.LayoutParams(S.px(1840), screenH - top).apply {
            leftMargin = S.px(40)
            topMargin = top
        })
    }

    // ----- now playing -----

    private var nowPlaying: NowPlaying? = null
    private var playing: Playing? = null
    private var nowChip: GlassPanel? = null
    private var nowLine: View? = null
    private var playKey: ImageView? = null

    private var nowInfo: View? = null
    private var nowCover: ImageView? = null
    private var nowTitle: TextView? = null
    private var nowSecond: TextView? = null
    private var nowKeys: LinearLayout? = null
    private var nowKeysFull = 0
    private var nowKeysOut = false
    private var nowKeysSlide: android.animation.ValueAnimator? = null

    /**
     * What plays, in a piece of glass at the right end of the top row, beside the bar, as high as
     * it (canvas TV Home Backgrounds, NowPlaying, 06.12.2026): cover, title, artist and app, and a
     * thin line for how far the piece has come. Leon placed it: first under the clock, then left of
     * the bar, then "rechts neben die bisherige". With the focus in it, Previous, Play or Pause and
     * Next come out inside the glass, the way the bar's words do ([syncNowKeys]); OK on the piece
     * itself opens the app.
     */
    private fun buildNowChip(row: LinearLayout) {
        // Like the bar: it draws its glass and its shadow itself once the screen is baked, so nothing
        // clips it to its own outline and the shadow falls on the picture.
        val chip = GlassPanel(this, blurred, S.f(28f), baked = true)
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(S.px(8), S.px(8), S.px(8), S.px(8))
        }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(S.px(8), 0, S.px(16), 0)
            // The glass is the frame; inside it the focus is the family's plate, as on the bar's points.
            focusLook(Color.TRANSPARENT, S.f(20f), Color.TRANSPARENT)
            setOnClickListener { playing?.let(::openPlaying) }
        }
        val cover = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        info.addView(cover, LinearLayout.LayoutParams(S.px(NowPlaying.COVER), S.px(NowPlaying.COVER)))
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun one(size: Int, color: Int, bold: Boolean, top: Int) = label(this, "", size, color, bold).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            words.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = S.px(top) })
        }
        val title = one(24, Look.TEXT, true, 0)
        val second = one(20, Look.TEXT_SOFT, false, 1)
        val progress = object : View(this) {
            private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(Look.TEXT, 0.18f) }
            private val done = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.TEXT }
            override fun onDraw(canvas: Canvas) {
                val r = height / 2f
                canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, track)
                val share = playing?.progress() ?: return
                if (share > 0) canvas.drawRoundRect(0f, 0f, width * share, height.toFloat(), r, r, done)
            }
        }
        words.addView(progress, LinearLayout.LayoutParams(MATCH_PARENT, S.px(3)).apply { topMargin = S.px(7) })
        info.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = S.px(14) })
        line.addView(info, LinearLayout.LayoutParams(S.px(408), S.px(72)))
        // The keys, in at rest: no room, no focus.
        val keys = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            alpha = 0f
        }
        fun key(symbol: Int, name: Int, act: (MediaController.TransportControls) -> Unit): ImageView {
            val glyph = icon(this, symbol, 30, Look.TEXT)
            keys.addView(FrameLayout(this).apply {
                focusLook(Color.TRANSPARENT, S.f(20f), Color.TRANSPARENT)
                isFocusable = false
                contentDescription = getString(name)
                addView(glyph, FrameLayout.LayoutParams(S.px(30), S.px(30), Gravity.CENTER))
                setOnClickListener { playing?.controller?.transportControls?.let(act) }
            }, LinearLayout.LayoutParams(S.px(72), S.px(72)).apply { leftMargin = S.px(4) })
            return glyph
        }
        key(R.drawable.ic_previous, R.string.np_previous) { it.skipToPrevious() }
        playKey = key(R.drawable.ic_play_solid, R.string.np_play) { if (playing?.playing == true) it.pause() else it.play() }
        key(R.drawable.ic_next, R.string.np_next) { it.skipToNext() }
        keys.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        nowKeysFull = keys.measuredWidth
        nowKeysOut = false
        line.addView(keys, LinearLayout.LayoutParams(0, S.px(72)))
        chip.addView(line, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        chip.visibility = View.GONE
        row.addView(chip, LinearLayout.LayoutParams(WRAP_CONTENT, S.px(88)).apply { leftMargin = S.px(16) })
        nowChip = chip
        nowInfo = info
        nowCover = cover
        nowTitle = title
        nowSecond = second
        nowLine = progress
        nowKeys = keys
        root.sidewaysRow = row
        fillNowChip()
    }

    private fun fillNowChip() {
        val chip = nowChip ?: return
        val now = playing
        if (now == null) {
            if (chip.hasFocus()) focusHome()
            chip.visibility = View.GONE
            return
        }
        // An app without a TV start (a cast stream, a player in the background) still has a name.
        val app = labels[now.pkg] ?: apps.firstOrNull { it.pkg == now.pkg }?.label
            ?: runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(now.pkg, 0)).toString() }.getOrNull()
            ?: now.pkg
        nowInfo?.contentDescription = getString(R.string.np_chip, now.title)
        nowCover?.apply {
            if (now.cover != null) {
                background = null
                setPadding(0, 0, 0, 0)
                setImageBitmap(now.cover)
            } else {
                // No cover: the app's own icon on a quiet plate.
                background = plate(alpha(Look.TEXT, 0.12f), S.f(14f))
                setPadding(S.px(8), S.px(8), S.px(8), S.px(8))
                setImageDrawable(appIcon(now.pkg))
            }
        }
        nowTitle?.text = now.title
        // The artist and the app in one line; paused, the app gives way to the word for it.
        // Played on another device, the app says only which piece: the line says where instead of paused.
        nowSecond?.text = when {
            now.elsewhere -> getString(R.string.now_playing_elsewhere, now.artist ?: app)
            now.playing -> listOfNotNull(now.artist, app).joinToString(", ")
            else -> getString(R.string.now_playing_paused, now.artist ?: app)
        }
        nowLine?.visibility = if (now.progress() >= 0) View.VISIBLE else View.GONE
        playKey?.let(::setPlayKey)
        chip.visibility = View.VISIBLE
    }

    /**
     * The keys come out while the focus is in the piece and go in when it leaves, as one movement,
     * on the bar's curve and time ([syncBar]). Only while they are out can the remote reach them.
     */
    private fun syncNowKeys() {
        val chip = nowChip ?: return
        val keys = nowKeys ?: return
        val out = chip.hasFocus() && playing != null
        if (out == nowKeysOut) return
        nowKeysOut = out
        for (i in 0 until keys.childCount) keys.getChildAt(i).isFocusable = out
        nowKeysSlide?.cancel()
        val params = keys.layoutParams
        val to = if (out) nowKeysFull else 0
        if (!Motion.allowed || !chip.isLaidOut) {
            params.width = to
            keys.layoutParams = params
            keys.alpha = if (out) 1f else 0f
            return
        }
        val from = params.width
        val fromAlpha = keys.alpha
        nowKeysSlide = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.ms(280)
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                params.width = (from + (to - from) * barCurve.getInterpolation(t)).toInt()
                keys.layoutParams = params
                keys.alpha = if (out) ((t - 0.6f) / 0.4f).coerceIn(0f, 1f) else fromAlpha * (1f - t / 0.2f).coerceIn(0f, 1f)
            }
            start()
        }
    }

    /** The line moves on once a second while the music plays and the screen shows. */
    private val nowTick = object : Runnable {
        override fun run() {
            nowLine?.invalidate()
            if (playing?.playing == true && onScreen) ui.postDelayed(this, 1_000)
        }
    }

    private fun showPlaying(now: Playing?) {
        val same = now != null && now.sameAs(playing)
        playing = now
        if (!same) {
            fillNowChip()
            syncMarks()
            playKey?.let { setPlayKey(it) }
        }
        ui.removeCallbacks(nowTick)
        nowTick.run()
    }

    /** The favorite of the app that plays carries a small mark that moves with the music. */
    private fun syncMarks() {
        val row = favoriteSection()?.row ?: return
        val pkg = playing?.pkg
        for (i in 0 until row.childCount) {
            val tile = row.getChildAt(i) as? Tile ?: continue
            val mark = (0 until tile.childCount).map { tile.getChildAt(it) }.filterIsInstance<PlayingMark>().firstOrNull()
            if (pkg != null && tile.tag == pkg) {
                val m = mark ?: PlayingMark(this).also {
                    tile.addView(it, FrameLayout.LayoutParams(S.px(38), S.px(32), Gravity.BOTTOM or Gravity.START).apply {
                        leftMargin = S.px(12)
                        bottomMargin = S.px(12)
                    })
                }
                m.moving = playing?.playing == true && onScreen
            } else if (mark != null) tile.removeView(mark)
        }
    }

    /** OK on the chip: the app that plays, at the screen it names for its music. */
    private fun openPlaying(now: Playing) {
        val shown = now.controller.sessionActivity
        if (shown != null) try {
            if (Build.VERSION.SDK_INT >= 34) {
                val options = android.app.ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                shown.send(this, 0, null, null, null, null, options.toBundle())
            } else shown.send()
            return
        } catch (e: Exception) {
            Log.w(TAG, "the session's own screen did not open", e)
        }
        open(packageManager.getLeanbackLaunchIntentForPackage(now.pkg) ?: packageManager.getLaunchIntentForPackage(now.pkg))
    }

    private fun setPlayKey(view: ImageView) {
        val on = playing?.playing == true
        view.setImageResource(if (on) R.drawable.ic_pause else R.drawable.ic_play_solid)
        (view.parent as? View)?.contentDescription = getString(if (on) R.string.np_pause else R.string.np_play)
    }

    /** Listens to what plays while the screen shows, if switched on and allowed. */
    private fun syncNowPlaying() {
        val np = nowPlaying ?: return
        if (prefs.nowPlaying && onScreen) np.start() else {
            np.stop()
            if (!prefs.nowPlaying && playing != null) showPlaying(null)
        }
        syncMarks()
        ui.removeCallbacks(nowTick)
        if (onScreen) nowTick.run()
    }

    /**
     * Notification access, which Now playing needs. Where the TV has a page for it, its first entry
     * opens that page; Google TV has none, there it is given once over adb.
     */
    private fun allowNowPlaying() {
        val anchor = barItems.lastOrNull()?.view ?: return
        val component = android.content.ComponentName(this, NowPlayingService::class.java)
        val page = (if (Build.VERSION.SDK_INT >= 30) reachable(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString()),
        ) else null) ?: reachable(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        openMenu(anchor, listOfNotNull(
            MenuItem(getString(R.string.np_allow_why), symbol = R.drawable.ic_info) {},
            // The focus starts on the way to the page, not on the line that explains it.
            page?.let { MenuItem(getString(R.string.np_allow_settings), checked = true, symbol = R.drawable.ic_gear) { open(it) } },
            if (page == null) MenuItem(getString(R.string.np_allow_adb), symbol = R.drawable.ic_chevron_right) {} else null,
            if (page == null) MenuItem("adb shell " + getString(R.string.np_allow_command)) {} else null,
        ), width = 1100, title = getString(R.string.np_allow_title))
    }

    // ----- data -----

    private var lastContinuing: List<Program> = emptyList()
    private var lastChannels: List<ChannelRow> = emptyList()

    /** What the settings offer to switch: the rows of each app, and who has something to continue. */
    private var offered: List<Channel> = emptyList()
    private var offeringApps: List<String> = emptyList()
    private var continuingApps: Set<String> = emptySet()

    private var loading = 0

    private fun load() {
        loadedAt = SystemClock.elapsedRealtime()
        val turn = ++loading
        io.execute {
            // A fault in what an app reports must not take the home screen down: the rows stay as they are.
            try {
                loadNow(turn)
            } catch (t: Throwable) {
                Log.w(TAG, "loading the rows failed", t)
            }
        }
    }

    private fun loadNow(turn: Int) {
        run {
            val found = Data.apps(this)
            found.forEach { labels[it.pkg] = it.label }
            // Banners are drawn once into small rounded bitmaps, the full-size originals are let go.
            val w = S.px(264)
            val h = S.px(148)
            for (app in found) {
                if (banners.containsKey(app.pkg)) continue
                val banner = app.banner ?: continue
                try {
                    banners[app.pkg] = roundedBitmap(w, h, S.f(24f)) { canvas ->
                        banner.setBounds(0, 0, w, h)
                        banner.draw(canvas)
                        sameLight(canvas, w, h)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "banner of ${app.pkg} failed", e)
                }
            }
            val favs = Data.favorites(prefs.favorites, found)
            // After a cold start the favorites show at once. What the apps offer follows when it is read.
            if (!filledOnce) ui.post {
                if (isDestroyed || turn != loading || filledOnce) return@post
                apps = found
                favorites = favs
                fillRows(lastContinuing, lastChannels)
            }

            val granted = checkSelfPermission("android.permission.READ_TV_LISTINGS") == PackageManager.PERMISSION_GRANTED
            val channels = Data.channels(this)
            // Only rows of apps that can be opened from here, favorites first, then by name.
            val offer = Data.offered(channels).filter { labels.containsKey(it.pkg) }
            val offering = favs.filter { pkg -> offer.any { it.pkg == pkg } } +
                offer.map { it.pkg }.distinct().filter { it !in favs }.sortedBy { labels[it]?.lowercase() }
            // Only what apps report with a position. SmartTube's history has the length of a video but
            // not how far it was watched (seen on the TV, 16.11.2026), so it cannot tell begun from
            // finished. It stays a row of its own below.
            val begun = if (prefs.showContinue) Data.continuing(Data.watchNext(this)) else emptyList()
            // At most two from one app, and the apps in the order of the favorites. Newest first alone let
            // one app with many begun videos fill the row: Twitch stood there seven times (16.11.2026).
            val hidden = prefs.hidden
            val perApp = begun.filter { prefs.rowChoice(Channel.continuingKey(it.pkg)) != false && entryKey(it) !in hidden }
                .groupBy { it.pkg }.mapValues { it.value.take(2) }
            val continuing = (favs.filter { it in perApp } + perApp.keys.filter { it !in favs }).flatMap { perApp.getValue(it) }
            // One row per channel the user wants to see. Untouched, that is every row of a favorite app.
            val channelRows = ArrayList<ChannelRow>()
            for (pkg in offering) {
                for (channel in offer) {
                    if (channel.pkg != pkg || !(prefs.rowChoice(channel.key) ?: (pkg in favs))) continue
                    val title = (labels[pkg] ?: pkg) + ": " + channel.name
                    val programs = Data.programs(Data.programsOf(this, channel.id).rows, title)
                    if (programs.isNotEmpty()) channelRows.add(ChannelRow(title, programs, pkg, channel.name, channel.key))
                }
            }
            Log.i(TAG, "loaded: ${found.size} apps, ${favs.size} favorites, ${channels.rows.size} channels, ${offer.size} offered by ${offering.size} apps, ${continuing.size} to continue, ${channelRows.size} channel rows, listings ${if (granted) "granted" else "NOT granted"}")
            ui.post {
                // A later asking has overtaken this one: its answer is the one to show.
                if (isDestroyed || turn != loading) return@post
                val before = apps
                val favoritesBefore = favorites
                apps = found
                favorites = favs
                offered = offer
                offeringApps = offering
                continuingApps = begun.map { it.pkg }.toSet()
                fillRows(continuing, channelRows)
                if (before.map { it.pkg + it.label } != found.map { it.pkg + it.label } || favoritesBefore != favs) refreshApps(before, favoritesBefore)
            }
        }
    }

    private fun fillRows(continuing: List<Program>, channelRows: List<ChannelRow>) {
        lastContinuing = continuing
        lastChannels = channelRows
        // While the favorites are being arranged the rows stay as they are, held tile and all.
        // What came in meanwhile is shown when arranging ends.
        if (arranging && rows.childCount > 0) {
            fillLater = true
            return
        }
        // Nothing new to show: leave the screen alone. Building every row anew each time the
        // apps were asked again made the picture flicker for no reason (16.11.2026).
        val shows = prefs.knowsHold.toString() + favorites.joinToString(",") + "|" +
            continuing.joinToString(",") { it.pkg + it.title + it.positionMs } + "|" +
            channelRows.joinToString(";") { row -> row.title + ":" + row.programs.take(20).joinToString(",") { it.intentUri ?: it.title } }
        if (filledOnce && shows == shown && rows.childCount > 0) return
        shown = shows
        val turn = ++filling
        arranging = false
        held = null
        handles.clear()
        bar.animate().cancel()
        bar.alpha = 1f

        // The first time after the screen was built the focus belongs on the first favorite,
        // wherever Android put it while the rows were still empty.
        val hadFocus = rows.hasFocus() || currentFocus == null || !filledOnce
        // Where the focus stood, by the name of its row and its place in it, to put it back there.
        // Coming back from a video changes what "Continue watching" holds; that must not throw
        // someone who was choosing in a lower row back to the first favorite.
        val stoodIn = (0 until rows.childCount).map { rows.getChildAt(it) }.filterIsInstance<Section>().firstOrNull { it.hasFocus() }
        // On a screen built anew there is nothing to stand in; then it is what was taken along.
        val stoodKey = stoodIn?.key ?: carryKey
        val stoodAt = stoodIn?.row?.let { it.indexOfChild(it.focusedChild) } ?: if (stoodIn == null && carryKey != null) carryAt else -1
        carryKey = null
        filledOnce = true
        posters.clear()
        covered.clear()
        refilling = true
        rows.removeAllViews()
        if (stoodKey == null || stoodKey == FAVORITES) rows.toTop()

        val favoriteRow = Section(this, getString(R.string.favorites), symbol = R.drawable.ic_star_line).apply { key = FAVORITES }
        val byPkg = apps.associateBy { it.pkg }
        favorites.mapNotNull { byPkg[it] }.forEach { favoriteRow.row.addView(appTile(it)) }
        favoriteRow.row.addView(allAppsTile())
        // Holding OK is the one thing here nobody finds by trying. It is said until it was done once.
        if (!prefs.knowsHold) favoriteRow.say(getString(R.string.favorites), null, getString(R.string.hold_hint), marked = false)
        addSection(favoriteRow)
        syncMarks()

        // The rows below are built one per frame, the first two at once. All of them in one go is
        // some two hundred tiles and held the screen for a moment.
        val later = ArrayList<Pair<String, () -> Section>>()
        if (continuing.isNotEmpty()) later.add(CONTINUE to {
            val section = Section(this, getString(R.string.continue_watching), symbol = R.drawable.ic_play_circle)
            continuing.take(20).forEach { section.row.addView(programTile(it, 384, 216, large = true, rowKey = null)) }
            section
        })
        for (channel in channelRows) later.add(channel.title to {
            // The app shows as its own icon, its name stands back: what the row holds comes first.
            // An app with one row only, or a row named like its app, is named once (no "Netflix: Netflix").
            val app = labels[channel.pkg] ?: channel.pkg
            val alone = offered.count { it.pkg == channel.pkg } == 1 || channel.name.equals(app, ignoreCase = true)
            val section = Section(this, if (alone) app else channel.name, if (alone) null else app, picture = appIcon(channel.pkg))
            channel.programs.take(20).forEach { section.row.addView(programTile(it, 304, 168, large = false, rowKey = channel.key)) }
            // A row ends in a way on, not in nothing: the app itself has more of the same.
            moreTile(channel.pkg, app, 304, 168)?.let(section.row::addView)
            section
        })
        val mayFocus = hadFocus && overlays.isEmpty()
        fun add(at: Int) {
            val (key, make) = later[at]
            val section = make().apply { this.key = key }
            addSection(section)
            if (mayFocus && key == stoodKey) section.row.getChildAt(stoodAt.coerceIn(0, section.row.childCount - 1))?.requestFocus()
        }
        // At once: the first two, and everything down to the row the focus stood in.
        val atOnce = maxOf(2, later.indexOfFirst { it.first == stoodKey } + 1).coerceAtMost(later.size)
        for (at in 0 until atOnce) add(at)
        fun next(at: Int) {
            if (at >= later.size || turn != filling || isDestroyed) return
            add(at)
            tendPictures()
            rows.post { next(at + 1) }
        }
        rows.post { next(atOnce) }

        if (mayFocus && (stoodKey == null || stoodKey == FAVORITES || later.none { it.first == stoodKey })) {
            val row = favoriteRow.row
            if (stoodKey == FAVORITES && stoodAt >= 0) row.getChildAt(stoodAt.coerceAtMost(row.childCount - 1))?.requestFocus() else focusHome()
        }
        refilling = false
        // The shelf stands as it stood, up or down, and the rows show accordingly. Coming back
        // from a video one is where one was: same row, same tile, shelf up (17.11.2026).
        showRows()
        tendPictures()
    }

    /** True for the moment in which the rows are taken away and built anew. */
    private var refilling = false

    /** What the rows show at the moment, as one line of text, and a count of how often they were built. */
    private var shown = ""
    private var filling = 0
    private var fillLater = false

    private fun addSection(section: Section) {
        // While the shelf rests low, only the favorites are there. The rest comes up with it.
        // How much depends on where the shelf stands, not on where it is meant to go.
        if (rows.childCount >= 1) section.alpha = rowsShown()
        section.row.onMove = { tendPictures() }
        rows.addView(section, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun focusHome() {
        (rows.getChildAt(0) as? Section)?.row?.entry()?.requestFocus()
    }

    // ----- tiles -----

    /** [starred] marks an app that is among the favorites, where it stands in a list of all apps. */
    private fun appTile(app: AppEntry, starred: Boolean = false): Tile {
        val tile = Tile(this, 264, 148)
        val banner = banners[app.pkg]
        if (banner != null) tile.image.setImageBitmap(banner) else tile.name(app.label)
        tile.contentDescription = if (starred) getString(R.string.tile_favorite, app.label) else app.label
        tile.tag = app.pkg
        if (starred) tile.addView(badge(R.drawable.ic_star), badgePlace())
        tile.setOnClickListener { open(app.launch) }
        tile.setOnLongClickListener {
            openAppMenu(app, tile)
            true
        }
        return tile
    }

    /**
     * A small sign in the corner of a tile. Dark glass with a white sign on every banner: in the
     * accent it fought with the brands' own colors, and a dozen of them made the row loud.
     */
    private fun badge(symbol: Int) = FrameLayout(this).apply {
        background = plate(0xB3101010.toInt(), S.f(16f), 0x33FFFFFF, S.px(1))
        addView(icon(context, symbol, 18, Color.WHITE), FrameLayout.LayoutParams(S.px(18), S.px(18), Gravity.CENTER))
    }

    private fun badgePlace() = FrameLayout.LayoutParams(S.px(32), S.px(32), Gravity.TOP or Gravity.END).apply {
        topMargin = S.px(10)
        rightMargin = S.px(10)
    }

    // ----- arranging the favorites -----

    private var arranging = false
    private var held: Tile? = null
    private var orderChanged = false
    private val slides = HashMap<View, android.animation.ObjectAnimator>()

    private fun favoriteSection() = rows.getChildAt(0) as? Section

    /**
     * A mode of its own for putting the favorites in order, instead of a menu for every single
     * step: OK picks an app up, left and right carry it along the row, OK puts it down, and the
     * next one can follow. Back ends it.
     */
    private fun startArrange(pkg: String) {
        while (closeTop()) Unit
        val section = favoriteSection() ?: return
        arranging = true
        orderChanged = false
        rows.toTop()
        (section.row.findViewWithTag<View>(pkg) ?: section.row.getChildAt(0))?.requestFocus()
        arrangeLook(section, true)
    }

    private val handles = ArrayList<View>()

    /**
     * A mode has to look like one. At first the row only got another heading, and it could not be
     * seen that one was still arranging: "All apps" would not open and nothing said why
     * (16.11.2026). Now everything that is not part of the mode steps back, the heading takes
     * the accent and says what the keys do, and every tile that can be moved carries a handle.
     */
    private fun arrangeLook(section: Section, on: Boolean) {
        if (on) section.say(getString(R.string.arranging_favorites), null, getString(R.string.arranging_hint), marked = true)
        else section.say(getString(R.string.favorites), null, null, marked = false)
        val rest = if (on) 0.28f else 1f
        val others = (1 until rows.childCount).map { rows.getChildAt(it) } + bar
        for (view in others) {
            if (Motion.allowed) view.animate().alpha(rest).setDuration(Motion.ms(Motion.MENU)).setInterpolator(Motion.easeOut).start() else view.alpha = rest
        }
        handles.forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        handles.clear()
        for (i in 0 until section.row.childCount) {
            val tile = section.row.getChildAt(i) as? Tile ?: continue
            if (tile.tag !is String) {
                // "All apps" is no favorite: it cannot be moved, and it cannot be opened while arranging.
                tile.alpha = rest
                tile.isFocusable = !on
                continue
            }
            tile.onLit = null
            if (!on) continue
            // The handle shows on the one tile the keys act on. On all nine it was nine signs for one fact.
            val handle = badge(R.drawable.ic_move).apply { visibility = if (tile.isFocused) View.VISIBLE else View.INVISIBLE }
            tile.onLit = { has -> handle.visibility = if (has) View.VISIBLE else View.INVISIBLE }
            tile.addView(handle, badgePlace())
            handles.add(handle)
        }
    }

    private fun putDown() {
        val tile = held ?: return
        held = null
        tile.lifted = false
        val row = favoriteSection()?.row ?: return
        val order = (0 until row.childCount).mapNotNull { row.getChildAt(it).tag as? String }
        if (order != favorites) {
            favorites = order
            prefs.favorites = order
            orderChanged = true
        }
    }

    private fun endArrange() {
        if (!arranging) return
        putDown()
        arranging = false
        favoriteSection()?.let { arrangeLook(it, false) }
        // The rows below follow the order of the favorites, so they are sorted anew.
        val waiting = fillLater
        fillLater = false
        if (orderChanged) load() else if (waiting) fillRows(lastContinuing, lastChannels)
    }

    /** Swaps the held tile with its neighbor. The focus stays on the held tile the whole time. */
    private fun carry(row: RowLayout, tile: Tile, by: Int) {
        val at = row.indexOfChild(tile)
        val neighbor = row.getChildAt(at + by) as? Tile ?: return
        if (neighbor.tag !is String) return
        row.removeView(neighbor)
        row.addView(neighbor, at)
        val step = (tile.tileWidth + S.px(24)).toFloat() * by
        slide(tile, -step)
        slide(neighbor, step)
        row.post { (row.parent as? RowScroller)?.bring(tile) }
    }

    /** A tile that has just jumped to a new place glides there from where it stood. */
    private fun slide(view: View, from: Float) {
        slides.remove(view)?.cancel()
        if (!Motion.allowed) {
            view.translationX = 0f
            return
        }
        val start = view.translationX + from
        view.translationX = start
        slides[view] = android.animation.ObjectAnimator.ofFloat(view, "translationX", start, 0f).apply {
            duration = Motion.ms(Motion.PAGE)
            interpolator = Motion.easeOut
            start()
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // A row that glides wants sixty pictures a second. The costly part of a moving background is
        // its glass, so that waits a moment, while the picture moves on.
        quietUntil = SystemClock.uptimeMillis() + 700
        // A remote with a menu key opens with it what OK held down opens.
        if (event.keyCode == android.view.KeyEvent.KEYCODE_MENU && !arranging && (overlays.isEmpty() || overlays.last() === appsView)) {
            if (event.action == android.view.KeyEvent.ACTION_UP) currentFocus?.performLongClick()
            return true
        }
        if (!arranging || overlays.isNotEmpty()) return super.dispatchKeyEvent(event)
        val row = favoriteSection()?.row ?: return super.dispatchKeyEvent(event)
        val down = event.action == android.view.KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (down && event.repeatCount == 0) {
                    val focused = currentFocus as? Tile
                    if (held != null) putDown()
                    else if (focused != null && focused.parent === row && focused.tag is String) {
                        held = focused
                        focused.lifted = true
                    }
                }
                return true
            }
            android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_ESCAPE -> {
                if (!down) if (held != null) putDown() else endArrange()
                return true
            }
            // Arranging happens in this one row.
            android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN -> return true
            android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val tile = held ?: return super.dispatchKeyEvent(event)
                if (down) carry(row, tile, if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun allAppsTile(): Tile {
        val tile = Tile(this, 264, 148)
        // A solid tile like the others. It was the only clear one, and when tiles got shadows the
        // rim of its own shadow showed through it as dark corners (16.11.2026).
        tile.image.background = plate(Look.TILE, S.f(24f), Look.LAYER_LINE, S.px(2))
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(icon(context, R.drawable.ic_grid, 40))
            addView(label(context, context.getString(R.string.all_apps), 26).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, S.px(8), 0, 0)
            })
        }
        tile.addView(box, FrameLayout.LayoutParams(MATCH_PARENT, tile.tileHeight))
        tile.setOnClickListener { openApps() }
        return tile
    }

    /** The last tile of a row an app offers: the app itself. */
    private fun moreTile(pkg: String, app: String, w: Int, h: Int): Tile? {
        val start = apps.firstOrNull { it.pkg == pkg }?.launch ?: return null
        val tile = Tile(this, w, h, 82)
        // A solid tile like the others: through a clear one the rim of its own shadow showed.
        tile.image.background = plate(Look.TILE, S.f(24f), Look.LAYER_LINE, S.px(2))
        tile.contentDescription = getString(R.string.more_in, app)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            appIcon(pkg)?.let { addView(ImageView(context).apply { setImageDrawable(it) }, LinearLayout.LayoutParams(S.px(56), S.px(56))) }
            addView(label(context, context.getString(R.string.more_in, app), 26).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(S.px(16), S.px(12), S.px(16), 0)
            })
        }
        tile.addView(box, FrameLayout.LayoutParams(MATCH_PARENT, tile.tileHeight))
        tile.setOnClickListener { open(start) }
        return tile
    }

    /** What one entry is, across the times an app reports it anew. */
    private fun entryKey(program: Program) = program.pkg + "|" + (program.intentUri ?: program.title)

    /**
     * The menu of a program, on OK held down. [rowKey] is the row of an app it stands in, null
     * in "Continue watching", where a single entry can be taken away: things nobody will finish.
     */
    private fun openProgramMenu(program: Program, anchor: View, rowKey: String?) {
        prefs.knowsHold = true
        val app = labels[program.pkg] ?: program.pkg
        val items = ArrayList<MenuItem>()
        items.add(MenuItem(getString(R.string.menu_open), symbol = R.drawable.ic_play) { anchor.performClick() })
        apps.firstOrNull { it.pkg == program.pkg }?.launch?.let { start ->
            items.add(MenuItem(getString(R.string.menu_open_app, app), symbol = R.drawable.ic_open) { open(start) })
        }
        if (rowKey == null) {
            items.add(MenuItem(getString(R.string.hide_entry), symbol = R.drawable.ic_hide) {
                prefs.hide(entryKey(program))
                load()
            })
            items.add(MenuItem(getString(R.string.nothing_from, app), symbol = R.drawable.ic_hide) {
                prefs.setRow(Channel.continuingKey(program.pkg), false)
                load()
            })
        } else {
            items.add(MenuItem(getString(R.string.hide_row), symbol = R.drawable.ic_hide) {
                prefs.setRow(rowKey, false)
                load()
            })
        }
        openMenu(anchor, items, width = 560, title = program.title)
    }

    private fun programTile(program: Program, w: Int, h: Int, large: Boolean, rowKey: String?): Tile {
        val tile = Tile(this, w, h, 82)
        val app = labels[program.pkg] ?: Data.appLabel(this, program.pkg)
        tile.contentDescription = program.title + ", " + app

        // The words stand under the picture. On it they lay over writing the picture already
        // carries, and needed a dark fade that took a third of every picture away.
        val title = label(this, program.title, if (large) 28 else 26, Look.TEXT_SOFT).apply {
            typeface = Display.text(context, 600, if (large) 28 else 26)
            // Two lines where the title is all there is to go by: a video's name is a sentence.
            maxLines = if (large) 1 else 2
            ellipsize = TextUtils.TruncateAt.END
        }
        tile.caption.setPadding(S.px(4), S.px(12), S.px(4), 0)
        tile.caption.addView(title)
        tile.onLit = { has -> title.setTextColor(if (has) Look.TEXT else Look.TEXT_SOFT) }
        if (large) {
            val rest = (program.durationMs - program.positionMs) / 60000
            val left = if (rest >= 90) getString(R.string.time_left_hours, rest / 60, rest % 60) else getString(R.string.time_left_minutes, rest)
            val second = listOfNotNull(program.episode, if (program.began) left else app).joinToString(", ")
            tile.caption.addView(label(this, second, 24, Look.TEXT_SOFT).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, S.px(4), 0, 0)
            })
            // Whose picture this is: the app's own icon, where the row holds many apps.
            appIcon(program.pkg)?.let { sign ->
                tile.addView(ImageView(this).apply { setImageDrawable(sign) }, FrameLayout.LayoutParams(S.px(40), S.px(40)).apply {
                    leftMargin = S.px(14)
                    topMargin = S.px(14)
                })
            }
        }
        if (large && program.began) {
            // How far it was watched lies on the picture's lower edge, on a dark track so it reads on any picture.
            val track = FrameLayout(this).apply { background = plate(0x99000000.toInt(), S.f(3f)) }
            val share = (program.positionMs.toFloat() / program.durationMs).coerceIn(0f, 1f)
            track.addView(View(this).apply { background = plate(Color.WHITE, S.f(3f)) }, FrameLayout.LayoutParams((S.px(w - 32) * share).toInt().coerceAtLeast(S.px(6)), S.px(6)))
            tile.addView(track, FrameLayout.LayoutParams(S.px(w - 32), S.px(6)).apply {
                leftMargin = S.px(16)
                topMargin = tile.tileHeight - S.px(18)
            })
        }

        program.poster?.let { posters[tile] = it }
        tile.setOnClickListener {
            val intent = try {
                program.intentUri?.let { Intent.parseUri(it, Intent.URI_INTENT_SCHEME) }
            } catch (e: Exception) {
                null
            } ?: packageManager.getLeanbackLaunchIntentForPackage(program.pkg)
            open(intent)
        }
        tile.setOnLongClickListener {
            openProgramMenu(program, tile, rowKey)
            true
        }
        return tile
    }

    /**
     * Pictures only where they can be seen soon: the rows around the focus, and in each of them
     * the tiles up to a little past the focus. Rows far away give their pictures back.
     */
    private fun tendPictures() {
        var focusRow = 0
        for (i in 0 until rows.childCount) if (rows.getChildAt(i).hasFocus()) focusRow = i
        for (i in 0 until rows.childCount) {
            val row = (rows.getChildAt(i) as? Section)?.row ?: continue
            val distance = kotlin.math.abs(i - focusRow)
            val reach = if (row.hasFocus()) row.indexOfChild(row.focusedChild) + 6 else 6
            for (j in 0 until row.childCount) {
                val tile = row.getChildAt(j) as? Tile ?: continue
                val uri = posters[tile] ?: continue
                if (distance <= 2 && j <= reach) loadCover(tile, uri) else if (distance > 3) dropCover(tile)
            }
        }
    }

    private fun loadCover(tile: Tile, uri: String) {
        if (!covered.add(tile)) return
        // "v2": pictures kept before 0.11 carry a dark fade for words that no longer stand on them.
        val key = uri + " " + tile.tileWidth + " v2"
        covers.get(key)?.let {
            tile.image.setImageBitmap(it)
            return
        }
        io.execute {
            val cover = try {
                Covers.kept(this, key) ?: Images.load(this, uri, tile.tileWidth)?.let { loaded ->
                    coverBitmap(loaded, tile.tileWidth, tile.tileHeight).also {
                        loaded.recycle()
                        Covers.keep(this, key, it)
                    }
                }
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "no memory for a picture")
                null
            } catch (e: Exception) {
                null
            }
            if (cover != null) covers.put(key, cover)
            ui.post {
                if (cover != null) {
                    if (tile in covered) tile.reveal(cover)
                } else {
                    // Not there this time: asked for again when the tile next comes near the focus.
                    covered.remove(tile)
                }
            }
        }
    }

    private fun dropCover(tile: Tile) {
        if (covered.remove(tile)) tile.image.setImageDrawable(null)
    }

    private fun open(intent: Intent?) {
        try {
            startActivity(intent!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        } catch (e: Exception) {
            Log.w(TAG, "could not open", e)
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_LONG).show()
            // Perhaps the app is gone: the list of apps is read again.
            load()
        }
    }

    private fun openSystemHome() {
        val other = Data.systemHome(this)
        if (other == null) {
            Toast.makeText(this, R.string.no_other_home, Toast.LENGTH_LONG).show()
            return
        }
        // Tells the Home key service that this visit is wanted. The Home button ends it.
        KeyState.visit(this)
        open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(other))
    }

    // ----- things that open over the screen -----

    private fun show(view: View, params: FrameLayout.LayoutParams, focus: View?) {
        openers.add(currentFocus)
        overlays.add(view)
        root.addView(view, params)
        root.modal = view
        (focus ?: view).requestFocus()
        syncMotion()
    }

    /** Closes what was opened last and gives the focus back to what opened it. */
    private fun closeTop(): Boolean {
        if (overlays.isEmpty()) return false
        val top = overlays.removeAt(overlays.size - 1)
        val opener = openers.removeAt(openers.size - 1)
        root.modal = overlays.lastOrNull()
        if (top === appsView) {
            appsView = null
            home.visibility = View.VISIBLE
        }
        if (top === sheet) {
            sheet = null
            sheetPage = null
            leave(top, sheetShade)
            sheetShade = null
        } else {
            root.removeView(top)
        }
        if (appsStale && overlays.lastOrNull() === appsView) {
            refreshApps(appsBeforeStale, favoritesBeforeStale)
        } else if (opener != null && opener.isAttachedToWindow) opener.requestFocus() else if (overlays.isEmpty()) focusHome()
        syncMotion()
        return true
    }

    /**
     * The settings leave the way they came, in half the time. The focus is already back on the
     * home screen meanwhile: leaving never keeps anyone waiting.
     */
    private fun leave(panel: View, shade: View?) {
        val from = root
        if (!Motion.allowed) {
            from.removeView(panel)
            shade?.let(from::removeView)
            return
        }
        panel.animate().cancel()
        panel.animate().translationX(S.f(32f)).alpha(0f).setDuration(Motion.ms(Motion.SHEET_OUT)).setInterpolator(Motion.easeOut)
            .withLayer().withEndAction { from.removeView(panel) }.start()
        (shade as? Backing)?.let { android.animation.ObjectAnimator.ofFloat(it, "depth", it.depth, 0f).setDuration(Motion.ms(Motion.SHEET_OUT)).start() }
        if (shade != null) tint(shade, 0, Motion.SHEET_OUT) { from.removeView(shade) }
    }

    /** Fades a shade in or out by its color. Fading the view itself would cost a layer the size of the screen. */
    private fun tint(shade: View, to: Int, real: Int, then: (() -> Unit)? = null) {
        val from = (shade.background as? android.graphics.drawable.ColorDrawable)?.color ?: 0
        if (!Motion.allowed) {
            shade.setBackgroundColor(to)
            then?.invoke()
            return
        }
        android.animation.ValueAnimator.ofArgb(from, to).apply {
            duration = Motion.ms(real)
            interpolator = Motion.easeOut
            addUpdateListener { shade.setBackgroundColor(it.animatedValue as Int) }
            if (then != null) addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = then()
            })
            start()
        }
    }

    /**
     * A menu. With a [title] it belongs to a tile and opens beside it, without one it drops out of
     * the button that opened it. An entry that chooses something closes the menu.
     */
    private fun openMenu(anchor: View, items: List<MenuItem>, width: Int = 480, title: String? = null) {
        val catcher = Backing(this).apply { isClickable = true }
        catcher.setOnClickListener { closeTop() }
        val panel = GlassPanel(this, blurred, S.f(24f), tint = Look.GLASS_MENU, sheen = true)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(S.px(8), S.px(8), S.px(8), S.px(8))
        }
        // What the menu belongs to stands at its head, set like every title here, with the family's
        // line under it, then what can be done with it (16.11.2026).
        val headH = if (title != null) 92 else 0
        if (title != null) {
            list.addView(label(this, title, 30).apply {
                typeface = Display.cut(context, 800, 100, 16)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.BOTTOM
                setPadding(S.px(16), 0, S.px(16), 0)
            }, LinearLayout.LayoutParams(MATCH_PARENT, S.px(56)))
            list.addView(familyLine(this).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(S.px(16), S.px(10), 0, S.px(20)) })
        }
        var first: View? = null
        for (item in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(S.px(16), 0, S.px(16), 0)
                focusLook(Color.TRANSPARENT, S.f(16f), Color.TRANSPARENT)
                item.symbol?.let { addView(icon(context, it, 32, Look.TEXT_SOFT).apply { (layoutParams as LinearLayout.LayoutParams).rightMargin = S.px(20) }) }
                addView(label(context, item.label, 28), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                item.value?.let { addView(label(context, it, 24, if (item.checked) Look.ACCENT else Look.TEXT_SOFT)) }
            }
            row.setOnClickListener {
                closeTop()
                item.action()
            }
            list.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, S.px(72)))
            if (first == null || item.checked) first = row
        }
        val place = IntArray(2)
        anchor.getLocationInWindow(place)
        val w = S.px(width)
        val whole = S.px(72 * items.size + 16 + headH)
        // A menu taller than the screen (many inputs, say) keeps 40 from its edges and scrolls, its rows sinking
        // into the glass at both ends (Kit, tv/STYLESHEET.md, "Content never ends at a cut", every list).
        val h = whole.coerceAtMost(screenH - S.px(80))
        if (h < whole) {
            val scroller = PageScroller(this, S.px(72), S.px(72)).apply { addView(list) }
            val upper = UpperFade(panel)
            scroller.setOnScrollChangeListener { _, _, y, _, _ -> upper.show(y) }
            panel.addView(scroller, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            panel.addView(upper, FrameLayout.LayoutParams(MATCH_PARENT, S.px(56), Gravity.TOP))
            panel.addView(LowerFade(panel), FrameLayout.LayoutParams(MATCH_PARENT, S.px(56), Gravity.BOTTOM))
        } else panel.addView(list)
        val left: Int
        val top: Int
        val fromAbove: Boolean
        if (title != null) {
            // The menu of a tile opens beside it, level with its upper edge: to the right where
            // there is room, else to the left. Below a tile there is too little screen left, and
            // above it the menu lay over the clock (16.11.2026).
            val gap = S.px(16)
            val right = place[0] + anchor.width + gap
            left = if (right + w <= screenW - S.px(40)) right else (place[0] - gap - w).coerceAtLeast(S.px(40))
            top = place[1].coerceAtMost(screenH - S.px(40) - h).coerceAtLeast(S.px(40))
            fromAbove = true
        } else {
            // A menu that drops out of a button hangs under it.
            left = place[0].coerceAtMost(screenW - S.px(40) - w).coerceAtLeast(S.px(40))
            val below = place[1] + anchor.height + S.px(8)
            fromAbove = below + h <= screenH - S.px(40)
            top = if (fromAbove) below else (place[1] - S.px(8) - h).coerceAtLeast(S.px(40))
        }
        catcher.addView(panel, FrameLayout.LayoutParams(w, h).apply {
            leftMargin = left
            topMargin = top
        })
        catcher.around(SoftShadow.floating(S.f(24f)), left, top, left + w, top + h)
        catcher.depth = 1f
        show(catcher, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT), first)
        // It grows out of what opened it: from the corner nearest to the opener, from 95 percent
        // and from transparent, never from nothing. It closes at once.
        if (Motion.allowed) {
            panel.pivotX = if (left + w / 2 > place[0] + anchor.width / 2) 0f else w.toFloat()
            panel.pivotY = if (fromAbove) 0f else h.toFloat()
            panel.scaleX = 0.95f
            panel.scaleY = 0.95f
            panel.alpha = 0f
            panel.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(Motion.ms(Motion.MENU)).setInterpolator(Motion.easeOut).withLayer().start()
            android.animation.ObjectAnimator.ofFloat(catcher, "depth", 0f, 1f).setDuration(Motion.ms(Motion.MENU)).start()
        }
    }

    private fun openInputs(anchor: View) {
        val items = ArrayList<MenuItem>()
        for (input in Data.inputs(this)) {
            items.add(MenuItem(input.label, input.state, input.live, R.drawable.ic_input) { open(input.open) })
        }
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.no_inputs, Toast.LENGTH_LONG).show()
            return
        }
        openMenu(anchor, items)
    }

    private fun openAppMenu(app: AppEntry, anchor: View) {
        prefs.knowsHold = true
        val at = favorites.indexOf(app.pkg)
        val items = ArrayList<MenuItem>()
        items.add(MenuItem(getString(R.string.menu_open), symbol = R.drawable.ic_play) { open(app.launch) })
        if (at >= 0) {
            if (favorites.size > 1) items.add(MenuItem(getString(R.string.arrange_favorites), symbol = R.drawable.ic_move) { startArrange(app.pkg) })
            items.add(MenuItem(getString(R.string.remove_favorite), symbol = R.drawable.ic_star_line) { setFavorites(favorites - app.pkg, app.pkg) })
        } else {
            items.add(MenuItem(getString(R.string.add_favorite), symbol = R.drawable.ic_star) { setFavorites(favorites + app.pkg, app.pkg) })
        }
        items.add(MenuItem(getString(R.string.app_info), symbol = R.drawable.ic_info) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg)))
        })
        openMenu(anchor, items, title = app.label)
    }

    /**
     * Saves the favorites and shows them at once. Where the change was made stays as it is: the
     * list of all apps is filled anew in place, it is not closed and opened again, and the focus
     * stays on the app that was changed.
     */
    private fun setFavorites(list: List<String>, pkg: String) {
        favorites = list
        prefs.favorites = list
        fillRows(lastContinuing, lastChannels)
        (appsView as? GlassPanel)?.let { fillApps(it, pkg, inAll = true)?.requestFocus() }
        // The rows of an app follow whether it is a favorite, so they are asked for again.
        load()
    }

    /**
     * Apps installed, removed or updated while this screen lives: the favorites and the list of all apps follow
     * at once. Before, they kept what they were at the last return to the home screen, and an app installed or
     * removed meanwhile was missing or still there (seen on a Grundig and the TCL, 06.12.2026). An update sends
     * "removed" and "added" in a row, so the apps are asked again once things are quiet for a moment.
     */
    private val packages = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            if (pkg == packageName) return
            // An updated app may bring another banner.
            banners.remove(pkg)
            ui.removeCallbacks(reloadApps)
            ui.postDelayed(reloadApps, 700)
        }
    }

    private val reloadApps = Runnable { load() }

    private var watchingPackages = false

    @android.annotation.SuppressLint("InlinedApi")
    private fun watchPackages() {
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        // Sent by the system alone; earlier versions ignore the flag.
        registerReceiver(packages, filter, RECEIVER_NOT_EXPORTED)
        watchingPackages = true
    }

    /** The list of all apps was due to be filled anew while something lay over it; done once it is on top again. */
    private var appsStale = false
    private var appsBeforeStale: List<AppEntry> = emptyList()
    private var favoritesBeforeStale: List<String> = emptyList()

    /**
     * Fills the open list of all apps anew after the apps changed, and keeps the focus where it stood: on the
     * same app in the same group, or, if that app went, on the one after it, else the one before.
     */
    private fun refreshApps(before: List<AppEntry>, favoritesBefore: List<String>) {
        val panel = appsView as? GlassPanel ?: return
        if (overlays.lastOrNull() !== panel) {
            if (!appsStale) {
                appsBeforeStale = before
                favoritesBeforeStale = favoritesBefore
            }
            appsStale = true
            return
        }
        appsStale = false
        val tile = generateSequence(panel.findFocus()) { it.parent as? View }.firstOrNull { it is Tile && it.tag is String }
        val pkg = tile?.tag as? String
        // The same app stands in both groups when it is a favorite; the second one is in the list of all.
        val inAll = pkg != null && (pkg !in favoritesBefore || panelTiles(panel).filter { it.tag == pkg }.indexOf(tile) == 1)
        val order = if (inAll) before.map { it.pkg } else favoritesBefore
        val now = if (inAll) apps.map { it.pkg }.toSet() else favorites.toSet()
        val target = when {
            pkg == null -> null
            pkg in now -> pkg
            else -> {
                val at = order.indexOf(pkg)
                order.drop(at + 1).firstOrNull { it in now } ?: order.take(maxOf(at, 0)).lastOrNull { it in now }
            }
        }
        fillApps(panel, target, inAll = inAll || target !in favorites)?.requestFocus()
    }

    private fun panelTiles(group: android.view.ViewGroup): List<View> = (0 until group.childCount).flatMap { i ->
        val child = group.getChildAt(i)
        if (child is Tile) listOf(child) else if (child is android.view.ViewGroup) panelTiles(child) else emptyList()
    }

    /** Every app, under a thicker sheet of glass. The home screen below is not drawn meanwhile. */
    private fun openApps(focusPkg: String? = null) {
        val panel = GlassPanel(this, blurred, 0f, tint = Look.GLASS_STRONG)
        val focus = fillApps(panel, focusPkg, inAll = false)
        appsView = panel
        show(panel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT), focus)
        home.visibility = View.INVISIBLE
        // The apps rise a little into place while they fade in, as one picture.
        val column = panel.getChildAt(0)
        if (motionAllowed() && column != null) {
            column.alpha = 0f
            column.translationY = S.f(24f)
            column.animate().alpha(1f).translationY(0f).setDuration(Motion.ms(Motion.PAGE)).setInterpolator(Motion.easeOut).withLayer().start()
        }
    }

    /**
     * Fills the sheet of all apps and says which tile the focus belongs on: [focusPkg] among the
     * favorites, or with [inAll] in the list of all apps, where every app has its place.
     */
    private fun fillApps(panel: GlassPanel, focusPkg: String?, inAll: Boolean): View? {
        panel.removeAllViews()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(S.px(96), S.px(56), S.px(96), S.px(8))
        }
        head.addView(backButton { closeTop() })
        head.addView(titled(getString(R.string.apps_title)).apply { setPadding(S.px(24), 0, S.px(32), 0) })
        head.addView(label(this, getString(R.string.apps_hint), 24, Look.TEXT_SOFT).apply { gravity = Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(WRAP_CONTENT, S.px(72)))
        column.addView(head)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, 0, 0, S.px(56))
        }
        var focus: View? = null
        fun grid(title: String, entries: List<AppEntry>, watch: Boolean, mark: Boolean = false) {
            if (entries.isEmpty()) return
            list.addView(label(this, title, 30).apply {
                typeface = Display.text(context, 600, 30)
                setPadding(S.px(96), S.px(24), 0, S.px(4))
            })
            for (chunk in entries.chunked(6)) {
                val line = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    clipChildren = false
                    clipToPadding = false
                    setPadding(S.px(96), S.px(12), 0, S.px(12))
                }
                for (app in chunk) {
                    val tile = appTile(app, starred = mark && app.pkg in favorites)
                    line.addView(tile)
                    if (focus == null || (watch && app.pkg == focusPkg)) focus = tile
                }
                list.addView(line)
            }
        }
        val byPkg = apps.associateBy { it.pkg }
        grid(getString(R.string.favorites), favorites.mapNotNull { byPkg[it] }, watch = !inAll)
        grid(getString(R.string.all_apps), apps, watch = inAll || favorites.none { it == focusPkg }, mark = true)

        val scroller = PageScroller(this, S.px(104), S.px(80)).apply {
            clipChildren = false
            addView(list)
        }
        // Rows scrolled up under the head sink into the glass there, as at the lower edge, instead of
        // ending at a cut (Kit, tv/STYLESHEET.md, "Content never ends at a cut"; sheets fade 40 at the top).
        val upper = UpperFade(panel)
        scroller.setOnScrollChangeListener { _, _, y, _, _ -> upper.show(y) }
        val window = FrameLayout(this)
        window.addView(scroller, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        window.addView(upper, FrameLayout.LayoutParams(MATCH_PARENT, S.px(40), Gravity.TOP))
        column.addView(window, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        panel.addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        panel.addView(LowerFade(panel), FrameLayout.LayoutParams(MATCH_PARENT, S.px(56), Gravity.BOTTOM))
        return focus
    }

    /**
     * The title of a sheet with the family's line under it, as one piece: the line begins where
     * the title begins and stands at the same distance from it everywhere. As a view of its own
     * under the whole head it slid away from the title wherever a back button made the head
     * taller, and stood under the button instead of the word (16.11.2026). The title is as
     * high as a back button, so the two sit on one line when they share a head.
     */
    private fun titled(text: String, fill: Boolean = false) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(label(context, text, 44, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(if (fill) MATCH_PARENT else WRAP_CONTENT, S.px(72)))
        addView(familyLine(context))
    }

    private fun backButton(action: () -> Unit) = FrameLayout(this).apply {
        // A rounded square, never a disc: the family draws no control as a circle or pill (Kit, tv/STYLESHEET.md, Rules, 06.12.2026).
        focusLook(Look.LAYER, S.f(20f))
        contentDescription = getString(R.string.back)
        layoutParams = LinearLayout.LayoutParams(S.px(72), S.px(72))
        addView(icon(context, R.drawable.ic_back, 32, Look.TEXT), FrameLayout.LayoutParams(S.px(32), S.px(32), Gravity.CENTER))
        setOnClickListener { action() }
    }

    // ----- settings -----

    private fun openSettings(page: String?, focusTag: String?, arrive: Boolean = true) {
        if (sheet == null) {
            val panel = GlassPanel(this, blurred, S.f(40f), tint = Look.GLASS_STRONG)
            sheet = panel
            // The home screen steps back behind a shade while the settings are open: two layers,
            // and no doubt which of them the remote is talking to.
            val shade = Backing(this).apply { setBackgroundColor(0) }
            sheetShade = shade
            root.addView(shade, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            show(panel, FrameLayout.LayoutParams(S.px(880), MATCH_PARENT, Gravity.END).apply {
                setMargins(S.px(40), S.px(40), S.px(40), S.px(40))
            }, null)
            // The sheet floats over the screen and casts the deepest shadow there is.
            panel.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> shade.around(SoftShadow.floating(S.f(40f)), l, t, r, b) }
            shade.depth = 1f
            if (arrive && Motion.allowed) android.animation.ObjectAnimator.ofFloat(shade, "depth", 0f, 1f).setDuration(Motion.ms(Motion.SHEET_IN)).start()
            // By day a breath is enough: more of it turned the bright picture grey.
            val dim = if (Look.light) 0x1F000000 else 0x52000000
            if (arrive) tint(shade, dim, Motion.SHEET_IN) else shade.setBackgroundColor(dim)
            // It comes in from the side it sits at. Built anew after a choice, it just stands there again.
            if (arrive && motionAllowed()) {
                panel.translationX = S.f(56f)
                panel.alpha = 0f
                panel.animate().translationX(0f).alpha(1f).setDuration(Motion.ms(Motion.SHEET_IN)).setInterpolator(Motion.easeOut).withLayer().start()
            }
        }
        fillSheet(page, focusTag)
    }

    /** Builds one page of the settings. A row has exactly one control: a switch, a choice or a way on. */
    private fun fillSheet(page: String?, focusTag: String?) {
        val panel = sheet ?: return
        val before = sheetPage
        chosenRow = null
        val turned = panel.childCount > 0 && before != page
        sheetPage = page
        panel.removeAllViews()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(S.px(40), S.px(32), S.px(40), S.px(24))
        }
        val titles = mapOf(
            "mode" to R.string.color_mode, "world" to R.string.colors, "wallpaper" to R.string.background, "glass" to R.string.glass,
            "rows" to R.string.rows_from_your_apps, "lightShift" to R.string.light_from, "darkShift" to R.string.dark_from,
            "accent" to R.string.accent, "photoEvery" to R.string.next_picture, "about" to R.string.about_andito, "clock" to R.string.clock,
            "privacy" to R.string.privacy, "licenses" to R.string.licenses,
        )
        val rowsApp = page?.takeIf { it.startsWith("rows:") }?.substringAfter(':')
        if (page != null) head.addView(backButton { fillSheet(parentOf(page), page) }.apply { (layoutParams as LinearLayout.LayoutParams).rightMargin = S.px(16) })
        head.addView(titled(rowsApp?.let { labels[it] ?: it } ?: getString(titles[page] ?: R.string.settings), fill = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        column.addView(head)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(S.px(40), 0, S.px(40), S.px(56))
        }
        // What the page is for, once, above its choices.
        intros[page]?.let { getString(it) }?.let {
            list.addView(label(this, it, 26, Look.TEXT_SOFT).apply {
                setLineSpacing(S.f(6f), 1f)
                setPadding(S.px(8), 0, S.px(8), S.px(24))
            })
        }
        when (page) {
            // A choice shows on the screen behind the sheet the moment it is made, so the entries need no words of their own.
            "mode" -> choice(list, "mode", prefs.mode, listOf(
                Triple("auto", getString(R.string.mode_auto), null), Triple("light", getString(R.string.mode_light), null), Triple("dark", getString(R.string.mode_dark), null),
            ), symbol = { mapOf("auto" to R.drawable.ic_contrast, "light" to R.drawable.ic_sunrise, "dark" to R.drawable.ic_moon)[it] }) { prefs.mode = it }
            "world" -> choice(list, "world", prefs.world, Worlds.all.map { Triple(it.id, it.name, null) }, swatch = { Worlds.of(it).tones }) { prefs.world = it }
            "accent" -> choice(
                list, "accent", prefs.accent,
                listOf(Triple("picture", getString(R.string.like_picture), null)) + Worlds.all.map { Triple(it.id, it.name, null) },
                swatch = { if (it == "picture") null else Worlds.of(it).tones },
                symbol = { if (it == "picture") R.drawable.ic_sparkle else null },
            ) { prefs.accent = it }
            "about" -> aboutPage(list)
            "privacy" -> words(list, privacyText)
            "licenses" -> words(list, licensesText)
            "wallpaper" -> {
                val own = Photos.list(this).size
                // The colors of the pictures stand with the pictures, above them: in the main list
                // they read as the colors of everything (18.11.2026). An own picture brings
                // its colors with it, there is no world to choose then.
                val drawn = prefs.wallpaper != "photos"
                if (drawn) group(list, getString(R.string.colors)) { card ->
                    settingRow(card, getString(R.string.colors), swatch = Worlds.of(prefs.world).tones, value = Worlds.of(prefs.world).name, tag = "world") { fillSheet("world", null) }
                }
                choice(list, "wallpaper", prefs.wallpaper, title = if (drawn) getString(R.string.pictures) else null, options = Wallpaper.names.map { Triple(it.first, it.second, null as String?) } + listOf(
                    Triple(
                        "photos", getString(R.string.my_pictures),
                        if (own > 0) getString(R.string.photos_in_folder, own, Photos.FOLDER) else getString(R.string.photos_where, Photos.FOLDER),
                    ),
                )) {
                    prefs.wallpaper = it
                    // Asked for at the moment it is needed, and only then.
                    if (it == "photos" && !Photos.allowed(this)) requestPermissions(arrayOf(Photos.permission()), 7)
                }
            }
            "photoEvery" -> choice(list, "photoEvery", prefs.photoEvery.toString(), turns.map { Triple(it.key.toString(), it.value, null) }) { prefs.photoEvery = it.toInt() }
            "glass" -> choice(list, "glass", prefs.glass, listOf(
                Triple("frosted", getString(R.string.glass_frosted), null), Triple("soft", getString(R.string.glass_soft), null), Triple("clear", getString(R.string.glass_clear), null),
            )) { prefs.glass = it }
            "lightShift" -> choice(list, "lightShift", prefs.lightShift.toString(), shifts()) { prefs.lightShift = it.toInt() }
            "darkShift" -> choice(list, "darkShift", prefs.darkShift.toString(), shifts()) { prefs.darkShift = it.toInt() }
            "clock" -> choice(list, "clock", prefs.clock, clocks.map { Triple(it.key, it.value, null) }) { prefs.clock = it }
            "rows" -> rowApps(list)
            else -> if (rowsApp != null) rowsOf(list, rowsApp) else mainSettings(list)
        }
        // A page that is only text holds no control, so the remote could not scroll it (Leon, 08.12.2026): the Kit's
        // reading pane takes the focus for its text instead, Down scrolls, Up at its top goes back to the head.
        // Andito draws the fades itself, so the pane only knows the strips they cover.
        val reading = page == "privacy" || page == "licenses"
        val scroller = if (reading) {
            ReadingPane(this).scale(S.f(1f)).edges(0, 0).covered(40, 56).ink(Look.TEXT).apply { addView(list) }
        } else {
            PageScroller(this, S.px(72), S.px(72)).apply { addView(list) }
        }
        // What is scrolled away sinks into the glass under the title, as it does at the lower edge.
        val upper = UpperFade(panel)
        scroller.setOnScrollChangeListener { _, _, y, _, _ -> upper.show(y) }
        val window = FrameLayout(this)
        window.addView(scroller, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        window.addView(upper, FrameLayout.LayoutParams(MATCH_PARENT, S.px(40), Gravity.TOP))
        column.addView(window, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        panel.addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // A long list sinks into the lower edge of the glass instead of ending in the middle of a row.
        panel.addView(LowerFade(panel), FrameLayout.LayoutParams(MATCH_PARENT, S.px(56), Gravity.BOTTOM))
        flipped = null
        // A page opened anew starts at the top, on its first row (Kit, tv/STYLESHEET.md, Rules, 06.12.2026).
        // Only going back lands on the row one came from ([focusTag]). The one exception: a page that
        // is nothing but a choice opens on the entry that is chosen. Background is more than that,
        // its colors stand above the pictures: opened on the chosen picture, Leon stood low in the
        // page with no quick way up (06.12.2026).
        val onlyChoice = page != null && page != "wallpaper"
        val target = focusTag?.let { list.findViewWithTag<View>(it) }?.takeIf { it.isFocusable }
            ?: chosenRow?.takeIf { onlyChoice && it.isFocusable } ?: firstFocusable(list)
        (target ?: panel).requestFocus()
        // Another page comes from the side it lies on: deeper from the right, back from the left.
        // The same page filled again, after a switch, stands still.
        if (turned && Motion.allowed) {
            val deeper = depthOf(page) > depthOf(before)
            column.translationX = S.f(if (deeper) 32f else -32f)
            column.alpha = 0f
            column.animate().translationX(0f).alpha(1f).setDuration(Motion.ms(Motion.PAGE)).setInterpolator(Motion.easeOut).withLayer().start()
        }
    }

    /** How often the next own picture takes its turn, in minutes. */
    private val turns get() = linkedMapOf(
        10 to getString(R.string.turn_10), 60 to getString(R.string.turn_60), 1440 to getString(R.string.turn_1440), 0 to getString(R.string.turn_never),
    )

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Allowed or not, the screen is built anew: with the pictures, or with Bloom standing in.
        if (requestCode == 7) rebuild("wallpaper", "photos", reopen = sheet != null)
        // Allowed, the rows of the apps are read at once; the Setup page shows the new state.
        if (requestCode == 8) {
            if (listingsAllowed()) load()
            if (sheet != null) rebuild("about", "listings", reopen = true) else ui.postDelayed({ if (!isDestroyed) askHome() }, 600)
        }
    }

    private fun depthOf(page: String?): Int = if (page == null) 0 else 1 + depthOf(parentOf(page))

    /**
     * A shift in words, the way it is chosen. No time of day: what is set is "two hours earlier",
     * and at what minute that falls today tells the user nothing he can use (16.11.2026).
     */
    private fun shiftName(minutes: Int): String {
        if (minutes == 0) return getString(R.string.shift_with_sun)
        val far = kotlin.math.abs(minutes)
        val hours = far / 60
        val rest = far % 60
        val span = listOfNotNull(
            if (hours > 0) resources.getQuantityString(R.plurals.shift_hours, hours, hours) else null,
            if (rest > 0) getString(R.string.shift_minutes, rest) else null,
        ).joinToString(" ")
        return getString(if (minutes < 0) R.string.shift_earlier else R.string.shift_later, span)
    }

    private fun shifts(): List<Triple<String, String, String?>> =
        listOf(-120, -90, -60, -30, 0, 30, 60, 90, 120).map { Triple(it.toString(), shiftName(it), null) }

    /**
     * What a page is for, said once at its top. The row that leads to a page carries its name and
     * its present value and nothing else: the explanation waits where it is needed, and the list
     * of settings stays a list (16.11.2026: the settings looked crammed with text).
     */
    private val intros = mapOf(
        "mode" to R.string.intro_mode,
        "lightShift" to R.string.intro_light_shift,
        "darkShift" to R.string.intro_dark_shift,
        "world" to R.string.intro_world,
        "accent" to R.string.intro_accent,
        "wallpaper" to R.string.intro_wallpaper,
        "photoEvery" to R.string.intro_photo_every,
        "glass" to R.string.intro_glass,
        "rows" to R.string.intro_rows,
        "about" to R.string.intro_about,
    )

    private val appIcons = HashMap<String, Bitmap>()

    /**
     * An app's own icon, with the corners rounded. Some apps bring a rounded icon and some a plain
     * square; side by side that looked like two kinds of thing (16.11.2026). Drawn once per app.
     */
    private fun appIcon(pkg: String): android.graphics.drawable.Drawable? = try {
        val kept = appIcons[pkg] ?: run {
            val icon = packageManager.getApplicationIcon(pkg)
            val size = S.px(64)
            roundedBitmap(size, size, size * 0.24f) { canvas ->
                icon.setBounds(0, 0, size, size)
                icon.draw(canvas)
            }.also { appIcons[pkg] = it }
        }
        android.graphics.drawable.BitmapDrawable(resources, kept).apply { isFilterBitmap = true }
    } catch (e: Exception) {
        null
    }

    private val clocks get() = linkedMapOf(
        "stacked" to getString(R.string.clock_stacked), "wide" to getString(R.string.clock_wide), "small" to getString(R.string.clock_small),
    ) + FaceClock.names

    private fun firstFocusable(group: View): View? = group.getFocusables(View.FOCUS_DOWN).firstOrNull()

    private fun mainSettings(list: LinearLayout) {
        val modes = mapOf("auto" to getString(R.string.mode_auto), "light" to getString(R.string.mode_light), "dark" to getString(R.string.mode_dark))
        val pictures = Wallpaper.names.toMap() + ("photos" to getString(R.string.my_pictures))
        val own = prefs.wallpaper == "photos"
        // Every row: a symbol, its name, its present value. What a setting means stands on its page.
        group(list, getString(R.string.general)) { card ->
            settingRow(card, getString(R.string.color_mode), symbol = R.drawable.ic_contrast, value = modes[prefs.mode], tag = "mode") { fillSheet("mode", null) }
            // When the day turns is only a question while the mode follows the day.
            if (prefs.mode == "auto") {
                settingRow(card, getString(R.string.light_from), symbol = R.drawable.ic_sunrise, value = shiftName(prefs.lightShift), tag = "lightShift") { fillSheet("lightShift", null) }
                settingRow(card, getString(R.string.dark_from), symbol = R.drawable.ic_moon, value = shiftName(prefs.darkShift), tag = "darkShift") { fillSheet("darkShift", null) }
            }
            settingRow(
                card, getString(R.string.accent),
                symbol = if (prefs.accent == "picture") R.drawable.ic_sparkle else null,
                swatch = if (prefs.accent == "picture") null else Worlds.of(prefs.accent).tones,
                value = if (prefs.accent == "picture") getString(R.string.like_picture) else Worlds.of(prefs.accent).name, tag = "accent",
            ) { fillSheet("accent", null) }
        }
        group(list, getString(R.string.background)) { card ->
            // The colors of the drawn pictures are chosen on this page too, above the pictures.
            settingRow(card, getString(R.string.picture), symbol = R.drawable.ic_picture, value = pictures[prefs.wallpaper], tag = "wallpaper") { fillSheet("wallpaper", null) }
            if (own) settingRow(card, getString(R.string.next_picture), symbol = R.drawable.ic_clock, value = turns[prefs.photoEvery], tag = "photoEvery") { fillSheet("photoEvery", null) }
            settingRow(card, getString(R.string.glass), symbol = R.drawable.ic_layers, value = mapOf("frosted" to R.string.glass_frosted, "soft" to R.string.glass_soft, "clear" to R.string.glass_clear)[prefs.glass]?.let { getString(it) }, tag = "glass") { fillSheet("glass", null) }
            settingRow(card, getString(R.string.moving_picture), symbol = R.drawable.ic_sparkle, toggle = prefs.motion, tag = "motion") {
                prefs.motion = !prefs.motion
                fillSheet(null, "motion")
                rebuildSoon()
            }
        }
        group(list, getString(R.string.home_screen)) { card ->
            settingRow(card, getString(R.string.continue_watching), symbol = R.drawable.ic_play_circle, toggle = prefs.showContinue, tag = "showContinue") {
                prefs.showContinue = !prefs.showContinue
                fillSheet(null, "showContinue")
                load()
            }
            // On only when it really works: switched on and the TV lets this app see what plays.
            val hearing = prefs.nowPlaying && nowPlaying?.allowed() == true
            settingRow(card, getString(R.string.now_playing), symbol = R.drawable.ic_play, toggle = hearing, tag = "nowPlaying") {
                if (hearing) prefs.nowPlaying = false else {
                    prefs.nowPlaying = true
                    if (nowPlaying?.allowed() != true) allowNowPlaying()
                }
                syncNowPlaying()
                if (overlays.lastOrNull() === sheet) fillSheet(null, "nowPlaying")
            }
            settingRow(card, getString(R.string.rows_from_your_apps), symbol = R.drawable.ic_rows, tag = "rows") { fillSheet("rows", null) }
            settingRow(card, getString(R.string.clock), symbol = R.drawable.ic_clock, value = clocks[prefs.clock] ?: getString(R.string.clock_stacked), tag = "clock") { fillSheet("clock", null) }
            // Set once and then left alone, so it stands last, not at the top of the settings (18.11.2026).
            // On only when it really works: the setting and the accessibility service together.
            val asHome = prefs.useAsHome && serviceOn()
            settingRow(card, getString(R.string.use_as_home), symbol = R.drawable.ic_home, toggle = asHome, tag = "useAsHome") {
                val open = overlays.size
                if (asHome) turnHomeOff() else turnHomeOn()
                // Not while the steps to switch it on stand over the page: they keep the focus.
                if (overlays.size == open) fillSheet(null, "useAsHome")
            }
        }
        group(list, getString(R.string.tv)) { card ->
            settingRow(card, getString(R.string.system_settings), symbol = R.drawable.ic_tv, tag = "system") {
                open(Intent(Settings.ACTION_SETTINGS))
            }
            settingRow(card, getString(R.string.tv_own_home), symbol = R.drawable.ic_exit, value = getString(R.string.open_once), tag = "systemHome") {
                openSystemHome()
            }
        }
        group(list, getString(R.string.about)) { card ->
            val ready = Updates.ready(this, prefs)
            // The one row that leads to a found update carries the point and names the version (Kit, "A found update
            // shows where one looks for it"); on its page the update is the first row.
            settingRow(
                card, getString(R.string.about_andito), symbol = R.drawable.ic_info,
                value = if (ready) getString(R.string.update_ready_named, prefs.updateName) else version(), tag = "about", marked = ready,
            ) { fillSheet("about", null) }
        }
    }

    /**
     * About, after the family's standard (EsteemWorks.Kit, STANDARD.md, section 10): name and version, updates, the
     * family's app manager, what the app needs from the TV, privacy and licenses one click away, the wordmark.
     */
    private fun aboutPage(list: LinearLayout) {
        val ready = Updates.ready(this, prefs)
        val manager = Updates.managerInstalled(this)
        // Every control first, by relevance; what the remote does not reach comes after them as plain
        // facts (Kit, tv/STYLESHEET.md, Rules and Readouts, 06.12.2026). The version is the update row's
        // subtitle: before, it stood in a card of its own above it, and the focus skipped that card.
        val versionLine = getString(R.string.version, version())
        group(list, getString(R.string.updates)) { card ->
            when {
                updating -> settingRow(card, getString(R.string.loading), versionLine, symbol = R.drawable.ic_sparkle, tag = "update", way = false) {}
                // With the manager on the TV it installs Andito's updates, so it stays their installer.
                ready && manager -> settingRow(card, getString(R.string.update_ready), getString(R.string.update_ready_manager, prefs.updateName) + "\n" + versionLine, symbol = R.drawable.ic_sparkle, tag = "update") {
                    if (!Updates.openManager(this)) Toast.makeText(this, R.string.manager_not_open, Toast.LENGTH_LONG).show()
                }
                ready -> settingRow(card, getString(R.string.update_to, prefs.updateName), updateLine() + "\n" + versionLine, symbol = R.drawable.ic_sparkle, tag = "update") {
                    runUpdate(packageName, Updates.REPO)
                }
                else -> settingRow(
                    card, getString(R.string.look_now),
                    if (prefs.updateChecked > 0) versionLine + "\n" + getString(R.string.last_looked, lookedWhen(prefs.updateChecked)) else versionLine,
                    symbol = R.drawable.ic_search, value = if (prefs.updateChecked > 0) getString(R.string.up_to_date) else null, tag = "update",
                ) { lookNow() }
            }
            // One switch, "Update automatically", on by default (Kit, tv/STYLESHEET.md, "Updates install on their own").
            val detail = if (manager) R.string.update_automatically_manager else R.string.update_automatically_detail
            settingRow(card, getString(R.string.update_automatically), getString(detail), symbol = R.drawable.ic_clock, toggle = prefs.updates, tag = "updates") {
                prefs.updates = !prefs.updates
                UpdateJob.schedule(this)
                fillSheet("about", "updates")
            }
        }
        group(list, getString(R.string.esteemworks_apps)) { card ->
            if (manager) settingRow(card, getString(R.string.esteemworks_apps), getString(R.string.manager_detail), symbol = R.drawable.ic_grid, tag = "family") {
                if (!Updates.openManager(this)) Toast.makeText(this, R.string.manager_not_open, Toast.LENGTH_LONG).show()
            }
            else settingRow(card, getString(R.string.get_esteemworks), getString(R.string.get_esteemworks_detail), symbol = R.drawable.ic_grid, tag = "family") {
                runUpdate(Updates.MANAGER, Updates.MANAGER_REPO)
            }
        }
        // What this screen needs from the TV. What is still missing is a row that sets it up; what
        // is given already is a fact at the end. When the TV's own home screen shows up one day,
        // the reason stands here.
        val service = serviceOn() && prefs.useAsHome
        val listings = listingsAllowed()
        val hears = nowPlaying?.allowed() == true
        val photos = Photos.allowed(this)
        if (!service || !listings || !hears) group(list, getString(R.string.setup)) { card ->
            if (!service) settingRow(card, getString(R.string.home_button), getString(R.string.select_to_set_up), symbol = R.drawable.ic_home, value = getString(R.string.off), tag = "homeButton") { turnHomeOn() }
            if (!listings) settingRow(card, getString(R.string.rows_from_apps), getString(R.string.select_to_allow), symbol = R.drawable.ic_rows, value = getString(R.string.not_allowed), tag = "listings") { askListings() }
            if (!hears) settingRow(card, getString(R.string.now_playing), getString(R.string.select_to_allow), symbol = R.drawable.ic_play, value = getString(R.string.not_allowed), tag = "nowPlayingAccess") { allowNowPlaying() }
        }
        group(list, getString(R.string.privacy_and_licenses)) { card ->
            settingRow(card, getString(R.string.privacy), symbol = R.drawable.ic_hide, tag = "privacy") { fillSheet("privacy", null) }
            settingRow(card, getString(R.string.licenses), symbol = R.drawable.ic_info, tag = "licenses") { fillSheet("licenses", null) }
        }
        facts(list, getString(R.string.about), listOfNotNull(
            "Andito Launcher" to version(),
            if (service) getString(R.string.home_button) to getString(R.string.on) else null,
            if (listings) getString(R.string.rows_from_apps) to getString(R.string.allowed) else null,
            if (hears) getString(R.string.now_playing) to getString(R.string.allowed) else null,
            getString(R.string.own_pictures) to getString(if (photos) R.string.allowed else R.string.not_asked_yet),
            getString(R.string.source_code) to "github.com/${Updates.REPO}",
        ))
        // The family by its wordmark, never on the icon.
        list.addView(ImageView(this).apply {
            setImageResource(if (Look.light) R.drawable.esteemworks_wordmark_light else R.drawable.esteemworks_wordmark_dark)
            scaleType = ImageView.ScaleType.FIT_START
            adjustViewBounds = true
            contentDescription = "EsteemWorks"
        }, LinearLayout.LayoutParams(WRAP_CONTENT, S.px(40)).apply {
            topMargin = S.px(40)
            leftMargin = S.px(8)
        })
    }

    /** A page of text, paragraph by paragraph. */
    private fun words(list: LinearLayout, text: String) {
        for (paragraph in text.split("\n\n")) {
            list.addView(label(this, paragraph, 26, Look.TEXT_SOFT).apply {
                setLineSpacing(S.f(6f), 1f)
                setPadding(S.px(8), 0, S.px(8), S.px(24))
            })
        }
    }

    private val privacyText get() = listOf(
        getString(R.string.privacy_1),
        getString(R.string.privacy_2, Photos.FOLDER),
        getString(R.string.privacy_3),
        getString(R.string.privacy_4),
        getString(R.string.privacy_7),
        getString(R.string.privacy_5),
        getString(R.string.privacy_6, "github.com/${Updates.REPO}"),
    ).joinToString("\n\n")

    private val licensesText get() = listOf(
        getString(R.string.licenses_1),
        getString(R.string.licenses_2),
        getString(R.string.licenses_3),
        getString(R.string.licenses_4),
        getString(R.string.licenses_5),
        getString(R.string.licenses_6, "github.com/${Updates.REPO}"),
    ).joinToString("\n\n")

    /** While an update or the manager is being loaded and checked. */
    private var updating = false

    /** Under "Update to": where the found update stands, and why it waits where Android would ask. */
    private fun updateLine(): String = getString(
        when (prefs.updateWaits) {
            Updates.WAITS_CONFIRM -> R.string.update_waits_confirm
            Updates.WAITS_ALLOW -> R.string.update_waits_allow
            Updates.WAITS_ANDROID -> R.string.update_waits_android
            Updates.WAITS_FAILED -> R.string.update_waits_failed
            else -> if (UpdateJob.mine(this, prefs)) R.string.update_waits_rest else R.string.from_github_checked
        },
    )

    private fun lookedWhen(time: Long): String = when (val days = ((System.currentTimeMillis() - time) / 86_400_000L).toInt()) {
        0 -> getString(R.string.looked_today)
        1 -> getString(R.string.looked_yesterday)
        else -> getString(R.string.looked_days_ago, days)
    }

    /** Asks GitHub at once, from About. */
    private fun lookNow() {
        if (updating) return
        updating = true
        fillSheet("about", "update")
        io.execute {
            val found = Updates.check(this, prefs)
            ui.post {
                updating = false
                if (found == null) Toast.makeText(this, R.string.github_unreachable, Toast.LENGTH_LONG).show()
                if (sheet != null && sheetPage == "about") fillSheet("about", "update")
            }
        }
    }

    /**
     * Loads the newest release of [repo], checks it and lets Android install it: Andito itself, or the family's
     * app manager. Android may first ask to allow Andito to install apps; then this is chosen again.
     */
    private fun runUpdate(pkg: String, repo: String) {
        if (updating) return
        if (!Updates.mayInstall(this)) {
            Toast.makeText(this, R.string.allow_install, Toast.LENGTH_LONG).show()
            return
        }
        updating = true
        fillSheet("about", "update")
        io.execute {
            val release = Updates.check(this, prefs, repo)
            val problem = when {
                release == null -> getString(R.string.github_unreachable)
                pkg == packageName && release.code <= Updates.ownCode(this) -> getString(R.string.andito_up_to_date)
                else -> Updates.install(this, release, pkg)
            }
            ui.post {
                updating = false
                if (problem != null) Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
                if (sheet != null && sheetPage == "about") fillSheet("about", if (pkg == packageName) "update" else "family")
            }
        }
    }

    private fun version(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    /** The page above a page, where Back leads. */
    private fun parentOf(page: String): String? = when {
        page.startsWith("rows:") -> "rows"
        page == "world" -> "wallpaper"
        page == "privacy" || page == "licenses" -> "about"
        else -> null
    }

    private fun rowShown(pkg: String, key: String) = prefs.rowChoice(key) ?: (key == Channel.continuingKey(pkg) || pkg in favorites)

    /** What an app can show on the home screen: its share of "Continue watching" and its own rows. */
    private fun rowKeys(pkg: String): List<String> =
        (if (prefs.showContinue && pkg in continuingApps) listOf(Channel.continuingKey(pkg)) else emptyList()) +
            offered.filter { it.pkg == pkg }.map { it.key }

    /** Every app that offers rows, with how many of them are on. */
    private fun rowApps(list: LinearLayout) {
        val pkgs = (offeringApps + continuingApps.filter { it !in offeringApps && labels.containsKey(it) }).filter { rowKeys(it).isNotEmpty() }
        if (pkgs.isEmpty()) {
            // Nothing to choose: plain words on the glass, no card that looks like a row (Kit, Readouts).
            list.addView(label(this, getString(R.string.no_rows), 28).apply { setPadding(S.px(8), 0, S.px(8), S.px(8)) })
            list.addView(label(this, getString(R.string.no_rows_detail), 24, Look.TEXT_SOFT).apply {
                setLineSpacing(S.f(6f), 1f)
                setPadding(S.px(8), 0, S.px(8), 0)
            })
            return
        }
        val parts = listOf(getString(R.string.favorites) to pkgs.filter { it in favorites }, getString(R.string.other_apps) to pkgs.filter { it !in favorites })
        for ((title, part) in parts) {
            if (part.isEmpty()) continue
            group(list, title) { card ->
                for (pkg in part) {
                    val keys = rowKeys(pkg)
                    val on = keys.count { rowShown(pkg, it) }
                    val value = when (on) {
                        keys.size -> getString(R.string.rows_all)
                        0 -> getString(R.string.rows_none)
                        else -> getString(R.string.rows_some, on, keys.size)
                    }
                    settingRow(card, labels[pkg] ?: pkg, picture = appIcon(pkg), value = value, tag = "rows:$pkg") { fillSheet("rows:$pkg", null) }
                }
            }
        }
        // What was hidden one by one, on the home screen, comes back from here.
        val hidden = prefs.hidden.size
        if (hidden > 0) group(list, getString(R.string.continue_watching)) { card ->
            settingRow(card, getString(R.string.show_hidden), symbol = R.drawable.ic_play_circle, value = hidden.toString(), tag = "hidden") {
                prefs.showHidden()
                fillSheet("rows", null)
                load()
            }
        }
    }

    /** The rows of one app, each with its switch. Switching shows on the home screen at once. */
    private fun rowsOf(list: LinearLayout, pkg: String) {
        val names = offered.filter { it.pkg == pkg }.associate { it.key to it.name }
        group(list, null) { card ->
            for (key in rowKeys(pkg)) {
                val continuing = key == Channel.continuingKey(pkg)
                settingRow(
                    card,
                    if (continuing) getString(R.string.continue_watching) else names[key] ?: key,
                    symbol = if (continuing) R.drawable.ic_play_circle else R.drawable.ic_rows,
                    toggle = rowShown(pkg, key),
                    tag = key,
                ) {
                    prefs.setRow(key, !rowShown(pkg, key))
                    fillSheet("rows:$pkg", key)
                    load()
                }
            }
        }
    }

    /** A page with one choice. Choosing takes effect at once and the page stays open. */
    private fun choice(
        list: LinearLayout,
        page: String,
        current: String,
        options: List<Triple<String, String, String?>>,
        swatch: ((String) -> Triple<Int, Int, Int>?)? = null,
        symbol: ((String) -> Int?)? = null,
        title: String? = null,
        set: (String) -> Unit,
    ) {
        group(list, title) { card ->
            for ((value, title, words) in options) {
                settingRow(card, title, words, checked = value == current, swatch = swatch?.invoke(value), symbol = symbol?.invoke(value), tag = value) {
                    if (value != current) {
                        set(value)
                        // The check moves at once, the new look follows as soon as it is drawn.
                        fillSheet(page, value)
                        rebuildSoon()
                    }
                }
            }
        }
    }

    private fun group(list: LinearLayout, title: String?, fill: (LinearLayout) -> Unit) {
        if (title != null) list.addView(label(this, title, 24, Look.TEXT_SOFT).apply { setPadding(S.px(8), S.px(if (list.childCount == 0) 0 else 24), 0, S.px(8)) })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = plate(Look.LAYER, S.f(24f), Look.LAYER_LINE, S.px(2))
            setPadding(S.px(8), S.px(8), S.px(8), S.px(8))
        }
        fill(card)
        list.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /**
     * What the remote does not reach, after every control of the page (Kit, tv/STYLESHEET.md, Readouts,
     * 06.12.2026): plain lines on the glass, the label soft on the left, the value on the right, no
     * card, divider or chevron. In cards they looked like rows, and the focus skipped them.
     */
    private fun facts(list: LinearLayout, title: String, lines: List<Pair<String, String>>) {
        if (lines.isEmpty()) return
        list.addView(label(this, title, 24, Look.TEXT_SOFT).apply { setPadding(S.px(8), S.px(if (list.childCount == 0) 0 else 24), 0, S.px(8)) })
        for ((name, value) in lines) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(S.px(24), 0, S.px(24), 0)
            }
            line.addView(label(this, name, 24, Look.TEXT_SOFT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            line.addView(label(this, value, 28, Look.TEXT).apply { setPadding(S.px(16), 0, 0, 0) })
            list.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, S.px(56)))
        }
    }

    private fun settingRow(
        card: LinearLayout,
        title: String,
        words: String? = null,
        value: String? = null,
        toggle: Boolean? = null,
        checked: Boolean? = null,
        swatch: Triple<Int, Int, Int>? = null,
        symbol: Int? = null,
        picture: android.graphics.drawable.Drawable? = null,
        tag: String? = null,
        /** False for a row that leads nowhere for the moment, as the update row while it loads: no chevron. */
        way: Boolean = true,
        /** The update point at its symbol, and its value in the accent: the row leads to a found update. */
        marked: Boolean = false,
        action: (() -> Unit)?,
    ) {
        // What stands at the head of the row, in a column of its own so that every name begins
        // at the same place (the family's settings rows, doubled for the TV): a symbol, the
        // color the row is about, or the app it is about.
        val head = swatch != null || symbol != null || picture != null
        // A hair line between rows, from where the names begin.
        if (card.childCount > 0) {
            card.addView(View(this).apply { setBackgroundColor(Look.LAYER_LINE) }, LinearLayout.LayoutParams(MATCH_PARENT, S.px(2)).apply {
                leftMargin = S.px(if (head) 88 else 16)
                rightMargin = S.px(16)
            })
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = S.px(88)
            setPadding(S.px(16), S.px(8), S.px(16), S.px(8))
        }
        if (head) {
            val slot = FrameLayout(this)
            when {
                // A color is shown, not only named: the gradient of the world, light to deep.
                swatch != null -> slot.addView(View(this).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(swatch.first, swatch.second, swatch.third)).apply { cornerRadius = S.f(20f) }
                }, FrameLayout.LayoutParams(S.px(40), S.px(40), Gravity.CENTER))
                picture != null -> slot.addView(ImageView(this).apply { setImageDrawable(picture) }, FrameLayout.LayoutParams(S.px(48), S.px(48), Gravity.CENTER))
                symbol != null -> slot.addView(icon(this, symbol, 36, Look.TEXT_SOFT), FrameLayout.LayoutParams(S.px(36), S.px(36), Gravity.CENTER))
            }
            if (marked) slot.addView(updateDot(), FrameLayout.LayoutParams(S.px(UPDATE_DOT), S.px(UPDATE_DOT), Gravity.TOP or Gravity.END))
            row.addView(slot, LinearLayout.LayoutParams(S.px(48), S.px(48)).apply { rightMargin = S.px(24) })
        }
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        text.addView(label(this, title, 28))
        if (words != null) text.addView(label(this, words, 24, Look.TEXT_SOFT).apply { setPadding(0, S.px(4), 0, 0) })
        row.addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (value != null) row.addView(label(this, value, 26, if (marked) accentInk() else Look.TEXT_SOFT).apply { setPadding(S.px(16), 0, S.px(8), 0) })
        if (toggle != null) row.addView(Toggle(this, toggle, flipped = tag != null && tag == flipped))
        if (checked == true) {
            row.addView(icon(this, R.drawable.ic_check, 36, Look.ACCENT))
            chosenRow = row
        }
        if (toggle == null && checked == null && action != null && way) row.addView(icon(this, R.drawable.ic_chevron_right, 32))
        if (action != null) {
            row.focusLook(Color.TRANSPARENT, S.f(16f), Color.TRANSPARENT)
            row.setOnClickListener {
                // Remembered so that the switch of this row, built anew, shows its thumb travelling.
                if (toggle != null) flipped = tag
                action()
            }
        }
        row.tag = tag
        card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
}
