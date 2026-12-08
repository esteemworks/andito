package io.github.esteemworks.andito

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.FocusFinder
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * All sizes are written for a 1920 x 1080 screen, the way the design is drawn: the family's sizes
 * doubled, an 8 px grid, no text below 24 px. [S] scales them to the real screen.
 */
object S {
    var k = 1f
    fun px(v: Int): Int = (v * k).roundToInt()
    fun f(v: Float): Float = v * k
}

/** Nothing moves when the TV is set to no animations. */
fun motionAllowed() = Motion.allowed

fun TextView.sizePx(v: Int) = setTextSize(TypedValue.COMPLEX_UNIT_PX, S.f(v.toFloat()))

fun plate(color: Int, radius: Float, line: Int = Color.TRANSPARENT, linePx: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (linePx > 0) setStroke(linePx, line)
}

/** Fades a focus ring in or out. The ring arrives a little slower than it leaves. */
fun fadeRing(ring: Drawable, show: Boolean, running: ObjectAnimator?): ObjectAnimator? {
    running?.cancel()
    val target = if (show) 255 else 0
    if (!Motion.allowed) {
        ring.alpha = target
        return null
    }
    return ObjectAnimator.ofInt(ring, "alpha", ring.alpha, target).apply {
        duration = Motion.ms(if (show) Motion.FOCUS_IN else Motion.FOCUS_OUT)
        interpolator = Motion.easeOut
        start()
    }
}

/**
 * The edge of a piece of glass with the focus, around a shape of this size: it catches the light
 * at the upper left corner, white, and lets it out again at the lower right, in the accent. In
 * between the edge is only half there, the way the rim of a pane shows. A straight run from white
 * to the accent read as a flat, printed frame (16.11.2026).
 */
fun glassEdge(left: Float, top: Float, right: Float, bottom: Float): Shader {
    // Where the corners lie, as shares of a full turn, clockwise from three o'clock.
    val corner = (kotlin.math.atan2(bottom - top, right - left) / (2 * Math.PI)).toFloat().coerceIn(0.03f, 0.22f)
    val faint = alpha(Look.FOCUS, 0.38f)
    val side = alpha(mix(Look.FOCUS, Look.FOCUS_END, 0.5f), 0.55f)
    return android.graphics.SweepGradient(
        (left + right) / 2, (top + bottom) / 2,
        intArrayOf(side, Look.FOCUS_END, faint, faint, Look.FOCUS, alpha(Look.FOCUS, 0.62f), side),
        floatArrayOf(0f, corner, 0.27f, 0.5f - corner, 0.5f + corner, 1f - corner, 1f),
    )
}

/**
 * The focus on a row or a button: a plate that is lit from above, with an edge of light that runs
 * from white at the upper left into the accent at the lower right. A bare white frame said where
 * the focus is and nothing more; it did not look like part of the glass around it (16.11.2026).
 */
class FocusPlate(private val radius: Float) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = S.f(3f)
    }
    private var shown = 255

    override fun onBoundsChange(bounds: Rect) {
        val l = bounds.left.toFloat()
        val t = bounds.top.toFloat()
        val r = bounds.right.toFloat()
        val b = bounds.bottom.toFloat()
        fill.shader = LinearGradient(0f, t, 0f, b, Look.FOCUS_FILL, Look.FOCUS_FILL_END, Shader.TileMode.CLAMP)
        edge.shader = glassEdge(l, t, r, b)
    }

    override fun draw(canvas: Canvas) {
        if (shown == 0) return
        val half = edge.strokeWidth / 2
        val b = bounds
        fill.alpha = shown
        edge.alpha = shown
        canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), radius, radius, fill)
        canvas.drawRoundRect(b.left + half, b.top + half, b.right - half, b.bottom - half, radius - half, radius - half, edge)
    }

    override fun setAlpha(alpha: Int) {
        shown = alpha
        invalidateSelf()
    }

    override fun getAlpha() = shown

    override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** A plain look, and over it the focus, which fades in when it arrives. */
fun View.focusLook(color: Int, radius: Float, line: Int = Look.LAYER_LINE) {
    val plain = plate(color, radius, line, S.px(2))
    val ring = FocusPlate(radius).apply { alpha = 0 }
    background = LayerDrawable(arrayOf(plain, ring))
    isFocusable = true
    isClickable = true
    var fade: ObjectAnimator? = null
    setOnFocusChangeListener { _, has -> fade = fadeRing(ring, has, fade) }
}

fun label(context: Context, text: String, size: Int, color: Int = Look.TEXT, bold: Boolean = false) = TextView(context).apply {
    this.text = text
    setTextColor(color)
    sizePx(size)
    includeFontPadding = false
    // Every word in the family's face: the TV's own face beside the clock looked like two products.
    typeface = Display.text(context, if (bold) 700 else 450, size)
}

fun icon(context: Context, resource: Int, sizePx: Int, color: Int = Look.TEXT_SOFT) = ImageView(context).apply {
    setImageResource(resource)
    setColorFilter(color)
    layoutParams = LinearLayout.LayoutParams(S.px(sizePx), S.px(sizePx))
}

fun View.isInside(parent: View): Boolean {
    var v: View? = this
    while (v != null) {
        if (v === parent) return true
        v = v.parent as? View
    }
    return false
}

/** Clips a view to rounded corners. With [topOnly] the bottom corners stay square. */
fun View.roundClip(radius: Float, topOnly: Boolean = false) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val extra = if (topOnly) radius.toInt() + 1 else 0
            outline.setRoundRect(0, 0, view.width, view.height + extra, radius)
        }
    }
    clipToOutline = true
}

/**
 * Frosted glass without a live blur. The picture behind the glass never moves, so it is blurred
 * once ([Wallpaper.blur]) and the glass is that blurred cut, a tint and a light edge.
 *
 * The TV's graphics chip is weak and pays for every layer that covers the screen. A [baked] panel
 * therefore draws nothing itself: the activity paints its glass once into the one background
 * picture ([bakeInto]). Only a panel that comes and goes, like the settings, draws its glass live.
 */
