package io.github.esteemworks.andito

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.net.Uri
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

const val TAG = "TVHOME"

/** Lets this app read the channels, programs and "watch next" entries other apps offer. */
const val LISTINGS = "android.permission.READ_TV_LISTINGS"

class AppEntry(val pkg: String, val label: String, val banner: Drawable?, val launch: Intent)

class Program(
    val pkg: String,
    val title: String,
    val poster: String?,
    val intentUri: String?,
    val positionMs: Long,
    val durationMs: Long,
    /** "S2 E5" where the app says which episode it is. */
    val episode: String? = null,
) {
    /** Begun and not yet over. */
    val began get() = durationMs > 0 && positionMs > 0 && positionMs < durationMs

    /** Watched to the end for every practical purpose: the last stretch is credits or an outro. */
    val finished get() = durationMs > 0 && positionMs >= durationMs * 0.92
}

/** A row an app offers for the home screen. The name is what the app calls it. */
class Channel(val pkg: String, val name: String, val id: Long) {
    /** Outlives a reinstall of the app, which the number does not. */
    val key get() = "$pkg|$name"

    companion object {
        /** The key of an app's share of "Continue watching", which is no channel of its own. */
        fun continuingKey(pkg: String) = "$pkg|#continue"
    }
}

class InputEntry(val label: String, val state: String, val live: Boolean, val open: Intent)

/** Rows of one query, every column as text, plus the error if the provider refused. */
class Table(val rows: List<Map<String, String?>>, val error: String?)

object Data {

    /** What stands in Favorites until the user arranges them. */
    private val preferred = listOf(
        "org.smarttube.stable", "com.netflix.ninja", "com.disney.disneyplus", "com.amazon.amazonvideo.livingroom",
        "de.swr.avp.ard.tv", "com.zdf.android.mediathek", "tv.twitch.android.app", "com.spotify.tv.android",
    )

    /** Every app that offers a start for the TV, by name. */
    fun apps(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val ask = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val out = ArrayList<AppEntry>()
        val seen = HashSet<String>()
        for (info in pm.queryIntentActivities(ask, 0)) {
            val pkg = info.activityInfo.packageName
            if (pkg == context.packageName || !seen.add(pkg)) continue
            val launch = pm.getLeanbackLaunchIntentForPackage(pkg) ?: continue
            val banner = try {
                info.activityInfo.loadBanner(pm) ?: info.activityInfo.applicationInfo.loadBanner(pm)
            } catch (e: Exception) {
                null
            }
            out.add(AppEntry(pkg, info.loadLabel(pm).toString(), banner, launch))
        }
        out.sortBy { it.label.lowercase() }
        return out
    }

    /** The saved order, without apps that are gone. The first time: the preferred ones that are installed. */
    fun favorites(saved: List<String>?, apps: List<AppEntry>): List<String> {
        val installed = apps.map { it.pkg }.toSet()
        return (saved ?: preferred).filter { it in installed }
    }

    fun appLabel(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }

