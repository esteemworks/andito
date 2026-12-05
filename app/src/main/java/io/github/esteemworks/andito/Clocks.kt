package io.github.esteemworks.andito

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.format.DateFormat
import android.view.View
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The clocks drawn by hand, from the designs on the canvas of 17.11.2026 (all of them taken,
 * 18.11.2026). The three first clocks stay as they were, built from text views; these eleven
 * draw themselves, in the sizes of the design, which are the sizes on the screen.
 *
 * - "lens": the figures are glass, the picture shows through them, brighter and out of focus.
 * - "layers": the figures cut from paper, sheet upon sheet, like the pictures behind them.
 * - "depth": big figures that sink into the picture at their foot, as behind its nearest hill.
 * - "fill": the hour a quiet shape that fills with the tone of the picture as the hour passes.
 * - "dots": figures from a grid of points.
 * - "shapes": the hour in a tilted tile of the accent, the minutes in a disc of glass.
 * - "cookie": a face of glass with a wavy rim, no marks, two bold hands.
 * - "hands": no face at all, two hands and four marks, the time in figures beside them.
 * - "sunpath": the time over the arc of the day, the sun where it stands now.
 * - "poster": narrow, giant hours, the minutes raised beside them.
 * - "float": two huge rows that overlap like two sheets.
 *
 * Shadows are drawn once a minute into a picture of their own: a blur is the dearest thing to
 * draw, and the clocks of glass draw again ten times a second while the picture behind them moves.
 */
