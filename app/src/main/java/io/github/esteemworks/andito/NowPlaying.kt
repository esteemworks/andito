package io.github.esteemworks.andito

import android.animation.ValueAnimator
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Android hands the media sessions of other apps only to an app whose notification listener the
 * user allowed. This is that listener. It reads no notification: it only has to be there, and the
 * home screen asks [MediaSessionManager] for the sessions itself, while it is on the screen.
 * Runs in the small process of the Home key service, so the home screen's process is not woken
 * for every notification the TV posts.
 */
class NowPlayingService : NotificationListenerService()

/** What plays, as the chip under the clock shows it. */
class Playing(
    val pkg: String,
    val title: String,
    val artist: String?,
    val cover: Bitmap?,
    val playing: Boolean,
    /** Where the piece stood, in ms, at [at] (elapsed realtime), and how fast it moves on. */
    val position: Long,
    val at: Long,
    val speed: Float,
    val duration: Long,
    val canSkip: Boolean,
    val canGoBack: Boolean,
    val controller: MediaController,
    /**
     * The music plays on another device, and this app only tells which piece (Spotify Connect: the TV's Spotify names
     * the piece played on a phone or speaker, but no state and no time, 09.12.2026). Neither playing nor paused here.
     */
    val elsewhere: Boolean = false,
) {
    /** How far the piece has come, 0 to 1, or -1 where the app does not say. */
    fun progress(now: Long = SystemClock.elapsedRealtime()): Float {
        if (duration <= 0 || position < 0 || elsewhere) return -1f
        val moved = if (playing) ((now - at) * speed).toLong() else 0L
        return ((position + moved).toFloat() / duration).coerceIn(0f, 1f)
    }

    /** The same piece in the same state: nothing on the chip needs to change but the line. */
    fun sameAs(other: Playing?) = other != null && other.pkg == pkg && other.title == title && other.artist == artist &&
        other.playing == playing && other.cover === cover && other.canSkip == canSkip && other.canGoBack == canGoBack && other.elsewhere == elsewhere
}

/**
 * Which media session plays, told to [onChange] whenever that changes. The last session that
 * plays wins; a paused one stays for ten minutes after it was paused, then the chip goes.
 * Listens only between [start] and [stop], which the home screen calls as it shows and leaves.
 */