class GlassPanel(
    context: Context,
    private val blurred: Bitmap,
    private val radius: Float,
    private val topOnly: Boolean = false,
    private val tint: Int = Look.GLASS_TINT,
    private var baked: Boolean = false,
    /** A light from above on the upper part of the pane. For glass that floats over the screen, like a menu. */
    private val sheen: Boolean = false,
) : FrameLayout(context), LiveGlass {

    /** A panel that draws its glass itself draws it again; a baked one has nothing of its own to draw. */
    override fun refresh() {
        if (!baked) invalidate()
    }

    /** The glass of a moving picture: the blurred picture of this moment with the tint already on it. */
    private var frame: Bitmap? = null

    /**
     * True where something laid over this panel draws the light line along its edge: the shelf
     * under its fading strips. Drawn by both, the line was twice as bright in the two upper
     * corners, where no strip covers the first one, and the corners stood out (16.11.2026).
     */
    private var edgeElsewhere = false
    private val live = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fit = android.graphics.Matrix()

    /**
     * From here on the picture behind this glass moves, and the panel draws its glass itself, each
     * time from [moving], which the activity fills anew for every frame. It is drawn as a rounded
     * shape filled with that picture, not as a picture cut round: cutting costs more, and what
     * lies inside the panel may go on past its corners as before.
     */
    fun goLive(moving: Bitmap, ownEdge: Boolean = true, ownShadow: Boolean = false) {
        frame = moving
        edgeElsewhere = !ownEdge
        shadowHere = ownShadow
        baked = false
        setWillNotDraw(false)
        invalidate()
    }

    /** Where this panel throws its shadow, for a picture that draws shadows itself: left, top, right, bottom. */
    fun shadowPlace(): FloatArray {
        getLocationInWindow(place)
        return floatArrayOf(place[0].toFloat(), place[1].toFloat(), (place[0] + width).toFloat(), place[1] + height + if (topOnly) radius * 2 else 0f)
    }

    val rounding get() = radius

    private var shadowHere = false

    private val picture = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = S.f(2f)
        color = Look.GLASS_LINE
    }
    private val src = Rect()
    private val dst = RectF()
    private val place = IntArray(2)
    private val light = Paint()

    init {
        if (!baked) {
            setWillNotDraw(false)
            if (radius > 0) roundClip(radius, topOnly)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (baked) return
        val moving = frame
        if (moving != null) {
            layoutPlace()
            val root = rootView
            fit.setScale(root.width.toFloat() / moving.width, root.height.toFloat() / moving.height)
            // Glass shows what lies behind the place it is at. A panel that is moved shows another
            // part of the picture at every step, so here the move counts, unlike for a sheet that
            // slides in once.
            fit.postTranslate(-place[0].toFloat() - translationX, -place[1].toFloat() - translationY)
            // A new shader each time: it is what tells the graphics chip that the picture has changed.
            live.shader = android.graphics.BitmapShader(moving, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(fit) }
            val half = edge.strokeWidth / 2
            val bottom = height + if (topOnly) radius * 2 else 0f
            // A panel that moves takes its shadow with it. What holds it must not cut its children off.
            if (shadowHere) SoftShadow.panel(radius).draw(canvas, 0f, 0f, width.toFloat(), bottom)
            canvas.drawRoundRect(0f, 0f, width.toFloat(), bottom, radius, radius, live)
            if (!edgeElsewhere) canvas.drawRoundRect(half, half, width - half, bottom - half, radius, radius, edge)
            return
        }
        layoutPlace()
        glass(canvas, place[0], place[1], rootView.width.coerceAtLeast(1), rootView.height.coerceAtLeast(1))
    }

    /**
     * Where the panel lies by its layout alone, without any shift it has while it moves. A sheet
     * that slides in is drawn once, while it is still on its way; taking its place of that
     * moment put the picture behind the glass off by the rest of the way, and it jumped into
     * place when the slide ended (16.11.2026).
     */
    private fun layoutPlace() {
        var x = 0
        var y = 0
        var view: View = this
        while (true) {
            x += view.left
            y += view.top
            val above = view.parent as? View ?: break
            x -= above.scrollX
            y -= above.scrollY
            view = above
        }
        place[0] = x
        place[1] = y
    }

    /** Paints this panel's glass into the background picture, at the place the panel has on screen. */
    fun bakeInto(canvas: Canvas, screenW: Int, screenH: Int) {
        getLocationInWindow(place)
        val shape = Path().apply {
            val bottom = height.toFloat() + if (topOnly) radius * 2 else 0f
            addRoundRect(0f, 0f, width.toFloat(), bottom, radius, radius, Path.Direction.CW)
        }
        // First the shadow the panel casts on the picture, then the panel itself.
        val bottom = place[1] + height + if (topOnly) radius * 2 else 0f
        SoftShadow.panel(radius).draw(canvas, place[0].toFloat(), place[1].toFloat(), (place[0] + width).toFloat(), bottom)
        canvas.save()
        canvas.translate(place[0].toFloat(), place[1].toFloat())
        canvas.clipPath(shape)
        glass(canvas, place[0], place[1], screenW, screenH)
        canvas.restore()
    }

    /**
     * The lowest [stripH] pixels of this glass as a picture that fades out upward, for [LowerFade].
     * Only for a panel that lies directly in the root of the screen, where its place is its layout place.
     */
    fun lowerEnd(stripH: Int, into: Bitmap? = null): Bitmap = band(height - stripH, stripH, solidBelow = true, into)

    /**
     * A band of this glass, [stripH] high from [y] down, that fades out to one side: upward with
     * [solidBelow], downward without. Laid over a list it lets the list sink into the glass.
     * Drawn [into] the band from before where that has the size still, for a picture that moves.
     */
    fun band(y: Int, stripH: Int, solidBelow: Boolean, into: Bitmap? = null): Bitmap {
        val out = into?.takeIf { it.width == width && it.height == stripH }?.apply { eraseColor(Color.TRANSPARENT) }
            ?: Bitmap.createBitmap(width, stripH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.save()
        canvas.translate(0f, -y.toFloat())
        glass(canvas, left, top, rootView.width.coerceAtLeast(1), rootView.height.coerceAtLeast(1))
        canvas.restore()
        val mask = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, 0f, 0f, stripH.toFloat(),
                if (solidBelow) Color.TRANSPARENT else Color.BLACK, if (solidBelow) Color.BLACK else Color.TRANSPARENT, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), stripH.toFloat(), mask)
        return out
    }

    private fun glass(canvas: Canvas, left: Int, top: Int, screenW: Int, screenH: Int) {
        src.set(
            (left * blurred.width / screenW).coerceIn(0, blurred.width - 1),
            (top * blurred.height / screenH).coerceIn(0, blurred.height - 1),
            ((left + width) * blurred.width / screenW).coerceIn(1, blurred.width),
            ((top + height) * blurred.height / screenH).coerceIn(1, blurred.height),
        )
        dst.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(blurred, src, dst, picture)
        canvas.drawColor(tint)
        if (sheen) {
            light.shader = LinearGradient(0f, 0f, 0f, height * 0.5f, Look.GLASS_SHEEN, alpha(Color.WHITE, 0f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height * 0.5f, light)
        }
        if (radius <= 0) return
        val half = edge.strokeWidth / 2
        val bottom = height - half + if (topOnly) radius * 2 else 0f
        canvas.drawRoundRect(half, half, width - half, bottom, radius, radius, edge)
    }
}

/** A bitmap with rounded corners, drawn once. Cheaper on this TV than clipping a view every frame. */
fun roundedBitmap(width: Int, height: Int, radius: Float, draw: (Canvas) -> Unit): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.clipPath(Path().apply {
        addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, Path.Direction.CW)
    })
    draw(canvas)
    return bitmap
}

