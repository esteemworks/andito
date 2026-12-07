package io.github.esteemworks.andito

import android.content.Context
import android.graphics.Color
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What the user has set. Kept on the device only. [fresh] reads the file anew when it changed: for
 * the Home key service, which runs in its own process and only reads, never writes.
 */
class Prefs(context: Context, fresh: Boolean = false) {
    @Suppress("DEPRECATION")
    private val store = context.getSharedPreferences("home", if (fresh) Context.MODE_MULTI_PROCESS else Context.MODE_PRIVATE)

    private fun text(key: String, fallback: String) = store.getString(key, fallback) ?: fallback
    private fun put(key: String, value: String) = store.edit().putString(key, value).apply()
    private fun flag(key: String, fallback: Boolean) = store.getBoolean(key, fallback)
    private fun put(key: String, value: Boolean) = store.edit().putBoolean(key, value).apply()

    /** auto, light or dark */
    var mode: String
        get() = text("mode", "auto")
        set(value) = put("mode", value)

    /** midnight, lagoon or ember: one color world for picture and accent */
    var world: String
        get() = text("world", "midnight")
        set(value) = put("world", value)

    /** bloom, flow, glow or plain */
    var wallpaper: String
        get() = text("wallpaper", "bloom")
        set(value) = put("wallpaper", value)

    /** picture, or the name of a world: where the accent takes its color from */
    var accent: String
        get() = text("accent", "picture")
        set(value) = put("accent", value)

    /**
     * The colors the accent comes from, as told to the family's other apps (LookProvider): light, strong and deep tone
     * and the name, by commas. Written by [Look.set] whenever they change.
     */
    var shared: String
        get() = text("shared", "")
        set(value) = put("shared", value)

    /** Minutes after which the next own picture is shown, 0 for always the first */
    var photoEvery: Int
        get() = store.getInt("photoEvery", 60)
        set(value) = store.edit().putInt("photoEvery", value).apply()

    /** frosted, soft or clear: how milky the glass is, from most to least */
    var glass: String
        get() = text("glass", "frosted")
        set(value) = put("glass", value)

    /** On: the background picture moves a little, and the glass with it. */
    var motion: Boolean
        get() = flag("motion", false)
        set(value) = put("motion", value)

    /** stacked, wide or small: the form of the clock */
    var clock: String
        get() = text("clock", "stacked")
        set(value) = put("clock", value)

    /** Off means: the Home button opens the system's own home screen again. */
    var useAsHome: Boolean
        get() = flag("useAsHome", true)
        // Written at once: the Home key service reads it from its own process.
        set(value) = store.edit().putBoolean("useAsHome", value).commit().let { }

    var showContinue: Boolean
        get() = flag("showContinue", true)
        set(value) = put("showContinue", value)

    /** The chip under the clock with what plays, and the mark on its app's favorite. Needs notification access. */
    var nowPlaying: Boolean
        get() = flag("nowPlaying", true)
        set(value) = put("nowPlaying", value)

    /** True once the TV was asked whether this app may read what other apps offer. Asked by itself once. */
    var listingsAsked: Boolean
        get() = flag("listingsAsked", false)
        set(value) = put("listingsAsked", value)

    /** True once the user was asked at the first start whether this app shall be the home screen. */
    var homeAsked: Boolean
        get() = flag("homeAsked", false)
        set(value) = put("homeAsked", value)

    /**
     * Rows switched on or off by hand, by the key of a channel. Null means never touched: the row
     * then follows the favorites, on for a favorite app and off for any other.
     */
    fun rowChoice(key: String): Boolean? = when {
        store.getStringSet("rowsOff", null)?.contains(key) == true -> false
        store.getStringSet("rowsOn", null)?.contains(key) == true -> true
        else -> null
    }

    fun setRow(key: String, on: Boolean) {
        val shown = HashSet(store.getStringSet("rowsOn", null) ?: emptySet())
        val hidden = HashSet(store.getStringSet("rowsOff", null) ?: emptySet())
        if (on) {
            shown.add(key)
            hidden.remove(key)
        } else {
            hidden.add(key)
            shown.remove(key)
        }
        store.edit().putStringSet("rowsOn", shown).putStringSet("rowsOff", hidden).apply()
    }