    fun query(context: Context, uri: Uri, limit: Int = 500, columns: Array<String>? = null): Table {
        val out = ArrayList<Map<String, String?>>()
        return try {
            context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
                val names = c.columnNames
                while (c.moveToNext() && out.size < limit) {
                    val row = HashMap<String, String?>(names.size)
                    for (i in names.indices) {
                        row[names[i]] = try {
                            if (c.getType(i) == Cursor.FIELD_TYPE_BLOB) "<blob>" else c.getString(i)
                        } catch (e: Exception) {
                            null
                        }
                    }
                    out.add(row)
                }
            }
            Table(out, null)
        } catch (e: Exception) {
            Log.w(TAG, "query $uri failed", e)
            Table(out, e.javaClass.simpleName + ": " + e.message)
        }
    }

    fun channels(context: Context) = query(context, TvContract.Channels.CONTENT_URI)

    /**
     * Asked for everything, the TV's own store on the Grundig (Android 11) names a column its table
     * does not have, split_id, and the whole query fails: "Continue watching" stayed empty there
     * (01.12.2026). Then only what [program] and [continuing] read is asked for.
     */
    fun watchNext(context: Context): Table {
        if (watchNextNarrow) return query(context, TvContract.WatchNextPrograms.CONTENT_URI, columns = WATCH_NEXT_COLUMNS)
        val all = query(context, TvContract.WatchNextPrograms.CONTENT_URI)
        if (all.error == null) return all
        val some = query(context, TvContract.WatchNextPrograms.CONTENT_URI, columns = WATCH_NEXT_COLUMNS)
        // Asked narrowly from now on: a store that failed once fails every time, and the rows are read often.
        if (some.error == null) watchNextNarrow = true
        return if (some.error == null) some else all
    }

    @Volatile private var watchNextNarrow = false

    private val WATCH_NEXT_COLUMNS = arrayOf(
        "_id", "package_name", "title", "episode_title", "season_display_number", "episode_display_number",
        "poster_art_uri", "thumbnail_uri", "intent_uri", "internal_provider_id", "last_playback_position_millis",
        "duration_millis", "watch_next_type", "last_engagement_time_utc_millis",
    )

    /** The rows apps offer for the home screen, one per app and name. */
    fun offered(table: Table): List<Channel> = table.rows
        .filter { it["type"] == "TYPE_PREVIEW" }
        .mapNotNull { row ->
            val pkg = row["package_name"] ?: return@mapNotNull null
            val name = row["display_name"]?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val id = row["_id"]?.toLongOrNull() ?: return@mapNotNull null
            Channel(pkg, name, id)
        }
        .distinctBy { it.key }

    /** The programs of one channel an app offers for the home screen. */
    fun programsOf(context: Context, channelId: Long, limit: Int = 60) =
        query(context, TvContract.buildPreviewProgramsUriForChannel(channelId), limit)

    /**
     * Every thing once. Disney+ writes each entry of a row twice, alike in all but the row number
     * (seen 16.11.2026). What counts as the same is what a click would open, not the title:
     * Twitch has different recordings under one title.
     */
    fun programs(rows: List<Map<String, String?>>, where: String): List<Program> {
        val seen = HashMap<String, Map<String, String?>>()
        val out = ArrayList<Program>()
        var dropped = 0
        for (row in rows) {
            val program = program(row)
            if (program.title.isBlank()) continue
            val opens = program.intentUri ?: row["internal_provider_id"]
                ?: listOf(program.title.trim().lowercase(), row["episode_title"], row["season_display_number"], row["episode_display_number"]).joinToString("|")
            val same = program.pkg + "|" + opens
            val first = seen.putIfAbsent(same, row)
            if (first == null) {
                out.add(program)
                continue
            }
            // Once per row: in what the two entries differ, to learn why apps do this.
            if (dropped++ == 0) {
                val differing = row.keys.filter { row[it] != first[it] }.joinToString { "$it: ${first[it]?.take(60)} / ${row[it]?.take(60)}" }
                Log.i(TAG, "$where lists \"${program.title}\" twice, differing in $differing")
            }
        }
        if (dropped > 0) Log.i(TAG, "$where: $dropped double entries left out of ${rows.size}")
        return out
    }

    fun program(row: Map<String, String?>) = Program(
        pkg = row["package_name"] ?: "",
        title = row["title"] ?: row["episode_title"] ?: "",
        poster = row["poster_art_uri"] ?: row["thumbnail_uri"],
        intentUri = row["intent_uri"],
        positionMs = row["last_playback_position_millis"]?.toLongOrNull() ?: 0,
        durationMs = row["duration_millis"]?.toLongOrNull() ?: 0,
        episode = row["episode_display_number"]?.takeIf { it.isNotBlank() }?.let { e ->
            row["season_display_number"]?.takeIf { it.isNotBlank() }?.let { s -> "S$s E$e" } ?: "E$e"
        },
    )

    /**
     * "Watch next" as apps report it also holds things nobody started, DAZN lists 60 channels there.
     * Kept are only what was begun (type 0) and the next episode (type 1), newest first, and
     * nothing that is already watched to the end.
     */
    fun continuing(table: Table): List<Program> = programs(
        table.rows
            .filter { it["watch_next_type"] == "0" || it["watch_next_type"] == "1" }
            .sortedByDescending { it["last_engagement_time_utc_millis"]?.toLongOrNull() ?: 0 },
        "Continue watching",
    ).filter { !it.finished }

    /** HDMI and the other inputs the TV passes through, with whether something is connected. */
    fun inputs(context: Context): List<InputEntry> {
        val manager = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        val out = ArrayList<InputEntry>()
        try {
            for (info in manager.tvInputList) {
                if (!info.isPassthroughInput) continue
                // A device that announces itself over HDMI-CEC comes as an input of its own, on top
                // of the port it hangs on: the PlayStation stood there twice, as the port ("PS5", the
                // name given on the TV) and as the device ("PlayStation 5"). The port is the input.
                if (info.parentId != null) continue
                val label = (info.loadCustomLabel(context) ?: info.loadLabel(context))?.toString() ?: continue
                val state = manager.getInputState(info.id)
                val words = when (state) {
                    TvInputManager.INPUT_STATE_CONNECTED -> context.getString(R.string.input_on)
                    TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> context.getString(R.string.input_standby)
                    else -> context.getString(R.string.input_not_connected)
                }
                val open = Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.id))
                out.add(InputEntry(label, words, state == TvInputManager.INPUT_STATE_CONNECTED, open))
            }
        } catch (e: Exception) {
            Log.w(TAG, "reading the inputs failed", e)
        }
        out.sortBy { it.label }
        return out
    }

    /**
     * The home screen that came with the TV: the other activity that answers the Home button,
     * the one with the highest rank. Null when there is none besides this app.
     */
    fun systemHome(context: Context): ComponentName? {
        val ask = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.queryIntentActivities(ask, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .filter { !it.activityInfo.name.contains("FallbackHome") && !it.activityInfo.name.contains("Recovery") }
            .maxByOrNull { it.priority }
            ?.let { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
    }
}

/**
 * Loads the pictures the apps name for their programs. Nothing is kept here: the caller cuts the
 * picture to its tile and lets the original go, memory is the scarce thing on this TV.
 */
object Images {

    /** Blocking, call from a background thread. Returns null when the picture cannot be read. */
    fun load(context: Context, uri: String, targetWidth: Int): Bitmap? {
        return try {
            val bytes = open(context, uri)?.use { read(it) } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (e: Exception) {
            Log.w(TAG, "picture failed: $uri (${e.javaClass.simpleName}: ${e.message})")
            null
        }
    }

    private fun open(context: Context, uri: String): InputStream? {
        if (uri.startsWith("http://") || uri.startsWith("https://")) {
            val connection = URL(uri).openConnection() as HttpURLConnection
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            return connection.inputStream
        }
        return context.contentResolver.openInputStream(Uri.parse(uri))
    }

    private fun read(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > 6 * 1024 * 1024) throw IllegalStateException("picture larger than 6 MB")
        }
        return out.toByteArray()
    }
}