/**
 * The last touch every picture on a tile gets, an app's banner as well as a program's still: a
 * breath of light from above and a fine inner edge. The banners of a dozen brands then lie in
 * the same light and read as one row.
 */
fun sameLight(canvas: Canvas, width: Int, height: Int) {
    val sheen = Paint()
    sheen.shader = LinearGradient(0f, 0f, 0f, height * 0.4f, alpha(Color.WHITE, 0.08f), alpha(Color.WHITE, 0f), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, width.toFloat(), height * 0.4f, sheen)
    val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = S.f(2f)
        color = if (Look.light) alpha(Color.BLACK, 0.08f) else alpha(Color.WHITE, 0.10f)
    }
    val half = edge.strokeWidth / 2
    canvas.drawRoundRect(half, half, width - half, height - half, S.f(24f) - half, S.f(24f) - half, edge)
}

/**
 * A program's picture cut to the tile: filled to the edges and rounded. Nothing is written on it
 * and nothing darkens it: the pictures carry writing of their own, the title stands under the
 * tile. Safe to call off the main thread.
 */
fun coverBitmap(source: Bitmap, width: Int, height: Int): Bitmap = roundedBitmap(width, height, S.f(24f)) { canvas ->
    val scale = maxOf(width.toFloat() / source.width, height.toFloat() / source.height)
    val w = source.width * scale
    val h = source.height * scale
    canvas.drawBitmap(source, null, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
    sameLight(canvas, width, height)
}

/**
 * One focusable tile: an app's banner or a program's picture, with room for words under it
 * ([captionPx], see [caption]).
 *
 * The focus shows three ways at once. A ring stands around the tile, outside it and apart from
 * it by a small gap, so it never lies on the picture and reads on any color. The tile grows a
 * little. And every tile without the focus is shaded a breath, which makes the one with it the
 * brightest thing in its row.
 */
open class Tile(context: Context, widthPx: Int, heightPx: Int, captionPx: Int = 0) : FrameLayout(context) {

    val image = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        // Rounded corners come from the shape and from pictures rounded once, never from a live clip.
        background = plate(Look.TILE, S.f(24f))
    }
    val tileWidth = S.px(widthPx)
    val tileHeight = S.px(heightPx)

    /** Words under the picture. They belong to the tile and grow with it. */
    val caption = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    /** Told when the focus arrives or leaves, for what the tile carries besides its picture. */
    var onLit: ((Boolean) -> Unit)? = null

    private val gap = S.f(3f)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = S.f(2f)
    }
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

    /** 0 without the focus, 1 with it, anything between on the way. */
    private var lit = 0f
    private var fade: ValueAnimator? = null

    init {
        layoutParams = LinearLayout.LayoutParams(tileWidth, tileHeight + S.px(captionPx)).apply { marginEnd = S.px(24) }
        isFocusable = true
        isClickable = true
        clipChildren = false
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, tileHeight))
        if (captionPx > 0) addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, S.px(captionPx)).apply { topMargin = tileHeight })
        setOnFocusChangeListener { _, has ->
            light(has)
            pose(if (has) Motion.FOCUS_IN else Motion.FOCUS_OUT)
            onLit?.invoke(has)
        }
    }

    private fun light(on: Boolean) {
        fade?.cancel()
        val to = if (on) 1f else 0f
        // A tile that was just built shows its state at once, only one already on the screen fades.
        if (!Motion.allowed || !isLaidOut) {
            lit = to
            invalidate()
            return
        }
        fade = ValueAnimator.ofFloat(lit, to).apply {
            duration = Motion.ms(if (on) Motion.FOCUS_IN else Motion.FOCUS_OUT)
            interpolator = Motion.easeOut
            addUpdateListener {
                lit = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private var edgeOfLight: Shader? = null

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        edgeOfLight = glassEdge(0f, 0f, w.toFloat(), tileHeight.toFloat())
    }

    override fun dispatchDraw(canvas: Canvas) {
        val shown = if (lifted) 1f else lit
        // Under everything the shadow the tile casts on the glass, and with the focus the light it
        // throws there: the tile with the focus is lit, the glass around it takes its color.
        SoftShadow.tile().draw(canvas, 0f, 0f, width.toFloat(), tileHeight.toFloat())
        if (shown > 0f) SoftShadow.glow().draw(canvas, 0f, 0f, width.toFloat(), tileHeight.toFloat(), shown)
        super.dispatchDraw(canvas)
        val w = width.toFloat()
        val h = tileHeight.toFloat()
        val r = S.f(24f)
        if (lit < 1f && !lifted) {
            shadePaint.alpha = ((1f - lit) * Look.TILE_SHADE).toInt()
            canvas.drawRoundRect(0f, 0f, w, h, r, r, shadePaint)
        }
        if (shown <= 0f) return
        // The ring lies outside the tile. The row does not clip its tiles, so there is room for it.
        val thick = S.f(if (lifted) 6f else 4f)
        val out = gap + thick / 2
        ringPaint.strokeWidth = thick
        ringPaint.shader = if (lifted) null else edgeOfLight
        ringPaint.color = if (lifted) Look.ACCENT else Look.FOCUS
        ringPaint.alpha = (shown * 255).toInt()
        canvas.drawRoundRect(-out, -out, w + out, h + out, r + out, r + out, ringPaint)
        innerPaint.color = Look.FOCUS_INNER
        innerPaint.alpha = (shown * Color.alpha(Look.FOCUS_INNER)).toInt()
        val near = gap - innerPaint.strokeWidth / 2
        canvas.drawRoundRect(-near, -near, w + near, h + near, r + near, r + near, innerPaint)
    }

    /** OK held down presses the tile in a little, so the remote gets an answer before the app opens. */
    override fun dispatchSetPressed(pressed: Boolean) {
        super.dispatchSetPressed(pressed)
        pose(Motion.PRESS)
    }

    /** Picked up to be moved to another place in its row: larger, raised, with the ring in the accent. */
    var lifted = false
        set(value) {
            field = value
            invalidate()
            pose(Motion.FOCUS_IN)
        }

    /**
     * Gives way under a press, grows only when picked up. The focus itself does not grow the tile:
     * with the ring outside it, a grown tile ate the gap to its neighbors and stood out past the
     * edge its row begins at (16.11.2026). The ring and the light are the focus.
     */
    private fun pose(real: Int) {
        val size = if (lifted) 1.08f else if (isFocused && isPressed) 0.97f else 1f
        val rise = if (lifted) -S.f(12f) else 0f
        // It grows out of the middle of its picture, not of picture and words together.
        pivotX = width / 2f
        pivotY = tileHeight / 2f
        animate().cancel()
        if (!Motion.allowed || !isLaidOut) {
            scaleX = size
            scaleY = size
            translationY = rise
            return
        }
        animate().scaleX(size).scaleY(size).translationY(rise).setDuration(Motion.ms(real)).setInterpolator(Motion.easeOut).start()
    }

    /** A name in the middle, for apps without a banner. */
    fun name(text: String) {
        addView(label(context, text, 28, Look.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(S.px(24), 0, S.px(24), 0)
        }, LayoutParams(LayoutParams.MATCH_PARENT, tileHeight))
    }

    /** Shows a picture that arrived late with a short fade instead of a jump. */
    fun reveal(bitmap: Bitmap) {
        image.setImageBitmap(bitmap)
        if (!motionAllowed()) return
        image.alpha = 0f
        image.animate().alpha(1f).setDuration(Motion.ms(Motion.REVEAL)).setInterpolator(Motion.easeOut).start()
    }
}

/**
 * A row of tiles that remembers where the focus was. Coming back from the row above or below
 * lands on the same tile, see [entry].
 */
class RowLayout(context: Context) : LinearLayout(context) {
    private var last: View? = null

    /** Told whenever the focus lands on a tile of this row. */
    var onMove: (() -> Unit)? = null

    init {
        orientation = HORIZONTAL
        clipChildren = false
        clipToPadding = false
    }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        last = child
        if (child != null) (parent as? RowScroller)?.bring(child)
        onMove?.invoke()
    }

    fun entry(): View? = last?.takeIf { it.parent === this && it.isFocusable } ?: firstFocusable()

    private fun firstFocusable(): View? {
        for (i in 0 until childCount) getChildAt(i).let { if (it.isFocusable) return it }
        return null
    }

    /** From outside, up and down see only the remembered tile, never the whole row. */
    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        if (!hasFocus() && (direction == View.FOCUS_UP || direction == View.FOCUS_DOWN)) {
            entry()?.let { views.add(it) }
            return
        }
        super.addFocusables(views, direction, focusableMode)
    }
}