class NowPlaying(private val context: Context, private val onChange: (Playing?) -> Unit) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, NowPlayingService::class.java)
    private val ui = Handler(Looper.getMainLooper())
    private var watched: List<MediaController> = emptyList()
    private var shown: Playing? = null
    private var running = false

    /** The cover of the piece shown, scaled down once; the original is not kept. */
    private var coverOf: String? = null
    private var cover: Bitmap? = null

    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { list -> watch(list.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = pick()
        override fun onMetadataChanged(metadata: MediaMetadata?) = pick()
        override fun onSessionDestroyed() = pick()
    }

    /** A paused session runs out after ten minutes: looked at again now and then. */
    private val again = object : Runnable {
        override fun run() {
            pick()
            ui.postDelayed(this, 30_000)
        }
    }

    /** True when Android lets this app see the sessions: the listener is allowed. */
    fun allowed(): Boolean = try {
        manager.getActiveSessions(listener)
        true
    } catch (e: SecurityException) {
        false
    }

    fun start() {
        if (running) return
        val list = try {
            manager.getActiveSessions(listener)
        } catch (e: SecurityException) {
            // Not allowed: the chip stays away, and the settings say how to allow it.
            return
        }
        running = true
        manager.addOnActiveSessionsChangedListener(sessions, listener, ui)
        watch(list)
        ui.postDelayed(again, 30_000)
    }

    fun stop() {
        if (!running) return
        running = false
        ui.removeCallbacks(again)
        try {
            manager.removeOnActiveSessionsChangedListener(sessions)
        } catch (e: Exception) {
            Log.w(TAG, "could not stop listening to sessions", e)
        }
        for (c in watched) c.unregisterCallback(callback)
        watched = emptyList()
    }

    private fun watch(list: List<MediaController>) {
        for (c in watched) c.unregisterCallback(callback)
        watched = list.filter { it.packageName != context.packageName }
        for (c in watched) c.registerCallback(callback, ui)
        pick()
    }

    private fun pick() {
        val now = SystemClock.elapsedRealtime()
        // The list comes in Android's order, the most recent first: the first that plays wins,
        // else the first that was paused less than ten minutes ago.
        val usable = watched.filter { titleOf(it) != null }
        val chosen = usable.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING || it.playbackState?.state == PlaybackState.STATE_BUFFERING }
            ?: usable.firstOrNull { elsewhere(it) && fresh(it, now) }
            ?: usable.firstOrNull {
                val state = it.playbackState ?: return@firstOrNull false
                state.state == PlaybackState.STATE_PAUSED && now - state.lastPositionUpdateTime < PAUSED_FOR
            }
        val next = chosen?.let { describe(it) }
        if (next == null && shown == null) return
        // Told every time, the same piece too: where it stands now moves the line.
        shown = next
        onChange(next)
    }

    /**
     * Played on another device: the session sends its sound elsewhere and says neither playing nor paused. Spotify on
     * the TV does so while it plays on a phone or speaker (Leon, 09.12.2026: the app shows that music plays, Andito
     * did not).
     */
    private fun elsewhere(c: MediaController): Boolean {
        if (c.playbackInfo?.playbackType != MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE) return false
        val state = c.playbackState?.state ?: PlaybackState.STATE_NONE
        return state != PlaybackState.STATE_PLAYING && state != PlaybackState.STATE_BUFFERING && state != PlaybackState.STATE_PAUSED
    }

    /**
     * Whether a piece played elsewhere still plays, as far as can be told: a pause there is not told, only the next
     * piece is. So it counts until its length is over and a little more, or ten minutes where its length is not known.
     */
    private fun fresh(c: MediaController, now: Long): Boolean {
        val since = c.playbackState?.lastPositionUpdateTime ?: return false
        val length = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val left = if (length > 0) length - (c.playbackState?.position ?: 0L).coerceAtLeast(0L) + ELSEWHERE_AFTER else PAUSED_FOR
        return now - since < left
    }

    private fun titleOf(c: MediaController): String? {
        val data = c.metadata ?: return null
        return (data.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: data.getString(MediaMetadata.METADATA_KEY_TITLE))?.takeIf { it.isNotBlank() }
    }

    private fun describe(c: MediaController): Playing? {
        val data = c.metadata ?: return null
        val title = titleOf(c) ?: return null
        val artist = (data.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: data.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: data.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: data.getString(MediaMetadata.METADATA_KEY_ALBUM))?.takeIf { it.isNotBlank() }
        val state = c.playbackState
        val playing = state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING
        val actions = state?.actions ?: 0L
        // One cover at a time, scaled down at once to the size of the chip's.
        val key = c.packageName + "|" + title + "|" + artist
        if (key != coverOf) {
            coverOf = key
            cover = (data.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: data.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: data.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON))?.let { small(it) }
        }
        return Playing(
            pkg = c.packageName, title = title, artist = artist, cover = cover, playing = playing,
            position = state?.position ?: -1L, at = state?.lastPositionUpdateTime ?: 0L, speed = state?.playbackSpeed ?: 1f,
            duration = data.getLong(MediaMetadata.METADATA_KEY_DURATION),
            canSkip = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            canGoBack = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            controller = c,
            elsewhere = elsewhere(c),
        )
    }

    private fun small(source: Bitmap): Bitmap? = try {
        val side = S.px(COVER)
        roundedBitmap(side, side, S.f(14f)) { canvas ->
            // The middle square of the picture, as a cover is shown everywhere.
            val s = minOf(source.width, source.height)
            val from = android.graphics.Rect((source.width - s) / 2, (source.height - s) / 2, (source.width + s) / 2, (source.height + s) / 2)
            canvas.drawBitmap(source, from, android.graphics.Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    } catch (e: Exception) {
        Log.w(TAG, "could not scale the cover", e)
        null
    }

    companion object {
        private const val TAG = "AnditoNowPlaying"
        const val PAUSED_FOR = 10 * 60_000L

        /** How long a piece played elsewhere stays after its length is over: the next one may come a moment late. */
        const val ELSEWHERE_AFTER = 2 * 60_000L
        const val COVER = 56
    }
}

/**
 * The small mark on the favorite of the app that plays: three bars that rise and fall while the
 * music plays, and stand still while it is paused. It draws only itself, a few times a second
 * more would be wasted on bars this small.
 */
class PlayingMark(context: Context) : View(context) {
    private val ground = plate(0xB3101010.toInt(), S.f(10f), 0x33FFFFFF, S.px(1))
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var t = 0f
    private var run: ValueAnimator? = null

    /** Moving while true, still while false. */
    var moving = false
        set(value) {
            field = value
            sync()
        }

    init {
        background = ground
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        sync()
    }

    override fun onDetachedFromWindow() {
        run?.cancel()
        run = null
        super.onDetachedFromWindow()
    }

    private fun sync() {
        val should = moving && isAttachedToWindow && Motion.allowed
        if (should == (run != null)) return
        run?.cancel()
        run = null
        if (should) run = ValueAnimator.ofFloat(0f, 1f).apply {
            // Real time on the screen, also on a TV whose animations run at another scale (Kit, Rules, "Times are real times").
            duration = Motion.ms(1100)
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = S.f(4f)
        val gap = S.f(3f)
        val baseY = height - S.f(7f)
        val left = (width - 3 * w - 2 * gap) / 2
        // Heights and offsets as on the canvas (NowPlaying.dc.html): 10, 16 and 8 dp, each on its own beat.
        val tall = floatArrayOf(10f, 16f, 8f)
        val shift = floatArrayOf(0.27f, 0.64f, 0f)
        for (i in 0..2) {
            val phase = if (run != null) (t + shift[i]) % 1f else 0.5f
            // Up and down on a soft curve, between 45 and 110 percent of the bar's height.
            val k = 0.45f + 0.65f * (0.5f - 0.5f * Math.cos(phase * 2 * Math.PI).toFloat())
            val h = S.f(tall[i]) * (if (run != null) k else 0.8f)
            val x = left + i * (w + gap)
            canvas.drawRoundRect(x, baseY - h, x + w, baseY, w / 2, w / 2, bar)
        }
    }
}