/**
 * Tile pictures kept as files, cut and rounded the way they are shown. This TV has little
 * memory and ends the home screen often, so starting cold is the usual case: without the files
 * every picture was fetched from the network again, and without a network the shelf stayed grey.
 */
object Covers {
    private const val MOST = 300
    private var added = 0

    private fun file(context: Context, key: String): java.io.File {
        val folder = java.io.File(context.cacheDir, "covers")
        folder.mkdirs()
        return java.io.File(folder, Integer.toHexString(key.hashCode()) + "-" + key.length + ".webp")
    }

    fun kept(context: Context, key: String): Bitmap? {
        val file = file(context, key)
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.path)?.also { file.setLastModified(System.currentTimeMillis()) }
        } catch (e: Exception) {
            null
        }
    }

    fun keep(context: Context, key: String, picture: Bitmap) {
        try {
            val file = file(context, key)
            val part = java.io.File(file.path + ".part")
            @Suppress("DEPRECATION")
            val format = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.PNG
            java.io.FileOutputStream(part).use { picture.compress(format, 90, it) }
            part.renameTo(file)
            // Now and then the oldest go, so the folder holds what is on the shelf these days and no more.
            if (++added % 25 == 0) {
                file.parentFile?.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MOST)?.forEach { it.delete() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not keep a picture", e)
        }
    }
}