/**
 * Where a row of tiles stands. The focus keeps its place at the start of the row and the tiles
 * glide through under it; only at the end of the row does the focus walk on to the last tiles.
 * A scroll view's own idea is to move just far enough, which leaves the focus glued to the edge
 * of the glass with nothing to see of what comes next.
 */
class RowScroller(context: Context) : HorizontalScrollView(context) {
    private var glide: ObjectAnimator? = null

    init {
        isHorizontalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    // The keys and the place of the row are decided here and in HomeRoot, not by the scroll view.
    override fun executeKeyEvent(event: KeyEvent) = false
    override fun arrowScroll(direction: Int) = false
    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect) = 0

    /** How far the row will be scrolled once [child] has the focus and the glide has come to rest. */
    fun target(child: View): Int {
        val content = getChildAt(0) ?: return 0
        val most = (content.width + paddingLeft + paddingRight - width).coerceAtLeast(0)
        return child.left.coerceIn(0, most)
    }

    /** The tile that got the focus before the row had laid it out, see [bring]. */
    private var settling: View? = null

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val child = settling ?: return
        settling = null
        if (child.hasFocus()) scrollTo(target(child), 0)
    }

    fun bring(child: View) {
        glide?.cancel()
        // A row built anew has no places yet. The tile is brought to its place once it has one,
        // without a glide: nothing went anywhere.
        if (!child.isLaidOut) {
            settling = child
            return
        }
        settling = null
        val target = target(child)
        if (target == scrollX) return
        if (!Motion.allowed || !isLaidOut) {
            scrollTo(target, 0)
            return
        }
        glide = ObjectAnimator.ofInt(this, "scrollX", scrollX, target).apply {
            duration = Motion.ms(Motion.GLIDE)
            interpolator = Motion.easeOut
            start()
        }
    }
}

/**
 * A titled section: a heading above, one scrolling row of tiles below.
 *
 * The heading is what the row holds ([first]), heavy. After it stands where it comes from
 * ([second], the app), in the lighter, narrower cut, the way the family's wordmark is set. A row of this screen carries a [symbol] before it, a row that
 * an app offers that app's own icon as its [picture].
 */
class Section(
    context: Context,
    first: String,
    second: String? = null,
    symbol: Int? = null,
    picture: Drawable? = null,
) : LinearLayout(context) {
    val row = RowLayout(context)

    /** What this row is, apart from what it is called: the same row keeps its key when its heading changes. */
    var key = ""

    val title = label(context, first, 30).apply {
        typeface = Display.cut(context, 800, 100, 16)
        maxLines = 1
        maxWidth = S.px(1000)
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private val aside = label(context, "", 30, Look.ACCENT).apply {
        // The app a row comes from, in the lighter, narrower cut of the family's wordmark.
        typeface = Display.cut(context, 500, 75, 16)
        maxLines = 1
        setPadding(S.px(12), 0, 0, 0)
    }
    private val hint = label(context, "", 26, Look.TEXT_SOFT).apply {
        maxLines = 1
        setPadding(S.px(24), 0, 0, 0)
    }
    private val scroller = RowScroller(context)

    /** Heading and the quieter words after it, plain or marked as a mode that is on. */
    fun say(first: String, second: String?, hint: String?, marked: Boolean) {
        title.text = first
        title.setTextColor(if (marked) Look.ACCENT else Look.TEXT)
        aside.text = second
        aside.visibility = if (second == null) GONE else VISIBLE
        this.hint.text = hint
        this.hint.visibility = if (hint == null) GONE else VISIBLE
    }

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(0, S.px(16), 0, 0)
        val heading = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = S.px(40)
            setPadding(S.px(56), 0, S.px(56), 0)
        }
        if (picture != null) {
            heading.addView(ImageView(context).apply { setImageDrawable(picture) }, LayoutParams(S.px(40), S.px(40)).apply { rightMargin = S.px(16) })
        } else if (symbol != null) {
            heading.addView(icon(context, symbol, 32, Look.TEXT).apply { (layoutParams as LayoutParams).rightMargin = S.px(16) })
        }
        // The words stand on one baseline. Centered each by itself, the narrow cut sat a hair
        // higher than the heavy one (16.11.2026).
        val words = LinearLayout(context).apply {
            orientation = HORIZONTAL
            isBaselineAligned = true
        }
        words.addView(title)
        words.addView(aside)
        words.addView(hint)
        heading.addView(words)
        say(first, second, null, false)
        addView(heading)
        // Tiles live between the two text edges, 56 px inside the glass on either side. What
        // lies in the strip between text edge and glass edge fades out there, see [Edges].
        scroller.setPadding(S.px(56), S.px(12), S.px(56), S.px(12))
        scroller.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}

/**
 * A list that keeps air around the focus. A scroll view moves just far enough to show the
 * focused row, so the first row came to stand without its heading and the last one sat on the
 * lower edge until one more press. Here the row is shown together with [above] and [below] it;
 * at either end of the list that is the whole margin.
 */
class PageScroller(context: Context, private val above: Int, private val below: Int) : ScrollView(context) {
    private val track = ScrollTrack(this)