    /** Single entries of "Continue watching" the user does not want to see, by app and what they open. */
    val hidden: Set<String>
        get() = store.getStringSet("hidden", null) ?: emptySet()

    fun hide(key: String) {
        // Kept short: what was hidden long ago is long gone from what the apps report.
        val all = ArrayList(hidden).apply { add(key) }.takeLast(200)
        store.edit().putStringSet("hidden", HashSet(all)).apply()
    }

    fun showHidden() = store.edit().remove("hidden").apply()

    /** True once a menu was opened by holding OK. Until then the home screen says that this exists. */
    var knowsHold: Boolean
        get() = flag("knowsHold", false)
        set(value) = put("knowsHold", value)

    /**
     * Minutes by which light and dark begin earlier (below zero) or later than the sun says.
     * A room does not follow the sun to the minute: one faces east and is bright early, another
     * lies in shade by the afternoon.
     */
    var lightShift: Int
        get() = store.getInt("lightShift", 0)
        set(value) = store.edit().putInt("lightShift", value).apply()

    var darkShift: Int
        get() = store.getInt("darkShift", 0)
        set(value) = store.edit().putInt("darkShift", value).apply()

    /** Package names in the order of the Favorites row, or null while the order was never changed. */
    var favorites: List<String>?
        get() = store.getString("favorites", null)?.split('\n')?.filter { it.isNotBlank() }
        set(value) = store.edit().putString("favorites", value?.joinToString("\n")).apply()

    /** When the app last crashed, newest last, at most three. */
    var crashes: List<Long>
        get() = (store.getString("crashes", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }
        set(value) = store.edit().putString("crashes", value.takeLast(3).joinToString(",")).commit().let { }

    /**
     * Two crashes within two minutes, the last of them less than ten minutes ago. Then this home
     * screen stays out of the way for a while: a service that brings a crashing screen back to the
     * front every time would lock the TV in a loop.
     */
    val inCrashLoop: Boolean
        get() {
            val known = crashes
            if (known.size < 2) return false
            val last = known[known.size - 1]
            return last - known[known.size - 2] < 120_000 && System.currentTimeMillis() - last < 600_000
        }

    /** On: once a day Andito asks GitHub whether a newer release is out (Settings, About). */
    var updates: Boolean
        get() = flag("updates", true)
        set(value) = put("updates", value)

    /** When GitHub was last asked, and what it named as the newest release then. */
    var updateChecked: Long
        get() = store.getLong("updateChecked", 0)
        set(value) = store.edit().putLong("updateChecked", value).apply()

    var updateName: String
        get() = text("updateName", "")
        set(value) = put("updateName", value)

    var updateCode: Long
        get() = store.getLong("updateCode", 0)
        set(value) = store.edit().putLong("updateCode", value).apply()

    /** Why a found update has not installed itself yet, when Android would ask: see [Updates.WAITS_CONFIRM] and the others. Empty when nothing stands in its way. */
    var updateWaits: String
        get() = text("updateWaits", "")
        set(value) = put("updateWaits", value)

    /** The Home key service was on when Andito began to install its own update; it is to be on again after it. */
    var keysBeforeUpdate: Boolean
        get() = flag("keysBeforeUpdate", false)
        // Written at once: the update ends this process moments later.
        @android.annotation.SuppressLint("ApplySharedPref")
        set(value) {
            store.edit().putBoolean("keysBeforeUpdate", value).commit()
        }

    /** Boot and task of the last start from the workbench whose settings were taken, see HomeActivity. */
    var workbenchMark: String
        get() = text("workbenchMark", "")
        set(value) = store.edit().putString("workbenchMark", value).commit().let { }

    /** Starts that did not get as far as a drawn screen, see the crash guard in HomeActivity. */
    var unfinishedStarts: Int
        get() = store.getInt("unfinishedStarts", 0)
        set(value) = store.edit().putInt("unfinishedStarts", value).commit().let { }
}

enum class Phase {
    MORNING, DAY, EVENING, NIGHT;

    val light get() = this == MORNING || this == DAY
}

/**
 * Where the day stands, from the sun. The place is the middle of Germany until the app has a
 * setting for it; a few minutes more or less do not matter for a change of light.
 */
object Sun {
    private const val LATITUDE = 51.2
    private const val LONGITUDE = 10.4