class FaceClock(
    context: Context,
    private val style: String,
    /** The blurred picture of this moment, for the clocks of glass. */
    private val glass: () -> Bitmap?,
) : View(context), LiveGlass {

    companion object {
        /**
         * Room around every clock, in the units of the design, for shadows that reach past it: the
         * shadow of the tilted hour of Shapes was cut off at the edge of the view (19.11.2026).
         * The home screen places the clock this much further up and left.
         */
        const val ROOM = 56f

        val names = linkedMapOf(
            "lens" to "Lens", "layers" to "Layers", "depth" to "Depth", "fill" to "Fill", "dots" to "Dots",
            "shapes" to "Shapes", "cookie" to "Cookie", "hands" to "Hands", "sunpath" to "Sun path",
            "poster" to "Poster", "float" to "Float",
        )

        /** Width and height of each clock, in the units of the design. */
        private val sizes = mapOf(
            "lens" to (680 to 320), "layers" to (780 to 330), "depth" to (800 to 380), "fill" to (620 to 340),
            "dots" to (720 to 290), "shapes" to (540 to 390), "cookie" to (780 to 330), "hands" to (720 to 330),
            "sunpath" to (620 to 340), "poster" to (580 to 300), "float" to (660 to 380),
        )

        fun width(style: String) = sizes[style]?.first ?: 600
        fun height(style: String) = sizes[style]?.second ?: 320

        /** Figures five points across and seven down. */
        private val GRID = arrayOf(
            arrayOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
            arrayOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
            arrayOf("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
            arrayOf("11111", "00010", "00100", "00010", "00001", "10001", "01110"),
            arrayOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
            arrayOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
            arrayOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
            arrayOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
            arrayOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
            arrayOf("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
        )
    }

    private val usesGlass = style == "lens" || style == "shapes" || style == "cookie"

    // ----- colors, read when the clock is made: a new look builds the clock anew -----

    private val clock = Look.CLOCK
    private val quiet = alpha(Look.CLOCK, 0.72f)
    private val onLight = Look.light && Look.CLOCK != Color.WHITE

    /** The tone of the picture, light end and deep end, as the minutes of the first clocks carry it. */
    private val toneFrom = if (onLight) Look.LINE_END else Look.LINE_START
    private val toneTo = if (onLight) Look.ACCENT else mix(Look.LINE_START, Look.LINE_END, 0.35f)
    private val tones = Look.photoTones ?: Triple(Look.wall1, Look.wall2, Look.wall3)
    private val paper = if (onLight) Look.CLOCK else mix(Color.WHITE, tones.first, 0.9f)
    private val shade = if (Look.light) 0.20f else 0.45f
    private val lensShade = if (Look.light) 0.16f else 0.42f

    // ----- time -----

    private val now: Calendar = Calendar.getInstance()
    private var drawnMinute = -1

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            now.timeInMillis = System.currentTimeMillis()
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        context.registerReceiver(tick, filter)
        now.timeInMillis = System.currentTimeMillis()
    }

    override fun onDetachedFromWindow() {
        try {
            context.unregisterReceiver(tick)
        } catch (e: IllegalArgumentException) {
            // Not registered.
        }
        super.onDetachedFromWindow()
    }

    override fun refresh() {
        if (usesGlass) invalidate()
    }

    private fun hours(): String {
        val h = now.get(Calendar.HOUR_OF_DAY)
        if (DateFormat.is24HourFormat(context)) return "%02d".format(h)
        val twelve = h % 12
        return (if (twelve == 0) 12 else twelve).toString()
    }

    private fun minutes() = "%02d".format(now.get(Calendar.MINUTE))

    private fun date(format: String) = DateFormat.format(format, now).toString()

    private fun clockTime(minutesOfDay: Int): String {
        val h = minutesOfDay / 60
        val m = minutesOfDay % 60
        if (DateFormat.is24HourFormat(context)) return "%02d:%02d".format(h, m)
        val twelve = h % 12
        return "%d:%02d".format(if (twelve == 0) 12 else twelve, m)
    }

    // ----- paints -----

    private fun figures(size: Float, weight: Int, width: Int = 100, spacing: Float = -0.03f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Display.face(context, weight, width)
        textSize = size
        fontFeatureSettings = "tnum"
        letterSpacing = spacing
    }

    private fun words(size: Float, weight: Int, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Display.text(context, weight, size.toInt())
        textSize = size
        this.color = color
    }

    private val bounds = Rect()

    /**
     * How far the figures reach above their baseline. Text is placed here by the top of its figures.
     * Measured on figures with a flat top: the round ones reach a little higher, as round letters
     * do, and measured with them a flat "15" stood lower than a round "26" beside it (Poster,
     * 18.11.2026). The bigger the figures, the more it showed.
     */
    private fun capOf(paint: Paint): Float {
        paint.getTextBounds("157", 0, 3, bounds)
        return -bounds.top.toFloat()
    }

    /** [text] with the top of its ink at [top]. */
    private fun inked(canvas: Canvas, text: String, x: Float, top: Float, paint: Paint) {
        // From the outlines themselves: the bounds Android reports for text stood a few pixels off.
        val outline = Path()
        paint.getTextPath(text, 0, text.length, 0f, 0f, outline)
        val ink = RectF()
        outline.computeBounds(ink, true)
        canvas.drawText(text, x, top - ink.top, paint)
    }

    /** Words in capitals with air between the letters, the family's small labels. */
    private fun caps(canvas: Canvas, text: String, x: Float, top: Float, size: Float, color: Int, spacing: Float = 0.14f, center: Boolean = false) {
        val paint = words(size, 700, color).apply { letterSpacing = spacing }
        val upper = text.uppercase(Locale.getDefault())
        paint.getTextBounds("H", 0, 1, bounds)
        val left = if (center) x - paint.measureText(upper) / 2 else x
        canvas.drawText(upper, left, top - bounds.top, paint)
    }

    private fun line(canvas: Canvas, text: String, x: Float, top: Float, size: Float, weight: Int, color: Int) {
        val paint = words(size, weight, color)
        paint.getTextBounds("Hd", 0, 2, bounds)
        canvas.drawText(text, x, top - bounds.top, paint)
    }

    /** The tone of the picture down the figures, light to deep. */
    private fun toned(paint: Paint, top: Float, cap: Float): Paint = paint.apply {
        shader = LinearGradient(0f, top + cap * 0.1f, 0f, top + cap * 1.05f, toneFrom, toneTo, Shader.TileMode.CLAMP)
    }

    private fun shadowOf(paint: Paint, radius: Float, share: Float): Paint = Paint(paint).apply {
        shader = null
        style = Paint.Style.FILL
        color = alpha(Color.BLACK, share)
        maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
    }

    private val place = IntArray(2)
    private val fit = Matrix()

    /** Paint that fills with the blurred picture behind this clock, at the place it lies on the screen. */
    private fun glassPaint(bright: Float = 1f, saturate: Float = 1f): Paint? {
        val picture = glass() ?: return null
        getLocationInWindow(place)
        val root = rootView
        val k = S.k
        fit.setScale(root.width.toFloat() / picture.width / k, root.height.toFloat() / picture.height / k)
        fit.postTranslate(-place[0] / k - ROOM, -place[1] / k - ROOM)
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(fit) }
            if (bright != 1f || saturate != 1f) {
                val matrix = ColorMatrix().apply { setSaturation(saturate) }
                matrix.postConcat(ColorMatrix().apply { setScale(bright, bright, bright, 1f) })
                colorFilter = ColorMatrixColorFilter(matrix)
            }
        }
    }

    /** The light that catches the rim of glass: bright at the upper left, faint in the middle, bright again below. */
    private fun rim(left: Float, top: Float, right: Float, bottom: Float, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        shader = LinearGradient(
            left, top, right, bottom,
            intArrayOf(alpha(Color.WHITE, 0.95f), alpha(Color.WHITE, 0.10f), alpha(Color.WHITE, 0.55f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
    }

    // ----- drawing -----

    private var shadows: Bitmap? = null
    private val shadowCanvas = Canvas()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(S.px(width(style) + 2 * ROOM.toInt()), S.px(height(style) + 2 * ROOM.toInt()))
    }

    override fun onDraw(canvas: Canvas) {
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        if (width <= 0 || height <= 0) return
        // The shadows of this minute, drawn once.
        var under = shadows
        if (under == null || under.width != width || under.height != height) {
            under = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            shadows = under
            drawnMinute = -1
        }
        if (minute != drawnMinute) {
            under.eraseColor(Color.TRANSPARENT)
            shadowCanvas.setBitmap(under)
            shadowCanvas.save()
            shadowCanvas.scale(S.k, S.k)
            shadowCanvas.translate(ROOM, ROOM)
            draw(shadowCanvas, shadowsOnly = true)
            shadowCanvas.restore()
            shadowCanvas.setBitmap(null)
            drawnMinute = minute
        }
        canvas.drawBitmap(under, 0f, 0f, null)
        canvas.save()
        canvas.scale(S.k, S.k)
        canvas.translate(ROOM, ROOM)
        draw(canvas, shadowsOnly = false)
        canvas.restore()
    }

    private fun draw(canvas: Canvas, shadowsOnly: Boolean) {
        when (style) {
            "lens" -> lens(canvas, shadowsOnly)
            "layers" -> layers(canvas, shadowsOnly)
            "depth" -> if (!shadowsOnly) depth(canvas)
            "fill" -> if (!shadowsOnly) fill(canvas)
            "dots" -> if (!shadowsOnly) dots(canvas)
            "shapes" -> shapes(canvas, shadowsOnly)
            "cookie" -> cookie(canvas, shadowsOnly)
            "hands" -> hands(canvas, shadowsOnly)
            "sunpath" -> if (!shadowsOnly) sunPath(canvas)
            "poster" -> if (!shadowsOnly) poster(canvas)
            "float" -> float(canvas, shadowsOnly)
        }
    }

    /** The figures are glass: the picture shows through them, brighter and out of focus, and only their rims catch light. */
    private fun lens(canvas: Canvas, shadowsOnly: Boolean) {
        val paint = figures(236f, 800)
        val cap = capOf(paint)
        val top = 10f
        val base = top + cap
        val h = hours()
        val m = minutes()
        val hw = paint.measureText(h)
        val mx = hw + 40f
        val mw = paint.measureText(m)
        if (shadowsOnly) {
            val dark = shadowOf(paint, 13f, lensShade)
            canvas.drawText(h, 0f, base + 16f, dark)
            canvas.drawText(m, mx, base + 16f, dark)
            return
        }
        glassPaint(if (Look.light) 1.08f else 1.5f, 1.5f)?.let { through ->
            through.textSize = paint.textSize
            through.typeface = paint.typeface
            through.fontFeatureSettings = paint.fontFeatureSettings
            through.letterSpacing = paint.letterSpacing
            canvas.drawText(h, 0f, base, through)
            canvas.drawText(m, mx, base, through)
        }
        // A breath of white on the hours, the tone of the picture on the minutes.
        val white = Paint(paint).apply {
            shader = LinearGradient(
                0f, top, hw * 0.4f, base,
                if (Look.light) intArrayOf(alpha(Color.WHITE, 0.55f), alpha(Color.WHITE, 0.22f), alpha(Color.WHITE, 0.40f))
                else intArrayOf(alpha(Color.WHITE, 0.26f), alpha(Color.WHITE, 0.05f), alpha(Color.WHITE, 0.16f)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawText(h, 0f, base, white)
        val tone = Look.ACCENT
        val tinted = Paint(paint).apply {
            shader = LinearGradient(
                mx, top, mx + mw * 0.4f, base,
                intArrayOf(
                    alpha(mix(tone, Color.WHITE, 0.4f), if (Look.light) 0.75f else 0.62f),
                    alpha(tone, if (Look.light) 0.45f else 0.34f),
                    alpha(mix(tone, Color.WHITE, 0.3f), if (Look.light) 0.62f else 0.5f),
                ),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawText(m, mx, base, tinted)
        val edge = Paint(paint).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        edge.shader = rim(0f, top, hw, base, 2.5f).shader
        canvas.drawText(h, 0f, base, edge)
        edge.shader = rim(mx, top, mx + mw, base, 2.5f).shader
        canvas.drawText(m, mx, base, edge)
        caps(canvas, date(context.getString(R.string.date_long)), 8f, base + 44f, 26f, quiet)
    }

    /** The figures cut from paper, sheet upon sheet, like the pictures behind them. */
    private fun layers(canvas: Canvas, shadowsOnly: Boolean) {
        val paint = figures(214f, 800)
        val cap = capOf(paint)
        val top = 6f
        val base = top + cap
        val h = hours()
        val m = minutes()
        val mx = paint.measureText(h) + 48f
        // Deepest sheet first. By night the deep tone lies lowest, by day the light one.
        val sheets = listOf(
            30f to (if (Look.light) tones.first else tones.third),
            20f to tones.second,
            10f to (if (Look.light) tones.third else tones.first),
        )
        if (shadowsOnly) {
            val dark = shadowOf(paint, 5f, shade)
            for ((off, _) in sheets + (0f to 0)) {
                canvas.drawText(h, off + 5f, base + off + 6f, dark)
                canvas.drawText(m, mx + off + 5f, base + off + 6f, dark)
            }
            return
        }
        for ((off, color) in sheets) {
            paint.color = color
            canvas.drawText(h, off, base + off, paint)
            canvas.drawText(m, mx + off, base + off, paint)
        }
        paint.color = paper
        canvas.drawText(h, 0f, base, paint)
        canvas.drawText(m, mx, base, toned(Paint(paint), top, cap))
        caps(canvas, date(context.getString(R.string.date_long)), 6f, base + 30f + 34f, 26f, quiet)
    }

    /**
     * Big figures that stand in the picture: at their foot they sink away, as behind its nearest
     * hill. The picture is one picture, not sheets the clock could stand between, so the hill is
     * a soft wave along which the figures fade.
     */
    private fun depth(canvas: Canvas) {
        caps(canvas, date(context.getString(R.string.date_long)), 8f, 0f, 24f, quiet)
        val paint = figures(290f, 800)
        val cap = capOf(paint)
        val top = 52f
        val base = top + cap
        val h = hours()
        val m = minutes()
        val mx = paint.measureText(h) + 20f
        val w = mx + paint.measureText(m) + 40f
        val layer = canvas.saveLayer(-ROOM, -ROOM, width(style) + ROOM, height(style) + ROOM, null)
        val dark = shadowOf(paint, 18f, shade)
        canvas.drawText(h, 0f, base + 16f, dark)
        canvas.drawText(m, mx, base + 16f, dark)
        paint.color = paper
        canvas.drawText(h, 0f, base, paint)
        canvas.drawText(m, mx, base, toned(Paint(paint), top, cap))
        // The hill: everything below a gentle wave goes, with a soft edge.
        val hill = top + cap * 0.84f
        val wave = Path().apply {
            moveTo(-40f, hill + 10f)
            cubicTo(w * 0.22f, hill - 26f, w * 0.42f, hill + 30f, w * 0.62f, hill)
            cubicTo(w * 0.8f, hill - 22f, w * 0.92f, hill + 8f, w + 60f, hill - 6f)
            lineTo(w + 60f, height(style) + 60f)
            lineTo(-40f, height(style) + 60f)
            close()
        }
        canvas.drawPath(wave, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL)
        })
        canvas.restoreToCount(layer)
    }

    /** The hour is a quiet shape, and the tone of the picture rises in it as the hour passes. */
    private fun fill(canvas: Canvas) {
        val paint = figures(250f, 800, spacing = -0.04f)
        val cap = capOf(paint)
        val top = 8f
        val base = top + cap
        val h = hours()
        paint.color = alpha(clock, 0.28f)
        canvas.drawText(h, 0f, base, paint)
        val passed = now.get(Calendar.MINUTE) / 60f
        canvas.save()
        canvas.clipRect(-20f, base - cap * passed, paint.measureText(h) + 20f, base + 40f)
        canvas.drawText(h, 0f, base, toned(Paint(paint).apply { color = Color.WHITE }, top, cap))
        canvas.restore()
        val small = figures(96f, 700, spacing = -0.02f).apply { color = clock }
        val outline = Path()
        paint.getTextPath(h, 0, h.length, 0f, base, outline)
        val ink = RectF()
        outline.computeBounds(ink, true)
        inked(canvas, minutes(), paint.measureText(h) + 22f, ink.top, small)
        line(canvas, date(context.getString(R.string.date_long_comma)), 6f, base + 40f, 34f, 600, clock)
    }

    /** Figures from a grid of points. */
    private fun dots(canvas: Canvas) {
        val h = hours().padStart(2, ' ')
        val m = minutes()
        val pitch = 30f
        val r = 10.5f
        val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(clock, 0.13f) }
        val lit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = clock }
        val toneDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = toneFrom }
        fun put(digit: Char, left: Float, on: Paint) {
            val rows = if (digit.isDigit()) GRID[digit - '0'] else null
            for (y in 0 until 7) for (x in 0 until 5) {
                val bit = rows?.get(y)?.get(x) == '1'
                canvas.drawCircle(left + x * pitch + 15f, 6f + y * pitch + 15f, r, if (bit) on else off)
            }
        }
        put(h[0], 0f, lit)
        put(h[1], 170f, lit)
        put(m[0], 380f, toneDot)
        put(m[1], 550f, toneDot)
        caps(canvas, date(context.getString(R.string.date_short)), 0f, 6f + 7 * pitch + 30f, 24f, quiet, spacing = 0.3f)
    }

    /** The hour in a tilted tile of the accent, the minutes in a disc of glass. */
    private fun shapes(canvas: Canvas, shadowsOnly: Boolean) {
        val tile = RectF(6f, 6f, 256f, 256f)
        val disc = RectF(222f, 80f, 452f, 310f)
        val pill = words(26f, 600, Look.TEXT)
        val day = date(context.getString(R.string.date_short_comma))
        val pillRect = RectF(26f, 322f, 26f + pill.measureText(day) + 48f, 322f + 52f)
        if (shadowsOnly) {
            val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = alpha(Color.BLACK, shade)
                maskFilter = BlurMaskFilter(22f, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.save()
            canvas.rotate(-7f, tile.centerX(), tile.centerY() + 22f)
            canvas.drawRoundRect(RectF(tile).apply { offset(0f, 22f) }, 76f, 76f, dark)
            canvas.restore()
            canvas.drawOval(RectF(disc).apply { offset(0f, 22f) }, dark)
            return
        }
        // The tile of the accent.
        canvas.save()
        canvas.rotate(-7f, tile.centerX(), tile.centerY())
        canvas.drawRoundRect(tile, 76f, 76f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(tile.left, tile.top, tile.right, tile.bottom, toneFrom, toneTo, Shader.TileMode.CLAMP)
        })
        val big = figures(168f, 800, spacing = -0.04f).apply { color = if (Look.light) Color.WHITE else 0xFF1A1A1E.toInt() }
        val h = hours()
        canvas.drawText(h, tile.centerX() - big.measureText(h) / 2, tile.centerY() + capOf(big) / 2, big)
        canvas.restore()
        // The disc of glass. A disc is the same turned, so only its figures turn.
        glassPaint()?.let { canvas.drawOval(disc, it) }
        canvas.drawOval(disc, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.GLASS_TINT })
        canvas.drawOval(disc, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Look.GLASS_LINE
        })
        val mid = figures(148f, 800, spacing = -0.04f).apply { color = Look.TEXT }
        val m = minutes()
        canvas.save()
        canvas.rotate(5f, disc.centerX(), disc.centerY())
        canvas.drawText(m, disc.centerX() - mid.measureText(m) / 2, disc.centerY() + capOf(mid) / 2, mid)
        canvas.restore()
        // The date in a pill of glass below.
        glassPaint()?.let { canvas.drawRoundRect(pillRect, 26f, 26f, it) }
        canvas.drawRoundRect(pillRect, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.GLASS_TINT })
        canvas.drawRoundRect(pillRect, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Look.GLASS_LINE
        })
        line(canvas, day, pillRect.left + 24f, pillRect.top + 14f, 26f, 600, Look.TEXT)
    }

    /** The hour hand and the minute hand, from the middle of a face. Angles from twelve, clockwise. */
    private fun hand(canvas: Canvas, cx: Float, cy: Float, length: Float, turn: Float, paint: Paint) {
        val a = turn * 2 * PI
        canvas.drawLine(cx, cy, cx + (length * sin(a)).toFloat(), cy - (length * cos(a)).toFloat(), paint)
    }

    private fun turns(): Pair<Float, Float> {
        val m = now.get(Calendar.MINUTE)
        val h = now.get(Calendar.HOUR) + m / 60f
        return h / 12f to m / 60f
    }

    /** A face of glass with a wavy rim, no marks or numbers, two bold hands. */
    private fun cookie(canvas: Canvas, shadowsOnly: Boolean) {
        val cx = 155f
        val cy = 160f
        val edge = Path()
        for (i in 0..144) {
            val a = i / 144.0 * 2 * PI
            val r = 143 + 8 * cos(12 * a)
            val x = (cx + r * sin(a)).toFloat()
            val y = (cy - r * cos(a)).toFloat()
            if (i == 0) edge.moveTo(x, y) else edge.lineTo(x, y)
        }
        edge.close()
        if (shadowsOnly) {
            canvas.save()
            canvas.translate(0f, 16f)
            canvas.drawPath(edge, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = alpha(Color.BLACK, lensShade)
                maskFilter = BlurMaskFilter(13f, BlurMaskFilter.Blur.NORMAL)
            })
            canvas.restore()
            return
        }
        glassPaint(saturate = 1.2f)?.let { canvas.drawPath(edge, it) }
        canvas.drawPath(edge, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.GLASS_TINT })
        canvas.drawPath(edge, rim(cx - 150f, cy - 150f, cx + 150f, cy + 150f, 2.5f))
        val (hourTurn, minuteTurn) = turns()
        hand(canvas, cx, cy, 72f, hourTurn, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Look.TEXT
            strokeWidth = 30f
            strokeCap = Paint.Cap.ROUND
        })
        hand(canvas, cx, cy, 107f, minuteTurn, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = toneFrom
            strokeWidth = 20f
            strokeCap = Paint.Cap.ROUND
        })
        canvas.drawCircle(cx, cy, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.wallBase or 0xFF000000.toInt() })
        caps(canvas, date("EEEE"), 354f, cy - 46f, 26f, quiet)
        line(canvas, date(context.getString(R.string.date_day_month)), 354f, cy - 6f, 46f, 600, clock)
    }

    /** No face at all: two hands and four marks float on the picture, the time in figures beside them. */
    private fun hands(canvas: Canvas, shadowsOnly: Boolean) {
        val cx = 155f
        val cy = 160f
        val (hourTurn, minuteTurn) = turns()
        fun face(dark: Paint?) {
            val marks = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 10f
                strokeCap = Paint.Cap.ROUND
                color = dark?.color ?: alpha(clock, 0.5f)
                maskFilter = dark?.maskFilter
            }
            for (q in 0 until 4) {
                val a = q * PI / 2
                canvas.drawLine(
                    cx + (128 * sin(a)).toFloat(), cy - (128 * cos(a)).toFloat(),
                    cx + (146 * sin(a)).toFloat(), cy - (146 * cos(a)).toFloat(), marks,
                )
            }
            fun pen(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = width
                strokeCap = Paint.Cap.ROUND
                this.color = dark?.color ?: color
                maskFilter = dark?.maskFilter
            }
            hand(canvas, cx, cy, 80f, hourTurn, pen(16f, clock))
            hand(canvas, cx, cy, 118f, minuteTurn, pen(10f, toneFrom))
            canvas.drawCircle(cx, cy, 13f, pen(0f, clock))
            if (dark == null) canvas.drawCircle(cx, cy, 5f, pen(0f, toneFrom))
        }
        if (shadowsOnly) {
            canvas.save()
            canvas.translate(0f, 10f)
            face(Paint().apply {
                color = alpha(Color.BLACK, shade)
                maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL)
            })
            canvas.restore()
            return
        }
        face(null)
        val paint = figures(76f, 700, spacing = -0.02f).apply { color = clock }
        val cap = capOf(paint)
        val top = cy - 52f
        val h = hours()
        canvas.drawText(h, 354f, top + cap, paint)
        canvas.drawText(":" + minutes(), 354f + paint.measureText(h), top + cap, toned(Paint(paint), top, cap))
        caps(canvas, date(context.getString(R.string.date_short)), 356f, top + cap + 24f, 24f, quiet)
    }

    /** The time above the arc of the day, the sun where it stands right now. */
    private fun sunPath(canvas: Canvas) {
        val paint = figures(150f, 700).apply { color = clock }
        val cap = capOf(paint)
        val top = 6f
        val h = hours()
        canvas.drawText(h, 0f, top + cap, paint)
        canvas.drawText(minutes(), paint.measureText(h) + 22f, top + cap, toned(Paint(paint), top, cap))
        val y0 = top + cap + 34f
        val ground = y0 + 130f
        val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
            color = alpha(clock, 0.55f)
            pathEffect = DashPathEffect(floatArrayOf(2f, 12f), 0f)
        }
        canvas.drawArc(RectF(20f, ground - 108f, 540f, ground + 108f), 180f, 180f, false, arc)
        canvas.drawLine(0f, ground, 560f, ground, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
            color = alpha(clock, 0.3f)
        })
        val (rise, set) = Sun.riseAndSet(now)
        val at = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        // By night the sun rests where it went down or will come up, faint.
        val day = at in rise..set
        val share = ((at - rise).toFloat() / (set - rise).coerceAtLeast(1)).coerceIn(0f, 1f)
        val angle = PI * (1 - share)
        val sx = (280 + 260 * cos(angle)).toFloat()
        val sy = (ground - 108 * sin(angle)).toFloat()
        val glow = if (day) 1f else 0.4f
        canvas.drawCircle(sx, sy, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = alpha(toneFrom, 0.55f * glow)
            maskFilter = BlurMaskFilter(8f, BlurMaskFilter.Blur.NORMAL)
        })
        canvas.drawCircle(sx, sy, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(toneFrom, glow) })
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = clock }
        canvas.drawCircle(20f, ground, 5f, dot)
        canvas.drawCircle(540f, ground, 5f, dot)
        val label = words(22f, 600, quiet).apply { fontFeatureSettings = "tnum" }
        label.getTextBounds("0", 0, 1, bounds)
        val ly = ground + 18f - bounds.top
        canvas.drawText(clockTime(rise), 0f, ly, label)
        val setText = clockTime(set)
        canvas.drawText(setText, 560f - label.measureText(setText), ly, label)
        caps(canvas, date(context.getString(R.string.date_short)), 280f, ground + 19f, 20f, quiet, center = true)
    }

    /** Narrow, giant hours, the minutes raised beside them. */
    private fun poster(canvas: Canvas) {
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Display.cut(context, 800, 75, 96)
            textSize = 330f
            fontFeatureSettings = "tnum"
            letterSpacing = -0.04f
            color = clock
        }
        val cap = capOf(big)
        val top = 8f
        val h = hours()
        // Both by the top of what is drawn: side by side at two sizes, any other measure left
        // the minutes a few pixels above the hours (18.11.2026).
        inked(canvas, h, 0f, top, big)
        val x = big.measureText(h) + 24f
        val mid = figures(124f, 800)
        val mcap = capOf(mid)
        inked(canvas, minutes(), x, top, toned(mid, top, mcap))
        val ruleY = top + mcap + 24f
        canvas.drawRect(x + 2f, ruleY, x + 98f, ruleY + 4f, Paint().apply { color = alpha(clock, 0.5f) })
        caps(canvas, date("EEE"), x + 2f, ruleY + 22f, 26f, clock)
        caps(canvas, date(context.getString(R.string.date_day_month_short)), x + 2f, ruleY + 60f, 26f, quiet)
    }

    /** Two huge rows that overlap like two sheets, the minutes lying on the hours. */
    private fun float(canvas: Canvas, shadowsOnly: Boolean) {
        val paint = figures(230f, 800)
        val cap = capOf(paint)
        val top = 8f
        val mTop = top + cap * 0.62f
        val m = minutes()
        if (shadowsOnly) return
        paint.color = paper
        val h = hours()
        canvas.drawText(h, 0f, top + cap, paint)
        // The shadow of the minutes lies on the hours: it is drawn here, above them, not below with the rest.
        canvas.drawText(m, 118f, mTop + cap + 12f, shadowOf(paint, 14f, shade))
        canvas.drawText(m, 118f, mTop + cap, toned(Paint(paint), mTop, cap))
        val x = maxOf(paint.measureText(h), 118f + paint.measureText(m)) + 36f
        caps(canvas, date("EEEE"), x, top + 12f, 26f, quiet)
        caps(canvas, date(context.getString(R.string.date_day_month)), x, top + 50f, 26f, quiet)
    }
}