    init {
        // The platform's bar stays off: where one is shows the family's track instead, see [ScrollTrack].
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        // A scroll view takes the focus itself when nothing inside it can. On a page with nothing
        // to choose, like About, Down then left the back button for the list, without a mark, and
        // Up did not lead back to it (18.11.2026). Now the focus stays where it is.
        isFocusable = false
    }

    /** The last row the remote reaches. Below it stand only facts, see the Kit's Readouts. */
    private fun lastControl(): View? = getChildAt(0)?.getFocusables(View.FOCUS_DOWN)?.lastOrNull()

    private fun end() = ((getChildAt(0)?.height ?: 0) - height).coerceAtLeast(0)

    /** With the focus on the last control the list shows its end, so the facts below it are seen. */
    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        if (focused != null && focused === lastControl()) post { if (focused.hasFocus() || focused.isFocused) smoothScrollTo(0, end()) }
    }

    /** Facts longer than the window: Down on the last control scrolls on while the focus stays (Kit, Readouts). */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN && findFocus() != null && findFocus() === lastControl()) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && scrollY < end()) smoothScrollTo(0, (scrollY + height - above - below).coerceAtMost(end()))
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
        rect.top -= above
        rect.bottom += below
        return super.computeScrollDeltaToGetChildRectOnScreen(rect)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) track.wake()
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        // The canvas still stands where the content is scrolled to; the track belongs to the window.
        canvas.save()
        canvas.translate(scrollX.toFloat(), scrollY.toFloat())
        track.draw(canvas, whole = computeVerticalScrollRange(), seen = height, rolled = scrollY)
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        track.stop()
        super.onDetachedFromWindow()
    }
}

/**
 * Where one is in a long list (the kit's TV stylesheet, "Scroll track"; design "Scroll-Anzeige",
 * 04.12.2026, as Laterna has it): a thin track at the inner right edge of the glass with a light
 * grip. It shows while the list moves and fades out after a second of rest; a list that fits shows
 * none. Drawn by its list over the content in the same pass, no layer of its own. It takes no
 * focus and no key.
 */
class ScrollTrack(private val host: View) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var shown = 0f
    private var out: ValueAnimator? = null
    private val rest = Runnable {
        out = ValueAnimator.ofFloat(shown, 0f).apply {
            duration = Motion.ms(OUT_MS)
            interpolator = Motion.easeOut
            addUpdateListener { shown = it.animatedValue as Float; host.invalidate() }
            start()
        }
    }

    /** The list moved: the track is there at once and stays until the list has rested a while. */
    fun wake() {
        out?.cancel()
        out = null
        shown = 1f
        host.removeCallbacks(rest)
        host.postDelayed(rest, REST_MS)
        host.invalidate()
    }

    fun stop() {
        host.removeCallbacks(rest)
        out?.cancel()
        out = null
        shown = 0f
    }

    /**
     * Draws into the list's window, from its top left: [whole] px long, [seen] of it in the window,
     * [rolled] scrolled away above it.
     */
    fun draw(canvas: Canvas, whole: Int, seen: Int, rolled: Int) {
        if (shown <= 0f || whole <= seen + 1) return
        val width = S.f(WIDTH)
        val x = host.width - S.f(INSET_END) - width
        val from = S.f(PAD_TOP)
        val to = host.height - S.f(PAD_BOTTOM)
        val length = to - from
        if (length <= 0f) return
        val grip = maxOf(S.f(GRIP_MIN), length * seen / whole)
        val at = from + (length - grip) * (rolled.toFloat() / (whole - seen)).coerceIn(0f, 1f)
        val radius = width / 2
        // The text's color carries the track, so it reads on dark glass and on light.
        paint.color = Look.TEXT
        paint.alpha = (TRACK_ALPHA * shown).toInt()
        rect.set(x, from, x + width, to)
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.alpha = (GRIP_ALPHA * shown).toInt()
        rect.set(x, at, x + width, at + grip)
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    private companion object {
        const val WIDTH = 4f
        const val GRIP_MIN = 48f
        /** From the glass's inner edge; the lists of the sheets run to the edge of their glass. */
        const val INSET_END = 22f
        const val PAD_TOP = 44f
        /** Clear of the lower fade (56), so the grip at the end of the list is never half sunk in the glass. */
        const val PAD_BOTTOM = 64f
        const val TRACK_ALPHA = 0x1F
        const val GRIP_ALPHA = 0x8C
        const val REST_MS = 1000L
        const val OUT_MS = 300
    }
}

/**
 * The edges of the shelf, laid over its rows. A row that goes on past the glass does not end at
 * a cut: it sinks into the glass over the last stretch. The strips are cuts of the one background
 * picture, which already holds the glass, each fading from solid at the edge to nothing. Drawing
 * them costs four small pictures, no layer.
 */
class Edges(context: Context) : View(context) {
    private class Strip(val picture: Bitmap, val x: Float, val y: Float)

    private var strips: List<Strip> = emptyList()

    /**
     * Where one is in the rows under the favorites (Kit, tv/STYLESHEET.md, Scroll track), drawn
     * here, over the fading strips, so the strip along the right edge does not half cover it.
     */
    val track = ScrollTrack(this)
    var rows: Rows? = null

    override fun onDetachedFromWindow() {
        track.stop()
        super.onDetachedFromWindow()
    }