    /** Sunrise and sunset in minutes after local midnight. */
    fun riseAndSet(now: Calendar): Pair<Int, Int> {
        val day = now.get(Calendar.DAY_OF_YEAR)
        val offsetMinutes = (now.timeZone.getOffset(now.timeInMillis) / 60000).toDouble()
        val b = 2 * PI * (day - 81) / 364.0
        val equationOfTime = 9.87 * sin(2 * b) - 7.53 * cos(b) - 1.5 * sin(b)
        val declination = Math.toRadians(-23.44) * cos(2 * PI / 365.0 * (day + 10))
        val latitude = Math.toRadians(LATITUDE)
        val cosHour = (sin(Math.toRadians(-0.833)) - sin(latitude) * sin(declination)) / (cos(latitude) * cos(declination))
        val halfDay = Math.toDegrees(acos(cosHour.coerceIn(-1.0, 1.0))) * 4
        val noon = 720 - 4 * LONGITUDE - equationOfTime + offsetMinutes
        return (noon - halfDay).roundToInt() to (noon + halfDay).roundToInt()
    }

    /**
     * When light and when dark begin today, in minutes after local midnight. Untouched that is
     * sunrise and sunset, to the minute: the setting is called "With the sun", and a head start
     * hidden in it made no sense to the one who set it (16.11.2026). The shifts move the
     * two by what the user has set for the room.
     */
    fun turns(lightShift: Int, darkShift: Int, now: Calendar = Calendar.getInstance()): Pair<Int, Int> {
        val (rise, set) = riseAndSet(now)
        return (rise + lightShift) to (set + darkShift)
    }

    fun phase(lightShift: Int = 0, darkShift: Int = 0, now: Calendar = Calendar.getInstance()): Phase {
        val (light, dark) = turns(lightShift, darkShift, now)
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return when {
            minute < light -> Phase.NIGHT
            minute < minOf(light + 150, dark) -> Phase.MORNING
            minute < dark -> Phase.DAY
            minute < dark + 150 -> Phase.EVENING
            else -> Phase.NIGHT
        }
    }
}

/**
 * Darker without going dull: less light, a little more color, and warm hues fall towards red, the
 * way embers do when they cool. Mixed with black or with the night's blue, orange turns to bronze
 * and yellow to olive.
 */
fun deepen(color: Int, amount: Float): Int {
    val hsv = FloatArray(3)
    Color.colorToHSV(color, hsv)
    if (hsv[0] in 8f..70f) hsv[0] -= (hsv[0] - 8f).coerceAtMost(24f) * amount * 0.7f
    hsv[1] += (1 - hsv[1]) * amount * 0.6f
    hsv[2] *= 1 - amount
    return Color.HSVToColor(hsv)
}

/** [share] of [a], the rest of [b]. */
fun mix(a: Int, b: Int, share: Float): Int {
    val rest = 1 - share
    return Color.rgb(
        (Color.red(a) * share + Color.red(b) * rest).roundToInt(),
        (Color.green(a) * share + Color.green(b) * rest).roundToInt(),
        (Color.blue(a) * share + Color.blue(b) * rest).roundToInt(),
    )
}

fun alpha(color: Int, share: Float): Int = (color and 0x00FFFFFF) or ((255 * share).roundToInt() shl 24)

/**
 * Every color of the screen. Picture and accent share one color world, and the time of day pulls
 * both towards its own tone, so the accent moves with the picture. A fixed mode takes the nearest
 * picture of that brightness: light in the evening uses the morning picture, dark by day the night one.
 */
object Look {
    var light = false
    var phase = Phase.EVENING

    var TEXT = Color.WHITE
    var TEXT_SOFT = 0xFFC8C8C8.toInt()
    var GLASS_TINT = 0xA81A1A1E.toInt()
    var GLASS_STRONG = 0xD11C1C20.toInt()

    /** The glass of a menu, and the light that lies on its upper part. */
    var GLASS_MENU = 0xC21A1A1E.toInt()
    var GLASS_SHEEN = 0x17FFFFFF
    var GLASS_LINE = 0x24FFFFFF
    var LAYER = 0x14FFFFFF
    var LAYER_LINE = 0x1AFFFFFF
    var TRACK = 0x4D000000
    var TILE = 0xFF2B2B2B.toInt()
    var FOCUS = Color.WHITE
    var ACCENT = Color.WHITE
    var FILL_START = 0
    var FILL_END = 0
    var PLAIN = 0xFF202020.toInt()