    // For a picture that moves: the glass of this moment, and where this view lies on the screen.
    private var frame: Bitmap? = null
    private var atX = 0
    private var atY = 0
    private var screenW = 1
    private var screenH = 1
    private var fades: List<Fade>? = null
    private val live = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = S.f(2f)
    }
    private val fit = android.graphics.Matrix()

    /**
     * From here on the strips are made from [moving] anew for every frame: the glass of this
     * moment, under a mask that runs from solid at the edge to nothing. They keep clear of
     * the rounded corners, and the light line along the edge of the glass, which a still strip
     * simply had in it, is drawn over them.
     */
    fun goLive(moving: Bitmap, left: Int, top: Int, screenW: Int, screenH: Int) {
        frame = moving
        atX = left
        atY = top
        this.screenW = screenW
        this.screenH = screenH
        strips = emptyList()
        fades = null
        invalidate()
    }

    /** The panel this lies in has moved: its upper edge now stands at [top] on the screen. */
    fun moved(top: Int) {
        atY = top
        invalidate()
    }

    /** [source] is the whole screen as it stands behind the rows, [left] and [top] this view's place in it. */
    fun set(source: Bitmap, left: Int, top: Int) {
        if (width == 0 || height == 0) return
        val side = S.px(48)
        val low = S.px(48)
        val high = S.px(24)
        fun strip(x: Int, y: Int, w: Int, h: Int, fromX: Float, fromY: Float, toX: Float, toY: Float): Strip? {
            if (left + x < 0 || top + y < 0 || left + x + w > source.width || top + y + h > source.height) return null
            val cut = Bitmap.createBitmap(source, left + x, top + y, w, h).copy(Bitmap.Config.ARGB_8888, true)
            val mask = Paint().apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = LinearGradient(fromX, fromY, toX, toY, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            }
            Canvas(cut).drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask)
            return Strip(cut, x.toFloat(), y.toFloat())
        }
        strips = listOfNotNull(
            strip(0, 0, side, height, 0f, 0f, side.toFloat(), 0f),
            strip(width - side, 0, side, height, side.toFloat(), 0f, 0f, 0f),
            strip(0, 0, width, high, 0f, 0f, 0f, high.toFloat()),
            strip(0, height - low, width, low, 0f, low.toFloat(), 0f, 0f),
        )
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val moving = frame
        if (moving == null) {
            for (strip in strips) canvas.drawBitmap(strip.picture, strip.x, strip.y, null)
            drawTrack(canvas)
            return
        }
        val w = width.toFloat()
        val h = height.toFloat()
        val line = S.f(2f)
        val round = S.f(44f)
        val parts = fades ?: run {
            val side = S.f(48f)
            val low = S.f(48f)
            val high = S.f(24f)
            // To every edge, the rounded corners too: this view is clipped to the glass's shape
            // (see buildShelf), and rows that scrolled up into a corner sank there into nothing
            // only where a strip lay. Without one in the corners they stood there sharp and
            // seemed to slip out past the curve (Leon, 06.12.2026).
            listOf(
                Fade(RectF(0f, 0f, side, h), 0f, 0f, 1f, 0f),
                Fade(RectF(w - side, 0f, w, h), 1f, 0f, 0f, 0f),
                Fade(RectF(0f, 0f, w, high), 0f, 0f, 0f, 1f),
                Fade(RectF(0f, h - low, w, h), 0f, 1f, 0f, 0f),
            ).also { fades = it }
        }
        fit.setScale(screenW.toFloat() / moving.width, screenH.toFloat() / moving.height)
        fit.postTranslate(-atX.toFloat(), -atY.toFloat())
        for (part in parts) {
            // The glass of this moment, half as sharp as the screen, with the mask over it.
            val into = part.canvas
            into.drawColor(0, PorterDuff.Mode.CLEAR)
            into.save()
            into.scale(1f / Fade.COARSE, 1f / Fade.COARSE)
            into.translate(-part.at.left, -part.at.top)
            into.concat(fit)
            into.drawBitmap(moving, 0f, 0f, live)
            into.restore()
            into.drawRect(0f, 0f, part.picture.width.toFloat(), part.picture.height.toFloat(), part.mask)
            canvas.drawBitmap(part.picture, null, part.at, live)
        }
        // The strips lie over the light line along the edge of the glass, so it is drawn again on top.
        rim.color = Look.GLASS_LINE
        canvas.drawRoundRect(line / 2, line / 2, w - line / 2, h + round * 2, round, round, rim)
        drawTrack(canvas)
    }

    private fun drawTrack(canvas: Canvas) {
        val list = rows ?: return
        track.draw(canvas, list.height, list.visibleHeight, list.scrollY)
    }

    /**
     * One strip for a moving picture: a small picture of its own that is filled anew for every
     * frame and shown twice as large. The mask runs from solid at ([fromX], [fromY]) to
     * nothing at ([toX], [toY]), given as shares of the strip.
     *
     * The plain way, the glass and the mask as two shaders in one, drew the small glass picture
     * without smoothing on this TV, and the strips stood on the glass as blocks.
     */
    private class Fade(val at: RectF, fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val picture: Bitmap = Bitmap.createBitmap(
            kotlin.math.ceil(at.width() / COARSE).toInt().coerceAtLeast(1), kotlin.math.ceil(at.height() / COARSE).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(picture)
        val mask = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                fromX * picture.width, fromY * picture.height, toX * picture.width, toY * picture.height,
                Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP,
            )
        }

        companion object {
            const val COARSE = 2f
        }
    }
}

/**
 * The lower end of a sheet of glass that is drawn live, laid over what scrolls inside it: the
 * list sinks into the glass instead of ending at a cut in the middle of a row.
 */
class LowerFade(private val panel: GlassPanel) : View(panel.context), LiveGlass {
    private var strip: Bitmap? = null

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        strip = null
    }

    override fun refresh() {
        val old = strip ?: return
        strip = panel.lowerEnd(height, into = old)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (strip == null && panel.width > 0 && height > 0) strip = panel.lowerEnd(height)
        strip?.let { canvas.drawBitmap(it, 0f, 0f, null) }
    }
}

/**
 * The same at the upper end of a list, under the heading of its sheet: what is scrolled away
 * sinks into the glass there. It shows only while something is scrolled away, [show] says how much.
 */
class UpperFade(private val panel: GlassPanel) : View(panel.context), LiveGlass {
    private var strip: Bitmap? = null

    init {
        alpha = 0f
    }

    /** [scrolled] px of the list lie above its window. */
    fun show(scrolled: Int) {
        alpha = (scrolled / S.f(24f)).coerceIn(0f, 1f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        strip = null
    }

    /** Where this strip lies inside the glass, by layout alone. */
    private fun place(): Int? {
        var y = 0
        var view: View = this
        while (view !== panel) {
            y += view.top
            view = view.parent as? View ?: return null
        }
        return y
    }

    override fun refresh() {
        val old = strip ?: return
        // Unseen while nothing is scrolled away: no need to draw it.
        if (alpha == 0f) return
        val y = place() ?: return
        strip = panel.band(y, height, solidBelow = false, into = old)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (strip == null && panel.width > 0 && height > 0) strip = place()?.let { panel.band(it, height, solidBelow = false) }
        strip?.let { canvas.drawBitmap(it, 0f, 0f, null) }
    }
}

/**
 * Glass that shows a picture which moves: told by the activity each time the glass of the moment
 * is new, it draws again. Menus and the settings have it, laid over the moving picture.
 */
interface LiveGlass {
    fun refresh()
}

/**
 * The family's gradient line: 96 by 6, from the light tone of the accent to the accent itself.
 * One form wherever it stands, under the clock, under a sheet's title and under the focus.
 */
fun familyLine(context: Context) = View(context).apply {
    background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Look.LINE_START, Look.LINE_END)).apply { cornerRadius = S.f(3f) }
    layoutParams = LinearLayout.LayoutParams(S.px(96), S.px(6))
}

/**
 * The stack of sections inside the shelf. Up and down move by whole rows and never skip one,
 * left and right stay inside the row. The shelf itself stands still, the rows scroll inside it.
 */
class Rows(context: Context) : LinearLayout(context) {
    var visibleHeight = 0

    /** Told which row the focus has come to, counted from the top. */
    var onRow: ((Int) -> Unit)? = null

    /** Told whenever the rows have moved up or down. */
    var onScrolled: (() -> Unit)? = null

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) onScrolled?.invoke()
    }
    private var glide: ObjectAnimator? = null

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        // Room under the last row, so that it never stands in the fade at the lower edge.
        setPadding(0, 0, 0, S.px(40))
    }

    private fun sectionOf(view: View?): Int {
        var v: View? = view
        while (v != null && v.parent !== this) v = v.parent as? View
        return if (v == null) -1 else indexOfChild(v)
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        val at = sectionOf(focused)
        if (at < 0) return super.focusSearch(focused, direction)
        return when (direction) {
            View.FOCUS_DOWN -> (at + 1 until childCount).firstNotNullOfOrNull { (getChildAt(it) as? Section)?.row?.entry() } ?: focused
            View.FOCUS_UP -> (at - 1 downTo 0).firstNotNullOfOrNull { (getChildAt(it) as? Section)?.row?.entry() }
                ?: super.focusSearch(focused, direction)
            else -> super.focusSearch(focused, direction)
        }
    }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        val at = indexOfChild(child)
        if (at >= 0) onRow?.invoke(at)
        if (at < 0 || child == null || visibleHeight <= 0) return
        glide?.cancel()
        // A row that was only just added has no place yet. It is brought up once it has one.
        if (!child.isLaidOut) {
            settling = child
            return
        }
        settling = null
        // The row with the focus stands at the top of the shelf, the next one shows below it and
        // sinks into the lower edge. The same rule as inside a row: the focus keeps its place and
        // the content moves. At the end of the list the rows stop, so no empty glass comes up.
        val most = (height - visibleHeight).coerceAtLeast(0)
        val target = if (at == 0) 0 else child.top.coerceAtMost(most)
        if (target == scrollY) return
        if (!motionAllowed() || !isLaidOut) {
            scrollTo(0, target)
            return
        }
        // The glide shows where the rows went. It starts from where the last one stands.
        glide = ObjectAnimator.ofInt(this, "scrollY", scrollY, target).apply {
            duration = Motion.ms(Motion.GLIDE)
            interpolator = Motion.easeOut
            start()
        }
    }

    /** The row that got the focus before it had a place, see [requestChildFocus]. */
    private var settling: View? = null

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val child = settling ?: return
        if (child.parent !== this || !child.hasFocus()) {
            settling = null
            return
        }
        // Without a glide: the rows were built anew, nothing went anywhere. While rows are still
        // being added below it, the list may be too short to bring the row all the way up; it
        // is tried again with each row that comes.
        val most = (height - visibleHeight).coerceAtLeast(0)
        val wanted = if (indexOfChild(child) == 0) 0 else child.top
        scrollTo(0, wanted.coerceAtMost(most))
        if (wanted <= most) settling = null
    }

    fun toTop() {
        glide?.cancel()
        settling = null
        scrollTo(0, 0)
    }

}

/**
 * The root of the screen. It holds two rules for the remote. Left and right never leave their
 * row: Android's own search takes whatever lies nearest in that direction, so from the last button
 * of the bar "right" would land on a half-visible tile of the row below. And while something is
 * open over the screen ([modal]), the focus stays inside it.
 */
class HomeRoot(context: Context) : FrameLayout(context) {
    var modal: View? = null

    /** The one row whose pieces left and right may cross between: the bar and Now playing beside it. */
    var sidewaysRow: View? = null

    override fun focusSearch(focused: View?, direction: Int): View? {
        val found = super.focusSearch(focused, direction)
        if (found == null || focused == null) return found
        // The nearest thing may lie behind what is open, nearer than anything inside it: from the reading pane of a
        // sheet, Up found the screen behind the sheet before its back button (08.12.2026). Then the search is made
        // again inside it.
        val open = modal
        val next = if (open == null || found.isInside(open)) found
        else (open as? ViewGroup)?.let { FocusFinder.getInstance().findNextFocus(it, focused, direction) } ?: return focused
        val sideways = direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT
        val row = sidewaysRow
        if (sideways && next.parent !== focused.parent && (row == null || !next.isInside(row) || !focused.isInside(row))) return focused
        return next
    }
}

/** Lets its one child grow as tall as it needs, the way a scroll view does. */
class Pane(context: Context) : FrameLayout(context) {
    /** A plain rectangle as the edge of the scrolling rows: the cheapest clip there is. */
    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        clipBounds = Rect(0, 0, w, h)
    }

    override fun measureChildWithMargins(child: View, parentW: Int, usedW: Int, parentH: Int, usedH: Int) {
        val lp = child.layoutParams as MarginLayoutParams
        val w = getChildMeasureSpec(parentW, paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin + usedW, lp.width)
        child.measure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    }
}