    /** The focus is an edge of light: it runs from [FOCUS] at the upper left to this, the accent, at the lower right. */
    var FOCUS_END = Color.WHITE

    /** The fill of a focused row in a list, upper and lower end: a plate that is lit, not a frame around nothing. */
    var FOCUS_FILL = 0x2EFFFFFF
    var FOCUS_FILL_END = 0x14FFFFFF

    /** The light a focused tile throws on the glass around it. */
    var FOCUS_GLOW = Color.WHITE

    /** A thin line between a tile and its focus ring, so the ring reads on any picture. */
    var FOCUS_INNER = 0x59000000

    /** How strongly a tile without the focus is shaded, 0 to 255: the one with the focus is the brightest. */
    var TILE_SHADE = 30

    /** The family's gradient line, light end to pure tone. Never darker than the tone, or it reads as a bar. */
    var LINE_START = Color.WHITE
    var LINE_END = Color.WHITE

    /** The clock stands on the bare picture. On an own picture, shaded at the top, it is always white. */
    var CLOCK = Color.WHITE

    /** Base and four tones of the picture, light to deep, plus the warm or cool side tone. */
    var wallBase = 0
    var wall1 = 0
    var wall2 = 0
    var wall3 = 0
    var wall4 = 0
    var wallShadow = 0.5f

    /** Light, middle and deep tone of the own picture that is shown, or null while a drawn one is. */
    var photoTones: Triple<Int, Int, Int>? = null

    /**
     * Which light it would be, and which time of day the picture would show, at [now] with these
     * settings. Only asked, nothing is changed: so one can look whether the look is due to
     * change while the one on the screen stays whole.
     */
    fun kindAt(prefs: Prefs, now: Phase): Pair<Boolean, Phase> {
        val light = when (prefs.mode) {
            "light" -> true
            "dark" -> false
            else -> now.light
        }
        return light to when {
            light && !now.light -> if (now == Phase.EVENING) Phase.MORNING else Phase.DAY
            !light && now.light -> if (now == Phase.MORNING) Phase.EVENING else Phase.NIGHT
            else -> now
        }
    }

    fun set(prefs: Prefs, now: Phase, ownName: String) {
        val kind = kindAt(prefs, now)
        light = kind.first
        phase = kind.second
        // An own picture brings its own colors, taken from it. A drawn picture takes the chosen world.
        val own = photoTones.takeIf { prefs.wallpaper == "photos" }
        val (a1, a2, a3) = own ?: Worlds.of(prefs.world).tones
        val tint = when (phase) {
            Phase.MORNING -> 0xFFFF9A5C.toInt()
            Phase.DAY -> 0xFF3B9DFF.toInt()
            Phase.EVENING -> 0xFFE0508C.toInt()
            Phase.NIGHT -> 0xFF6A4FD0.toInt()
        }
        // The hour colors a world only by a breath. More of it, and every world lost what it is
        // named for: a fifth of violet in orange is bronze. The hour has a tone of its own in each
        // picture anyway ([wall4]).
        val g1 = mix(a1, tint, 0.92f)
        val g2 = mix(a2, tint, 0.92f)
        val g3 = mix(a3, tint, 0.90f)
        // The accent goes with the picture and the hour, or it is one fixed color of the family.
        val tone = if (prefs.accent == "picture") g2 else Worlds.of(prefs.accent).tones.second
        FILL_START = mix(tone, Color.BLACK, 0.78f)
        FILL_END = mix(tone, Color.BLACK, 0.58f)
        // What the family's other apps may know of this look (LookProvider, for Laterna): the colors the
        // accent comes from, without the hour's breath, which each app gives in its own way.
        val (sharedTones, sharedName) = when {
            prefs.accent != "picture" -> Worlds.of(prefs.accent).let { it.tones to it.name }
            own != null -> own to ownName
            else -> Worlds.of(prefs.world).let { it.tones to it.name }
        }
        val shared = "${sharedTones.first},${sharedTones.second},${sharedTones.third},$sharedName"
        if (prefs.shared != shared) prefs.shared = shared

        if (light) {
            TEXT = 0xFF282828.toInt()
            TEXT_SOFT = 0xFF4A4A4A.toInt()
            GLASS_TINT = 0xADFFFFFF.toInt()
            GLASS_STRONG = 0xE0FAFAFA.toInt()
            GLASS_LINE = 0xCCFFFFFF.toInt()
            LAYER = 0xA8FFFFFF.toInt()
            LAYER_LINE = 0x0F000000
            TRACK = 0x12000000
            TILE = 0xFFE4E4E4.toInt()
            PLAIN = 0xFFF9F9F9.toInt()
            ACCENT = mix(tone, Color.BLACK, 0.70f)
            // Neutral: a ring in the accent read like the mark of a mistake around a settings row.
            FOCUS = 0xFF1E1E1E.toInt()
            FOCUS_END = mix(tone, Color.BLACK, 0.62f)
            // Glass, as in the dark: a plate of light that lets the pane under it through. It was solid white,
            // and then the focus was the one thing on the screen that was not glass (17.11.2026).
            FOCUS_FILL = 0x99FFFFFF.toInt()
            FOCUS_FILL_END = 0x66FFFFFF
            FOCUS_GLOW = alpha(mix(tone, Color.BLACK, 0.80f), 0.42f)
            FOCUS_INNER = Color.WHITE
            TILE_SHADE = 20
            LINE_START = mix(tone, Color.WHITE, 0.70f)
            LINE_END = tone
        } else {
            TEXT = Color.WHITE
            TEXT_SOFT = 0xFFC8C8C8.toInt()
            GLASS_TINT = 0xA81A1A1E.toInt()
            GLASS_STRONG = 0xD11C1C20.toInt()
            GLASS_LINE = 0x24FFFFFF
            LAYER = 0x14FFFFFF
            LAYER_LINE = 0x1AFFFFFF
            TRACK = 0x4D000000
            TILE = 0xFF2B2B2B.toInt()
            PLAIN = 0xFF202020.toInt()
            ACCENT = mix(tone, Color.WHITE, 0.52f)
            FOCUS = Color.WHITE
            FOCUS_END = mix(tone, Color.WHITE, 0.60f)
            FOCUS_FILL = 0x2EFFFFFF
            FOCUS_FILL_END = 0x14FFFFFF
            FOCUS_GLOW = alpha(mix(tone, Color.WHITE, 0.78f), 0.62f)
            FOCUS_INNER = 0x59000000
            TILE_SHADE = 34
            LINE_START = mix(tone, Color.WHITE, 0.55f)
            LINE_END = tone
        }
        // How milky the glass of bar and shelf is. Less milk lets more of the picture through;
        // the blur behind it gets finer in step, see Wallpaper.blur. Sheets that hold text to
        // read, like the settings, keep their strong glass.
        val milk = when (prefs.glass) {
            "soft" -> 0.76f
            "clear" -> 0.54f
            else -> 1f
        }
        GLASS_TINT = alpha(GLASS_TINT, Color.alpha(GLASS_TINT) / 255f * milk)
        // A menu is glass too, a little milkier than bar and shelf so its few words stay easy to read,
        // and it follows the same setting. With the strong glass of the sheets it was a plain white
        // or black card: nothing of the picture came through (16.11.2026).
        GLASS_MENU = alpha(if (light) Color.WHITE else 0xFF1A1A1E.toInt(), (if (light) 0.72f else 0.76f) * (0.55f + 0.45f * milk))
        // The sheets, settings and all apps, are glass by the same rule, a little milkier again for
        // what is read on them. At nearly nine tenths of white the light one was no glass at all,
        // while the dark one still let the picture through (17.11.2026).
        GLASS_STRONG = alpha(if (light) 0xFFFAFAFA.toInt() else 0xFF1C1C20.toInt(), (if (light) 0.74f else 0.80f) * (0.55f + 0.45f * milk))
        GLASS_SHEEN = alpha(Color.WHITE, if (light) 0.34f else 0.09f)
        CLOCK = if (own != null) Color.WHITE else TEXT
        when (phase) {
            Phase.MORNING -> {
                wallBase = 0xFFF6EEE6.toInt(); wall1 = mix(g1, Color.WHITE, 0.38f); wall2 = mix(g2, Color.WHITE, 0.50f)
                wall3 = mix(g3, Color.WHITE, 0.62f); wall4 = 0xFFFFD0AD.toInt(); wallShadow = 0.16f
            }
            Phase.DAY -> {
                wallBase = 0xFFEDF3FB.toInt(); wall1 = mix(g1, Color.WHITE, 0.42f); wall2 = mix(g2, Color.WHITE, 0.56f)
                wall3 = mix(g3, Color.WHITE, 0.70f); wall4 = 0xFFBFE6FF.toInt(); wallShadow = 0.16f
            }
            Phase.EVENING -> {
                wallBase = 0xFF17122B.toInt(); wall1 = g1; wall2 = g2
                wall3 = deepen(g3, 0.34f); wall4 = 0xFFD9578A.toInt(); wallShadow = 0.5f
            }
            Phase.NIGHT -> {
                wallBase = 0xFF070A18.toInt(); wall1 = deepen(g1, 0.26f); wall2 = deepen(g2, 0.30f)
                wall3 = deepen(g3, 0.56f); wall4 = 0xFF5A3FAE.toInt(); wallShadow = 0.6f
            }
        }
    }
}

/** One color world: a gradient of the family, as light, middle and deep tone. */
class World(val id: String, val name: String, val tones: Triple<Int, Int, Int>)

/**
 * The sixteen gradients of the EsteemWorks family (design system, palette tokens). The first
 * three were tuned for pictures when this screen was designed and keep those values; the others
 * are the family's as they stand.
 */
object Worlds {
    private fun world(id: String, name: String, light: Long, mid: Long, deep: Long) = World(id, name, Triple(light.toInt(), mid.toInt(), deep.toInt()))