/** The switch of a setting: a track and a thumb, filled with the accent when on. */
class Toggle(context: Context, on: Boolean, flipped: Boolean = false) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** 0 is off, 1 is on, anything between is the thumb on its way. */
    private var at = if (on) 1f else 0f

    init {
        layoutParams = LinearLayout.LayoutParams(S.px(80), S.px(44))
        // Just switched by the user: the thumb travels there from the other side.
        if (flipped && Motion.allowed) {
            at = 1f - at
            ValueAnimator.ofFloat(at, if (on) 1f else 0f).apply {
                duration = Motion.ms(Motion.SWITCH)
                interpolator = Motion.easeOut
                addUpdateListener {
                    at = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    /** The exact colors at rest, a blend only on the way. */
    private fun between(off: Int, on: Int) = if (at <= 0f) off else if (at >= 1f) on else mix(on, off, at)

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        paint.color = between(Look.TRACK, Look.FILL_START)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, paint)
        paint.color = between(Look.TEXT_SOFT, Color.WHITE)
        val r = S.f(16f)
        val off = S.f(22f)
        canvas.drawCircle(off + (width - 2 * off) * at, h / 2, r, paint)
    }
}

/**
 * The family's display face, Bricolage Grotesque, for the few large words that are looked at
 * rather than read. Everything else stays in the TV's own face, as the family's apps stay in
 * the system's. The file holds every weight and width, each wanted cut is made once.
 */
object Display {
    private val made = HashMap<String, Typeface>()

    /**
     * The cut for running words of [size] px. The font carries an optical size: small words get
     * the open, sturdy drawing, large ones the fine one. Sizes here are doubled for the TV, so
     * half the size is what the font was drawn for.
     */
    fun text(context: Context, weight: Int, size: Int): Typeface {
        val optical = when {
            size <= 26 -> 12
            size <= 32 -> 16
            size <= 48 -> 24
            else -> 48
        }
        return made.getOrPut("$weight 100 $optical") { make(context, weight, 100, optical) }
    }

    /** Any cut: weight, width in percent and the optical size the font was drawn for. */
    fun cut(context: Context, weight: Int, width: Int, optical: Int): Typeface =
        made.getOrPut("$weight $width $optical") { make(context, weight, width, optical) }

    private fun make(context: Context, weight: Int, width: Int, optical: Int): Typeface = try {
        Typeface.Builder(context.assets, "fonts/BricolageGrotesque.ttf")
            .setFontVariationSettings("'wght' $weight, 'wdth' $width, 'opsz' $optical")
            .build()
    } catch (e: Exception) {
        Typeface.DEFAULT
    }

    fun face(context: Context, weight: Int, width: Int): Typeface = made.getOrPut("$weight $width") {
        try {
            Typeface.Builder(context.assets, "fonts/BricolageGrotesque.ttf")
                .setFontVariationSettings("'wght' $weight, 'wdth' $width, 'opsz' 96")
                .build()
        } catch (e: Exception) {
            Typeface.DEFAULT_BOLD
        }
    }
}

/**
 * The soft shadow of a rounded rectangle. Blurring is far too dear to do while the screen moves,
 * so the shadow is made once, as a small picture of one rounded rectangle, and then laid under
 * any shape of that rounding in nine parts: four corners as they are, the edges stretched.
 *
 * Shadows are what tells one layer from the next. Without them tiles, bar and shelf lay flat in
 * the picture, most of all by day, where glass and ground are both light (16.11.2026).
 */
class SoftShadow(private val radius: Float, blur: Float, private val drop: Float, strength: Float, tone: Int = Color.BLACK) {
    private val pad = kotlin.math.ceil(blur).toInt()
    private val corner = pad + kotlin.math.ceil(radius + blur).toInt()
    private val size = corner * 2 + 2
    private val picture: Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = RectF()

    /** How far a corner piece and an edge strip reach in from the outer bound: only as far as can be seen. */
    private val knee = pad + kotlin.math.ceil(radius + maxOf(drop, blur * 0.75f)).toInt()
    private val strip = pad + kotlin.math.ceil(drop).toInt() + 2

    init {
        val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = alpha(tone, strength.coerceIn(0f, 1f))
            maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        Canvas(picture).drawRoundRect(pad.toFloat(), pad.toFloat(), (size - pad).toFloat(), (size - pad).toFloat(), radius, radius, soft)
    }

    private fun part(canvas: Canvas, sl: Int, st: Int, sr: Int, sb: Int, dl: Float, dt: Float, dr: Float, db: Float) {
        src.set(sl, st, sr, sb)
        dst.set(dl, dt, dr, db)
        canvas.drawBitmap(picture, src, dst, paint)
    }

    /**
     * Under a shape with these bounds, which must be opaque: only the rim of the shadow is drawn,
     * the four corners and a strip along each edge. What casts a shadow covers the rest, and every
     * part not drawn is one the graphics chip does not have to blend. A row of tiles moves a lot of them.
     */
    fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, strength: Float = 1f) {
        if (strength <= 0f || right - left < 2 * (knee - pad) || bottom - top < 2 * (knee - pad)) return
        paint.alpha = (strength.coerceAtMost(1f) * 255).toInt()
        val l = left - pad
        val t = top - pad + drop
        val r = right + pad
        val b = bottom + pad + drop
        val k = knee.toFloat()
        val s = strip.toFloat()
        part(canvas, 0, 0, knee, knee, l, t, l + k, t + k)
        part(canvas, size - knee, 0, size, knee, r - k, t, r, t + k)
        part(canvas, 0, size - knee, knee, size, l, b - k, l + k, b)
        part(canvas, size - knee, size - knee, size, size, r - k, b - k, r, b)
        part(canvas, corner, 0, corner + 2, strip, l + k, t, r - k, t + s)
        part(canvas, corner, size - strip, corner + 2, size, l + k, b - s, r - k, b)
        part(canvas, 0, corner, strip, corner + 2, l, t + k, l + s, b - k)
        part(canvas, size - strip, corner, size, corner + 2, r - s, t + k, r, b - k)
    }

    companion object {
        private val made = HashMap<String, SoftShadow>()

        private fun of(radius: Float, blur: Float, drop: Float, strength: Float, tone: Int = Color.BLACK) =
            made.getOrPut("$radius $blur $drop $strength $tone") { SoftShadow(radius, blur, drop, strength, tone) }

        /** Around the tile with the focus: light in the color of the accent, wider than the shadow and all around. */
        fun glow() = of(S.f(24f), S.f(26f), S.f(4f), Color.alpha(Look.FOCUS_GLOW) / 255f, Look.FOCUS_GLOW or (0xFF shl 24))

        /** Under a tile: close and short, the tile lies on the glass. */
        fun tile() = of(S.f(24f), S.f(14f), S.f(6f), if (Look.light) 0.20f else 0.38f)

        /** Under bar, shelf and the small clock: wide and faint, glass that floats over the picture. */
        fun panel(radius: Float) = of(radius, S.f(40f), S.f(10f), if (Look.light) 0.16f else 0.42f)

        /** Under what opens over the screen, a menu or the settings: the highest layer, the deepest shadow. */
        fun floating(radius: Float) = of(radius, S.f(36f), S.f(14f), if (Look.light) 0.26f else 0.55f)
    }
}

/**
 * What lies behind something that opens over the screen: it can take a color, to let the screen
 * step back, and it draws the shadow of what floats on it. [depth] fades that shadow in and out.
 */
class Backing(context: Context) : FrameLayout(context) {
    private var shadow: SoftShadow? = null
    private val at = RectF()

    var depth = 0f
        set(value) {
            field = value
            invalidate()
        }

    init {
        setWillNotDraw(false)
    }

    fun around(shadow: SoftShadow, left: Int, top: Int, right: Int, bottom: Int) {
        this.shadow = shadow
        at.set(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        shadow?.draw(canvas, at.left, at.top, at.right, at.bottom, depth)
    }
}

/**
 * What lies behind everything: the background picture. While nothing moves it shows one finished
 * picture, with the glass of bar and shelf painted into it. With a [scene] it draws that anew
 * for every frame, and then only where the picture can be seen: what lies under glass is drawn
 * by the glass.
 */
class SceneView(context: Context) : View(context) {
    /** The finished picture, while nothing moves. */
    var still: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    var scene: Scene? = null

    /** The second the scene stands at. */
    var t = 0f

    /** Where the picture shows. Empty means everywhere. */
    val open = ArrayList<Rect>()

    /** The shadow of a panel that lies over the picture, drawn with the picture: left, top, right, bottom. */
    class Cast(val shadow: SoftShadow, val at: FloatArray)

    val casts = ArrayList<Cast>()

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val all = Rect()

    override fun onDraw(canvas: Canvas) {
        val moving = scene
        if (moving == null) {
            still?.let {
                all.set(0, 0, width, height)
                if (open.isEmpty()) canvas.drawBitmap(it, null, all, paint)
                else for (part in open) {
                    canvas.save()
                    canvas.clipRect(part)
                    canvas.drawBitmap(it, null, all, paint)
                    canvas.restore()
                }
            }
            return
        }
        val k = width / 1920f
        if (open.isEmpty()) moving.draw(canvas, t, k)
        else for (part in open) {
            canvas.save()
            canvas.clipRect(part)
            moving.draw(canvas, t, k)
            canvas.restore()
        }
        for (cast in casts) cast.shadow.draw(canvas, cast.at[0], cast.at[1], cast.at[2], cast.at[3])
    }
}