    val all = listOf(
        world("midnight", "Midnight", 0xFF748FFC, 0xFF4C63D9, 0xFF364FC7),
        world("lagoon", "Lagoon", 0xFF99E9F2, 0xFF15AABF, 0xFF0B6F80),
        // Glut, the family's own color: the orange of its wordmark and of StartQueue's button. It stood
        // here as amber running into red, and looked like copper where embers were meant (16.11.2026).
        world("ember", "Ember", 0xFFFF8C4A, 0xFFD9530B, 0xFFA8340A),
        world("sunset", "Sunset", 0xFFFFD43B, 0xFFFF6B6B, 0xFF7048E8),
        world("aurora", "Aurora", 0xFF69DB7C, 0xFF22B8CF, 0xFF7048E8),
        world("flamingo", "Flamingo", 0xFFFFDEEB, 0xFFF06595, 0xFFA61E4D),
        world("cherry", "Cherry", 0xFFFF8787, 0xFFE03131, 0xFF5C0011),
        world("lavender", "Lavender", 0xFFE5DBFF, 0xFF9775FA, 0xFF5F3DC4),
        world("sky", "Sky", 0xFFD0EBFF, 0xFF4DABF7, 0xFF1864AB),
        world("mint", "Mint", 0xFFE6FCF5, 0xFF38D9A9, 0xFF087F5B),
        world("forest", "Forest", 0xFF8CE99A, 0xFF2F9E44, 0xFF0B3D1A),
        world("lime", "Lime", 0xFFF4FCE3, 0xFFA9E34B, 0xFF5C940D),
        world("sun", "Sun", 0xFFFFF3BF, 0xFFFCC419, 0xFFE67700),
        world("mocha", "Mocha", 0xFFF3D9B1, 0xFFA9714B, 0xFF4A2C17),
        world("slate", "Slate", 0xFFE9ECEF, 0xFF868E96, 0xFF212529),
        world("nightgold", "Night gold", 0xFFFFD43B, 0xFF4A3B12, 0xFF0D0D0D),
        // Coral, hot pink and violet: a pastel coast at dusk, made for the picture Deco (18.11.2026).
        world("neon", "Neon", 0xFFFFA8B8, 0xFFFF3E8E, 0xFF3A1C7A),
    )

    fun of(id: String): World = all.firstOrNull { it.id == id } ?: all[0]
}

/** Notes every crash of the app, for [Prefs.inCrashLoop], and then lets the system do what it does with a crash. */
object CrashGuard {
    private var armed = false

    fun arm(context: android.content.Context) {
        if (armed) return
        armed = true
        val prefs = Prefs(context.applicationContext)
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                prefs.crashes = prefs.crashes + System.currentTimeMillis()
            } catch (e: Throwable) {
                // Nothing to do: the crash itself is what matters now.
            }
            before?.uncaughtException(thread, error)
        }
    }
}
